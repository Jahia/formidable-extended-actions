/*
 * formidable-offline: the service worker. Served by WorkerServlet at /modules/formidable-offline/sw.js with
 * "Service-Worker-Allowed: <context>/", and registered by the page script with the scope of ONE page (its own path), so it
 * controls that page and its requests, nothing else on the site.
 *
 * What it keeps: the page's HTML and the assets the page loaded (scripts, styles, fonts, images of the same origin),
 * in one Cache API cache per owner ("fmdboff-<owner hash>"). Only GET, only the same origin, never a back-office or API
 * address (see isCacheableUrl). The page script drives the cache: once the person is known it sends "owner" then "sync" with
 * the addresses the page used; the worker fetches them itself and stores what came back as a plain 200. A navigation is
 * never stored by the fetch handler (the owner of an HTML page is only known to the page); a script, style or font loaded
 * later (a lazy chunk) is stored as it passes.
 *
 * What it serves: the network first, and the cache only when the network fails or the device says it is offline. A cached
 * entry older than the retention is never served. A server that stops answering fails nothing: once the network has been
 * silent for NETWORK_TIMEOUT on a request a kept copy then answered, the network counts as silent for SILENT_FOR (until a
 * request gets an answer). While it is silent the page's kept scripts, styles and fonts answer at once, the request a kept
 * copy replaced is aborted (it would hold one of the browser's few connections to the server), and what the worker does not
 * keep (a script such as /modules/CsrfServlet) fails after BOUNDED_WAIT instead of blocking the page for good. One owner per device at a time: when the owner changes, every other
 * owner's cache is deleted. "purge" deletes the owner's cache and forgets the owner.
 *
 * It never handles a request that is not a GET, never answers for another origin, and holds no secret: the owner is a
 * hash, the state holds no token.
 *
 * Scope, exactly: the registration scope is the page's own path, but a browser matches a scope as a path PREFIX (the scope
 * "/a/p.html" also matches "/a/p.html.print"). The worker therefore answers a navigation only when its path EQUALS the scope
 * path, and a subresource only when the page that asked for it (the client) has that path; every other request goes straight
 * to the network, as if there were no worker.
 */
(function (scope) {
  "use strict";

  var VERSION = "__FMDBOFF_VERSION__";
  var PREFIX = "fmdboff-";
  var META_CACHE = PREFIX + "meta";
  var STATE_PATH = "/__fmdboff/state";
  var STAMP = "x-fmdboff-at";
  var SIZE = "x-fmdboff-size";
  var OWNER = /^[a-f0-9]{64}$/;
  var DAY = 86400000;
  var NETWORK_TIMEOUT = 6000;
  var SILENT_FOR = 60000;
  var BOUNDED_WAIT = 1500;
  // How long after the page last confirmed the owner from a real server answer the kept page may stand in for a server that
  // is silent or refusing while the device says it is online. 30 minutes is Jahia's default session length: past it the
  // person may have left and another one signed in, and the kept page and answers are the first person's.
  var OWNER_FRESH_FOR = 30 * 60 * 1000;
  var BATCH = 6;
  var RUNTIME_DESTINATIONS = {script: 1, style: 1, font: 1};
  // beginning of the path, after the context path: back office and its frames, every API, the submit endpoint
  var NEVER_PREFIXES = ["/jahia/", "/cms/edit", "/cms/editframe", "/cms/adminframe", "/cms/dashboardframe", "/cms/settingsframe",
    "/cms/studio", "/cms/contribute", "/cms/render/default", "/cms/render/edit", "/cms/render/preview", "/modules/graphql",
    "/modules/api/", "/modules/tools/", "/tools", "/modules/CsrfServlet", "/modules/formidable-engine/",
    "/modules/formidable-offline/api", "/modules/formidable-drafts/api", "/modules/jcrrest"];
  // the sign-in and sign-out addresses, when the page does not say (its settings carry the configured ones)
  var DEFAULT_SESSION_PATHS = ["/cms/login", "/cms/logout"];
  var ACTION_SUFFIX = /\.do(;|$)/;

  function cacheNameOf(owner) {
    return PREFIX + owner;
  }

  function isOwner(owner) {
    return typeof owner === "string" && OWNER.test(owner);
  }

  // The address as a URL in this origin, or null: another origin, another scheme, a malformed address.
  function sameOrigin(address, origin) {
    try {
      var url = new URL(address, origin);
      return url.origin === origin && (url.protocol === "https:" || url.protocol === "http:") ? url : null;
    } catch (e) {
      return null;
    }
  }

  // never: the sign-in and sign-out paths under the context (default: DEFAULT_SESSION_PATHS)
  function isCacheableUrl(address, origin, context, never) {
    var url = sameOrigin(address, origin);
    if (!url) {
      return false;
    }
    var path = url.pathname;
    if (context) {
      if (path.indexOf(context + "/") !== 0) {
        return false;
      }
      path = path.slice(context.length);
    }
    var prefixes = NEVER_PREFIXES.concat(Array.isArray(never) ? never : DEFAULT_SESSION_PATHS);
    for (var i = 0; i < prefixes.length; i++) {
      if (path.indexOf(prefixes[i]) === 0) {
        return false;
      }
    }
    return !ACTION_SUFFIX.test(path);
  }

  // Whether an address is exactly the page the worker is registered for (the scope is a prefix match, this is the equality).
  function isScopePath(address, scopePath, origin) {
    var url = sameOrigin(address, origin);
    return url !== null && typeof scopePath === "string" && scopePath !== "" && url.pathname === scopePath;
  }

  // The address without its query string and fragment: a page is kept under its path only (a query may carry a token).
  function withoutQuery(address, origin) {
    var url = sameOrigin(address, origin);
    return url ? url.origin + url.pathname : "";
  }

  // Whether a Cache-Control value forbids keeping the answer.
  function isNoStore(cacheControl) {
    return typeof cacheControl === "string" && /(^|,)\s*no-store\s*(,|$)/i.test(cacheControl);
  }

  function isFresh(storedAt, now, retentionDays) {
    return typeof storedAt === "number" && storedAt > 0 && now - storedAt <= retentionDays * DAY;
  }

  // Whether the owner was confirmed by the server recently enough (confirmedAt, in ms) to be taken for the person at the keyboard.
  function isOwnerFresh(confirmedAt, now) {
    return typeof confirmedAt === "number" && confirmedAt > 0 && now >= confirmedAt && now - confirmedAt <= OWNER_FRESH_FOR;
  }

  function isRuntimeDestination(destination) {
    return RUNTIME_DESTINATIONS[destination] === 1;
  }

  // The entries to delete so that the rest fits maxBytes: the oldest first. entries: [{key, at, size}].
  function overflow(entries, maxBytes) {
    var total = entries.reduce(function (sum, entry) { return sum + entry.size; }, 0);
    var oldestFirst = entries.slice().sort(function (a, b) { return a.at - b.at; });
    var drop = [];
    for (var i = 0; i < oldestFirst.length && total > maxBytes; i++) {
      drop.push(oldestFirst[i]);
      total -= oldestFirst[i].size;
    }
    return drop;
  }

  if (typeof module !== "undefined" && module.exports) {
    module.exports = {cacheNameOf: cacheNameOf, isOwner: isOwner, isCacheableUrl: isCacheableUrl, isFresh: isFresh,
      isRuntimeDestination: isRuntimeDestination, overflow: overflow, isScopePath: isScopePath, withoutQuery: withoutQuery,
      isNoStore: isNoStore, isOwnerFresh: isOwnerFresh, OWNER_FRESH_FOR: OWNER_FRESH_FOR, VERSION: VERSION};
  }
  if (typeof scope.addEventListener !== "function" || typeof scope.caches === "undefined") {
    return;
  }

  // ---- state: who the cached pages belong to ---------------------------------------------------------
  function stateRequest() {
    return new Request(scope.location.origin + STATE_PATH);
  }

  function readState() {
    return scope.caches.open(META_CACHE).then(function (meta) {
      return meta.match(stateRequest());
    }).then(function (response) {
      return response ? response.json() : {};
    }).catch(function () {
      return {};
    });
  }

  function writeState(state) {
    return scope.caches.open(META_CACHE).then(function (meta) {
      return meta.put(stateRequest(), new Response(JSON.stringify(state), {headers: {"Content-Type": "application/json"}}));
    });
  }

  // Deletes every owner cache but the given one (none: all of them).
  function deleteOwnersExcept(keep) {
    return scope.caches.keys().then(function (names) {
      return Promise.all(names.filter(function (name) {
        return name.indexOf(PREFIX) === 0 && name !== META_CACHE && name !== keep;
      }).map(function (name) { return scope.caches.delete(name); }));
    });
  }

  // ---- storing ---------------------------------------------------------------------------------------
  // A fetched answer as a plain 200 with its age and size on it; null when it must not be kept.
  function stamped(response) {
    if (!response || response.status !== 200 || response.type !== "basic" || response.redirected) {
      return Promise.resolve(null);
    }
    return response.blob().then(function (blob) {
      var headers = new Headers(response.headers);
      headers.set(STAMP, String(Date.now()));
      headers.set(SIZE, String(blob.size));
      return new Response(blob, {status: 200, statusText: "OK", headers: headers});
    });
  }

  function store(cache, request, response) {
    return stamped(response).then(function (copy) {
      return copy ? cache.put(request, copy) : null;
    });
  }

  // Drops the expired entries, then the oldest ones past the size cap.
  function tidy(cache, state) {
    return cache.keys().then(function (requests) {
      return Promise.all(requests.map(function (request) {
        return cache.match(request).then(function (response) {
          var at = response ? Number(response.headers.get(STAMP)) : 0;
          return {request: request, at: at, size: response ? Number(response.headers.get(SIZE)) || 0 : 0};
        });
      }));
    }).then(function (entries) {
      var now = Date.now();
      var expired = entries.filter(function (entry) { return !isFresh(entry.at, now, state.retentionDays); });
      var live = entries.filter(function (entry) { return isFresh(entry.at, now, state.retentionDays); });
      var drop = expired.concat(overflow(live.map(function (entry) {
        return {key: entry.request, at: entry.at, size: entry.size};
      }), state.maxCacheBytes).map(function (entry) { return {request: entry.key}; }));
      return Promise.all(drop.map(function (entry) { return cache.delete(entry.request); }));
    });
  }

  function sync(data, state) {
    var origin = scope.location.origin;
    // the page is kept under its path only: a query string may carry a token, and the entry is matched without it anyway
    var page = typeof data.page === "string" ? withoutQuery(data.page, origin) : "";
    var urls = (Array.isArray(data.urls) ? data.urls : []).map(function (address) {
      return typeof address === "string" && page !== "" && withoutQuery(address, origin) === page ? page : address;
    }).filter(function (address, index, all) {
      return typeof address === "string" && all.indexOf(address) === index
        && isCacheableUrl(address, origin, state.context, state.never);
    }).slice(0, 400);
    return scope.caches.open(cacheNameOf(state.owner)).then(function (cache) {
      var stored = 0;
      var chain = Promise.resolve();
      for (var i = 0; i < urls.length; i += BATCH) {
        (function (group) {
          chain = chain.then(function () {
            return Promise.all(group.map(function (address) {
              var isPage = address === page;
              return scope.fetch(address, {credentials: "same-origin", cache: isPage ? "reload" : "default"}).then(function (response) {
                return store(cache, new Request(address), response).then(function () { stored += 1; });
              }).catch(function () { return null; });
            }));
          });
        })(urls.slice(i, i + BATCH));
      }
      return chain.then(function () { return tidy(cache, state); }).then(function () { return stored; });
    });
  }

  // ---- messages from the page ------------------------------------------------------------------------
  // The sign-in and sign-out paths the page names: plain paths only, at most four, else the defaults.
  function sessionPaths(list) {
    var paths = (Array.isArray(list) ? list : []).filter(function (path) {
      return typeof path === "string" && /^\/[A-Za-z0-9._~\/-]{1,200}$/.test(path) && path.indexOf("//") === -1;
    }).slice(0, 4);
    return paths.length > 0 ? paths : DEFAULT_SESSION_PATHS;
  }

  function setOwner(data) {
    if (!isOwner(data.owner)) {
      return Promise.resolve(false);
    }
    var state = {
      owner: data.owner,
      confirmedAt: Date.now(),
      context: typeof data.context === "string" && /^(\/[A-Za-z0-9._~-]+)*$/.test(data.context) ? data.context : "",
      never: sessionPaths(data.never),
      retentionDays: Math.max(1, Math.min(365, Number(data.retentionDays) || 14)),
      maxCacheBytes: Math.max(1048576, Math.min(524288000, Number(data.maxCacheBytes) || 52428800))
    };
    return deleteOwnersExcept(cacheNameOf(state.owner)).then(function () { return writeState(state); }).then(function () {
      return scope.caches.open(cacheNameOf(state.owner));
    }).then(function (cache) { return tidy(cache, state); }).then(function () { return true; });
  }

  function purge() {
    return deleteOwnersExcept(null).then(function () { return writeState({}); }).then(function () { return true; });
  }

  scope.addEventListener("message", function (event) {
    var data = event.data || {};
    var port = event.ports && event.ports[0];
    function reply(message) {
      if (port) {
        port.postMessage(message);
      }
    }
    function fail() {
      reply({type: data.type, ok: false});
    }
    var work;
    if (data.type === "owner") {
      work = setOwner(data).then(function (ok) { reply({type: "owner", ok: ok, version: VERSION}); });
    } else if (data.type === "sync") {
      work = readState().then(function (state) {
        return isOwner(state.owner) && state.owner === data.owner
          ? sync(data, state).then(function (stored) { reply({type: "sync", ok: true, stored: stored}); })
          : reply({type: "sync", ok: false});
      });
    } else if (data.type === "purge") {
      work = purge().then(function () { reply({type: "purge", ok: true}); });
    } else if (data.type === "status") {
      work = readState().then(function (state) { reply({type: "status", ok: true, owner: state.owner || "", version: VERSION}); });
    } else {
      return;
    }
    event.waitUntil(work.catch(fail));
  });

  scope.addEventListener("install", function (event) {
    event.waitUntil(scope.skipWaiting());
  });

  scope.addEventListener("activate", function (event) {
    event.waitUntil(scope.clients.claim());
  });

  // ---- serving ---------------------------------------------------------------------------------------
  // The kept copy of a request when there is one and it is not older than the retention; else null.
  function cachedCopy(request, state) {
    var navigation = request.mode === "navigate";
    return scope.caches.open(cacheNameOf(state.owner)).then(function (cache) {
      return cache.match(request, {ignoreSearch: navigation, ignoreVary: true});
    }).then(function (hit) {
      return hit && isFresh(Number(hit.headers.get(STAMP)), Date.now(), state.retentionDays) ? hit : null;
    }).catch(function () { return null; });
  }

  // A script, style or font that passed: kept unless the server said no-store.
  function keepRuntime(request, state, response) {
    if (!response.ok || response.type !== "basic" || response.redirected || isNoStore(response.headers.get("Cache-Control"))) {
      return Promise.resolve();
    }
    return scope.caches.open(cacheNameOf(state.owner)).then(function (cache) {
      return store(cache, request, response);
    }).catch(function () { return null; });
  }

  // ---- a network that stopped answering ----------------------------------------------------------------------------------
  var silentUntil = 0;

  function networkSilent() {
    return Date.now() < silentUntil;
  }

  // A fetch that can be aborted: a navigation is fetched as it came (a navigation request with options changes its mode).
  function abortableFetch(request) {
    var control = request.mode !== "navigate" && typeof AbortController === "function" ? new AbortController() : null;
    var pending = control ? scope.fetch(request, {signal: control.signal}) : scope.fetch(request);
    return {
      promise: pending.then(function (response) {
        silentUntil = 0;
        return response;
      }),
      abort: function () {
        if (control) {
          control.abort();
        }
      }
    };
  }

  // While the network is silent: the network, given up after BOUNDED_WAIT.
  function boundedFetch(request) {
    var call = abortableFetch(request);
    return new Promise(function (resolve, reject) {
      var timer = setTimeout(function () {
        call.abort();
        reject(new Error("network silent"));
      }, BOUNDED_WAIT);
      call.promise.then(function (response) {
        clearTimeout(timer);
        resolve(response);
      }, function (error) {
        clearTimeout(timer);
        reject(error);
      });
    });
  }

  // The network first. The kept copy answers when the network fails or the device is offline, and, once the network has been
  // silent for NETWORK_TIMEOUT, only when there is one: with none the worker keeps waiting for the network. On a device that
  // says it is online, a kept page answers a navigation only for an owner confirmed within OWNER_FRESH_FOR (mayServeKept). While the network
  // is silent a kept script, style or font answers at once (a page is still asked of the network first).
  // A kept page may answer a navigation on a server that does not answer, or refuses, only when the owner was confirmed
  // recently (a device that says it is offline is another matter: networkFirst serves the copy before getting here).
  function mayServeKept(request, state) {
    if (request.mode !== "navigate" || (scope.navigator && scope.navigator.onLine === false)) {
      return true;
    }
    return isOwnerFresh(state.confirmedAt, Date.now());
  }

  function networkFirst(request, state, runtime) {
    if (scope.navigator && scope.navigator.onLine === false) {
      return cachedCopy(request, state).then(function (hit) {
        return hit || Promise.reject(new Error("offline"));
      });
    }
    if (request.mode !== "navigate" && networkSilent()) {
      return cachedCopy(request, state).then(function (hit) {
        return hit || boundedFetch(request);
      });
    }
    return new Promise(function (resolve, reject) {
      var settled = false;
      var timer = null;
      var call = abortableFetch(request);
      function done(fn, value) {
        if (!settled) {
          settled = true;
          clearTimeout(timer);
          fn(value);
        }
      }
      timer = setTimeout(function () {
        cachedCopy(request, state).then(function (hit) {
          if (hit && !settled && mayServeKept(request, state)) {
            silentUntil = Date.now() + SILENT_FOR;
            done(resolve, hit);
            call.abort();
          }
        });
      }, NETWORK_TIMEOUT);
      call.promise.then(function (response) {
        var copy = runtime ? response.clone() : null;
        done(resolve, response);
        return copy ? keepRuntime(request, state, copy) : null;
      }, function (error) {
        return cachedCopy(request, state).then(function (hit) {
          var serve = hit && mayServeKept(request, state);
          done(serve ? resolve : reject, serve ? hit : error);
        });
      });
    });
  }

  // What the worker does not keep, asked by the page it is registered for: the network, bounded while it is silent.
  function passThrough(request, clientId, scopePath) {
    if (request.mode === "navigate" || !networkSilent()) {
      return scope.fetch(request);
    }
    return clientInScope(clientId, scopePath).then(function (ours) {
      return ours ? boundedFetch(request) : scope.fetch(request);
    });
  }

  // Whether the page that asked is the one the worker is registered for.
  function clientInScope(clientId, scopePath) {
    if (!clientId || !scope.clients || typeof scope.clients.get !== "function") {
      return Promise.resolve(false);
    }
    return scope.clients.get(clientId).then(function (client) {
      return !!client && isScopePath(client.url, scopePath, scope.location.origin);
    }).catch(function () { return false; });
  }

  function scopePathOf() {
    try {
      return new URL(scope.registration.scope).pathname;
    } catch (e) {
      return "";
    }
  }

  scope.addEventListener("fetch", function (event) {
    var request = event.request;
    if (request.method !== "GET") {
      return;
    }
    var navigation = request.mode === "navigate";
    if (!navigation && !isRuntimeDestination(request.destination) && request.destination !== "image") {
      return;
    }
    var scopePath = scopePathOf();
    // a scope is matched as a prefix by the browser: only the page itself is ours, the rest goes to the network untouched
    if (navigation && !isScopePath(request.url, scopePath, scope.location.origin)) {
      return;
    }
    event.respondWith(readState().then(function (state) {
      if (!isOwner(state.owner) || !isCacheableUrl(request.url, scope.location.origin, state.context, state.never)) {
        return passThrough(request, event.clientId, scopePath);
      }
      if (navigation) {
        return networkFirst(request, state, false);
      }
      // an image is served from the cache when offline but stored only by "sync": it may be personal
      return clientInScope(event.clientId, scopePath).then(function (ours) {
        return ours ? networkFirst(request, state, isRuntimeDestination(request.destination)) : scope.fetch(request);
      });
    }));
  });
})(self);
