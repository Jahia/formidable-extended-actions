/*
 * formidable-embed, inside the iframe: tells the host page how tall the form is and relays the submission.
 * Messages go to the allowed websites only (the hosts of the embed page's meta element), never to "*".
 */
(function () {
  'use strict';

  var SOURCE = 'formidable-embed';
  var root = document.getElementById('fmdbemb-root');
  if (window.parent === window || !root) {
    return;
  }

  var meta = document.querySelector('meta[name="fmdbemb-hosts"]');
  var hosts = meta && meta.content ? meta.content.split(' ').filter(Boolean) : [];

  function originOf(url) {
    try {
      return new URL(url).origin;
    } catch (e) {
      return '';
    }
  }

  // The page that frames this one: the browser's own answer where it has one, the referrer otherwise. A referrer
  // of this very origin is the page the visitor left inside the frame, which says nothing about the host.
  function framingOrigin() {
    var ancestors = window.location.ancestorOrigins;
    if (ancestors && ancestors.length > 0) {
      return ancestors[0];
    }
    var referrer = originOf(document.referrer);
    return referrer && referrer !== window.location.origin ? referrer : '';
  }

  function targets() {
    var framing = framingOrigin();
    if (framing) {
      return hosts.indexOf(framing) >= 0 || framing === window.location.origin ? [framing] : [];
    }
    return hosts.concat([window.location.origin]);
  }

  function post(message) {
    message.source = SOURCE;
    targets().forEach(function (origin) {
      try {
        window.parent.postMessage(message, origin);
      } catch (e) {
        // the host went away: nothing to tell it
      }
    });
  }

  var lastHeight = -1;
  function postHeight(type) {
    var height = Math.ceil(root.getBoundingClientRect().height);
    if (type || height !== lastHeight) {
      lastHeight = height;
      post({ type: type || 'resize', height: height, title: type ? document.title : undefined });
    }
  }

  postHeight('ready');
  if (typeof ResizeObserver === 'function') {
    new ResizeObserver(function () {
      postHeight();
    }).observe(root);
  }
  window.addEventListener('load', function () {
    postHeight();
  });

  // Only the fact of the submission leaves the frame: the answer of the server carries what the visitor typed.
  document.addEventListener('formidable:submitted', function (event) {
    var detail = event.detail || {};
    var response = detail.response || {};
    post({
      type: 'submitted',
      formId: typeof detail.formId === 'string' ? detail.formId : '',
      success: response.success === true
    });
  });
})();
