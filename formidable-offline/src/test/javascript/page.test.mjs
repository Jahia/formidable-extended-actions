import test from 'node:test';
import assert from 'node:assert/strict';
import {loadScript, plain} from './load.mjs';

// no document: the script exports its pure helpers and stops
const page = loadScript('formidable-offline.js');
const ORIGIN = 'https://site.example';
const ID = 'df5fad09-9c7e-4edd-b5e3-4b33c31af8fe';

test('format fills the placeholders and blanks the missing ones', () => {
  assert.equal(page.format('{count} answers on {date}', {count: 3, date: 'Monday'}), '3 answers on Monday');
  assert.equal(page.format('a {x} b', {}), 'a  b');
  assert.equal(page.format(undefined, {}), '');
  assert.equal(page.format('no placeholder', {a: 1}), 'no placeholder');
});

test('an answer expires after the retention', () => {
  const now = 1_000_000_000_000;
  const day = 86_400_000;
  assert.equal(page.isExpired(now - 13 * day, now, 14), false);
  assert.equal(page.isExpired(now - 15 * day, now, 14), true);
  assert.equal(page.isExpired(undefined, now, 14), true);
  assert.equal(page.isExpired('x', now, 14), true);
});

test('only the engine submit address of this very form is the submit address', () => {
  const base = ORIGIN + '/sites/s/home/f.html';
  assert.equal(page.isSubmitUrl('/modules/formidable-engine/form-submit?fid=' + ID + '&lang=en', ID, base), true);
  assert.equal(page.isSubmitUrl(ORIGIN + '/ctx/modules/formidable-engine/form-submit?fid=' + ID, ID, base), true);
  assert.equal(page.isSubmitUrl('/modules/formidable-engine/form-submit?fid=other', ID, base), false);
  assert.equal(page.isSubmitUrl('/modules/formidable-engine/form-submit', ID, base), false);
  assert.equal(page.isSubmitUrl('/modules/formidable-drafts/api?fid=' + ID, ID, base), false);
  assert.equal(page.isSubmitUrl('http://[bad', ID, base), false);
});

test('the context path comes from the worker address', () => {
  assert.equal(page.contextOf('/modules/formidable-offline/sw.js', ORIGIN), '');
  assert.equal(page.contextOf('/ctx/modules/formidable-offline/sw.js', ORIGIN), '/ctx');
  assert.equal(page.contextOf(ORIGIN + '/a/b/modules/formidable-offline/sw.js', ORIGIN), '/a/b');
  assert.equal(page.contextOf('http://[bad', ORIGIN), '');
});

const rules = {sensitive: ['pin'], skipNames: ['token'], keepFiles: true};
const file = (name, size) => ({name, size});

test('a sensitive or hidden field is never kept, whatever its value', () => {
  assert.equal(page.isKept('pin', '1234', rules), false);
  assert.equal(page.isKept('token', 'abc', rules), false);
  assert.equal(page.isKept('email', 'a@b.c', rules), true);
});

test('a file is kept only when the form keeps files and the field is not empty', () => {
  assert.equal(page.isKept('attachment', file('a.txt', 10), rules), true);
  assert.equal(page.isKept('attachment', file('', 0), rules), false);
  assert.equal(page.isKept('attachment', file('empty.txt', 0), rules), true);
  assert.equal(page.isKept('attachment', file('a.txt', 10), {...rules, keepFiles: false}), false);
  assert.equal(page.isKept('pin', file('a.txt', 10), rules), false);
});

test('keptEntries filters pairs and keeps their order', () => {
  const pairs = [['email', 'a'], ['pin', '1'], ['attachment', file('a.txt', 3)], ['token', 'x'], ['notes', 'n']];
  assert.deepEqual(page.keptEntries(pairs, rules).map((p) => p[0]), ['email', 'attachment', 'notes']);
  assert.deepEqual(page.keptEntries([], rules), []);
});

test('the size of an answer counts text twice (UTF-16) and files by their bytes', () => {
  assert.equal(page.answerBytes([['ab', 'cd']]), 8);
  assert.equal(page.answerBytes([['a', file('x', 1000)]]), 1002);
  assert.equal(page.answerBytes([]), 0);
});

test('resourceUrls lists the page then same-origin resources once, never a request made by script', () => {
  const entries = [
    {name: ORIGIN + '/modules/x/a.js', initiatorType: 'script'},
    {name: ORIGIN + '/modules/x/a.js', initiatorType: 'link'},
    {name: ORIGIN + '/modules/x/a.css', initiatorType: 'link'},
    {name: 'https://cdn.example/lib.js', initiatorType: 'script'},
    {name: ORIGIN + '/modules/graphql', initiatorType: 'fetch'},
    {name: ORIGIN + '/modules/formidable-engine/form-submit?fid=1', initiatorType: 'xmlhttprequest'},
    {name: ORIGIN + '/files/img.png', initiatorType: 'img'}
  ];
  assert.deepEqual(plain(page.resourceUrls(ORIGIN + '/p.html', entries, ORIGIN)),
    [ORIGIN + '/p.html', ORIGIN + '/modules/x/a.js', ORIGIN + '/modules/x/a.css', ORIGIN + '/files/img.png']);
});

test('a 2xx answer is an acceptance only when it is the engine JSON', () => {
  assert.equal(page.classify(200, '{"success":true}', false).kind, 'ok');
  assert.equal(page.classify(200, '<html>Welcome to the hotel wifi</html>', false).kind, 'unreachable');
  assert.equal(page.classify(200, '[]', false).kind, 'unreachable');
  assert.equal(page.classify(200, '{"success":false}', false).kind, 'unreachable');
});

test('an expired session is told apart from a refusal', () => {
  assert.equal(page.classify(401, '', false).kind, 'auth');
  assert.equal(page.classify(403, '{"success":false}', false).kind, 'auth');
  assert.equal(page.classify(200, '<html>login</html>', true).kind, 'auth');
});

test('a refusal carries the first message or the error code', () => {
  assert.deepEqual(plain(page.classify(400, '{"success":false,"errorCode":"FMDB-010"}', false)), {kind: 'refused', message: 'FMDB-010'});
  assert.deepEqual(plain(page.classify(400, '{"messages":["Too long"],"errorCode":"X"}', false)), {kind: 'refused', message: 'Too long'});
  assert.deepEqual(plain(page.classify(422, 'not json', false)), {kind: 'refused', message: ''});
  assert.equal(page.classify(413, '{}', false).kind, 'refused');
});

test('a server error or no answer keeps the answer waiting', () => {
  for (const status of [0, 500, 502, 503, 504, 404]) assert.equal(page.classify(status, '', false).kind, 'unreachable', String(status));
});

test('another owner is a change, no stored owner is not', () => {
  assert.equal(page.ownerChange(null, 'a'), 'same');
  assert.equal(page.ownerChange('a', 'a'), 'same');
  assert.equal(page.ownerChange('a', 'b'), 'changed');
});

test('a 403 with the engine\'s own error code is a refusal; any other 403 is an ended session', () => {
  assert.deepEqual(plain(page.classify(403, '{"success":false,"errorCode":"FMDB-012"}', false)), {kind: 'refused', message: 'FMDB-012'});
  assert.equal(page.classify(403, '<html>Forbidden</html>', false).kind, 'auth');
  assert.equal(page.classify(403, '', false).kind, 'auth');
});

test('a server failure that reports completed actions is partly sent, one that reports none is not', () => {
  assert.equal(page.classify(500, '{"success":false,"actionsCompleted":2,"actionsTotal":3}', false).kind, 'partial');
  assert.equal(page.classify(502, '{"actionsCompleted":1}', false).kind, 'partial');
  assert.equal(page.classify(500, '{"success":false,"actionsCompleted":0}', false).kind, 'unreachable');
  assert.equal(page.classify(500, '{"success":false}', false).kind, 'unreachable');
  assert.equal(page.classify(503, '<html>maintenance</html>', false).kind, 'unreachable');
});

test('no answer at all is partly sent only when the whole request had left the device', () => {
  assert.equal(page.classify(0, '', false, true).kind, 'partial');
  assert.equal(page.classify(0, '', false, false).kind, 'unreachable');
  assert.equal(page.classify(0, '', false).kind, 'unreachable');
});

test('a worker is registered only for a page whose address does not end with a slash', () => {
  assert.equal(page.isRegistrable('/sites/s/home/f.html'), true);
  assert.equal(page.isRegistrable('/f'), true);
  assert.equal(page.isRegistrable('/'), false);
  assert.equal(page.isRegistrable('/sites/s/home/'), false);
  assert.equal(page.isRegistrable(''), false);
  assert.equal(page.isRegistrable(undefined), false);
});

test('a link is the sign-out link when it goes to the configured path under the context', () => {
  const base = ORIGIN + '/sites/s/home/f.html';
  assert.equal(page.isLogoutHref('/cms/logout', base, '', '/cms/logout'), true);
  assert.equal(page.isLogoutHref('/cms/logout?redirect=%2F', base, '', '/cms/logout'), true);
  assert.equal(page.isLogoutHref('/cms/logout;jsessionid=ABC', base, '', '/cms/logout'), true);
  assert.equal(page.isLogoutHref('/ctx/cms/logout', base, '/ctx', '/cms/logout'), true);
  assert.equal(page.isLogoutHref('/portal/out', base, '', '/portal/out'), true);
  assert.equal(page.isLogoutHref('/cms/logout-not', base, '', '/cms/logout'), false);
  assert.equal(page.isLogoutHref('/cms/logout/x', base, '', '/cms/logout'), false);
  assert.equal(page.isLogoutHref('/cms/logout', base, '', '/portal/out'), false);
  assert.equal(page.isLogoutHref('http://[bad', base, '', '/cms/logout'), false);
});

test('a response address is the sign-in page when it is the configured path', () => {
  const base = ORIGIN + '/p.html';
  assert.equal(page.isLoginUrl(ORIGIN + '/cms/login?redirect=1', base, '', '/cms/login'), true);
  assert.equal(page.isLoginUrl(ORIGIN + '/cms/login/x', base, '', '/cms/login'), false);
  assert.equal(page.isLoginUrl('', base, '', '/cms/login'), false);
});

test('an answer is loaded only for the signed-in person who saved it, confirmed by the endpoint\'s 200', () => {
  const ok = {data: {signedIn: true, owner: 'a'}};
  assert.equal(page.canLoad(ok, 'a', 'a'), true);
  assert.equal(page.canLoad(ok, 'b', 'b'), false, 'another person is signed in');
  assert.equal(page.canLoad(ok, 'a', 'b'), false, 'the page is not showing that owner');
  assert.equal(page.canLoad({data: {signedIn: false, owner: 'guest'}}, 'guest', 'guest'), false);
  assert.equal(page.canLoad({http: 429}, 'a', 'a'), false);
  assert.equal(page.canLoad({http: 200}, 'a', 'a'), false);
  assert.equal(page.canLoad(null, 'a', 'a'), false);
});
