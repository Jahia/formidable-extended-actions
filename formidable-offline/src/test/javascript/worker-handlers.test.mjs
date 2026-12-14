import test from 'node:test';
import assert from 'node:assert/strict';
import {loadScript} from './load.mjs';

const ORIGIN = 'https://site.example';
const PAGE = '/sites/s/home/f.html';
const OWNER = 'a'.repeat(64);
const OTHER = 'b'.repeat(64);
const DAY = 86_400_000;

// ---- a cache and a worker scope that live in memory --------------------------------------------------------------------
function plainKey(request, ignoreSearch) {
  const url = new URL(typeof request === 'string' ? request : request.url);
  return ignoreSearch ? url.origin + url.pathname : url.href;
}

class FakeCache {
  constructor() { this.map = new Map(); }
  put(request, response) {
    const asked = typeof request === 'string' ? new Request(request) : request;
    this.map.set(plainKey(asked, false), {request: asked, response});
    return Promise.resolve();
  }
  match(request, options = {}) {
    const wanted = plainKey(request, options.ignoreSearch === true);
    for (const [key, entry] of this.map) {
      if ((options.ignoreSearch ? plainKey(key, true) : key) === wanted) return Promise.resolve(entry.response.clone());
    }
    return Promise.resolve(undefined);
  }
  keys() { return Promise.resolve([...this.map.values()].map((entry) => entry.request)); }
  delete(request) { return Promise.resolve(this.map.delete(plainKey(request, false))); }
}

class FakeCaches {
  constructor() { this.caches = new Map(); }
  open(name) {
    if (!this.caches.has(name)) this.caches.set(name, new FakeCache());
    return Promise.resolve(this.caches.get(name));
  }
  keys() { return Promise.resolve([...this.caches.keys()]); }
  delete(name) { return Promise.resolve(this.caches.delete(name)); }
}

// a same-origin answer: its type is "basic", and so is the type of its clones
class BasicResponse extends Response {
  get type() { return 'basic'; }
  clone() { return new BasicResponse(super.clone().body, {status: this.status, headers: this.headers}); }
}

function basic(body, headers = {}) {
  return new BasicResponse(body, {status: 200, headers});
}

function stamped(body, at, size = body.length) {
  return new Response(body, {status: 200, headers: {'x-fmdboff-at': String(at), 'x-fmdboff-size': String(size)}});
}

function boot({online = true, fetchImpl, clients = {}} = {}) {
  const timers = [];
  const listeners = {};
  const caches = new FakeCaches();
  const fetched = [];
  const scope = {
    location: {origin: ORIGIN}, registration: {scope: ORIGIN + PAGE}, navigator: {onLine: online}, caches,
    addEventListener: (type, handler) => { listeners[type] = handler; },
    skipWaiting: () => Promise.resolve(), clients: {claim: () => Promise.resolve(), get: (id) => Promise.resolve(clients[id])},
    fetch: (request, init) => { fetched.push(typeof request === 'string' ? request : request.url); return fetchImpl ? fetchImpl(request, init) : Promise.resolve(basic('network')); }
  };
  loadScript('formidable-offline-sw.js', {
    self: scope, Request, Response, Headers, AbortController, URL,
    setTimeout: (callback, ms) => { timers.push({callback, ms, live: true}); return timers.length - 1; },
    clearTimeout: (id) => { if (timers[id]) timers[id].live = false; }
  });
  const world = {scope, caches, listeners, fetched, timers};
  world.message = (data) => new Promise((resolve) => {
    const waits = [];
    listeners.message({data, ports: [{postMessage: resolve}], waitUntil: (promise) => waits.push(promise)});
  });
  world.state = async () => {
    const meta = await caches.open('fmdboff-meta');
    const response = await meta.match(ORIGIN + '/__fmdboff/state');
    return response ? response.json() : {};
  };
  world.fire = (request, extra = {}) => {
    const out = {responded: null};
    listeners.fetch({request, clientId: extra.clientId, respondWith: (promise) => { out.responded = Promise.resolve(promise); }});
    return out;
  };
  world.fireTimers = () => timers.filter((t) => t.live).forEach((t) => { t.live = false; t.callback(); });
  return world;
}

const nav = (path) => ({method: 'GET', mode: 'navigate', url: ORIGIN + path, destination: 'document'});
const sub = (path, destination = 'script') => ({method: 'GET', mode: 'no-cors', url: ORIGIN + path, destination});
const own = (world) => world.message({type: 'owner', owner: OWNER, context: '', retentionDays: 14, maxCacheBytes: 52428800, never: ['/cms/login', '/cms/logout']});

// ---- messages ------------------------------------------------------------------------------------------------------------------
test('an owner message stores the state, and deletes the cache of every other owner', async () => {
  const world = boot();
  await world.caches.open('fmdboff-' + OTHER);
  const reply = await own(world);
  assert.equal(reply.ok, true);
  assert.deepEqual(await world.caches.keys(), ['fmdboff-' + OTHER].filter(() => false).concat(['fmdboff-meta', 'fmdboff-' + OWNER]).filter((n) => !n.includes(OTHER)));
  assert.equal((await world.state()).owner, OWNER);
});

test('an owner message with a bad owner changes nothing', async () => {
  const world = boot();
  await own(world);
  for (const owner of ['', 'guest', '../x', 'A'.repeat(64), null]) {
    const reply = await world.message({type: 'owner', owner});
    assert.equal(reply.ok, false, String(owner));
  }
  assert.equal((await world.state()).owner, OWNER);
});

test('the paths the page names are kept when plain, and the defaults hold otherwise', async () => {
  const world = boot();
  await world.message({type: 'owner', owner: OWNER, never: ['/portal/in', 'https://evil.example/x', '/a//b', '/a b', '/portal/out']});
  assert.deepEqual((await world.state()).never, ['/portal/in', '/portal/out']);
  await world.message({type: 'owner', owner: OWNER, never: ['x', '//y']});
  assert.deepEqual((await world.state()).never, ['/cms/login', '/cms/logout']);
});

test('an owner message drops the expired entries of the owner\'s cache (tidy)', async () => {
  const world = boot();
  const cache = await world.caches.open('fmdboff-' + OWNER);
  const now = Date.now();
  await cache.put(ORIGIN + '/old.js', stamped('old', now - 20 * DAY));
  await cache.put(ORIGIN + '/new.js', stamped('new', now - DAY));
  await own(world);
  assert.deepEqual((await cache.keys()).map((r) => new URL(r.url).pathname), ['/new.js']);
});

test('tidy drops the oldest entries first, as many as it takes, when the cache is over its size', async () => {
  const world = boot();
  const cache = await world.caches.open('fmdboff-' + OWNER);
  const now = Date.now();
  const mb = 1048576;
  await cache.put(ORIGIN + '/a.js', stamped('a', now - 3000, 600000));
  await cache.put(ORIGIN + '/b.js', stamped('b', now - 2000, 600000));
  await cache.put(ORIGIN + '/c.js', stamped('c', now - 1000, 600000));
  await world.message({type: 'owner', owner: OWNER, maxCacheBytes: mb});
  assert.deepEqual((await cache.keys()).map((r) => new URL(r.url).pathname), ['/c.js']);
});

test('purge deletes every owner cache and forgets the owner', async () => {
  const world = boot();
  await own(world);
  await world.caches.open('fmdboff-' + OTHER);
  const reply = await world.message({type: 'purge'});
  assert.equal(reply.ok, true);
  assert.deepEqual(await world.caches.keys(), ['fmdboff-meta']);
  assert.deepEqual(await world.state(), {});
});

test('a sync is refused for an owner the worker does not hold, and keeps the page under its path only', async () => {
  const world = boot();
  assert.equal((await world.message({type: 'sync', owner: OWNER, page: ORIGIN + PAGE, urls: [ORIGIN + PAGE]})).ok, false);
  await own(world);
  assert.equal((await world.message({type: 'sync', owner: OTHER, page: ORIGIN + PAGE, urls: [ORIGIN + PAGE]})).ok, false);
  const reply = await world.message({type: 'sync', owner: OWNER, page: ORIGIN + PAGE + '?token=secret#x', urls: [ORIGIN + PAGE + '?token=secret',
    ORIGIN + '/modules/x/a.js', 'https://other.example/b.js', ORIGIN + '/modules/graphql', ORIGIN + '/cms/logout']});
  assert.equal(reply.ok, true);
  assert.deepEqual(world.fetched.sort(), [ORIGIN + PAGE, ORIGIN + '/modules/x/a.js'].sort(), 'no query string, no other origin, no API, no sign-out');
  const cache = await world.caches.open('fmdboff-' + OWNER);
  assert.deepEqual((await cache.keys()).map((r) => r.url).sort(), [ORIGIN + PAGE, ORIGIN + '/modules/x/a.js'].sort());
});

// ---- serving ---------------------------------------------------------------------------------------------------------------------
test('a navigation to another path that the scope only prefix-matches is left to the network', async () => {
  const world = boot();
  await own(world);
  assert.equal(world.fire(nav(PAGE + '.print')).responded, null);
  assert.equal(world.fire(nav(PAGE + '/x')).responded, null);
  assert.notEqual(world.fire(nav(PAGE)).responded, null);
  assert.notEqual(world.fire(nav(PAGE + '?a=1')).responded, null);
});

test('only a GET of a page, a script, a style, a font or an image is handled', async () => {
  const world = boot();
  await own(world);
  assert.equal(world.fire({...nav(PAGE), method: 'POST'}).responded, null);
  assert.equal(world.fire(sub('/modules/x/data.json', 'empty')).responded, null);
  assert.equal(world.fire(sub('/modules/x/v.mp4', 'video')).responded, null);
  assert.notEqual(world.fire(sub('/modules/x/a.js', 'script'), {clientId: 'c1'}).responded, null);
});

test('with no owner, or for a back-office address, the request goes to the network untouched', async () => {
  const world = boot();
  let out = world.fire(nav(PAGE));
  await out.responded;
  assert.deepEqual(world.fetched, [ORIGIN + PAGE]);
  await own(world);
  world.fetched.length = 0;
  out = world.fire(sub('/cms/editframe/x.js'), {clientId: 'c1'});
  await out.responded;
  assert.deepEqual(world.fetched, [ORIGIN + '/cms/editframe/x.js']);
  assert.deepEqual((await (await world.caches.open('fmdboff-' + OWNER)).keys()), []);
});

test('a script requested by a page that is not the registered one goes to the network and is not kept', async () => {
  const world = boot({clients: {c1: {url: ORIGIN + PAGE + '.print'}, c2: {url: ORIGIN + PAGE}}});
  await own(world);
  await world.fire(sub('/modules/x/a.js'), {clientId: 'c1'}).responded;
  assert.deepEqual(await (await world.caches.open('fmdboff-' + OWNER)).keys(), []);
  await world.fire(sub('/modules/x/b.js'), {clientId: 'c2'}).responded;
  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.deepEqual((await (await world.caches.open('fmdboff-' + OWNER)).keys()).map((r) => new URL(r.url).pathname), ['/modules/x/b.js']);
  await world.fire(sub('/modules/x/c.js'), {clientId: 'gone'}).responded;
  assert.equal((await (await world.caches.open('fmdboff-' + OWNER)).keys()).length, 1);
});

test('a script the server marked no-store is not kept', async () => {
  const world = boot({clients: {c: {url: ORIGIN + PAGE}}, fetchImpl: () => Promise.resolve(basic('x', {'Cache-Control': 'private, no-store'}))});
  await own(world);
  await world.fire(sub('/modules/x/a.js'), {clientId: 'c'}).responded;
  assert.deepEqual(await (await world.caches.open('fmdboff-' + OWNER)).keys(), []);
});

test('offline, the kept page is served; a copy older than the retention is not', async () => {
  const world = boot({online: false});
  await own(world);
  const cache = await world.caches.open('fmdboff-' + OWNER);
  await cache.put(ORIGIN + PAGE, stamped('kept page', Date.now() - DAY));
  assert.equal(await (await world.fire(nav(PAGE + '?x=1')).responded).text(), 'kept page');
  await cache.put(ORIGIN + PAGE, stamped('stale page', Date.now() - 30 * DAY));
  await assert.rejects(world.fire(nav(PAGE)).responded);
});

test('online, the network answers first', async () => {
  const world = boot();
  await own(world);
  const cache = await world.caches.open('fmdboff-' + OWNER);
  await cache.put(ORIGIN + PAGE, stamped('kept page', Date.now()));
  assert.equal(await (await world.fire(nav(PAGE)).responded).text(), 'network');
});

test('when the network fails the kept copy answers; with no copy the failure stands', async () => {
  const world = boot({fetchImpl: () => Promise.reject(new TypeError('down'))});
  await own(world);
  await assert.rejects(world.fire(nav(PAGE)).responded);
  await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('kept page', Date.now()));
  assert.equal(await (await world.fire(nav(PAGE)).responded).text(), 'kept page');
});

test('a slow network: after the timeout the kept copy answers when there is one', async () => {
  const world = boot({fetchImpl: () => new Promise(() => {})});
  await own(world);
  await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('kept page', Date.now()));
  const out = world.fire(nav(PAGE));
  await new Promise((resolve) => setTimeout(resolve, 20));
  world.fireTimers();
  assert.equal(await (await out.responded).text(), 'kept page');
});

test('a slow network: after the timeout, with no kept copy, the worker keeps waiting for the network', async () => {
  let release;
  const world = boot({fetchImpl: () => new Promise((resolve) => { release = resolve; })});
  await own(world);
  const out = world.fire(nav(PAGE));
  let settled = false;
  out.responded.then(() => { settled = true; }, () => { settled = true; });
  await new Promise((resolve) => setTimeout(resolve, 20));
  world.fireTimers();
  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.equal(settled, false, 'still waiting');
  release(basic('late network'));
  assert.equal(await (await out.responded).text(), 'late network');
});

test('a stale copy is not served after a timeout either', async () => {
  let release;
  const world = boot({fetchImpl: () => new Promise((resolve) => { release = resolve; })});
  await own(world);
  await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('old page', Date.now() - 40 * DAY));
  const out = world.fire(nav(PAGE));
  await new Promise((resolve) => setTimeout(resolve, 20));
  world.fireTimers();
  await new Promise((resolve) => setTimeout(resolve, 20));
  release(basic('fresh'));
  assert.equal(await (await out.responded).text(), 'fresh');
});

// ---- a kept page is served on a silent or failing server only for an owner confirmed online within 30 minutes ----------------
const MINUTE = 60_000;
const tick = () => new Promise((resolve) => setTimeout(resolve, 20));
async function setConfirmedAt(world, confirmedAt) {
  const state = await world.state();
  if (confirmedAt === undefined) delete state.confirmedAt; else state.confirmedAt = confirmedAt;
  const meta = await world.caches.open('fmdboff-meta');
  await meta.put(ORIGIN + '/__fmdboff/state', new Response(JSON.stringify(state), {headers: {'Content-Type': 'application/json'}}));
}

test('an owner message records when the owner was confirmed', async () => {
  const world = boot();
  const before = Date.now();
  await own(world);
  const at = (await world.state()).confirmedAt;
  assert.ok(at >= before && at <= Date.now(), 'confirmedAt is now');
});

for (const [label, confirmedAt] of [['an owner confirmed 31 minutes ago', () => Date.now() - 31 * MINUTE], ['an owner with no confirmedAt', () => undefined]]) {
  test(`a silent server: the kept page of ${label} is not served, the navigation keeps waiting`, async () => {
    let release;
    const world = boot({fetchImpl: () => new Promise((resolve) => { release = resolve; })});
    await own(world);
    await setConfirmedAt(world, confirmedAt());
    await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('A page', Date.now()));
    const out = world.fire(nav(PAGE));
    let settled = false;
    out.responded.then(() => { settled = true; }, () => { settled = true; });
    await tick();
    world.fireTimers();
    await tick();
    assert.equal(settled, false, 'A page is not served to whoever is at the keyboard now');
    release(basic('network page'));
    assert.equal(await (await out.responded).text(), 'network page');
  });

  test(`a refused fetch: the kept page of ${label} is not served, the failure stands`, async () => {
    const world = boot({fetchImpl: () => Promise.reject(new TypeError('refused'))});
    await own(world);
    await setConfirmedAt(world, confirmedAt());
    await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('A page', Date.now()));
    await assert.rejects(world.fire(nav(PAGE)).responded, /refused/);
  });
}

test('a silent server: the kept page of an owner confirmed 5 minutes ago is served', async () => {
  const world = boot({fetchImpl: () => new Promise(() => {})});
  await own(world);
  await setConfirmedAt(world, Date.now() - 5 * MINUTE);
  await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('kept page', Date.now()));
  const out = world.fire(nav(PAGE));
  await tick();
  world.fireTimers();
  assert.equal(await (await out.responded).text(), 'kept page');
});

test('a refused fetch: the kept page of an owner confirmed 5 minutes ago is served', async () => {
  const world = boot({fetchImpl: () => Promise.reject(new TypeError('refused'))});
  await own(world);
  await setConfirmedAt(world, Date.now() - 5 * MINUTE);
  await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('kept page', Date.now()));
  assert.equal(await (await world.fire(nav(PAGE)).responded).text(), 'kept page');
});

test('a device that is offline serves the kept page whatever the age of the confirmation', async () => {
  const world = boot({online: false});
  await own(world);
  await setConfirmedAt(world, Date.now() - 3 * DAY);
  await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('kept page', Date.now()));
  assert.equal(await (await world.fire(nav(PAGE)).responded).text(), 'kept page');
});

// ---- a server that stops answering (a paused server, a weak network: navigator.onLine stays true) -------------------------
// a network that never answers, and records what was aborted
function hangingNetwork() {
  const net = {aborted: [], pending: []};
  net.fetchImpl = (request, init) => new Promise((resolve, reject) => {
    net.pending.push({url: request.url, resolve});
    if (init && init.signal) init.signal.addEventListener('abort', () => { net.aborted.push(new URL(request.url).pathname); reject(new DOMException('aborted', 'AbortError')); });
  });
  return net;
}
const KEPT_JS = '/modules/x/a.js';

async function silentWorld(net) {
  const world = boot({fetchImpl: net.fetchImpl, clients: {c: {url: ORIGIN + PAGE}, other: {url: ORIGIN + PAGE + '.print'}}});
  await own(world);
  const cache = await world.caches.open('fmdboff-' + OWNER);
  await cache.put(ORIGIN + KEPT_JS, stamped('kept script', Date.now()));
  // a kept script waits NETWORK_TIMEOUT, then the kept copy answers: the network is now silent
  const first = world.fire(sub(KEPT_JS), {clientId: 'c'});
  await tick();
  world.fireTimers();
  assert.equal(await (await first.responded).text(), 'kept script');
  return world;
}

test('a silent network: the request the kept copy replaced is aborted, and kept scripts answer at once', async () => {
  const net = hangingNetwork();
  const world = await silentWorld(net);
  await tick();
  assert.deepEqual(net.aborted, [KEPT_JS], 'the connection is given back');
  const asked = world.fetched.length;
  const again = world.fire(sub(KEPT_JS), {clientId: 'c'});
  assert.equal(await (await again.responded).text(), 'kept script');
  assert.equal(world.fetched.length, asked, 'no network request, no timer to wait for');
});

test('a silent network: what the worker does not keep fails after a short wait instead of blocking the page', async () => {
  const net = hangingNetwork();
  const world = await silentWorld(net);
  const csrf = world.fire(sub('/modules/CsrfServlet?tag=1'), {clientId: 'c'});
  const missing = world.fire(sub('/modules/x/never-kept.js'), {clientId: 'c'});
  await tick();
  const waits = world.timers.filter((timer) => timer.live).map((timer) => timer.ms);
  assert.deepEqual(waits, [1500, 1500]);
  world.fireTimers();
  await assert.rejects(csrf.responded, /network silent/);
  await assert.rejects(missing.responded, /network silent/);
  assert.deepEqual(net.aborted.slice(1).sort(), ['/modules/CsrfServlet', '/modules/x/never-kept.js']);
});

test('a silent network: a page that is not the registered one is left to the network, as if there were no worker', async () => {
  const net = hangingNetwork();
  const world = await silentWorld(net);
  world.fire(sub('/modules/CsrfServlet?tag=1'), {clientId: 'other'});
  await tick();
  assert.equal(world.timers.filter((timer) => timer.live).length, 0, 'no bound');
});

test('a silent network: the page is still asked of the network first, and an answer ends the silence', async () => {
  const net = hangingNetwork();
  const world = await silentWorld(net);
  await (await world.caches.open('fmdboff-' + OWNER)).put(ORIGIN + PAGE, stamped('kept page', Date.now()));
  const page = world.fire(nav(PAGE));
  await tick();
  assert.equal(world.fetched.at(-1), ORIGIN + PAGE, 'the page went to the network');
  assert.equal(world.timers.filter((timer) => timer.live).map((timer) => timer.ms)[0], 6000);
  net.pending.at(-1).resolve(basic('fresh page'));
  assert.equal(await (await page.responded).text(), 'fresh page');
  const asked = world.fetched.length;
  world.fire(sub(KEPT_JS), {clientId: 'c'});
  await tick();
  assert.equal(world.fetched.length, asked + 1, 'heard again: a kept script goes back to the network first');
});
