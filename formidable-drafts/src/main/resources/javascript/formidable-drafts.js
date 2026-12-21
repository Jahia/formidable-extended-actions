/*
 * formidable-drafts: lets a visitor leave a Formidable form and come back.
 *
 * DraftsFilter writes, after each form whose "Drafts" mixin is on, a <script type="application/json"
 * data-fmdbdr="<form id>"> with the options, the names of the fields a draft may hold, the endpoint and the texts in
 * the page's language. This script reads it and does two jobs.
 *
 * Browser drafts: the answers are saved in localStorage as the visitor types (debounced) and restored on the next
 * visit, with a polite notice and a "Start again" button.
 *
 * Server drafts: a "Save and continue later" button in the form's action row sends the answers to
 * /modules/formidable-drafts/api. A signed-in visitor has one draft per form, restored on load. A guest gets a
 * secret resume link (the token is in the URL fragment, which no server and no Referer ever sees), which the page
 * shows to copy and offers to e-mail; opening it restores the draft, and the fragment is then removed from the
 * address bar.
 *
 * Never saved among the answers, whatever the page holds: a field the server did not list (a password and a sensitive
 * field are not), a file, a password input. Values are written back the way the jExperience prefill writes them: the prototype's
 * value setter, then bubbling "input" and "change", then fmdb:logic-invalidate. The visitor starts again at step 1.
 * The drafts are deleted on formidable:submitted, and on a reset or "Start again".
 *
 * Whose answers they are: the server's "load" answer carries an owner (a hash of the signed-in user, or "guest"). A
 * local entry records the owner it was saved for and is restored only to that owner; any other entry is deleted, so on
 * a shared browser a signed-in user never reads another's answers (two guests of one browser cannot be told apart).
 * Without the owner (the endpoint unreachable or off) nothing is restored from, or written to, the browser.
 * The guest token is replaced by the one each save returns: the server rotates it.
 *
 * Attachments: when the "load" answer says so (a signed-in visitor, a form with file fields), "Save and continue later"
 * also keeps the files of the file fields the server listed. The answers are saved first, naming the fields whose files
 * are still the ones restored (keepFiles); the files of the other fields are then sent one by one, as raw bytes. A file
 * over the size limit, or past the count limit, is left out and the visitor is told to attach it again. On resume the
 * files are fetched back and put into their (empty) inputs with a DataTransfer, as formidable-offline restores them.
 */
(function () {
  "use strict";
  if (window.__fmdbdr) {
    return;
  }
  window.__fmdbdr = true;

  var KEY_PREFIX = "fmdbdr.";
  var TOKEN_PREFIX = "fmdbdr.token.";
  var FRAGMENT = /(?:^|[#&])fmdbdr=([A-Za-z0-9_-]{43})(?:&|$)/;
  var SAVE_DELAY = 800;
  var SKIPPED_TYPES = {file: 1, password: 1, submit: 1, button: 1, reset: 1, image: 1};

  function format(template, values) {
    return (template || "").replace(/\{(\w+)\}/g, function (all, key) {
      return values[key] == null ? "" : String(values[key]);
    });
  }

  function when(iso, lang) {
    try {
      return new Date(iso).toLocaleString(lang || undefined, {dateStyle: "medium", timeStyle: "short"});
    } catch (e) {
      return iso;
    }
  }

  function el(tag, className, text) {
    var node = document.createElement(tag);
    if (className) {
      node.className = className;
    }
    if (text != null) {
      node.textContent = text;
    }
    return node;
  }

  function storage() {
    try {
      var probe = "__fmdbdr_probe__";
      window.localStorage.setItem(probe, "1");
      window.localStorage.removeItem(probe);
      return window.localStorage;
    } catch (e) {
      return null;
    }
  }

  function setValue(control, text) {
    var proto = Object.getPrototypeOf(control);
    var descriptor = Object.getOwnPropertyDescriptor(proto, "value");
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

  // The answers of the allowed fields, as the server stores them: a string, or an array of strings for a group.
  function collect(form, allowed) {
    var values = {};
    allowed.forEach(function (name) {
      var controls = controlsOf(form, name);
      if (controls.length === 0) {
        return;
      }
      var first = controls[0];
      var type = (first.type || "").toLowerCase();
      var found;
      if (type === "checkbox") {
        found = controls.filter(function (c) { return c.checked; }).map(function (c) { return c.value; });
      } else if (type === "radio") {
        var on = controls.filter(function (c) { return c.checked; })[0];
        found = on ? on.value : "";
      } else if (first.tagName === "SELECT" && first.multiple) {
        found = Array.prototype.slice.call(first.options).filter(function (o) { return o.selected; }).map(function (o) { return o.value; });
      } else {
        found = first.value;
      }
      if ((Array.isArray(found) && found.length > 0) || (typeof found === "string" && found !== "")) {
        values[name] = found;
      }
    });
    return values;
  }

  // Writes one answer; true when the control changed.
  function restoreField(form, name, value) {
    var controls = controlsOf(form, name);
    if (controls.length === 0) {
      return false;
    }
    var first = controls[0];
    var type = (first.type || "").toLowerCase();
    var wanted = (Array.isArray(value) ? value : [value]).map(String);
    var did = false;
    if (type === "checkbox" || type === "radio") {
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
    if (first.tagName === "SELECT") {
      if (first.multiple) {
        Array.prototype.slice.call(first.options).forEach(function (option) {
          option.selected = wanted.indexOf(option.value) > -1;
        });
        changed(first);
        return true;
      }
      var known = Array.prototype.slice.call(first.options).some(function (option) { return option.value === wanted[0]; });
      if (known && first.value !== wanted[0]) {
        setValue(first, wanted[0]);
        changed(first);
        return true;
      }
      return false;
    }
    if (first.value === wanted[0]) {
      return false;
    }
    setValue(first, wanted[0]);
    changed(first);
    if (type === "hidden") {
      // an island whose state a hidden control mirrors (the range slider) takes the value from here
      first.dispatchEvent(new CustomEvent("formidable:prefill", {bubbles: true, detail: {value: wanted[0]}}));
    }
    return true;
  }

  function setup(block) {
    var config;
    try {
      config = JSON.parse(block.textContent);
    } catch (e) {
      return;
    }
    var form = document.querySelector('form[name="' + config.formId + '"]');
    // one setup per form, however many times the page (an embed document, an include) declares it
    if (!form || form.getAttribute("data-fmdbdr-ready")) {
      return;
    }
    form.setAttribute("data-fmdbdr-ready", "1");
    var messages = config.messages || {};
    var allowed = config.fields || [];
    var fileFields = config.fileFields || [];
    var store = config.browser ? storage() : null;
    var state = {token: null, owner: null, signedIn: false, canSave: false, email: false, restoring: false, submitted: false, timer: 0,
      files: false, maxDraftFiles: 0, maxFileBytes: 0, restored: {}};
    var notice = null;
    var panel = null;
    var button = null;
    var announcer = null;

    function say(text, alert) {
      if (!announcer || !announcer.isConnected) {
        announcer = el("div", "fmdbdr-live");
        form.parentNode.insertBefore(announcer, form);
      }
      announcer.setAttribute("role", alert ? "alert" : "status");
      announcer.textContent = "";
      window.setTimeout(function () { announcer.textContent = text; }, 30);
    }

    // ---- browser storage -------------------------------------------------------------------------------
    function readLocal() {
      if (!store || !state.owner) {
        return null;
      }
      try {
        var raw = JSON.parse(store.getItem(KEY_PREFIX + config.formId));
        if (raw && raw.owner !== state.owner) {
          // somebody else's answers (or an entry from before owners): never shown, and not kept
          store.removeItem(KEY_PREFIX + config.formId);
          return null;
        }
        var ageDays = raw ? (Date.now() - raw.savedAt) / 86400000 : 0;
        if (!raw || typeof raw.values !== "object" || ageDays > config.retentionDays) {
          return null;
        }
        return raw;
      } catch (e) {
        return null;
      }
    }

    function writeLocal() {
      if (!store || !state.owner || state.submitted) {
        return;
      }
      var values = collect(form, allowed);
      try {
        if (Object.keys(values).length === 0) {
          store.removeItem(KEY_PREFIX + config.formId);
        } else {
          store.setItem(KEY_PREFIX + config.formId, JSON.stringify({owner: state.owner, savedAt: Date.now(), values: values}));
        }
      } catch (e) {
        // storage full or refused: the draft on the server, if any, still works
      }
    }

    function readToken() {
      if (state.signedIn) {
        return null;
      }
      if (state.token) {
        return state.token;
      }
      try {
        return store ? store.getItem(TOKEN_PREFIX + config.formId) : null;
      } catch (e) {
        return null;
      }
    }

    function keepToken(token) {
      state.token = token;
      try {
        if (store) {
          store.setItem(TOKEN_PREFIX + config.formId, token);
        }
      } catch (e) {
        // the token stays in memory for this page
      }
    }

    function forgetLocal() {
      window.clearTimeout(state.timer);
      state.token = null;
      // the draft and its attachments are gone: nothing on the server matches the inputs any more
      state.restored = {};
      try {
        if (store) {
          store.removeItem(KEY_PREFIX + config.formId);
          store.removeItem(TOKEN_PREFIX + config.formId);
        }
      } catch (e) {
        // nothing more to do
      }
    }

    // ---- server ----------------------------------------------------------------------------------------
    function call(body, keepalive) {
      body.formId = config.formId;
      body.lang = config.lang;
      return window.fetch(config.endpoint, {
        method: "POST",
        credentials: "same-origin",
        keepalive: !!keepalive,
        headers: {"Content-Type": "application/json", "X-Requested-With": "XMLHttpRequest"},
        body: JSON.stringify(body)
      }).then(function (response) {
        return response.json().catch(function () { return {}; }).then(function (json) {
          return {status: response.status, body: json};
        });
      });
    }

    function discardRemote(keepalive) {
      if (!config.server || (!state.signedIn && !readToken())) {
        return Promise.resolve();
      }
      return call({op: "delete", token: state.signedIn ? undefined : readToken()}, keepalive).catch(function () {});
    }

    // ---- attachments -----------------------------------------------------------------------------------
    function fileInput(name) {
      return Array.prototype.slice.call(form.elements).filter(function (control) {
        return control.name === name && (control.type || "").toLowerCase() === "file";
      })[0] || null;
    }

    function signature(file) {
      return file.name + "|" + file.size + "|" + file.type;
    }

    function filesOf(name) {
      var input = fileInput(name);
      return input && input.files ? Array.prototype.slice.call(input.files) : [];
    }

    // Which fields keep the files the server holds (untouched since the restore or the last save), which files to send.
    function planFiles() {
      var plan = {keep: [], send: [], left: 0};
      if (!state.files) {
        return plan;
      }
      var room = state.maxDraftFiles;
      fileFields.forEach(function (name) {
        var current = filesOf(name);
        var held = state.restored[name];
        if (held && held.length === current.length && current.every(function (file, i) { return signature(file) === held[i]; })) {
          plan.keep.push(name);
          room -= current.length;
        }
      });
      fileFields.forEach(function (name) {
        if (plan.keep.indexOf(name) > -1) {
          return;
        }
        filesOf(name).forEach(function (file, position) {
          if (file.size > state.maxFileBytes || room <= 0) {
            plan.left++;
          } else {
            room--;
            plan.send.push({field: name, position: position, file: file});
          }
        });
      });
      return plan;
    }

    function sendFile(item) {
      return window.fetch(config.endpoint, {
        method: "POST",
        credentials: "same-origin",
        headers: {
          "Content-Type": "application/octet-stream",
          "X-Requested-With": "XMLHttpRequest",
          "X-Fmdbdr-Form": config.formId,
          "X-Fmdbdr-Lang": config.lang || "",
          "X-Fmdbdr-Field": item.field,
          "X-Fmdbdr-Position": String(item.position),
          "X-Fmdbdr-Name": encodeURIComponent(item.file.name || ""),
          "X-Fmdbdr-Type": item.file.type || ""
        },
        body: item.file
      }).then(function (response) { return response.ok; }).catch(function () { return false; });
    }

    // Sends the files one after the other; resolves with how many could not be kept. A field whose files all arrived
    // counts as held, so the next save keeps them instead of sending them again.
    function sendFiles(plan) {
      var failed = {};
      var sent = {};
      var chain = Promise.resolve();
      plan.send.forEach(function (item) {
        chain = chain.then(function () {
          return sendFile(item).then(function (ok) {
            (ok ? sent : failed)[item.field] = true;
            if (!ok) {
              plan.left++;
            }
          });
        });
      });
      return chain.then(function () {
        fileFields.forEach(function (name) {
          if (plan.keep.indexOf(name) > -1) {
            return;
          }
          var all = filesOf(name);
          if (!failed[name] && (sent[name] || all.length === 0) && plan.send.filter(function (i) { return i.field === name; }).length === all.length) {
            state.restored[name] = all.map(signature);
          } else {
            delete state.restored[name];
          }
        });
        return plan.left;
      });
    }

    function fetchFile(entry) {
      return window.fetch(config.endpoint, {
        method: "POST",
        credentials: "same-origin",
        headers: {"Content-Type": "application/json", "X-Requested-With": "XMLHttpRequest"},
        body: JSON.stringify({op: "file", formId: config.formId, lang: config.lang, field: entry.field, position: entry.position})
      }).then(function (response) {
        return response.ok ? response.blob() : null;
      }).then(function (blob) {
        return blob ? new File([blob], entry.name || "file", {type: entry.type || ""}) : null;
      }).catch(function () { return null; });
    }

    // Puts the draft's files back into their inputs, when the input is still empty; resolves with whether one was.
    function restoreFiles(list) {
      if (!state.files || !list || list.length === 0 || typeof window.DataTransfer !== "function") {
        return Promise.resolve(false);
      }
      var wanted = list.filter(function (entry) {
        var input = fileInput(entry.field);
        return fileFields.indexOf(entry.field) > -1 && input && (!input.files || input.files.length === 0);
      });
      return Promise.all(wanted.map(fetchFile)).then(function (files) {
        var byField = {};
        wanted.forEach(function (entry, i) {
          if (files[i]) {
            (byField[entry.field] = byField[entry.field] || []).push({position: entry.position, file: files[i]});
          }
        });
        var did = false;
        state.restoring = true;
        Object.keys(byField).forEach(function (name) {
          var input = fileInput(name);
          var items = byField[name].sort(function (a, b) { return a.position - b.position; });
          try {
            var transfer = new window.DataTransfer();
            items.forEach(function (item) { transfer.items.add(item.file); });
            input.files = transfer.files;
            changed(input);
            state.restored[name] = items.map(function (item) { return signature(item.file); });
            did = true;
          } catch (e) {
            // this browser cannot set a file input: the visitor attaches the file again
          }
        });
        state.restoring = false;
        if (did) {
          document.dispatchEvent(new Event("fmdb:logic-invalidate"));
        }
        return did;
      });
    }

    // ---- restore ---------------------------------------------------------------------------------------
    function restore(values) {
      state.restoring = true;
      var did = false;
      Object.keys(values).forEach(function (name) {
        if (allowed.indexOf(name) > -1 && restoreField(form, name, values[name])) {
          did = true;
        }
      });
      state.restoring = false;
      if (did) {
        document.dispatchEvent(new Event("fmdb:logic-invalidate"));
      }
    }

    function showNotice(text) {
      if (notice) {
        notice.remove();
      }
      notice = el("div", "fmdbdr-notice");
      notice.setAttribute("role", "status");
      notice.appendChild(el("p", "fmdbdr-notice-text", text));
      var again = el("button", "fmdb-btn fmdb-btn-secondary fmdbdr-again", messages.startAgain);
      again.type = "button";
      again.addEventListener("click", function () {
        // the form's own reset: Formidable announces it, and the handler below clears the drafts
        form.reset();
      });
      notice.appendChild(again);
      form.parentNode.insertBefore(notice, form);
    }

    function clearUi() {
      if (notice) {
        notice.remove();
        notice = null;
      }
      if (panel) {
        panel.remove();
        panel = null;
      }
    }

    function load() {
      var fragment = FRAGMENT.exec(window.location.hash || "");
      var token = fragment ? fragment[1] : readToken();
      var asked = call({op: "load", token: config.server && !state.signedIn ? token || undefined : undefined})
        .then(function (result) { return result.status === 200 ? result.body : null; }).catch(function () { return null; });
      return asked.then(function (answer) {
        if (answer) {
          state.owner = answer.owner || null;
          state.signedIn = !!answer.signedIn;
          state.canSave = !!answer.canSave;
          state.email = !!answer.email;
          state.files = !!answer.files && fileFields.length > 0;
          state.maxDraftFiles = answer.maxDraftFiles || 0;
          state.maxFileBytes = answer.maxFileBytes || 0;
          if (state.signedIn) {
            // a guest's secret is of no use to a signed-in visitor, and is not left for the next one
            try { if (store) { store.removeItem(TOKEN_PREFIX + config.formId); } } catch (e) { /* nothing to do */ }
            state.token = null;
          }
        }
        var candidates = [];
        var local = readLocal();
        if (local) {
          candidates.push({values: local.values, at: local.savedAt, source: "browser"});
        }
        if (answer) {
          if (answer.draft) {
            candidates.push({values: answer.draft.values, at: Date.parse(answer.draft.savedAt), source: "server"});
            if (!answer.signedIn && token) {
              keepToken(token);
            }
          }
        }
        if (fragment && window.history && window.history.replaceState) {
          window.history.replaceState(null, "", window.location.pathname + window.location.search);
        }
        candidates.sort(function (a, b) { return b.at - a.at; });
        if (candidates.length > 0) {
          restore(candidates[0].values);
          showNotice(format(candidates[0].source === "server" ? messages.restoredServer : messages.restoredBrowser,
            {date: when(candidates[0].at, config.lang)}));
        }
        // the files live on the server only: put them back whichever copy of the answers was the newer
        return restoreFiles(answer && answer.draft ? answer.draft.files : null).then(function (did) {
          if (did && notice) {
            notice.insertBefore(el("p", "fmdbdr-notice-text", messages.filesRestored), notice.lastChild);
          }
        });
      });
    }

    // ---- the save button and the guest panel -----------------------------------------------------------
    function ensureButton() {
      var actions = form.querySelector(".fmdb-form-actions");
      if (!actions) {
        return;
      }
      if (!button) {
        button = el("button", "fmdb-btn fmdb-btn-secondary fmdbdr-save", messages.save);
        button.type = "button";
        button.addEventListener("click", save);
      }
      if (button.parentNode !== actions) {
        actions.appendChild(button);
      }
    }

    function save() {
      var values = collect(form, allowed);
      var plan = state.signedIn ? planFiles() : {keep: [], send: [], left: 0};
      button.disabled = true;
      button.setAttribute("aria-busy", "true");
      say(messages.saving, false);
      call({op: "save", values: values, keepFiles: state.files ? plan.keep : undefined,
        token: state.signedIn ? undefined : readToken() || undefined}).then(function (result) {
        if (result.status === 200 && result.body.saved && state.signedIn) {
          return (result.body.files ? sendFiles(plan) : Promise.resolve(plan.left)).then(function (left) {
            button.disabled = false;
            button.removeAttribute("aria-busy");
            say(left > 0 ? format(messages.fileNotKept, {count: left}) : messages.savedUser, left > 0);
          });
        }
        button.disabled = false;
        button.removeAttribute("aria-busy");
        if (result.status === 200 && result.body.saved) {
          if (state.signedIn) {
            say(messages.savedUser, false);
          } else {
            keepToken(result.body.token);
            showPanel(result.body.token, result.body.retentionDays);
          }
        } else {
          say(result.status === 413 ? messages.tooLarge : messages.error, true);
        }
      }).catch(function () {
        button.disabled = false;
        button.removeAttribute("aria-busy");
        say(messages.error, true);
      });
    }

    function linkOf(token) {
      return window.location.origin + window.location.pathname + "#fmdbdr=" + token;
    }

    // Outside the <form>: an Enter in the e-mail field must not submit the answers.
    function showPanel(token, days) {
      if (panel) {
        panel.remove();
      }
      var id = "fmdbdr-" + config.formId;
      panel = el("section", "fmdbdr-panel");
      panel.setAttribute("aria-labelledby", id + "-title");
      var title = el("h2", "fmdbdr-title", messages.savedGuestTitle);
      title.id = id + "-title";
      title.tabIndex = -1;
      panel.appendChild(title);
      panel.appendChild(el("p", "fmdbdr-help", format(messages.savedGuestText, {days: days})));

      var linkLabel = el("label", "fmdbdr-label", messages.linkLabel);
      linkLabel.htmlFor = id + "-link";
      var link = el("input", "fmdb-form-control fmdbdr-input");
      link.type = "text";
      link.id = id + "-link";
      link.readOnly = true;
      link.value = linkOf(token);
      link.addEventListener("focus", function () { link.select(); });
      var copy = el("button", "fmdb-btn fmdb-btn-secondary", messages.copy);
      copy.type = "button";
      var row = el("div", "fmdbdr-row");
      row.appendChild(link);
      row.appendChild(copy);
      panel.appendChild(linkLabel);
      panel.appendChild(row);
      var copyStatus = el("p", "fmdbdr-status");
      copyStatus.setAttribute("role", "status");
      panel.appendChild(copyStatus);
      copy.addEventListener("click", function () {
        var done = function () { copyStatus.textContent = messages.copied; };
        var failed = function () { link.select(); copyStatus.textContent = messages.copyFailed; };
        if (window.navigator.clipboard && window.navigator.clipboard.writeText) {
          window.navigator.clipboard.writeText(link.value).then(done, failed);
        } else {
          link.select();
          try { document.execCommand("copy") ? done() : failed(); } catch (e) { failed(); }
        }
      });

      if (!state.email) {
        // no resume-link origin is configured on the server: the copy is the only way to carry the link
        form.parentNode.insertBefore(panel, form.nextSibling);
        title.focus();
        return;
      }
      var mailLabel = el("label", "fmdbdr-label", messages.emailLabel);
      mailLabel.htmlFor = id + "-email";
      var mail = el("input", "fmdb-form-control fmdbdr-input");
      mail.type = "email";
      mail.id = id + "-email";
      mail.autocomplete = "email";
      mail.setAttribute("autocapitalize", "off");
      var send = el("button", "fmdb-btn fmdb-btn-secondary", messages.emailSend);
      send.type = "button";
      var mailRow = el("div", "fmdbdr-row");
      mailRow.appendChild(mail);
      mailRow.appendChild(send);
      var mailStatus = el("p", "fmdbdr-status");
      mailStatus.setAttribute("role", "status");
      panel.appendChild(mailLabel);
      panel.appendChild(mailRow);
      panel.appendChild(mailStatus);
      function sendMail() {
        mailStatus.removeAttribute("role");
        mailStatus.setAttribute("role", "status");
        if (!mail.checkValidity() || !mail.value.trim()) {
          mail.setAttribute("aria-invalid", "true");
          mailStatus.setAttribute("role", "alert");
          mailStatus.textContent = messages.emailInvalid;
          return;
        }
        mail.removeAttribute("aria-invalid");
        send.disabled = true;
        call({op: "mail", token: token, email: mail.value.trim(), path: window.location.pathname, lang: config.lang}).then(function (result) {
          send.disabled = false;
          var code = result.body && result.body.error;
          if (result.status === 200 && result.body.sent) {
            mailStatus.textContent = messages.emailSent;
          } else {
            mailStatus.setAttribute("role", "alert");
            mailStatus.textContent = code === "rate-limit" ? messages.emailLimit
              : code === "unavailable" ? messages.emailUnavailable
              : code === "invalid" ? messages.emailInvalid : messages.error;
          }
        }).catch(function () {
          send.disabled = false;
          mailStatus.setAttribute("role", "alert");
          mailStatus.textContent = messages.error;
        });
      }
      send.addEventListener("click", sendMail);
      mail.addEventListener("keydown", function (event) {
        if (event.key === "Enter") {
          event.preventDefault();
          sendMail();
        }
      });
      form.parentNode.insertBefore(panel, form.nextSibling);
      title.focus();
    }

    // ---- wiring ----------------------------------------------------------------------------------------
    function start() {
      load().then(function () {
        if (config.server && state.canSave) {
          ensureButton();
          // the island may rebuild its action row: put the button back
          new window.MutationObserver(function () {
            if (button && !button.isConnected && !state.submitted) {
              ensureButton();
            }
          }).observe(form, {childList: true, subtree: true});
        }
      });
      function onEdit() {
        if (state.restoring || state.submitted) {
          return;
        }
        window.clearTimeout(state.timer);
        state.timer = window.setTimeout(writeLocal, SAVE_DELAY);
      }
      form.addEventListener("input", onEdit);
      form.addEventListener("change", onEdit);

      form.addEventListener("formidable:submitted", function (event) {
        state.submitted = true;
        window.clearTimeout(state.timer);
        var pending = discardRemote(true);
        if (event.detail && typeof event.detail.waitUntil === "function") {
          event.detail.waitUntil(pending);
        }
        forgetLocal();
        clearUi();
      });
      form.addEventListener("formidable:reset", function () {
        if (state.submitted) {
          return;
        }
        discardRemote(false);
        forgetLocal();
        clearUi();
        say(messages.startedAgain, false);
      });
      document.addEventListener("formidable:newForm", function (event) {
        if (event.detail && event.detail.formId === config.formId) {
          state.submitted = false;
        }
      });
    }

    if (form.noValidate) {
      start();
    } else {
      document.addEventListener("formidable:ready", function onReady(event) {
        if (event.detail && event.detail.formId === config.formId) {
          document.removeEventListener("formidable:ready", onReady);
          start();
        }
      });
    }
  }

  function init() {
    Array.prototype.slice.call(document.querySelectorAll('script[type="application/json"][data-fmdbdr]')).forEach(setup);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
