/*
 * formidable-offline: lets a signed-in person fill a Formidable form on a device with no network.
 *
 * OfflineFilter writes, after each form whose "Available offline" mixin is on, a <script type="application/json"
 * data-fmdboff="<form id>"> with the options, the names of the fields never kept, the addresses and the texts in the
 * page's language. This script reads it and does four jobs.
 *
 * 1. The page stays available. Once the person is known (POST to the module endpoint: a hash of the signed-in user), it
 *    registers the module's service worker with the scope of this one page and asks it to keep the page's HTML and the
 *    assets the page loaded, in a cache of that person's own (see formidable-offline-sw.js). Offline, a reload of the
 *    page is served from there.
 * 2. The answers stay in the browser. As the person types, the answers and the attached files (Blobs) are kept in
 *    IndexedDB, per owner and per form, and restored on the next visit, offline or not. Never kept: a password input and a
 *    field the server named as sensitive (the person types them again when the answer is sent), a hidden input.
 * 3. A submission made offline is kept, not sent. The island's own validation runs, then its request to the engine's
 *    submit endpoint is answered here, as the "accepted" answer the island expects, after the answer was stored in a
 *    queue; the island's success message is replaced by one that says nothing was sent yet, and the
 *    "formidable:submitted" event is not passed on (a listener such as jExperience tracking must not count a submission
 *    that has not happened).
 * 4. Back online, signed in as the person who saved it, the person LOADS a waiting answer into the form ("Load in the
 *    form"), checks it (on a stepped form the form is taken to its last step) and submits it as usual: the script never
 *    submits for the person. The island's own validation, field actions, request and messages apply, and the engine's checks
 *    and actions run as for any submission. A real success removes the answer from the queue; an expired session keeps it
 *    and asks the person to sign in; a refusal (400) keeps it with the message; a failure that may have run some actions
 *    (a 5xx that reports completed actions, or a lost answer) keeps it as "may have been partly sent" and asks for
 *    a confirmation before it can be loaded again; an unreachable server keeps it.
 *
 * Whose data it is: every entry is keyed on the owner the endpoint answered. Offline, the owner is the last one this
 * browser saw online (the only case where memory stands in for the server: the request failed, or the device says it is
 * offline; any HTTP answer that is not the endpoint's 200 gives no owner and nothing is restored or listed). A server
 * that does not answer within OWNER_WAIT_MS counts as a failed request: the page is then "unreachable", handled as offline
 * (answers kept, sending queued), and asks again every UNREACHABLE_RETRY_MS, since the device announces nothing. When another
 * person is seen online, the previous owner's cached pages are deleted, and so are the waiting answers when the form says
 * "clear on sign-out". An answer is loaded only when the person signed in now is the one who saved it (asked right before).
 */
(function (root) {
  "use strict";

  var DB_NAME = "fmdboff";
  var DAY = 86400000;
  var SAVE_DELAY = 700;
  var SKIPPED_TYPES = {password: 1, submit: 1, button: 1, reset: 1, image: 1};
  var SUBMIT_PATH = "/modules/formidable-engine/form-submit";
  var QUEUED_MARK = "fmdbofflineQueued";
  var UNTRACKED_INITIATORS = {fetch: 1, xmlhttprequest: 1, beacon: 1, iframe: 1, frame: 1, navigation: 1};
  var READY_TIMEOUT = 3000;
  var CONNECTION_CHECK_MS = 3000;
  var OWNER_WAIT_MS = 5000;
  var UNREACHABLE_RETRY_MS = 15000;
  var SIGNOUT_TIMEOUT = 4000;
  var LOCK_PREFIX = "fmdboff-item-";
  var TAB_OWNER_KEY = "fmdboff-tab-owner";
  var CHANNEL = "fmdboff";
  var RESET_GUARD_MS = 1500;

  // ---- pure helpers (tested in node) -----------------------------------------------------------------
  function format(template, values) {
    return (template || "").replace(/\{(\w+)\}/g, function (all, key) {
      return values[key] == null ? "" : String(values[key]);
    });
  }

  function isExpired(at, now, retentionDays) {
    return typeof at !== "number" || now - at > retentionDays * DAY;
  }

  // The address is the engine's submit endpoint of this form: its path, and fid equal to the form's id.
  function isSubmitUrl(address, formId, base) {
    try {
      var url = new URL(address, base);
      var path = url.pathname;
      return path.slice(-SUBMIT_PATH.length) === SUBMIT_PATH && url.searchParams.get("fid") === formId;
    } catch (e) {
      return false;
    }
  }

  // The context path from the worker's address ("/ctx/modules/formidable-offline/sw.js" gives "/ctx", "" at the root).
  function contextOf(workerAddress, base) {
    try {
      var path = new URL(workerAddress, base).pathname;
      var at = path.indexOf("/modules/");
      return at > 0 ? path.slice(0, at) : "";
    } catch (e) {
      return "";
    }
  }

  // Whether an entry (name and value, a File included) is kept: never a name the form lists as sensitive, never a name
  // the page declares hidden, never an empty file field, and a file only when the form keeps files.
  function isKept(name, value, rules) {
    if (rules.sensitive.indexOf(name) > -1 || rules.skipNames.indexOf(name) > -1) {
      return false;
    }
    if (typeof value === "string") {
      return true;
    }
    if (!rules.keepFiles) {
      return false;
    }
    return !(value.size === 0 && !value.name);
  }

  function keptEntries(pairs, rules) {
    return pairs.filter(function (pair) { return isKept(pair[0], pair[1], rules); });
  }

  function answerBytes(pairs) {
    return pairs.reduce(function (sum, pair) {
      return sum + (typeof pair[1] === "string" ? pair[1].length * 2 + pair[0].length * 2 : pair[1].size + pair[0].length * 2);
    }, 0);
  }

  // The address list for the worker: the page itself, then what the page loaded by tag (script, link, css, img), same origin.
  function resourceUrls(pageUrl, entries, origin) {
    var seen = {};
    var out = [];
    [pageUrl].concat(entries.filter(function (entry) {
      return !UNTRACKED_INITIATORS[entry.initiatorType];
    }).map(function (entry) { return entry.name; })).forEach(function (address) {
      var url;
      try {
        url = new URL(address, origin);
      } catch (e) {
        return;
      }
      if (url.origin === origin && !seen[url.href]) {
        seen[url.href] = true;
        out.push(url.href);
      }
    });
    return out;
  }

  // What the engine's answer means for a waiting answer. text may be "" (a network failure has no status); sent says the
  // whole request left the device (so a missing answer may still have been processed by the server).
  function classify(status, text, redirectedToLogin, sent) {
    var body = null;
    try {
      body = JSON.parse(text);
    } catch (e) {
      body = null;
    }
    var isObject = body !== null && typeof body === "object" && !Array.isArray(body);
    var engineCode = isObject && typeof body.errorCode === "string" ? body.errorCode : "";
    if (redirectedToLogin || status === 401) {
      return {kind: "auth", message: ""};
    }
    if (status === 403) {
      // the engine's own JSON refusal (a rule, a permission) is a refusal; any other 403 (the platform's page) is an ended session
      return engineCode !== "" ? {kind: "refused", message: engineCode} : {kind: "auth", message: ""};
    }
    if (status >= 200 && status < 300) {
      // a captive portal or a proxy answers 200 with a page: only the engine's JSON is an acceptance
      return isObject && body.success !== false ? {kind: "ok", message: ""} : {kind: "unreachable", message: ""};
    }
    if (status === 400 || status === 413 || status === 422) {
      var message = "";
      if (isObject) {
        message = Array.isArray(body.messages) && body.messages.length > 0 && typeof body.messages[0] === "string"
          ? body.messages[0] : engineCode;
      }
      return {kind: "refused", message: message};
    }
    if (status >= 500 && isObject && Number(body.actionsCompleted) > 0) {
      return {kind: "partial", message: ""};
    }
    if (status === 0 && sent === true) {
      return {kind: "partial", message: ""};
    }
    return {kind: "unreachable", message: ""};
  }

  // A worker can be registered for a page whose path does not end with a slash: the scope is that exact path.
  function isRegistrable(pathname) {
    return typeof pathname === "string" && pathname.charAt(0) === "/" && pathname.length > 1 && pathname.charAt(pathname.length - 1) !== "/";
  }

  // Whether a link goes to the sign-out address (the configured path under the web context, a ;jsessionid allowed).
  function isLogoutHref(href, base, context, logoutPath) {
    try {
      var path = new URL(href, base).pathname.replace(/;[^/]*$/, "");
      return path === (context || "") + logoutPath;
    } catch (e) {
      return false;
    }
  }

  // Whether a response address is the sign-in page (a redirect to it means the session ended).
  function isLoginUrl(address, base, context, loginPath) {
    try {
      return new URL(address, base).pathname === (context || "") + loginPath;
    } catch (e) {
      return false;
    }
  }

  // Whether an item may be loaded: the endpoint answered 200, the person is signed in, and is the one who saved it.
  function canLoad(answer, itemOwner, currentOwner) {
    return !!answer && answer.http === undefined && !!answer.data && answer.data.signedIn === true
      && typeof answer.data.owner === "string" && answer.data.owner === itemOwner && itemOwner === currentOwner;
  }

  // What the previous and the current owner mean for the data on the device.
  function ownerChange(stored, current) {
    if (!stored || stored === current) {
      return "same";
    }
    return "changed";
  }

  if (typeof module !== "undefined" && module.exports) {
    module.exports = {format: format, isExpired: isExpired, isSubmitUrl: isSubmitUrl, contextOf: contextOf, isKept: isKept,
      keptEntries: keptEntries, answerBytes: answerBytes, resourceUrls: resourceUrls, classify: classify, ownerChange: ownerChange,
      isRegistrable: isRegistrable, isLogoutHref: isLogoutHref, isLoginUrl: isLoginUrl, canLoad: canLoad};
  }
  if (!root.document) {
    return;
  }
  if (root.__fmdboff) {
    return;
  }
  root.__fmdboff = true;

  // ---- DOM helpers -----------------------------------------------------------------------------------
  function el(tag, className, text) {
    var node = root.document.createElement(tag);
    if (className) {
      node.className = className;
    }
    if (text != null) {
      node.textContent = text;
    }
    return node;
  }

  function button(label, className, onClick) {
    var node = el("button", "fmdb-btn fmdb-btn-secondary " + (className || ""), label);
    node.type = "button";
    node.addEventListener("click", onClick);
    return node;
  }

  function when(at, lang) {
    try {
      return new Date(at).toLocaleString(lang ? String(lang).replace("_", "-") : undefined, {dateStyle: "medium", timeStyle: "short"});
    } catch (e) {
      return new Date(at).toISOString();
    }
  }

  function setValue(control, text) {
    var descriptor = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(control), "value");
    if (descriptor && typeof descriptor.set === "function") {
      descriptor.set.call(control, text);
    } else {
      control.value = text;
    }
  }

  function changed(control) {
    control.dispatchEvent(new Event("input", {bubbles: true}));
    control.dispatchEvent(new Event("change", {bubbles: true}));
  }

  function controlsOf(form, name) {
    return Array.prototype.slice.call(form.elements).filter(function (control) {
      return control.name === name && !SKIPPED_TYPES[(control.type || "").toLowerCase()];
    });
  }

  // The controls whose value is never kept: a password input (whatever the form lists as sensitive, the person types it
  // again), and the hidden controls the page or a script wrote (a token, a tracking value). The one hidden control kept is
  // the one a range slider mirrors its value into, which sits beside its slider.
  function skippedNames(form) {
    return Array.prototype.slice.call(form.elements).filter(function (control) {
      var type = (control.type || "").toLowerCase();
      return control.name && (type === "password"
        || type === "hidden" && !(control.parentElement && control.parentElement.querySelector('input[type="range"]')));
    }).map(function (control) { return control.name; });
  }

  function groupByName(pairs) {
    var groups = {};
    var order = [];
    pairs.forEach(function (pair) {
      if (!groups[pair[0]]) {
        groups[pair[0]] = [];
        order.push(pair[0]);
      }
      groups[pair[0]].push(pair[1]);
    });
    return order.map(function (name) { return {name: name, values: groups[name]}; });
  }

  function isBlank(control) {
    var type = (control.type || "").toLowerCase();
    if (type === "checkbox" || type === "radio") {
      return !control.checked;
    }
    if (type === "file") {
      return !control.files || control.files.length === 0;
    }
    if (control.tagName === "SELECT" && control.multiple) {
      return !Array.prototype.some.call(control.options, function (option) { return option.selected; });
    }
    return control.value === "";
  }

  // Writes one answer into the form's controls of that name; true when a control changed. onlyEmpty leaves what is there.
  function restoreField(form, name, values, onlyEmpty) {
    var controls = controlsOf(form, name);
    if (controls.length === 0) {
      return false;
    }
    var first = controls[0];
    var type = (first.type || "").toLowerCase();
    if (type === "file") {
      return restoreFiles(first, values.filter(function (value) { return typeof value !== "string"; }), onlyEmpty);
    }
    var wanted = values.filter(function (value) { return typeof value === "string"; });
    if (type === "checkbox" || type === "radio") {
      if (onlyEmpty && controls.some(function (control) { return control.checked; })) {
        return false;
      }
      var did = false;
      controls.forEach(function (control) {
        var check = wanted.indexOf(control.value) > -1;
        if (control.checked !== check) {
          control.checked = check;
          changed(control);
          did = true;
        }
      });
      return did;
    }
    if (onlyEmpty && !isBlank(first)) {
      return false;
    }
    if (first.tagName === "SELECT" && first.multiple) {
      Array.prototype.forEach.call(first.options, function (option) { option.selected = wanted.indexOf(option.value) > -1; });
      changed(first);
      return true;
    }
    if (wanted.length === 0 || first.value === wanted[0]) {
      return false;
    }
    if (first.tagName === "SELECT" && !Array.prototype.some.call(first.options, function (option) { return option.value === wanted[0]; })) {
      return false;
    }
    setValue(first, wanted[0]);
    changed(first);
    if (type === "hidden") {
      first.dispatchEvent(new root.CustomEvent("formidable:prefill", {bubbles: true, detail: {value: wanted[0]}}));
    }
    return true;
  }

  function restoreFiles(input, files, onlyEmpty) {
    if (files.length === 0 || (onlyEmpty && input.files && input.files.length > 0) || typeof root.DataTransfer !== "function") {
      return false;
    }
    try {
      var transfer = new root.DataTransfer();
      files.forEach(function (file) { transfer.items.add(file); });
      input.files = transfer.files;
      changed(input);
      return true;
    } catch (e) {
      return false;
    }
  }

  function restoreEntries(form, pairs, onlyEmpty) {
    var did = false;
    groupByName(pairs).forEach(function (group) {
      if (restoreField(form, group.name, group.values, onlyEmpty)) {
        did = true;
      }
    });
    if (did) {
      root.document.dispatchEvent(new Event("fmdb:logic-invalidate"));
    }
    return did;
  }

  // The promise's own result, or a rejection after ms milliseconds.
  function withTimeout(promise, ms) {
    return new Promise(function (resolve, reject) {
      var timer = root.setTimeout(function () { reject(new Error("timeout")); }, ms);
      promise.then(function (value) {
        root.clearTimeout(timer);
        resolve(value);
      }, function (error) {
        root.clearTimeout(timer);
        reject(error);
      });
    });
  }

  function pause(ms) {
    return new Promise(function (resolve) { root.setTimeout(resolve, ms); });
  }

  // ---- IndexedDB -------------------------------------------------------------------------------------
  var dbPromise = null;

  function db() {
    if (!dbPromise) {
      dbPromise = new Promise(function (resolve, reject) {
        var request = root.indexedDB.open(DB_NAME, 1);
        request.onupgradeneeded = function () {
          var opened = request.result;
          opened.createObjectStore("working", {keyPath: "key"});
          var queue = opened.createObjectStore("queue", {keyPath: "id", autoIncrement: true});
          queue.createIndex("owner", "owner", {unique: false});
          opened.createObjectStore("meta", {keyPath: "key"});
        };
        request.onsuccess = function () { resolve(request.result); };
        request.onerror = function () { reject(request.error); };
      });
    }
    return dbPromise;
  }

  // One transaction on one store: run(store) returns the request whose result is the answer (or a list of them).
  function tx(storeName, mode, run) {
    return db().then(function (opened) {
      return new Promise(function (resolve, reject) {
        var transaction = opened.transaction(storeName, mode);
        var request = run(transaction.objectStore(storeName));
        transaction.oncomplete = function () { resolve(request ? request.result : undefined); };
        transaction.onerror = function () { reject(transaction.error); };
        transaction.onabort = function () { reject(transaction.error || new Error("aborted")); };
      });
    });
  }

  function allOf(storeName) {
    return tx(storeName, "readonly", function (store) { return store.getAll(); });
  }

  // ---- the XMLHttpRequest wrapper: one per page, shared by the forms ---------------------------------
  var handlers = {};

  function handlerFor(address) {
    var ids = Object.keys(handlers);
    for (var i = 0; i < ids.length; i++) {
      if (isSubmitUrl(address, ids[i], root.location.href)) {
        return handlers[ids[i]];
      }
    }
    return null;
  }

  function installXhrWrapper() {
    var proto = root.XMLHttpRequest.prototype;
    var open = proto.open;
    var send = proto.send;
    proto.open = function (method, address) {
      this.__fmdboff = {method: String(method).toUpperCase(), address: String(address)};
      return open.apply(this, arguments);
    };
    proto.send = function (body) {
      var info = this.__fmdboff;
      var handler = info && info.method === "POST" && body instanceof root.FormData ? handlerFor(info.address) : null;
      if (!handler) {
        return send.apply(this, arguments);
      }
      var xhr = this;
      if (handler.offlineNow()) {
        handler.queueOffline(body).then(function () { answerAsAccepted(xhr); }, function (code) { answerAsFailed(xhr, code); });
        return undefined;
      }
      var progress = {sent: false};
      if (xhr.upload) {
        xhr.upload.addEventListener("load", function () { progress.sent = true; });
      }
      xhr.addEventListener("loadend", function () { handler.settled(xhr, progress.sent); });
      return send.apply(this, arguments);
    };
  }

  function defineAnswer(xhr, status, text) {
    Object.defineProperty(xhr, "readyState", {configurable: true, value: 4});
    Object.defineProperty(xhr, "status", {configurable: true, value: status});
    Object.defineProperty(xhr, "responseText", {configurable: true, value: text});
    Object.defineProperty(xhr, "response", {configurable: true, value: text});
  }

  // The island expects an accepted answer: it is given one, marked, after the answer is safely in the queue.
  function answerAsAccepted(xhr) {
    guardResets();
    var text = JSON.stringify({success: true, [QUEUED_MARK]: true});
    root.setTimeout(function () {
      defineAnswer(xhr, 200, text);
      xhr.dispatchEvent(new root.ProgressEvent("load"));
      xhr.dispatchEvent(new root.ProgressEvent("loadend"));
    }, 0);
  }

  // The answer could not be kept: the island sees a failed request and keeps the form as it is.
  function answerAsFailed(xhr) {
    root.setTimeout(function () {
      xhr.dispatchEvent(new root.ProgressEvent("error"));
      xhr.dispatchEvent(new root.ProgressEvent("loadend"));
    }, 0);
  }

  // A submission kept in the queue is not an accepted submission: nobody downstream (drafts, jExperience, embed) hears it.
  // The island also empties the form after what it took for a success, and loading an answer empties it first: the
  // "formidable:reset" of those two moments is not the person starting again, and a listener such as the drafts module
  // would delete the server draft on it. It is held back for a moment after each (resetGuardUntil).
  var resetGuardUntil = 0;

  function guardResets() {
    resetGuardUntil = Date.now() + RESET_GUARD_MS;
  }

  root.addEventListener("formidable:submitted", function (event) {
    var response = event.detail && event.detail.response;
    if (response && response[QUEUED_MARK] === true) {
      guardResets();
      event.stopImmediatePropagation();
    }
  }, true);

  root.addEventListener("formidable:reset", function (event) {
    if (Date.now() < resetGuardUntil) {
      event.stopImmediatePropagation();
    }
  }, true);

  // ---- one form --------------------------------------------------------------------------------------
  function setup(block) {
    var config;
    try {
      config = JSON.parse(block.textContent);
    } catch (e) {
      return;
    }
    var form = root.document.querySelector('form[name="' + config.formId + '"]');
    if (!form || form.getAttribute("data-fmdboff-ready")) {
      return;
    }
    form.setAttribute("data-fmdboff-ready", "1");
    var messages = config.messages || {};
    var context = contextOf(config.worker, root.location.href);
    var state = {warnedFiles: false, filesLost: false, hiddenClass: "", owner: "", signedIn: false, ready: false, restoring: false, submitted: false, timer: 0, loaded: null,
      notice: false, sessionEnded: false, release: null, memory: false, unknown: false, loading: false, unreachable: false, untrusted: false};
    var panel = null;
    var statusLine = null;
    var queueBox = null;
    var announcer = null;
    var rules = {sensitive: config.sensitive || [], skipNames: [], keepFiles: config.keepFiles !== false};

    function supported() {
      return root.isSecureContext && "serviceWorker" in root.navigator && "caches" in root && "indexedDB" in root;
    }

    function deviceOffline() {
      return root.navigator.onLine === false;
    }

    // The owner this tab confirmed itself from a server answer (sessionStorage lives and dies with the tab): the data a shared
    // browser holds for the last owner is put in front of a person only in a tab that saw the server confirm who it is.
    function tabOwner() {
      try {
        return root.sessionStorage.getItem(TAB_OWNER_KEY) || "";
      } catch (e) {
        return "";
      }
    }

    function setTabOwner(owner) {
      try {
        if (owner) {
          root.sessionStorage.setItem(TAB_OWNER_KEY, owner);
        } else {
          root.sessionStorage.removeItem(TAB_OWNER_KEY);
        }
      } catch (e) {
        return;
      }
    }

    // The other tabs of this browser draw the list again after this one changed it (a missing BroadcastChannel is no loss).
    var channel = null;
    try {
      channel = typeof root.BroadcastChannel === "function" ? new root.BroadcastChannel(CHANNEL) : null;
    } catch (e) {
      channel = null;
    }

    function tellOtherTabs() {
      try {
        if (channel) {
          channel.postMessage({changed: config.formId});
        }
      } catch (e) {
        return;
      }
    }

    // Offline: the device says so, or the server did not answer the last time it was asked.
    function offline() {
      return deviceOffline() || state.unreachable;
    }

    function say(text, alert) {
      if (!announcer || !announcer.isConnected) {
        announcer = el("div", "fmdboff-live");
        form.parentNode.insertBefore(announcer, form);
      }
      announcer.setAttribute("role", alert ? "alert" : "status");
      announcer.textContent = "";
      root.setTimeout(function () { announcer.textContent = text; }, 30);
    }

    function ensurePanel() {
      if (!panel) {
        panel = el("div", "fmdboff-panel");
        statusLine = el("p", "fmdboff-status");
        queueBox = el("div", "fmdboff-queue");
        // shown only once there are waiting answers to list
        queueBox.hidden = true;
        panel.appendChild(statusLine);
        panel.appendChild(queueBox);
      }
      if (!panel.isConnected) {
        form.parentNode.insertBefore(panel, form);
      }
    }

    function setStatus(text, kind) {
      ensurePanel();
      statusLine.textContent = text;
      statusLine.setAttribute("data-kind", kind || "info");
    }

    // ---- who ------------------------------------------------------------------------------------------
    function askOwner() {
      var control = typeof root.AbortController === "function" ? new root.AbortController() : null;
      var timer = 0;
      var limit = new Promise(function (ignore, fail) {
        timer = root.setTimeout(function () {
          if (control) {
            control.abort();
          }
          fail(new Error("no answer"));
        }, OWNER_WAIT_MS);
      });
      var asked = root.fetch(config.endpoint, {
        signal: control ? control.signal : undefined,
        method: "POST",
        credentials: "same-origin",
        headers: {"Content-Type": "application/json", "X-Requested-With": "XMLHttpRequest"},
        body: JSON.stringify({op: "owner", formId: config.formId, lang: config.lang})
      }).then(function (response) {
        // any HTTP answer but the endpoint's own 200 JSON says nothing about who the person is (a 429, a 404, a proxy page)
        if (response.status !== 200) {
          return {http: response.status};
        }
        return response.json().then(function (data) { return {data: data}; }, function () { return {http: 200}; });
      });
      return Promise.race([asked, limit]).then(function (answer) {
        root.clearTimeout(timer);
        return answer;
      }, function (error) {
        root.clearTimeout(timer);
        throw error;
      });
    }

    // Whether this device may keep what the person types: an owner is known, and it was confirmed online or the device is offline.
    function mayKeep() {
      return state.owner !== "" && (state.signedIn || offline() || state.memory);
    }

    // Only the person who saved a waiting answer can load it or delete it, and only after the server confirmed who is signed in.
    function mayManage() {
      return state.signedIn && !offline();
    }

    function storedOwner() {
      return tx("meta", "readonly", function (store) { return store.get("owner"); }).then(function (row) {
        return row && typeof row.owner === "string" ? row.owner : "";
      });
    }

    function rememberOwner(owner) {
      return tx("meta", "readwrite", function (store) { return store.put({key: "owner", owner: owner, at: Date.now()}); });
    }

    function forgetMeta() {
      return tx("meta", "readwrite", function (store) { return store.delete("owner"); }).catch(function () { return null; });
    }

    // Deletes what a previous owner left: working copies and waiting answers (the worker deletes the cached pages itself).
    function forgetOwner(owner, includeAnswers) {
      return Promise.all([allOf("working"), allOf("queue")]).then(function (all) {
        return tx("working", "readwrite", function (store) {
          all[0].filter(function (row) { return row.owner === owner; }).forEach(function (row) { store.delete(row.key); });
        }).then(function () {
          return includeAnswers ? tx("queue", "readwrite", function (store) {
            all[1].filter(function (row) { return row.owner === owner; }).forEach(function (row) { store.delete(row.id); });
          }) : null;
        });
      });
    }

    function expireOld() {
      var now = Date.now();
      return Promise.all([allOf("working"), allOf("queue")]).then(function (all) {
        return tx("working", "readwrite", function (store) {
          all[0].filter(function (row) { return isExpired(row.savedAt, now, config.retentionDays); }).forEach(function (row) { store.delete(row.key); });
        }).then(function () {
          return tx("queue", "readwrite", function (store) {
            all[1].filter(function (row) { return isExpired(row.createdAt, now, config.retentionDays); }).forEach(function (row) { store.delete(row.id); });
          });
        });
      });
    }

    // ---- the worker -----------------------------------------------------------------------------------
    function toWorker(message) {
      // "ready" never settles when no worker is registered for this page (a sign-out must not wait for it)
      return withTimeout(root.navigator.serviceWorker.ready, READY_TIMEOUT).then(function (registration) {
        return new Promise(function (resolve, reject) {
          var channel = new root.MessageChannel();
          var timer = root.setTimeout(function () { reject(new Error("worker timeout")); }, 20000);
          channel.port1.onmessage = function (event) {
            root.clearTimeout(timer);
            resolve(event.data);
          };
          (registration.active || registration.waiting || registration.installing).postMessage(message, [channel.port2]);
        });
      });
    }

    function registerWorker() {
      // the scope is this page's own path: the worker controls this page and nothing else of the site
      return root.navigator.serviceWorker.register(config.worker, {scope: root.location.pathname});
    }

    function syncPage() {
      var go = function () {
        var urls = resourceUrls(root.location.origin + root.location.pathname, root.performance.getEntriesByType("resource"), root.location.origin);
        toWorker({type: "sync", owner: state.owner, page: urls[0], urls: urls}).then(function (answer) {
          if (answer && answer.ok) {
            state.ready = true;
            renderStatus();
          }
        }).catch(function () { return null; });
      };
      if (root.document.readyState === "complete") {
        root.setTimeout(go, 800);
      } else {
        root.addEventListener("load", function () { root.setTimeout(go, 800); });
      }
    }

    function purgeCaches() {
      return supported() ? toWorker({type: "purge"}).catch(function () { return null; }) : Promise.resolve();
    }

    // ---- the working copy ----------------------------------------------------------------------------
    function workingKey() {
      return state.owner + "|" + config.formId;
    }

    function currentPairs() {
      rules.skipNames = skippedNames(form);
      return keptEntries(Array.from(new root.FormData(form).entries()), rules);
    }

    // A browser that refuses to store a File in IndexedDB (WebKit in a private or ephemeral profile throws on it) must not lose
    // the whole answer: the write is tried again without the files, and the person is told to attach them again.
    function withoutFiles(pairs) {
      return pairs.filter(function (pair) { return typeof pair[1] === "string"; });
    }

    function hasFiles(pairs) {
      return withoutFiles(pairs).length !== pairs.length;
    }

    function putKeepingText(storeName, record) {
      return tx(storeName, "readwrite", function (store) { return store.put(record); }).catch(function (error) {
        if (!hasFiles(record.entries)) {
          return Promise.reject(error);
        }
        var plain = Object.assign({}, record, {entries: withoutFiles(record.entries)});
        return tx(storeName, "readwrite", function (store) { return store.put(plain); }).then(function (key) {
          state.filesLost = true;
          return key;
        });
      });
    }

    function writeWorking() {
      if (!mayKeep() || state.restoring || state.submitted) {
        return Promise.resolve();
      }
      var pairs = currentPairs();
      if (pairs.every(function (pair) { return typeof pair[1] === "string" && pair[1] === ""; })) {
        return tx("working", "readwrite", function (store) { return store.delete(workingKey()); }).catch(function () { return null; });
      }
      if (answerBytes(pairs) > config.maxAnswerBytes) {
        say(format(messages.tooLarge, {mb: Math.round(config.maxAnswerBytes / 1048576)}), true);
        return Promise.resolve();
      }
      return putKeepingText("working", {key: workingKey(), owner: state.owner, formId: config.formId, entries: pairs, savedAt: Date.now()}).then(function () {
        if (state.filesLost) {
          state.filesLost = false;
          if (!state.warnedFiles) {
            state.warnedFiles = true;
            say(messages.filesNotKept, true);
          }
        }
      }, function () { say(messages.storageFailed, true); });
    }

    function forgetWorking() {
      root.clearTimeout(state.timer);
      return state.owner ? tx("working", "readwrite", function (store) { return store.delete(workingKey()); }).catch(function () { return null; }) : Promise.resolve();
    }

    function restoreWorking() {
      return tx("working", "readonly", function (store) { return store.get(workingKey()); }).then(function (row) {
        if (!row || isExpired(row.savedAt, Date.now(), config.retentionDays)) {
          return;
        }
        state.restoring = true;
        var did = restoreEntries(form, row.entries, true);
        state.restoring = false;
        // with the drafts module on the same form its notice says it, once: this script fills only what is still empty
        if (did && !root.document.querySelector('script[type="application/json"][data-fmdbdr="' + config.formId + '"]')) {
          say(format(messages.restored, {date: when(row.savedAt, config.lang)}), false);
        }
      }).catch(function () { state.restoring = false; });
    }

    // ---- the queue -----------------------------------------------------------------------------------
    function ownQueue(owner) {
      var who = typeof owner === "string" ? owner : state.owner;
      return tx("queue", "readonly", function (store) { return store.index("owner").getAll(who); }).then(function (rows) {
        return rows.filter(function (row) { return row.formId === config.formId; })
          .sort(function (a, b) { return a.createdAt - b.createdAt; });
      });
    }

    // Keeps the answer of an offline submission; rejects with a code when it cannot (the island then sees a failure).
    function queueOffline(body) {
      rules.skipNames = skippedNames(form);
      var pairs = keptEntries(Array.from(body.entries()), rules);
      if (answerBytes(pairs) > config.maxAnswerBytes) {
        say(format(messages.tooLarge, {mb: Math.round(config.maxAnswerBytes / 1048576)}), true);
        return Promise.reject("too-large");
      }
      return ownQueue().then(function (rows) {
        var own = rows.filter(function (row) { return row.id !== state.loaded; });
        if (own.length >= config.maxQueued) {
          say(format(messages.queueFull, {max: config.maxQueued}), true);
          return Promise.reject("full");
        }
        var item = {owner: state.owner, formId: config.formId, createdAt: Date.now(), entries: pairs, state: "waiting", message: "",
          pageUrl: root.location.pathname};
        // a loaded answer that is submitted again while offline replaces itself instead of doubling
        if (state.loaded) {
          item.id = state.loaded;
          item.createdAt = (rows.filter(function (row) { return row.id === state.loaded; })[0] || item).createdAt;
        }
        return putKeepingText("queue", item);
      }).then(function () {
        state.notice = true;
        watchSuccessBox();
        state.loaded = null;
        releaseItem();
        return forgetWorking();
      }).then(function () { renderQueue(); }, function (error) {
        if (typeof error === "string") {
          return Promise.reject(error);
        }
        say(messages.storageFailed, true);
        return Promise.reject("storage");
      });
    }

    function renderStatus() {
      if (!supported()) {
        setStatus(messages.unsupported, "warn");
      } else if (state.untrusted) {
        setStatus(messages.unreachableTab, "warn");
      } else if (!state.signedIn && !state.owner) {
        setStatus(offline() ? messages.notReady : state.unknown ? messages.ownerUnknown : messages.signInNeeded, "warn");
      } else if (offline()) {
        setStatus(messages.offline, "offline");
      } else if (state.sessionEnded) {
        setStatus(messages.signInNeeded, "warn");
      } else if (state.ready) {
        setStatus(messages.ready, "ok");
      } else {
        setStatus("", "info");
      }
    }

    function clearQueueBox() {
      if (queueBox) {
        queueBox.textContent = "";
        queueBox.hidden = true;
      }
    }

    function renderQueue() {
      if (!state.owner) {
        clearQueueBox();
        return Promise.resolve();
      }
      return ownQueue().then(function (all) {
        // an answer older than the retention is not offered, offline as well as online (the sweep deletes it when online)
        var now = Date.now();
        var rows = all.filter(function (row) { return !isExpired(row.createdAt, now, config.retentionDays); });
        ensurePanel();
        queueBox.textContent = "";
        if (rows.length === 0) {
          queueBox.hidden = true;
          return;
        }
        queueBox.hidden = false;
        var title = el("h2", "fmdboff-title", format(rows.length === 1 ? messages.waitingOne : messages.waitingMany, {count: rows.length}));
        title.setAttribute("tabindex", "-1");
        queueBox.appendChild(title);
        var list = el("ul", "fmdboff-list");
        rows.forEach(function (row) { list.appendChild(renderItem(row)); });
        queueBox.appendChild(list);
        queueBox.appendChild(el("p", "fmdboff-help", messages.sensitiveNote + " " + format(messages.retention, {days: config.retentionDays})));
        if (mayManage()) {
          queueBox.appendChild(button(messages.clearAll, "fmdboff-clear", clearAll));
        }
      });
    }

    function renderItem(row) {
      var item = el("li", "fmdboff-item");
      var files = row.entries.filter(function (pair) { return typeof pair[1] !== "string"; }).length;
      var summary = format(messages.saved, {date: when(row.createdAt, config.lang), fields: groupByName(row.entries).length, files: files});
      item.appendChild(el("span", "fmdboff-item-text", summary));
      var inForm = state.loaded === row.id;
      var stateText = inForm ? messages.stateInForm
        : row.state === "refused" ? format(messages.stateRefused, {message: row.message || ""})
        : row.state === "signin" ? messages.stateSignIn
        : row.state === "partial" ? messages.statePartial : messages.stateWaiting;
      var badge = el("span", "fmdboff-item-state", stateText);
      badge.setAttribute("data-state", inForm ? "form" : row.state);
      item.appendChild(badge);
      var actions = el("span", "fmdboff-item-actions");
      if (!offline() && !state.signedIn) {
        var link = el("a", "fmdb-btn fmdb-btn-secondary", messages.signIn);
        link.href = config.loginUrl + "?redirect=" + encodeURIComponent(root.location.pathname + root.location.search);
        actions.appendChild(link);
      } else if (mayManage()) {
        var load = button(messages.send, "fmdboff-send", function () { loadItem(row); });
        load.disabled = state.loaded !== null && state.loaded !== row.id;
        actions.appendChild(load);
        // Delete is for the signed-in owner only: whoever opens the browser offline can read the list but not empty it
        actions.appendChild(button(messages.discard, "fmdboff-discard", function () { discardItem(row); }));
      }
      item.appendChild(actions);
      return item;
    }

    function formHasContent() {
      return currentPairs().some(function (pair) { return typeof pair[1] !== "string" || pair[1] !== ""; });
    }

    // ---- one tab at a time: an answer open in the form is held by a lock until it is settled or put away ----------
    // Resolves with a function that gives the lock back, or null when another tab holds it.
    function claim(id) {
      if (!root.navigator.locks || typeof root.navigator.locks.request !== "function") {
        return Promise.resolve(function () { return undefined; });
      }
      return new Promise(function (resolve) {
        root.navigator.locks.request(LOCK_PREFIX + id, {ifAvailable: true}, function (lock) {
          if (!lock) {
            resolve(null);
            return undefined;
          }
          return new Promise(function (release) { resolve(release); });
        });
      });
    }

    // The row as it is now, read again by its id: the one drawn in the list may have been sent, changed or deleted by another tab.
    function sameRow(drawn) {
      return tx("queue", "readonly", function (store) { return store.get(drawn.id); }).then(function (fresh) {
        return fresh && fresh.state === drawn.state && fresh.createdAt === drawn.createdAt ? fresh : null;
      });
    }

    function releaseItem() {
      if (state.release) {
        state.release();
        state.release = null;
      }
    }

    // The lock to give back once what the person did with the answer is committed (the row is read again by whoever gets it next).
    function detachRelease() {
      var release = state.release;
      state.release = null;
      return function () {
        if (release) {
          release();
        }
      };
    }

    // On a stepped form, the last step: Next as many times as the island lets the person move (its own validation applies).
    function goToLastStep() {
      var moved = 0;
      var stalled = 0;
      function at() {
        return Array.prototype.findIndex.call(form.querySelectorAll("[data-fmdb-step]"), function (step) { return step.style.display !== "none"; });
      }
      function next() {
        var button = form.querySelector(".fmdb-next-btn");
        if (!button || button.disabled || moved + stalled >= 30 || stalled >= 2) {
          return Promise.resolve(moved > 0);
        }
        var before = at();
        button.click();
        return pause(350).then(function () {
          if (at() === before) {
            stalled += 1;
          } else {
            moved += 1;
            stalled = 0;
          }
          return next();
        });
      }
      return next();
    }

    // Puts a waiting answer in the form for the person to check and submit: the script never submits for them. Asks the server
    // who is signed in right before, and loads only when it is the person who saved the answer.
    // The island hides the form after a submission it believes succeeded, which is what a queued answer looks like to it, and
    // a form without a "New Form" button has no way back. A loaded answer needs the form on screen: take the island's hidden
    // class off it and hide its stale message; both go back when the real submission succeeds (an error brings the form
    // back by itself).
    function revealForm() {
      var kept = [];
      var hidden = [];
      String(form.className).split(/\s+/).forEach(function (name) {
        (/(^|_)hidden_/.test(name) ? hidden : kept).push(name);
      });
      if (hidden.length > 0) {
        state.hiddenClass = hidden.join(" ");
        form.className = kept.join(" ");
      }
      Array.prototype.forEach.call(form.parentNode.querySelectorAll(".fmdb-message-success"), function (box) {
        box.hidden = true;
      });
    }

    function concealForm() {
      if (state.hiddenClass) {
        form.className = form.className + " " + state.hiddenClass;
        state.hiddenClass = "";
      }
      Array.prototype.forEach.call(form.parentNode.querySelectorAll(".fmdb-message-success"), function (box) {
        box.hidden = false;
      });
    }

    function loadItem(row) {
      if (offline() || state.loading) {
        return;
      }
      if (row.state === "partial" && !root.confirm(messages.confirmPartial)) {
        return;
      }
      if (formHasContent() && state.loaded !== row.id && !root.confirm(messages.loadedInForm)) {
        return;
      }
      state.loading = true;
      var release = null;
      askOwner().then(function (answer) {
        if (!canLoad(answer, row.owner, state.owner)) {
          say(answer && answer.data ? messages.wrongOwner : messages.ownerUnknown, true);
          return null;
        }
        if (state.loaded === row.id) {
          return sameRow(row);
        }
        return claim(row.id).then(function (got) {
          if (!got) {
            say(messages.lockedElsewhere, true);
            return null;
          }
          release = got;
          return sameRow(row).then(function (fresh) {
            if (!fresh) {
              say(messages.lockedElsewhere, true);
              got();
              release = null;
            }
            return fresh;
          });
        });
      }, function () {
        say(messages.ownerUnknown, true);
        return null;
      }).then(function (fresh) {
        if (!fresh) {
          return null;
        }
        if (state.loaded && state.loaded !== row.id) {
          releaseItem();
        }
        if (release) {
          state.release = release;
        }
        state.loaded = fresh.id;
        state.submitted = false;
        state.restoring = true;
        revealForm();
        guardResets();
        HTMLFormElement.prototype.reset.call(form);
        restoreEntries(form, fresh.entries, false);
        state.restoring = false;
        renderQueue();
        return goToLastStep().then(function (stepped) { say(stepped ? messages.loadedReviewSteps : messages.loadedReview, false); });
      }).then(function () { state.loading = false; }, function () { state.loading = false; });
    }

    function discardItem(row) {
      if (!mayManage() || !root.confirm(messages.confirmDiscard)) {
        return;
      }
      var giveBack = function () { return undefined; };
      if (state.loaded === row.id) {
        state.loaded = null;
        giveBack = detachRelease();
      }
      var finish = function () {
        giveBack();
        tellOtherTabs();
        return renderQueue();
      };
      tx("queue", "readwrite", function (store) { return store.delete(row.id); }).then(finish, finish);
    }

    function clearAll() {
      if (!mayManage() || !root.confirm(messages.confirmClear)) {
        return;
      }
      state.loaded = null;
      var giveBack = detachRelease();
      forgetOwner(state.owner, true).then(forgetMeta).then(function () {
        giveBack();
        tellOtherTabs();
        return purgeCaches();
      }, function () {
        giveBack();
        return purgeCaches();
      }).then(function () {
        say(messages.cleared, false);
        state.ready = false;
        return renderQueue();
      }).then(renderStatus);
    }

    function markItem(id, next) {
      return tx("queue", "readonly", function (store) { return store.get(id); }).then(function (row) {
        if (!row) {
          return null;
        }
        row.state = next.state;
        row.message = next.message;
        return tx("queue", "readwrite", function (store) { return store.put(row); });
      });
    }

    // The result of a real request, while an answer from the queue is in the form (or any request: nothing to settle).
    function settled(xhr, sent) {
      var id = state.loaded;
      if (id === null) {
        return;
      }
      var redirectedToLogin = typeof xhr.responseURL === "string" && isLoginUrl(xhr.responseURL, root.location.href, context, config.loginPath);
      var verdict = classify(xhr.status, xhr.responseText || "", redirectedToLogin, sent === true);
      if (verdict.kind === "ok") {
        state.loaded = null;
        concealForm();
        var giveBack = detachRelease();
        var finish = function () {
          giveBack();
          tellOtherTabs();
          return renderQueue();
        };
        tx("queue", "readwrite", function (store) { return store.delete(id); }).then(finish, finish);
        say(messages.sentOk, false);
        return;
      }
      if (verdict.kind === "auth") {
        // the session may be fine and the 403 a refusal of something else: ask before sending the person to sign in again
        askOwner().then(function (answer) {
          return canLoad(answer, state.owner, state.owner) ? {kind: "refused", message: ""} : verdict;
        }, function () { return verdict; }).then(function (final) { conclude(id, final); });
        return;
      }
      conclude(id, verdict);
    }

    function conclude(id, verdict) {
      var next = verdict.kind === "auth" ? {state: "signin", message: ""}
        : verdict.kind === "refused" ? {state: "refused", message: verdict.message}
        : verdict.kind === "partial" ? {state: "partial", message: ""} : {state: "waiting", message: ""};
      state.loaded = null;
      var giveBack = detachRelease();
      var finish = function () {
        giveBack();
        tellOtherTabs();
        return renderQueue();
      };
      markItem(id, next).then(finish, finish);
      if (verdict.kind === "auth") {
        state.signedIn = false;
        state.sessionEnded = true;
        say(messages.signInToSend, true);
      } else if (verdict.kind === "refused") {
        say(messages.refused, true);
      } else if (verdict.kind === "partial") {
        say(messages.partial, true);
      } else {
        say(messages.unreachable, true);
      }
      renderStatus();
    }

    // ---- the island's success box says what really happened ------------------------------------------
    function watchSuccessBox() {
      var scopeNode = form.parentNode;
      var observer = new root.MutationObserver(function () {
        var content = scopeNode.querySelector(".fmdb-message-success .fmdb-message-content");
        var text = messages.queued + (state.filesLost ? " " + messages.filesNotKept : "");
        if (content && content.textContent !== text) {
          observer.disconnect();
          state.notice = false;
          state.filesLost = false;
          content.textContent = text;
          say(text, false);
        }
      });
      observer.observe(scopeNode, {childList: true, subtree: true, characterData: true});
      root.setTimeout(function () { observer.disconnect(); state.notice = false; }, 8000);
    }

    // ---- sign-out ------------------------------------------------------------------------------------
    // Best effort: only a link on this page whose address is the sign-out path is seen (not a sign-out made elsewhere, in
    // another tab or from the back office). The purge is bounded in time and the person always reaches the sign-out address.
    function watchSignOut() {
      root.document.addEventListener("click", function (event) {
        var link = event.target && event.target.closest ? event.target.closest("a[href]") : null;
        if (!link || !isLogoutHref(link.getAttribute("href"), root.location.href, context, config.logoutPath)) {
          return;
        }
        // the owner this page knows, else the one the browser stored: a page that could not ask the server (a 429, a proxy page)
        // still purges what the device holds
        var known = state.owner ? Promise.resolve(state.owner) : storedOwner();
        event.preventDefault();
        var href = link.href;
        var owner = "";
        withTimeout(known, READY_TIMEOUT).catch(function () { return ""; }).then(function (found) {
          owner = found;
          return owner ? withTimeout(ownQueue(owner), READY_TIMEOUT).catch(function () { return []; }) : [];
        }).then(function (rows) {
          if (!owner) {
            return true;
          }
          if (config.clearOnSignOut && rows.length > 0 && !root.confirm(format(messages.signOutConfirm, {count: rows.length}))) {
            return false;
          }
          setTabOwner("");
          var purge = Promise.all([forgetOwner(owner, config.clearOnSignOut).then(forgetMeta), purgeCaches()]);
          return withTimeout(purge, SIGNOUT_TIMEOUT).then(function () { return true; }, function () { return true; });
        }).then(function (go) {
          if (go) {
            root.location.href = href;
          }
        });
      }, true);
    }

    // ---- start ---------------------------------------------------------------------------------------
    function enableOnline() {
      return storedOwner().then(function (previous) {
        var change = ownerChange(previous, state.owner);
        return (change === "changed" ? forgetOwner(previous, config.clearOnSignOut) : Promise.resolve())
          .then(function () { return rememberOwner(state.owner); });
      }).then(function () {
        // a page whose address ends with a slash has no scope of its own to register: no worker, the working copy still works
        return isRegistrable(root.location.pathname) ? registerWorker().then(function () {
          return toWorker({type: "owner", owner: state.owner, context: context, retentionDays: config.retentionDays,
            maxCacheBytes: config.maxCacheBytes, never: [config.loginPath, config.logoutPath]});
        }) : null;
      }).then(function (reply) {
        if (reply && reply.ok) {
          syncPage();
        }
        return expireOld();
      }).then(function () {
        if (root.navigator.storage && typeof root.navigator.storage.persist === "function") {
          root.navigator.storage.persist().catch(function () { return false; });
        }
      });
    }

    function begin() {
      if (!supported()) {
        setStatus(messages.unsupported, "warn");
        return;
      }
      var schedule = function () {
        if (!state.restoring && !state.submitted && mayKeep()) {
          root.clearTimeout(state.timer);
          state.timer = root.setTimeout(writeWorking, SAVE_DELAY);
        }
      };
      form.addEventListener("input", schedule);
      form.addEventListener("change", schedule);
      form.addEventListener("formidable:submitted", function (event) {
        var response = event.detail && event.detail.response;
        if (response && response[QUEUED_MARK] === true) {
          return;
        }
        state.submitted = true;
        forgetWorking();
      });
      // the person starting again (the island's own reset, an answer being emptied): a loaded answer is no longer in the form
      form.addEventListener("formidable:reset", function () {
        if (state.loaded !== null) {
          state.loaded = null;
          releaseItem();
          renderQueue();
        }
        forgetWorking();
      });
      root.document.addEventListener("formidable:newForm", function (event) {
        if (event.detail && event.detail.formId === config.formId) {
          state.submitted = false;
        }
      });
      if (channel) {
        channel.onmessage = function () { renderQueue(); };
      }
      handlers[config.formId] = {
        offlineNow: function () { return offline() && state.owner !== ""; },
        queueOffline: queueOffline,
        settled: settled
      };
      // The connection coming back is not always announced: Firefox on a desktop can switch navigator.onLine without firing
      // "online", and a tab in the background hears nothing. The events are the quick path; a look at navigator.onLine when
      // the person returns to the tab and every few seconds is the one that cannot be missed. The change is acted on once.
      var wasOffline = offline();
      function wentOffline() {
        wasOffline = true;
        renderStatus();
        renderQueue();
      }
      function wentOnline() {
        wasOffline = false;
        resolve(true);
      }
      // A server that stopped answering announces nothing when it comes back: it is asked again now and then.
      var lastAsked = Date.now();
      var asking = false;
      function askAgain() {
        asking = true;
        lastAsked = Date.now();
        var finish = function () {
          asking = false;
          wasOffline = offline();
        };
        resolve(true).then(finish, finish);
      }
      function checkConnection() {
        if (offline() && !wasOffline) {
          wentOffline();
        } else if (!offline() && wasOffline) {
          wentOnline();
        } else if (state.unreachable && !deviceOffline() && !asking && Date.now() - lastAsked >= UNREACHABLE_RETRY_MS) {
          askAgain();
        }
      }
      root.addEventListener("offline", wentOffline);
      root.addEventListener("online", wentOnline);
      root.addEventListener("focus", checkConnection);
      root.document.addEventListener("visibilitychange", checkConnection);
      root.setInterval(checkConnection, CONNECTION_CHECK_MS);
      watchSignOut();
      new root.MutationObserver(function () {
        if (panel && !panel.isConnected) {
          form.parentNode.insertBefore(panel, form);
        }
      }).observe(form.parentNode, {childList: true});
      resolve(false);
    }

    // The person owns nothing here: any HTTP answer but the endpoint's own 200 (a 429 from the budget, a 404, a proxy page)
    // gives no owner, restores nothing and lists nothing. Memory stands in only when the request itself failed.
    function noOwner() {
      state.owner = "";
      state.signedIn = false;
      state.memory = false;
      state.ready = false;
      state.unknown = true;
      renderStatus();
      clearQueueBox();
      return null;
    }

    // Who the person is, then what follows: online, ask the endpoint; offline, the last owner this browser saw.
    function resolve(reload) {
      var attempt = deviceOffline() ? Promise.reject(new Error("offline")) : askOwner();
      return attempt.then(function (answer) {
        state.unreachable = false;
        state.untrusted = false;
        if (answer.http !== undefined) {
          return noOwner();
        }
        var data = answer.data;
        state.unknown = false;
        if (!data || !data.enabled) {
          setStatus("", "info");
          return null;
        }
        if (!data.signedIn) {
          state.signedIn = false;
          state.memory = false;
          state.sessionEnded = true;
          setTabOwner("");
          // the waiting answers are listed (date and counts, never values) with a link to sign in; nothing is put in the form
          return storedOwner().then(function (owner) {
            state.owner = owner;
            renderStatus();
            return owner ? renderQueue() : null;
          });
        }
        if (reload && state.owner && state.owner !== data.owner) {
          root.location.reload();
          return null;
        }
        state.owner = data.owner;
        state.signedIn = true;
        state.sessionEnded = false;
        state.memory = false;
        setTabOwner(data.owner);
        // a worker that cannot be registered or does not answer must not keep the person from their working copy and queue
        return enableOnline().catch(function () { return null; }).then(function () { return afterOwner(); });
      }, function () {
        state.unreachable = !deviceOffline();
        return fromMemory();
      });
    }

    // The request failed or the device is offline: the data of the owner this browser last saw, when there is one. A device that
    // says it is online with a server that does not answer (nothing tells who is at the keyboard) gives it only to a tab that
    // confirmed that owner itself; any other tab shows the unreachable status and restores, lists and queues nothing.
    function fromMemory() {
      return storedOwner().then(function (owner) {
        if (owner && !deviceOffline() && tabOwner() !== owner) {
          state.owner = "";
          state.signedIn = false;
          state.unknown = false;
          state.memory = false;
          state.untrusted = true;
          renderStatus();
          clearQueueBox();
          return null;
        }
        state.owner = owner;
        state.signedIn = false;
        state.unknown = false;
        state.memory = true;
        renderStatus();
        return owner ? afterOwner() : null;
      });
    }

    // A person who signed in again can load what was waiting for the session.
    function resetSignin() {
      return ownQueue().then(function (rows) {
        var stale = rows.filter(function (row) { return row.state === "signin"; });
        return stale.length === 0 ? null : tx("queue", "readwrite", function (store) {
          stale.forEach(function (row) {
            row.state = "waiting";
            store.put(row);
          });
        });
      });
    }

    function afterOwner() {
      renderStatus();
      return (state.signedIn ? resetSignin() : Promise.resolve()).then(restoreWorking).then(renderQueue);
    }

    if (form.noValidate) {
      begin();
    } else {
      root.document.addEventListener("formidable:ready", function onReady(event) {
        if (event.detail && event.detail.formId === config.formId) {
          root.document.removeEventListener("formidable:ready", onReady);
          begin();
        }
      });
    }
  }

  function init() {
    installXhrWrapper();
    Array.prototype.slice.call(root.document.querySelectorAll('script[type="application/json"][data-fmdboff]')).forEach(setup);
  }

  if (root.document.readyState === "loading") {
    root.document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})(typeof window !== "undefined" ? window : globalThis);
