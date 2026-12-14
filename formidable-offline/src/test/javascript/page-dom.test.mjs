import test from 'node:test';
import assert from 'node:assert/strict';
import {IDBObjectStore} from 'fake-indexeddb';
import {plain, FORM_ID, OWNER_A, OWNER_B, TAB_KEY, answer, openPage, seedDb, readDb, type, values, submit, respond, itemTexts, SUBMIT, HANG} from './dom.mjs';

const ITEM = {owner: OWNER_A, entries: [['email', 'a@example.invalid'], ['notes', 'kept answer']]};
const WORKING = {owner: OWNER_A, entries: [['email', 'working@example.invalid']]};
const seedA = (w) => seedDb(w, {owner: OWNER_A, working: WORKING, queue: [ITEM]});
const signedInA = () => ({status: 200, json: answer(OWNER_A)});

// ---- the critical case: only a failed request, or an offline device, lets memory stand in for the server ------------
for (const [label, reply] of [['a 429 from the endpoint budget', {status: 429, json: {error: 'rate-limit'}}],
  ['a 404', {status: 404, json: {error: 'off'}}], ['a 500', {status: 500, json: {}}], ['a 403', {status: 403, json: {error: 'forbidden'}}],
  ['a 200 that is not JSON (a captive portal page)', {status: 200, text: '<html>wifi login</html>'}]]) {
  test(`${label}: no owner, nothing restored, nothing listed, even with the last owner's data on the device`, async () => {
    const page = await openPage({fetchAnswer: () => reply, seed: seedA});
    assert.equal(values(page).email, '', 'the working copy is not put in the form');
    assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 0, 'the queue is not listed');
    assert.equal(page.window.document.querySelector('.fmdboff-queue')?.hidden ?? true, true);
    assert.equal(page.worker.length, 0, 'no worker is asked to serve this person');
    assert.equal(page.document.querySelector('.fmdboff-status').textContent, 'OWNER-UNKNOWN');
    assert.equal((await readDb(page.window, 'queue')).length, 1, 'and the data stays on the device, untouched');
  });
}

test('a failed request (the network is down) falls back to the last owner this browser saw', async () => {
  const page = await openPage({fetchAnswer: () => new Error('Failed to fetch'), seed: seedA, tabOwner: OWNER_A});
  assert.equal(values(page).email, 'working@example.invalid');
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 1);
});

test('a device that says it is offline uses the last owner without asking', async () => {
  const page = await openPage({online: false, fetchAnswer: () => assert.fail('no request offline'), seed: seedA});
  assert.equal(page.requests.length, 0);
  assert.equal(values(page).email, 'working@example.invalid');
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 1);
  assert.equal(page.document.querySelectorAll('.fmdboff-discard, .fmdboff-send, .fmdboff-clear').length, 0, 'offline: nothing to load or delete');
});

// ---- a server that never answers (navigator.onLine stays true) ---------------------------------------------------------------
// the owner request's limit and the retry, shortened: the script's 5 s wait takes 30 ms here, and its clock can be moved on
function fastClock(page) {
  const w = page.window;
  const wait = w.setTimeout.bind(w);
  w.setTimeout = (callback, ms, ...rest) => wait(callback, ms === 5000 ? 30 : ms, ...rest);
  const now = w.Date.now.bind(w.Date);
  page.later = 0;
  w.Date.now = () => now() + page.later;
}

test('a server that never answers: after the wait the page is unreachable, works from memory, and keeps what is sent', async () => {
  const page = await openPage({fetchAnswer: () => HANG, seed: seedA, setup: fastClock, tabOwner: OWNER_A});
  await page.settle(150);
  assert.equal(values(page).email, 'working@example.invalid', 'the working copy is back');
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 1);
  assert.equal(page.document.querySelector('.fmdboff-status').textContent, 'OFFLINE');
  assert.ok(page.requests[0].init.signal.aborted, 'the request was abandoned');
  const {xhr, finished} = submit(page);
  await page.settle(200);
  assert.equal(page.xhrs.length, 0, 'nothing was sent to a server that does not answer');
  assert.deepEqual(JSON.parse(xhr.responseText), {success: true, fmdbofflineQueued: true});
  assert.deepEqual(finished, ['load']);
  assert.equal((await readDb(page.window, 'queue')).length, 2);
});

test('an unreachable server is asked again now and then, and the page comes back when it answers', async () => {
  let up = false;
  const page = await openPage({fetchAnswer: () => (up ? signedInA() : HANG), seed: seedA, setup: fastClock, tabOwner: OWNER_A});
  await page.settle(150);
  assert.equal(page.requests.length, 1);
  page.tickConnection();
  await page.settle(100);
  assert.equal(page.requests.length, 1, 'not asked again at once');
  up = true;
  page.later = 16000;
  page.tickConnection();
  await page.settle(300);
  assert.equal(page.requests.length, 2, 'asked again after the retry delay');
  assert.notEqual(page.document.querySelector('.fmdboff-status').textContent, 'OFFLINE');
  assert.ok(page.worker.some((message) => message.type === 'owner'), 'the worker is told the owner again');
  assert.equal(page.document.querySelectorAll('.fmdboff-send').length, 1, 'Load is offered again');
  page.tickConnection();
  await page.settle(100);
  assert.equal(page.requests.length, 2, 'the change is acted on once');
});

// ---- a shared browser: the server is silent and the person at the keyboard may not be the one who left the data --------------
for (const [label, reply, setup] of [['hangs', () => HANG, fastClock], ['fails', () => new Error('Failed to fetch'), undefined]]) {
  test(`a server that ${label}, in a tab that never confirmed the owner: nothing is restored, listed or queued`, async () => {
    const page = await openPage({fetchAnswer: reply, seed: seedA, setup});
    await page.settle(150);
    assert.equal(values(page).email, '', 'the last owner\'s working copy is not put in the form');
    assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 0, 'their waiting answers are not listed');
    assert.equal(page.document.querySelector('.fmdboff-status').textContent, 'UNREACHABLE-TAB', 'the dedicated status is shown');
    type(page, 'email', 'b@example.invalid');
    await page.settle(1200);
    assert.equal((await readDb(page.window, 'working'))[0].entries[0][1], 'working@example.invalid', 'what B types is not saved under the last owner');
    const {finished} = submit(page);
    await page.settle(200);
    assert.equal(page.xhrs.length, 1, 'the submit goes to the server, it is not queued as the last owner\'s');
    assert.deepEqual(finished, []);
    assert.equal((await readDb(page.window, 'queue')).length, 1);
  });
}

test('a tab that confirmed an owner from a server answer remembers it for the tab only (sessionStorage)', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: seedA});
  assert.equal(page.window.sessionStorage.getItem(TAB_KEY), OWNER_A);
});

test('a tab that confirmed a different owner than the stored one restores nothing when the server then goes silent', async () => {
  const page = await openPage({fetchAnswer: () => HANG, seed: seedA, setup: fastClock, tabOwner: OWNER_B});
  await page.settle(150);
  assert.equal(values(page).email, '');
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 0);
});

// ---- coming back online without being told (Firefox on a desktop can switch navigator.onLine and fire nothing) -----------------
test('a connection that comes back without an "online" event is noticed by the periodic check', async () => {
  const page = await openPage({online: false, fetchAnswer: signedInA, seed: seedA});
  assert.equal(page.requests.length, 0);
  assert.equal(page.document.querySelectorAll('.fmdboff-send').length, 0, 'offline: nothing to load');
  assert.ok(page.intervals.length >= 1 && page.intervals[0].ms <= 5000, 'a check every few seconds');
  page.online = true;
  page.tickConnection();
  await page.settle(300);
  assert.equal(page.requests.length, 1, 'who is signed in was asked');
  assert.equal(page.document.querySelectorAll('.fmdboff-send').length, 1, 'Load is offered');
  assert.equal(page.document.querySelectorAll('.fmdboff-discard').length, 1);
});

test('the same change is acted on once, whichever of the event, the focus or the check reports it', async () => {
  const page = await openPage({online: false, fetchAnswer: signedInA, seed: seedA});
  page.online = true;
  page.window.dispatchEvent(new page.window.Event('online'));
  page.window.dispatchEvent(new page.window.Event('focus'));
  page.document.dispatchEvent(new page.window.Event('visibilitychange'));
  page.tickConnection();
  await page.settle(300);
  assert.equal(page.requests.length, 1);
});

test('a connection that drops without an "offline" event is noticed too, and nothing is asked while it is down', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: seedA});
  assert.equal(page.document.querySelectorAll('.fmdboff-send').length, 1);
  const asked = page.requests.length;
  page.online = false;
  page.tickConnection();
  await page.settle(200);
  assert.equal(page.document.querySelectorAll('.fmdboff-send').length, 0, 'offline: nothing to load or delete');
  page.tickConnection();
  await page.settle(100);
  assert.equal(page.requests.length, asked, 'no request while offline');
});

test('a signed-in person gets their own working copy and queue, with Load and Delete', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: seedA});
  assert.equal(values(page).email, 'working@example.invalid');
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 1);
  assert.equal(page.document.querySelectorAll('.fmdboff-send').length, 1);
  assert.equal(page.document.querySelectorAll('.fmdboff-discard').length, 1);
  assert.equal(page.registered[0].options.scope, '/sites/s/home/f.html', 'the worker is registered for this one page');
  assert.deepEqual(plain(page.worker[0].never), ['/cms/login', '/cms/logout']);
});

test('online as a guest with nothing waiting, only the sign-in line shows: no empty box', async () => {
  const page = await openPage({fetchAnswer: () => ({status: 200, json: answer('guest', {signedIn: false})})});
  assert.equal(page.document.querySelector('.fmdboff-status').textContent, 'SIGNIN');
  const box = page.document.querySelector('.fmdboff-queue');
  assert.ok(box, 'the panel is there');
  assert.equal(box.hidden, true, 'the empty queue box is hidden');
  assert.equal(box.childElementCount, 0);
});

test('online as a guest, the waiting answers are listed with a link to sign in, and nothing is put in the form or deleted', async () => {
  const page = await openPage({fetchAnswer: () => ({status: 200, json: answer('guest', {signedIn: false})}), seed: seedA});
  assert.equal(values(page).email, '');
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 1);
  assert.match(page.document.querySelector('.fmdboff-item-actions a').getAttribute('href'), /^\/cms\/login\?redirect=/);
  assert.equal(page.document.querySelectorAll('.fmdboff-discard, .fmdboff-send, .fmdboff-clear').length, 0);
  type(page, 'email', 'guest typing');
  await page.settle(900);
  assert.equal((await readDb(page.window, 'working'))[0].entries[0][1], 'working@example.invalid', 'a guest never overwrites the owner\'s working copy');
});

test('another person signing in deletes the previous owner\'s data (clear on sign-out on)', async () => {
  const page = await openPage({fetchAnswer: () => ({status: 200, json: answer(OWNER_B)}), seed: seedA});
  assert.equal((await readDb(page.window, 'queue')).length, 0);
  assert.equal((await readDb(page.window, 'working')).length, 0);
  assert.equal(values(page).email, '');
});

test('a form that is not enabled for offline does nothing', async () => {
  const page = await openPage({fetchAnswer: () => ({status: 200, json: answer(OWNER_A, {enabled: false, reason: 'guests'})}), seed: seedA});
  assert.equal(page.registered.length, 0);
  assert.equal(values(page).email, '');
});

test('a page whose address ends with a slash registers no worker', async () => {
  const page = await openPage({path: '/sites/s/home/', fetchAnswer: signedInA, seed: seedA});
  assert.equal(page.registered.length, 0);
  assert.equal(page.worker.length, 0);
  assert.equal(values(page).email, 'working@example.invalid', 'the working copy still works');
});

// ---- a browser that cannot store a File in IndexedDB (WebKit in a private or ephemeral profile) -------------------------------
function refuseFiles() {
  const put = IDBObjectStore.prototype.put;
  IDBObjectStore.prototype.put = function (record, key) {
    if (record && Array.isArray(record.entries) && record.entries.some((entry) => typeof entry[1] !== 'string')) {
      throw new DOMException('refused', 'DataCloneError');
    }
    return put.call(this, record, key);
  };
  return () => { IDBObjectStore.prototype.put = put; };
}

test('when the browser refuses to store a file, the answer is queued without it and the person is told', async () => {
  const restore = refuseFiles();
  try {
    const page = await openPage({fetchAnswer: signedInA});
    page.online = false;
    type(page, 'email', 'offline@example.invalid');
    const xhr = new page.window.XMLHttpRequest();
    xhr.open('POST', SUBMIT);
    const body = new page.window.FormData(page.document.querySelector('form'));
    body.append('attachment', new page.window.File(['hello'], 'a.txt'));
    xhr.send(body);
    await page.settle(400);
    const success = page.document.createElement('div');
    success.className = 'fmdb-message fmdb-message-success';
    success.innerHTML = '<div class="fmdb-message-content">island says sent</div>';
    page.document.querySelector('form').parentNode.appendChild(success);
    await page.settle(300);
    const rows = await readDb(page.window, 'queue');
    assert.equal(rows.length, 1, 'the answer is kept');
    assert.ok(plain(rows[0].entries).some((entry) => entry[0] === 'email'));
    assert.ok(!plain(rows[0].entries).some((entry) => entry[0] === 'attachment'), 'without the file');
    assert.equal(success.textContent.includes('FILESNOTKEPT'), true, 'the person is told to attach it again');
  } finally {
    restore();
  }
});

test('a browser that can store files keeps them (the fallback is not taken)', async () => {
  const page = await openPage({fetchAnswer: signedInA});
  page.online = false;
  type(page, 'email', 'offline@example.invalid');
  const xhr = new page.window.XMLHttpRequest();
  xhr.open('POST', SUBMIT);
  const body = new page.window.FormData(page.document.querySelector('form'));
  body.append('attachment', new page.window.File(['hello'], 'a.txt'));
  xhr.send(body);
  await page.settle(400);
  const success = page.document.createElement('div');
  success.className = 'fmdb-message fmdb-message-success';
  success.innerHTML = '<div class="fmdb-message-content">island says sent</div>';
  page.document.querySelector('form').parentNode.appendChild(success);
  await page.settle(300);
  const rows = await readDb(page.window, 'queue');
  assert.equal(rows.length, 1);
  assert.equal(rows[0].entries.some((entry) => entry[0] === 'attachment'), true);
  assert.equal(success.textContent.includes('FILESNOTKEPT'), false);
});

// ---- the XHR wrapper and what the drafts module hears -----------------------------------------------------------------
test('offline, a submission is queued, answered as accepted with the mark, and no request leaves', async () => {
  const page = await openPage({fetchAnswer: signedInA});
  page.online = false;
  type(page, 'email', 'offline@example.invalid');
  type(page, 'notes', 'typed offline');
  type(page, 'pin', '1234');
  type(page, 'secret', 'hunter2');
  const {xhr, finished} = submit(page);
  await page.settle(200);
  assert.equal(page.xhrs.length, 0, 'nothing was sent');
  assert.equal(xhr.status, 200);
  assert.deepEqual(JSON.parse(xhr.responseText), {success: true, fmdbofflineQueued: true});
  assert.deepEqual(finished, ['load']);
  const queue = await readDb(page.window, 'queue');
  assert.equal(queue.length, 1);
  const names = queue[0].entries.map((entry) => entry[0]);
  assert.deepEqual(plain(names).sort(), ['email', 'notes'], 'no password, no sensitive field, no hidden input');
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 1);
});

test('the queued submission is not announced and the reset that follows it is not heard; a later reset is', async () => {
  const page = await openPage({fetchAnswer: signedInA});
  page.online = false;
  type(page, 'email', 'x@example.invalid');
  const form = page.document.querySelector('form');
  const heard = [];
  for (const name of ['formidable:submitted', 'formidable:reset']) page.document.addEventListener(name, () => heard.push(name));
  submit(page);
  await page.settle(100);
  const detail = {response: {success: true, fmdbofflineQueued: true}};
  form.dispatchEvent(new page.window.CustomEvent('formidable:submitted', {bubbles: true, detail}));
  form.dispatchEvent(new page.window.CustomEvent('formidable:reset', {bubbles: true, detail: {formId: FORM_ID}}));
  assert.deepEqual(heard, [], 'neither the marked submission nor the island\'s reset reaches a listener such as drafts');
  const real = {response: {success: true}};
  form.dispatchEvent(new page.window.CustomEvent('formidable:submitted', {bubbles: true, detail: real}));
  assert.deepEqual(heard, ['formidable:submitted'], 'a real submission is heard');
  const originalNow = page.window.Date.now;
  page.window.Date.now = () => originalNow() + 5000;
  form.dispatchEvent(new page.window.CustomEvent('formidable:reset', {bubbles: true, detail: {formId: FORM_ID}}));
  assert.deepEqual(heard, ['formidable:submitted', 'formidable:reset'], 'once the guard is over, a reset is the person starting again');
});

test('a form that is online sends its request itself, untouched', async () => {
  const page = await openPage({fetchAnswer: signedInA});
  type(page, 'email', 'online@example.invalid');
  submit(page);
  assert.equal(page.xhrs.length, 1);
  assert.equal(page.xhrs[0].body.get('email'), 'online@example.invalid');
});

test('only the engine submit address of this form is intercepted', async () => {
  const page = await openPage({fetchAnswer: signedInA});
  page.online = false;
  const xhr = new page.window.XMLHttpRequest();
  xhr.open('POST', '/modules/formidable-engine/form-submit?fid=another-form');
  xhr.send(new page.window.FormData(page.document.querySelector('form')));
  assert.equal(page.xhrs.length, 1);
  assert.equal((await readDb(page.window, 'queue')).length, 0);
});

test('the island is told the submission failed when the answer cannot be kept', async () => {
  const page = await openPage({fetchAnswer: signedInA, settings: {maxQueued: 1}, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  page.online = false;
  type(page, 'email', 'second@example.invalid');
  const {finished} = submit(page);
  await page.settle(200);
  assert.deepEqual(finished, ['error']);
  assert.equal((await readDb(page.window, 'queue')).length, 1);
});

// ---- the working copy never holds a password --------------------------------------------------------------------------
test('the working copy keeps no password, no sensitive field and no hidden input', async () => {
  const page = await openPage({fetchAnswer: signedInA});
  type(page, 'email', 'me@example.invalid');
  type(page, 'secret', 'hunter2');
  type(page, 'pin', '1234');
  await page.settle(1000);
  const rows = await readDb(page.window, 'working');
  assert.equal(rows.length, 1);
  const names = plain(rows[0].entries.map((entry) => entry[0]));
  assert.ok(names.includes('email'));
  for (const never of ['secret', 'pin', 'trace']) assert.ok(!names.includes(never), never);
  assert.ok(!JSON.stringify(rows).includes('hunter2'));
});

// ---- loading an answer: the script never submits ---------------------------------------------------------------------
test('Load puts the answer in the form for the person who saved it, and sends nothing', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  assert.equal(values(page).email, 'a@example.invalid');
  assert.equal(values(page).notes, 'kept answer');
  assert.equal(page.xhrs.length, 0, 'no submission was made by the script');
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'LOADED');
  assert.deepEqual(plain(itemTexts(page)), ['INFORM']);
  assert.ok(page.requests.length >= 2, 'who is signed in was asked again right before');
});

test('Load brings the form back when the island hid it after a queued answer, and hides it again after the real success', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  const form = page.document.querySelector('form');
  form.className = 'fmdb-form _form_1x _hidden_1x';
  const box = page.document.createElement('div');
  box.className = 'fmdb-message fmdb-message-success';
  form.parentNode.appendChild(box);
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  assert.ok(!/hidden/.test(form.className), 'the form is on screen: ' + form.className);
  assert.equal(box.hidden, true, 'the stale success message is out of the way');
  submit(page);
  respond(page, 200, '{"success":true}');
  await page.settle(200);
  assert.ok(/_hidden_1x/.test(form.className), 'the island\'s own success state is back');
  assert.equal(box.hidden, false);
});

test('Load refuses when the person signed in now is not the one who saved the answer', async () => {
  let calls = 0;
  const page = await openPage({fetchAnswer: () => (++calls === 1 ? signedInA() : {status: 200, json: answer(OWNER_B)}), seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  assert.equal(values(page).email, '');
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'WRONG-OWNER');
});

test('Load refuses when the session ended or the endpoint cannot say who is signed in', async () => {
  for (const second of [{status: 200, json: answer('guest', {signedIn: false})}, {status: 429, json: {}}, new Error('down')]) {
    let calls = 0;
    const page = await openPage({fetchAnswer: () => (++calls === 1 ? signedInA() : second), seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
    page.document.querySelector('.fmdboff-send').click();
    await page.settle(300);
    assert.equal(values(page).email, '');
    assert.match(page.document.querySelector('.fmdboff-live').textContent, /WRONG-OWNER|OWNER-UNKNOWN/);
  }
});

test('an answer that may have been partly sent asks for a confirmation before it is loaded', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [{...ITEM, state: 'partial'}]})});
  assert.deepEqual(plain(itemTexts(page)), ['PARTIAL']);
  page.confirmAnswer = false;
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(200);
  assert.deepEqual(page.confirms, ['confirm partial?']);
  assert.equal(values(page).email, '');
  page.confirmAnswer = true;
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  assert.equal(values(page).email, 'a@example.invalid');
});

test('on a stepped form, Load takes the form to its last step with the island\'s own Next', async () => {
  const stepped = `<div data-fmdb-step><input type="text" name="email"></div><div data-fmdb-step style="display: none"><textarea name="notes"></textarea></div>
    <button type="button" class="fmdb-next-btn">Next</button>`;
  const page = await openPage({fetchAnswer: signedInA, formHtml: stepped, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]}),
    setup: (p) => { p.afterOpen = true; }});
  const steps = [...page.document.querySelectorAll('[data-fmdb-step]')];
  let clicks = 0;
  page.document.querySelector('.fmdb-next-btn').addEventListener('click', () => {
    clicks += 1;
    steps[0].style.display = 'none';
    steps[1].style.display = '';
    page.document.querySelector('.fmdb-next-btn').remove();
  });
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(900);
  assert.equal(clicks, 1);
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'LOADED-STEPS');
  assert.equal(page.xhrs.length, 0);
});

// ---- what the person's own submission settles ---------------------------------------------------------------------------
async function loaded(reply) {
  const page = await openPage({fetchAnswer: reply || signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  return page;
}

test('a real success removes the loaded answer from the queue', async () => {
  const page = await loaded();
  submit(page);
  respond(page, 200, '{"success":true}');
  await page.settle(200);
  assert.equal((await readDb(page.window, 'queue')).length, 0);
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'SENT');
});

test('a refusal keeps the answer with the engine\'s message', async () => {
  const page = await loaded();
  submit(page);
  respond(page, 400, '{"success":false,"messages":["Too long"]}');
  await page.settle(200);
  const queue = await readDb(page.window, 'queue');
  assert.equal(queue[0].state, 'refused');
  assert.equal(queue[0].message, 'Too long');
});

test('an ended session keeps the answer and asks to sign in', async () => {
  let calls = 0;
  const page = await loaded(() => (++calls <= 2 ? signedInA() : {status: 200, json: answer('guest', {signedIn: false})}));
  submit(page);
  respond(page, 401, '');
  await page.settle(300);
  assert.equal((await readDb(page.window, 'queue'))[0].state, 'signin');
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'SIGNIN-TO-SEND');
});

test('a 403 while the person is still signed in is a refusal, not a sign-in loop', async () => {
  const page = await loaded();
  submit(page);
  respond(page, 403, '<html>forbidden</html>');
  await page.settle(300);
  assert.equal((await readDb(page.window, 'queue'))[0].state, 'refused');
});

test('a failure after the server started its actions, or a lost answer, is partly sent', async () => {
  const first = await loaded();
  submit(first);
  respond(first, 500, '{"success":false,"actionsCompleted":1,"actionsTotal":3}');
  await first.settle(200);
  assert.equal((await readDb(first.window, 'queue'))[0].state, 'partial');
  assert.equal(first.document.querySelector('.fmdboff-live').textContent, 'PARTIALMSG');
  const second = await loaded();
  submit(second);
  respond(second, 0, '', true);
  await second.settle(200);
  assert.equal((await readDb(second.window, 'queue'))[0].state, 'partial');
  const third = await loaded();
  submit(third);
  respond(third, 0, '', false);
  await third.settle(200);
  assert.equal((await readDb(third.window, 'queue'))[0].state, 'waiting', 'nothing left the device: nothing can have run');
});

test('a real success is not mistaken for a queued one: an unrelated submission settles nothing', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  submit(page);
  respond(page, 200, '{"success":true}');
  await page.settle(100);
  assert.equal((await readDb(page.window, 'queue')).length, 1, 'no answer was loaded: none is removed');
});

// ---- the cross-tab lock -----------------------------------------------------------------------------------------------------
test('an answer held by another tab cannot be loaded here', async () => {
  const held = new Set();
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]}), setup: (p) => {
    p.window.navigator.locks = null;
  }});
  Object.defineProperty(page.window.navigator, 'locks', {configurable: true, value: {request: (name, options, callback) => {
    if (held.has(name)) return callback(null);
    held.add(name);
    return callback({name});
  }}});
  held.add(`fmdboff-item-${(await readDb(page.window, 'queue'))[0].id}`);
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  assert.equal(values(page).email, '');
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'LOCKED');
});

// ---- two tabs: a row drawn in this tab may be gone or changed by the time Load is clicked -------------------------------------
test('Load refuses an answer another tab deleted after this tab drew the list', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  const id = (await readDb(page.window, 'queue'))[0].id;
  await new Promise((resolve) => {
    const open = page.window.indexedDB.open('fmdboff', 1);
    open.onsuccess = () => { const tx = open.result.transaction('queue', 'readwrite'); tx.objectStore('queue').delete(id); tx.oncomplete = () => { open.result.close(); resolve(); }; };
  });
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  assert.equal(values(page).notes, '', 'the deleted answer is not put back in the form');
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'LOCKED');
});

test('Load refuses an answer another tab changed (sent, refused) after this tab drew the list', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  const id = (await readDb(page.window, 'queue'))[0].id;
  await new Promise((resolve) => {
    const open = page.window.indexedDB.open('fmdboff', 1);
    open.onsuccess = () => {
      const tx = open.result.transaction('queue', 'readwrite');
      tx.objectStore('queue').put({...ITEM, id, formId: FORM_ID, createdAt: Date.now(), state: 'partial', message: ''});
      tx.oncomplete = () => { open.result.close(); resolve(); };
    };
  });
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  assert.equal(values(page).notes, '');
  assert.equal(page.document.querySelector('.fmdboff-live').textContent, 'LOCKED');
  assert.equal(page.confirms.length, 0, 'asked nothing about a state that is no longer the one shown');
});

test('the lock of a loaded answer is released after the delete commits, not before', async () => {
  const events = [];
  const deleteOf = IDBObjectStore.prototype.delete;
  IDBObjectStore.prototype.delete = function (key) {
    events.push('delete');
    return deleteOf.call(this, key);
  };
  try {
    const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
    Object.defineProperty(page.window.navigator, 'locks', {configurable: true, value: {request: (name, options, callback) => {
      const held = callback({name});
      held.then(() => events.push('released'));
      return held;
    }}});
    page.document.querySelector('.fmdboff-send').click();
    await page.settle(300);
    events.length = 0;
    submit(page);
    respond(page, 200, '{"success":true}');
    await page.settle(300);
    assert.deepEqual(events, ['delete', 'released']);
    assert.equal((await readDb(page.window, 'queue')).length, 0);
  } finally {
    IDBObjectStore.prototype.delete = deleteOf;
  }
});

// a BroadcastChannel that reaches the other channels of the same name
function withChannels(page) {
  page.channels = [];
  page.posted = [];
  page.window.BroadcastChannel = class {
    constructor(name) { this.name = name; this.onmessage = null; page.channels.push(this); }
    postMessage(data) { page.posted.push({name: this.name, data}); }
    close() {}
  };
}

test('a delete, a delete-all and a real send tell the other tabs to draw the list again', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM, {...ITEM}, {...ITEM}]}), setup: withChannels});
  assert.equal(page.channels[0].name, 'fmdboff');
  page.document.querySelector('.fmdboff-discard').click();
  await page.settle(200);
  assert.equal(page.posted.length, 1, 'delete');
  page.document.querySelector('.fmdboff-send').click();
  await page.settle(300);
  submit(page);
  respond(page, 200, '{"success":true}');
  await page.settle(300);
  assert.equal(page.posted.length, 2, 'send');
  page.document.querySelector('.fmdboff-clear').click();
  await page.settle(300);
  assert.equal(page.posted.length, 3, 'delete-all');
});

test('a message from another tab draws the list again', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]}), setup: withChannels});
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 1);
  await new Promise((resolve) => {
    const open = page.window.indexedDB.open('fmdboff', 1);
    open.onsuccess = () => {
      const tx = open.result.transaction('queue', 'readwrite');
      tx.objectStore('queue').put({...ITEM, formId: FORM_ID, createdAt: Date.now(), state: 'waiting', message: ''});
      tx.oncomplete = () => { open.result.close(); resolve(); };
    };
  });
  page.channels[0].onmessage({data: {}});
  await page.settle(200);
  assert.equal(page.document.querySelectorAll('.fmdboff-item').length, 2);
});

test('a browser with no BroadcastChannel still works', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: (w) => seedDb(w, {owner: OWNER_A, queue: [ITEM]})});
  page.document.querySelector('.fmdboff-discard').click();
  await page.settle(200);
  assert.equal((await readDb(page.window, 'queue')).length, 0);
});

// ---- sign-out -------------------------------------------------------------------------------------------------------------------
test('signing out through a link of the page purges the device after a confirmation', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: seedA});
  const link = page.document.createElement('a');
  link.href = '/cms/logout?redirect=/';
  page.document.body.appendChild(link);
  link.click();
  await page.settle(500);
  assert.match(page.confirms[0], /1 will be deleted/);
  assert.equal((await readDb(page.window, 'queue')).length, 0);
  assert.equal((await readDb(page.window, 'meta')).length, 0);
  assert.equal(page.logs.navigations.length, 1, 'then the person reaches the sign-out address');
});

test('sign-out asks the worker to purge without waiting for the IndexedDB cleanup', async () => {
  const deleteOf = IDBObjectStore.prototype.delete;
  let purgedWhenDeleting = null;
  let page = null;
  IDBObjectStore.prototype.delete = function (key) {
    if (purgedWhenDeleting === null && page) purgedWhenDeleting = page.worker.some((message) => message.type === 'purge');
    return deleteOf.call(this, key);
  };
  try {
    page = await openPage({fetchAnswer: signedInA, seed: seedA});
    const link = page.document.createElement('a');
    link.href = '/cms/logout';
    page.document.body.appendChild(link);
    link.click();
    await page.settle(500);
    assert.equal(purgedWhenDeleting, true, 'the purge message went out before the first delete of the cleanup');
    assert.equal((await readDb(page.window, 'queue')).length, 0);
  } finally {
    IDBObjectStore.prototype.delete = deleteOf;
  }
});

test('a sign-out with no owner known to the page still purges what the device holds for the stored owner', async () => {
  const page = await openPage({fetchAnswer: () => ({status: 429, json: {error: 'rate-limit'}}), seed: seedA});
  assert.equal(page.document.querySelector('.fmdboff-status').textContent, 'OWNER-UNKNOWN');
  const link = page.document.createElement('a');
  link.href = '/cms/logout';
  page.document.body.appendChild(link);
  link.click();
  await page.settle(600);
  assert.equal((await readDb(page.window, 'queue')).length, 0, 'the stored owner\'s answers are deleted');
  assert.equal((await readDb(page.window, 'working')).length, 0);
  assert.equal((await readDb(page.window, 'meta')).length, 0);
  assert.ok(page.worker.some((message) => message.type === 'purge'), 'the cached pages are purged');
  assert.equal(page.logs.navigations.length, 1);
});

test('a worker that never answers cannot keep the person from signing out', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: seedA, setup: (p) => { p.readyNever = true; }});
  const link = page.document.createElement('a');
  link.href = '/cms/logout';
  page.document.body.appendChild(link);
  link.click();
  await page.settle(3600);
  assert.equal(page.logs.navigations.length, 1, 'the sign-out went through although "ready" never settled');
  assert.equal((await readDb(page.window, 'queue')).length, 0, 'what could be deleted was');
});

test('declining the confirmation keeps everything and does not sign out', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: seedA});
  page.confirmAnswer = false;
  const link = page.document.createElement('a');
  link.href = '/cms/logout';
  page.document.body.appendChild(link);
  link.click();
  await page.settle(400);
  assert.equal((await readDb(page.window, 'queue')).length, 1);
  assert.equal(page.logs.navigations.length, 0);
});

test('a link that is not the sign-out address is left alone', async () => {
  const page = await openPage({fetchAnswer: signedInA, seed: seedA});
  const link = page.document.createElement('a');
  link.href = '/cms/logout-not';
  page.document.body.appendChild(link);
  link.click();
  await page.settle(200);
  assert.equal(page.confirms.length, 0);
});

test('the SUBMIT address is the engine\'s', () => {
  assert.match(SUBMIT, /form-submit\?fid=/);
});
