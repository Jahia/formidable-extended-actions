// A page for the page script: jsdom, a fake IndexedDB, a fake worker, and a fake XMLHttpRequest the test completes by hand.
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {JSDOM, VirtualConsole} from 'jsdom';
import {IDBFactory, IDBKeyRange} from 'fake-indexeddb';

export const FORM_ID = 'df5fad09-9c7e-4edd-b5e3-4b33c31af8fe';
export const OWNER_A = 'a'.repeat(64);
export const OWNER_B = 'b'.repeat(64);
export const TAB_KEY = 'fmdboff-tab-owner';
const SOURCE = readFileSync(fileURLToPath(new URL('../../main/resources/javascript/formidable-offline.js', import.meta.url)), 'utf8');

export const MESSAGES = {
  ready: 'READY', offline: 'OFFLINE', unsupported: 'UNSUPPORTED', signInNeeded: 'SIGNIN', notReady: 'NOTREADY', waitingOne: '1 waiting',
  waitingMany: '{count} waiting', saved: 'Saved {date} {fields} {files}', stateWaiting: 'WAITING', stateRefused: 'REFUSED {message}',
  stateSignIn: 'SIGNIN-STATE', stateInForm: 'INFORM', send: 'Load', discard: 'Delete', confirmDiscard: 'discard?', clearAll: 'Clear all',
  confirmClear: 'clear?', cleared: 'cleared', queued: 'QUEUED', sentOk: 'SENT', signInToSend: 'SIGNIN-TO-SEND', signIn: 'Sign in',
  refused: 'REFUSEDMSG', unreachable: 'UNREACHABLE', tooLarge: 'big {mb}', queueFull: 'full {max}', storageFailed: 'storage', filesNotKept: 'FILESNOTKEPT',
  sensitiveNote: 'note', retention: '{days} days', restored: 'restored {date}', signOutConfirm: '{count} will be deleted', loadedInForm: 'replace?',
  loadedReview: 'LOADED', loadedReviewSteps: 'LOADED-STEPS', wrongOwner: 'WRONG-OWNER', ownerUnknown: 'OWNER-UNKNOWN', unreachableTab: 'UNREACHABLE-TAB',
  statePartial: 'PARTIAL', confirmPartial: 'confirm partial?', partial: 'PARTIALMSG', lockedElsewhere: 'LOCKED'
};

export function config(extra = {}) {
  return {formId: FORM_ID, endpoint: '/modules/formidable-offline/api', worker: '/modules/formidable-offline/sw.js', loginUrl: '/cms/login',
    loginPath: '/cms/login', logoutPath: '/cms/logout', keepFiles: true, clearOnSignOut: true, sensitive: ['pin'], retentionDays: 14,
    maxQueued: 20, maxAnswerBytes: 52428800, maxCacheBytes: 52428800, lang: 'en', messages: MESSAGES, ...extra};
}

const FORM = `<input type="text" name="email"><input type="password" name="secret"><input type="text" name="pin">
  <input type="hidden" name="trace" value="t1"><textarea name="notes"></textarea><button type="submit">Go</button>`;

// fetchAnswer's reply for a server that never answers
export const HANG = 'hang';

export function answer(owner, extra = {}) {
  return {signedIn: true, owner, enabled: true, reason: 'ok', ...extra};
}

// fetch(endpoint) answers: a function (call count) returning {status, json?, text?} or throwing
export async function openPage({path = '/sites/s/home/f.html', fetchAnswer, online = true, seed, settings = {}, formHtml = FORM, setup, tabOwner} = {}) {
  const logs = {navigations: [], errors: []};
  const virtualConsole = new VirtualConsole();
  virtualConsole.on('jsdomError', (error) => {
    if (/navigation/i.test(error.message)) logs.navigations.push(error.message); else logs.errors.push(error.message);
  });
  const dom = new JSDOM(`<!doctype html><html><body><div id="root"><form name="${FORM_ID}" novalidate>${formHtml}</form>
    <script type="application/json" data-fmdboff="${FORM_ID}">${JSON.stringify(config(settings))}</script></div></body></html>`,
  {url: 'https://site.example' + path, runScripts: 'outside-only', pretendToBeVisual: true, virtualConsole});
  const w = dom.window;
  await new Promise((resolve) => (w.document.readyState === 'complete' ? resolve() : w.addEventListener('load', resolve)));
  const page = {window: w, document: w.document, logs, online, requests: [], xhrs: [], registered: [], worker: [], intervals: [], confirms: [], now: Date.now()};
  if (setup) setup(page);
  Object.defineProperty(w, 'isSecureContext', {value: true});
  Object.defineProperty(w.navigator, 'onLine', {get: () => page.online, configurable: true});
  w.indexedDB = new IDBFactory();
  w.IDBKeyRange = IDBKeyRange;
  w.caches = {};
  w.confirm = (text) => { page.confirms.push(text); return page.confirmAnswer !== false; };
  // a worker that answers every message with ok, and never finishes "ready" when told so
  const registration = {active: {postMessage: (message, ports) => { page.worker.push(message); ports[0].postMessage({type: message.type, ok: true}); }}};
  w.MessageChannel = class {
    constructor() {
      const one = {onmessage: null};
      const two = {postMessage: (data) => one.onmessage && one.onmessage({data})};
      this.port1 = one;
      this.port2 = two;
    }
  };
  Object.defineProperty(w.navigator, 'serviceWorker', {configurable: true, value: {
    register: (address, options) => { page.registered.push({address, options}); return Promise.resolve(registration); },
    ready: page.readyNever ? new Promise(() => {}) : Promise.resolve(registration)
  }});
  w.fetch = (address, init) => {
    page.requests.push({address, init});
    try {
      const reply = fetchAnswer(page.requests.length);
      if (reply instanceof Error) return Promise.reject(reply);
      // a server that never answers: only an abort ends the request
      if (reply === HANG) return new Promise((resolve, reject) => init?.signal?.addEventListener('abort', () => reject(new w.DOMException('aborted', 'AbortError'))));
      return Promise.resolve({status: reply.status, ok: reply.status >= 200 && reply.status < 300,
        json: () => (reply.text !== undefined ? Promise.reject(new SyntaxError('not json')) : Promise.resolve(reply.json))});
    } catch (error) {
      return Promise.reject(error);
    }
  };
  // a fake network for the island's own request: the test completes it
  const proto = w.XMLHttpRequest.prototype;
  proto.open = function () {};
  proto.send = function (body) { page.xhrs.push({xhr: this, body}); };
  // the script's connection check: kept by the test (call page.tickConnection()), never left to hold the process open
  w.setInterval = (callback, ms) => { page.intervals.push({callback, ms}); return page.intervals.length; };
  page.tickConnection = () => page.intervals.forEach((timer) => timer.callback());
  // what the tab itself confirmed from a server answer (sessionStorage is per tab)
  if (tabOwner) w.sessionStorage.setItem(TAB_KEY, tabOwner);
  if (seed) await seed(w);
  w.eval(SOURCE);
  page.settle = (ms = 80) => new Promise((resolve) => setTimeout(resolve, ms));
  await page.settle(150);
  return page;
}

// the database as the script creates it, filled by a test
export function seedDb(w, {owner, working, queue = []}) {
  return new Promise((resolve, reject) => {
    const open = w.indexedDB.open('fmdboff', 1);
    open.onupgradeneeded = () => {
      const db = open.result;
      db.createObjectStore('working', {keyPath: 'key'});
      db.createObjectStore('queue', {keyPath: 'id', autoIncrement: true}).createIndex('owner', 'owner', {unique: false});
      db.createObjectStore('meta', {keyPath: 'key'});
    };
    open.onsuccess = () => {
      const db = open.result;
      const tx = db.transaction(['working', 'queue', 'meta'], 'readwrite');
      if (owner) tx.objectStore('meta').put({key: 'owner', owner, at: Date.now()});
      if (working) tx.objectStore('working').put({key: `${working.owner}|${FORM_ID}`, owner: working.owner, formId: FORM_ID, entries: working.entries, savedAt: Date.now()});
      queue.forEach((row) => tx.objectStore('queue').put({formId: FORM_ID, createdAt: Date.now(), state: 'waiting', message: '', ...row}));
      tx.oncomplete = () => { db.close(); resolve(); };
      tx.onerror = () => reject(tx.error);
    };
    open.onerror = () => reject(open.error);
  });
}

export function readDb(w, store) {
  return new Promise((resolve, reject) => {
    const open = w.indexedDB.open('fmdboff', 1);
    open.onsuccess = () => {
      const db = open.result;
      const request = db.transaction(store).objectStore(store).getAll();
      request.onsuccess = () => { db.close(); resolve(request.result); };
      request.onerror = () => reject(request.error);
    };
    open.onerror = () => reject(open.error);
  });
}

export function type(page, name, value) {
  const control = page.document.querySelector(`[name="${name}"]`);
  control.value = value;
  control.dispatchEvent(new page.window.Event('input', {bubbles: true}));
}

export function values(page) {
  const out = {};
  for (const control of page.document.querySelectorAll('form [name]')) out[control.name] = control.value;
  return out;
}

export const SUBMIT = `/modules/formidable-engine/form-submit?fid=${FORM_ID}&lang=en`;

// what the island does on submit: a multipart POST of the form's entries to the engine
export function submit(page) {
  const form = page.document.querySelector('form');
  const xhr = new page.window.XMLHttpRequest();
  xhr.open('POST', SUBMIT);
  const finished = [];
  xhr.addEventListener('load', () => finished.push('load'));
  xhr.addEventListener('error', () => finished.push('error'));
  xhr.send(new page.window.FormData(form));
  return {xhr, finished};
}

// the server's answer to a request the script let through
export function respond(page, status, text, sent = true) {
  const entry = page.xhrs[page.xhrs.length - 1];
  const xhr = entry.xhr;
  if (sent) xhr.upload.dispatchEvent(new page.window.ProgressEvent('load'));
  for (const [key, value] of [['status', status], ['responseText', text], ['readyState', 4]]) {
    Object.defineProperty(xhr, key, {configurable: true, value});
  }
  xhr.dispatchEvent(new page.window.ProgressEvent('loadend'));
}

export function itemTexts(page) {
  return [...page.document.querySelectorAll('.fmdboff-item-state')].map((node) => node.textContent);
}

// objects built in the page's realm have another Array prototype: compare plain copies
export const plain = (value) => JSON.parse(JSON.stringify(value));
