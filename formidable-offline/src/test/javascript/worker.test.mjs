import test from 'node:test';
import assert from 'node:assert/strict';
import {loadScript} from './load.mjs';

// the worker file is an IIFE on `self`: with no addEventListener and no caches it exports its helpers and stops
const sw = loadScript('formidable-offline-sw.js', {self: {}});
const ORIGIN = 'https://site.example';

test('a cache name is derived from a 64 hex owner only', () => {
  const owner = 'a'.repeat(64);
  assert.equal(sw.cacheNameOf(owner), 'fmdboff-' + owner);
  assert.equal(sw.isOwner(owner), true);
  for (const bad of ['', 'guest', 'A'.repeat(64), 'a'.repeat(63), '../' + 'a'.repeat(61), null, undefined, 5]) {
    assert.equal(sw.isOwner(bad), false, String(bad));
  }
});

test('a page, a script and a style of the site are cacheable', () => {
  for (const path of ['/sites/s/home/f.html', '/modules/x/javascript/a.js', '/modules/x/css/a.css', '/files/live/sites/s/files/a.png']) {
    assert.equal(sw.isCacheableUrl(ORIGIN + path, ORIGIN, ''), true, path);
  }
});

test('another origin is never cacheable', () => {
  assert.equal(sw.isCacheableUrl('https://other.example/sites/s/home/f.html', ORIGIN, ''), false);
  assert.equal(sw.isCacheableUrl('http://site.example/sites/s/home/f.html', ORIGIN, ''), false);
  assert.equal(sw.isCacheableUrl('https://site.example.evil.example/a.js', ORIGIN, ''), false);
});

test('the back office, the engine and the module endpoints are never cacheable', () => {
  for (const path of ['/jahia/dashboard', '/cms/login', '/cms/logout', '/cms/edit/default/en/sites/s/home.html', '/cms/studio/x',
    '/cms/render/default/en/sites/s/home.html', '/cms/render/edit/en/x.html', '/cms/render/preview/en/x.html', '/modules/graphql',
    '/modules/api/provisioning', '/modules/tools/x', '/modules/CsrfServlet', '/modules/formidable-engine/form-submit?fid=1',
    '/modules/formidable-offline/api', '/modules/formidable-drafts/api', '/modules/jcrrest/x', '/sites/s/home/a.myAction.do',
    '/sites/s/home.do']) {
    assert.equal(sw.isCacheableUrl(ORIGIN + path, ORIGIN, ''), false, path);
  }
});

test('the web application context is honoured', () => {
  assert.equal(sw.isCacheableUrl(ORIGIN + '/ctx/sites/s/home/f.html', ORIGIN, '/ctx'), true);
  assert.equal(sw.isCacheableUrl(ORIGIN + '/ctx/jahia/dashboard', ORIGIN, '/ctx'), false);
  assert.equal(sw.isCacheableUrl(ORIGIN + '/ctx/cms/logout', ORIGIN, '/ctx'), false);
  assert.equal(sw.isCacheableUrl(ORIGIN + '/other/sites/s/f.html', ORIGIN, '/ctx'), false);
});

test('a malformed address is refused, not thrown', () => {
  assert.equal(sw.isCacheableUrl('http://[bad', ORIGIN, ''), false);
  assert.equal(sw.isCacheableUrl('ftp://site.example/a.js', ORIGIN, ''), false);
});

test('an entry is fresh until its age limit', () => {
  const now = 1_000_000_000_000;
  const day = 86_400_000;
  assert.equal(sw.isFresh(now - day, now, 14), true);
  assert.equal(sw.isFresh(now - 14 * day, now, 14), true);
  assert.equal(sw.isFresh(now - 14 * day - 1, now, 14), false);
  assert.equal(sw.isFresh(undefined, now, 14), false);
});

test('only scripts, styles and fonts are cached at run time', () => {
  for (const kind of ['script', 'style', 'font']) assert.equal(sw.isRuntimeDestination(kind), true, kind);
  for (const kind of ['image', 'document', '', 'iframe', 'worker', 'video', 'audio', 'object']) assert.equal(sw.isRuntimeDestination(kind), false, kind);
});

test('the oldest entries go first when the size limit is passed', () => {
  const entries = [{key: 'c', size: 400, at: 3}, {key: 'a', size: 400, at: 1}, {key: 'b', size: 400, at: 2}];
  const keys = (limit) => sw.overflow(entries, limit).map((e) => e.key).join(',');
  assert.equal(keys(1000), 'a');
  assert.equal(keys(1200), '');
  assert.equal(keys(100), 'a,b,c');
  assert.equal(sw.overflow([], 100).length, 0);
});

test('the editing frames and the tools are never cacheable, and an action is refused by its suffix only', () => {
  for (const path of ['/cms/editframe/default/en/x.html', '/cms/adminframe/x', '/cms/dashboardframe/x', '/cms/settingsframe/x', '/tools/x',
    '/sites/s/home/a.myAction.do', '/sites/s/home.do;jsessionid=1']) {
    assert.equal(sw.isCacheableUrl(ORIGIN + path, ORIGIN, ''), false, path);
  }
  for (const path of ['/files/live/sites/s/files/report.docx', '/sites/s/home/doc.double.html', '/files/a.download.pdf']) {
    assert.equal(sw.isCacheableUrl(ORIGIN + path, ORIGIN, ''), true, path);
  }
});

test('the configured sign-in and sign-out paths are never cacheable; the defaults hold when none is given', () => {
  assert.equal(sw.isCacheableUrl(ORIGIN + '/cms/login', ORIGIN, ''), false);
  assert.equal(sw.isCacheableUrl(ORIGIN + '/cms/logout', ORIGIN, ''), false);
  assert.equal(sw.isCacheableUrl(ORIGIN + '/portal/in', ORIGIN, '', ['/portal/in', '/portal/out']), false);
  assert.equal(sw.isCacheableUrl(ORIGIN + '/portal/out', ORIGIN, '', ['/portal/in', '/portal/out']), false);
  assert.equal(sw.isCacheableUrl(ORIGIN + '/portal/inside', ORIGIN, '', ['/portal/in']), false, 'a prefix match, as for every other address');
  assert.equal(sw.isCacheableUrl(ORIGIN + '/cms/login', ORIGIN, '', ['/portal/in']), true, 'the page named its own');
});

test('the scope is matched on the exact path, not as a prefix', () => {
  const scopePath = '/sites/s/home/f.html';
  assert.equal(sw.isScopePath(ORIGIN + scopePath, scopePath, ORIGIN), true);
  assert.equal(sw.isScopePath(ORIGIN + scopePath + '?x=1#a', scopePath, ORIGIN), true);
  assert.equal(sw.isScopePath(ORIGIN + scopePath + '.print', scopePath, ORIGIN), false);
  assert.equal(sw.isScopePath(ORIGIN + scopePath + '/more', scopePath, ORIGIN), false);
  assert.equal(sw.isScopePath('https://other.example' + scopePath, scopePath, ORIGIN), false);
  assert.equal(sw.isScopePath(ORIGIN + scopePath, '', ORIGIN), false);
});

test('a page is kept under its path only', () => {
  assert.equal(sw.withoutQuery(ORIGIN + '/p.html?token=abc#x', ORIGIN), ORIGIN + '/p.html');
  assert.equal(sw.withoutQuery('https://other.example/p.html', ORIGIN), '');
});

test('no-store is honoured', () => {
  assert.equal(sw.isNoStore('no-store'), true);
  assert.equal(sw.isNoStore('private, no-cache, no-store, max-age=0'), true);
  assert.equal(sw.isNoStore('No-Store'), true);
  assert.equal(sw.isNoStore('max-age=60'), false);
  assert.equal(sw.isNoStore('no-cache'), false);
  assert.equal(sw.isNoStore(null), false);
});
