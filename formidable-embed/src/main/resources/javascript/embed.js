/*
 * formidable-embed, on the host page: shows a Formidable form in an iframe.
 *
 *   <script src="https://cms.example.com/modules/formidable-embed/javascript/embed.js"
 *           data-form="https://cms.example.com/sites/my-site/contents/forms/contact.embed.html.ajax"
 *           data-title="Contact us"></script>
 *
 * data-form    the address of the form's embed page (required, http or https)
 * data-title   the iframe's title for screen readers; without it the form's own title is used once the form has loaded
 * data-min-height   the height in pixels before the form has told its own (default 200)
 *
 * The form's own scripts (CAPTCHA, PDF copy, personalization) come with it: on an .ajax address Jahia writes them only
 * when the request carries includeJavascripts, which this script adds.
 *
 * The iframe's height follows the form. When the visitor submits the form the iframe element receives a
 * "formidable:submitted" CustomEvent, bubbling, with { formId, success } as its detail. What the visitor typed and the
 * server's answer stay inside the iframe.
 */
(function () {
  'use strict';

  var SOURCE = 'formidable-embed';
  var MAX_HEIGHT = 20000;
  var script = document.currentScript;
  if (!script) {
    return;
  }

  var url;
  try {
    url = new URL(script.getAttribute('data-form') || '', window.location.href);
  } catch (e) {
    return;
  }
  if (url.protocol !== 'https:' && url.protocol !== 'http:') {
    return;
  }

  if (!url.searchParams.has('includeJavascripts')) {
    url.searchParams.set('includeJavascripts', 'true');
  }

  var minHeight = parseInt(script.getAttribute('data-min-height'), 10);
  var iframe = document.createElement('iframe');
  iframe.src = url.href;
  iframe.title = script.getAttribute('data-title') || '';
  iframe.setAttribute('sandbox', 'allow-scripts allow-same-origin allow-forms allow-popups allow-downloads');
  iframe.setAttribute('scrolling', 'no');
  iframe.setAttribute('loading', 'lazy');
  iframe.style.cssText = 'display:block;width:100%;border:0;overflow:hidden;height:' + (minHeight > 0 ? minHeight : 200) + 'px';
  script.parentNode.insertBefore(iframe, script.nextSibling);

  window.addEventListener('message', function (event) {
    var data = event.data;
    if (event.origin !== url.origin || event.source !== iframe.contentWindow || !data || data.source !== SOURCE) {
      return;
    }
    if (typeof data.height === 'number' && data.height >= 0 && data.height <= MAX_HEIGHT) {
      iframe.style.height = Math.ceil(data.height) + 'px';
    }
    if (data.type === 'ready' && typeof data.title === 'string' && data.title && !script.getAttribute('data-title')) {
      iframe.title = data.title;
    }
    if (data.type === 'submitted') {
      iframe.dispatchEvent(new CustomEvent('formidable:submitted', {
        bubbles: true,
        detail: { formId: data.formId, success: data.success === true }
      }));
    }
  });
})();
