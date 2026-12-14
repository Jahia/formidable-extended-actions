# Embed a form on another website (formidable-embed)

Shows a Formidable form on a page of another website, in an iframe, with the form still served and submitted by your Jahia
site. Back to the [documentation index](README.md).

The module adds three things:

1. **An `embed` view of every Formidable form**: the form alone, as a full HTML page with Formidable's own scripts and
   styles, at `<form path>.embed.html.ajax`.
2. **The list of websites allowed to frame it**, set on the site: the embed page sends
   `Content-Security-Policy: frame-ancestors 'self' <allowed websites>`, so a website that is not on the list cannot show it.
3. **`embed.js`**, a script for the host page: it builds the iframe, keeps its height equal to the form's, and tells the page
   when the form was submitted.

The iframe loads a page of **your** domain, so the form is submitted to your Jahia exactly as on your own site: same
engine endpoint, same actions, same answers, same field checks.

## Only guest forms work

Browsers block third-party cookies: in an iframe on another domain, the visitor's Jahia session cookie is not sent. A form
that asks the visitor to sign in (a form with *Require authentication*, a Sign in form) **cannot work** there, and neither
can one that needs the visitor's profile. Embed forms that guests can submit. The tooltip of the setting says it too, in
Content Editor.

## For the administrator

Built for Formidable 0.6 (`formidable-engine=0.6` in `Jahia-Depends`), Jahia 8.2, Java 17.

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
mvn clean package -pl formidable-embed
curl -u root:<password> -F 'script=[{"installOrUpgradeBundle":"formidable-embed-<version>.jar","autoStart":true},{"enable":"formidable-embed","site":"<site key>"}]' \
  -F "file=@formidable-embed/target/formidable-embed-<version>.jar" http://localhost:8080/modules/api/provisioning
```

Enable the module on the site whose forms are embedded. Nothing to configure on the server: the list of websites is a
setting of the site.

### The websites allowed to embed the forms

In jContent, edit the site, open **Options** and turn on **Embedding forms on other websites**, then add one address per
website to **Websites allowed to embed the forms**, then publish the site.

| Value | Accepted |
|---|---|
| `https://www.example.com` | yes |
| `https://www.example.com:8443` | yes |
| `http://localhost:3000` | yes, `localhost` only: to test a page before it goes online |
| `http://www.example.com` | no, `http` is for `localhost` only |
| `https://www.example.com/page`, `https://*.example.com`, `www.example.com` | no: an origin, with no path, no wildcard, with its scheme |

The repository refuses an invalid value for every writer (editor, GraphQL, script), and the embed page checks again before it
writes the header: a value written by other means that is not an origin is ignored, it cannot add anything to the header.
With **no** address, only the pages of the Jahia site itself can frame the form (`frame-ancestors 'self'`).

The header is sent on every response of an embed page, including one served from Jahia's cache, and a change of the list
applies at once after the site is published, with no cache flush. **No other page gets a header from this module**: the
pages of the site keep what they send today (on Jahia 8.2.3.7: no `X-Frame-Options`, no CSP).

### The look of the embedded forms

The embed page renders the form alone, not the page around it, so the stylesheet of the site's template set is not
there: Formidable's own styles give the step bar and the layout, and the fields and buttons keep the browser's look. Two
more settings, under the same option, give the embed page the look of the site:

| Setting | Value |
|---|---|
| **Stylesheets of the embedded forms** | One path on the Jahia server per field, loaded in that order before the module's own stylesheet. With classic-templates: `/modules/classic-templates/dist/assets/style.css`, and the theme module's own `dist/assets/style.css` when the site has one |
| **Classes around the embedded forms** | The CSS classes of the element around the form, separated by spaces, when the stylesheets style forms only inside such an element. With classic-templates: `ctpl-addon` |

A stylesheet is a path that starts with `/`: another website's address, `//host/...` or anything else is refused by the
repository and ignored by the embed page. A class is a CSS identifier; anything else is left out. Like the list of websites,
both are written after the cache: a change applies once the site is published.

## For the contributor

1. Build the form as usual and publish it. Add only the actions guests can run.
2. The address of the embed page is the form's path, in a render URL:

   ```
   https://<your jahia host>/cms/render/live/<language>/sites/<site key>/contents/forms/<form name>.embed.html.ajax
   ```

   The language (`en`, `fr`...) is the language of the form's texts.
3. Give the website's owner the snippet below, with that address.

`<form path>.embed.html` (without `.ajax`) answers 404: Jahia renders a content node outside a page only through a template,
and `.ajax` is the way to render it without one. The module relies on that, and puts the scripts and styles of the page in the
head of the embed document itself.

## The host page

```html
<script src="https://<your jahia host>/modules/formidable-embed/javascript/embed.js"
        data-form="https://<your jahia host>/cms/render/live/en/sites/<site key>/contents/forms/<form name>.embed.html.ajax"></script>
```

The script writes an `iframe` right after itself, and adds `includeJavascripts=true` to the address: on an `.ajax` address
Jahia writes the scripts the form asked for (its CAPTCHA, the PDF copy button, personalization) only when the request
carries that parameter. An `iframe` written by hand must carry it too, or a form with a CAPTCHA cannot be submitted. Attributes of the `script`:

| Attribute | |
|---|---|
| `data-form` | The address of the embed page. Required, `http` or `https` |
| `data-title` | The iframe's title, read by screen readers. Without it, the title of the form is used as soon as the form has loaded |
| `data-min-height` | The height in pixels before the form has said its own (200 by default) |

The iframe is sandboxed (`allow-scripts allow-same-origin allow-forms allow-popups allow-downloads`): the form cannot
navigate the host page, and a PDF copy can still be downloaded.

### Knowing that the form was submitted

The iframe element receives a bubbling `formidable:submitted` event once the server accepted the submission:

```html
<script>
  document.addEventListener('formidable:submitted', function (event) {
    // event.target is the iframe; event.detail is { formId, success }
    console.log('submitted', event.detail.formId);
  });
</script>
```

Only the fact of the submission leaves the iframe. What the visitor typed and the answer of the server (which repeats the
values) stay inside it.

## How it is built

| | |
|---|---|
| `fmdb_form/html/form.embed.jsp` | The `embed` view of `fmdb:form`: a full document (`<html lang>`, title of the form, `noindex`) around Formidable's own `default` view, `css/embed.css` (a stylesheet, not an inline `<style>`) and `embed-frame.js`. The view is hidden from the view picker (`form.embed.properties`, `visible=false`), so an editor cannot choose it for a form placed on a page |
| `EmbedFilter` | A render filter at priority -3: before and after Jahia's cache filters (16, 16.5), so it runs on cache hits. For the main resource of a form rendered with the `embed` view only: sets the `Content-Security-Policy` header, fills the list of hosts into the page, writes the site's stylesheets and the classes around the form, and moves the scripts Jahia put before the doctype into the head (without it the browser renders in quirks mode), deferred so they run once the form is in the page |
| `EmbedPolicy` | Origin validation and the header (`frame-ancestors 'self' <hosts>`), pure and unit-tested |
| `EmbedLook` | Validation of the stylesheet paths and class names and the markup that carries them, pure and unit-tested |
| `javascript/embed-frame.js` | In the iframe: posts the height (`ResizeObserver`) and the submission to the host page, `postMessage` with the host's origin as target, never `*` |
| `javascript/embed.js` | In the host page: builds the iframe, accepts a message only from the form's origin **and** from the iframe's own window, resizes, sets the title, dispatches the event |
| `fmdbemb:embedSettings` | A mixin on the site (`jnt:virtualsite`) with the multiple string `allowedHosts`, each value matching an origin pattern in the CND, the multiple string `stylesheets` (paths that start with `/`) and the string `rootClasses` |

The iframe's script finds the host that frames it from the browser (`location.ancestorOrigins`) or the referrer, and sends to
it only if it is on the list. When it cannot tell (Firefox with a `no-referrer` policy), it sends to each address of the list in turn: the browser
delivers the message only to the matching origin.

Security decisions: the module has no Action, no servlet and writes nothing, so it has no CSRF surface of its own (the
embed page and the scripts are `GET`, the submission is Formidable's `form-submit`, unchanged); the embed page reads three
properties of the site node and nothing else; no user input reaches the header (only values that pass the origin check).

## Content Security Policy and script integrity

- **Policy of the Jahia site.** The embed page has no inline `<style>` and no inline script of its own: its stylesheet and
  `embed-frame.js` are files of the module. Formidable's own page scripts and its inline JSON blocks and styles (the form's Custom
  CSS) are not the module's: a strict `style-src` or `script-src` set in front of Jahia must allow what the form itself needs.
- **A policy set elsewhere is kept.** If a proxy or another module already sent a `Content-Security-Policy`, the module keeps its
  other directives and replaces only its `frame-ancestors`.
- **`embed.js` on the host page is loaded from your Jahia host, with no `integrity` attribute.** Subresource Integrity on a
  cross-origin script needs an `Access-Control-Allow-Origin` header on the file, which the module cannot add (the file is served
  without one), and the hash changes with each module version. If the host page must not run code from another host, **copy
  `embed.js` to the host's own server** at a version you reviewed and load it from there: it holds no address of your Jahia (the
  form's address comes from `data-form`), and you update it when you update the module. A host page with a strict `frame-src`
  must allow your Jahia host.

## Limits and troubleshooting

| What you see | Why |
|---|---|
| The frame is empty or shows the browser's "refused to connect" page | The host page's origin is not in **Websites allowed to embed the forms**, or the site was not published after the change. The browser console says `Framing '...' violates the following Content Security Policy directive` |
| 404 on the embed address | The form is not published, the module is not enabled on the site, or the address ends `.embed.html` without `.ajax` |
| The form shows but cannot be submitted | It needs the visitor to sign in (see above), its CAPTCHA provider does not accept the host's domain, or the iframe was written by hand without `includeJavascripts=true` (the console says the captcha widget is not available) |
| The form looks plainer than on the site | The site's stylesheets are not set: see [The look of the embedded forms](#the-look-of-the-embedded-forms) |
| The iframe does not resize | The host's `Content-Security-Policy` blocks the script, or a script on the host page removed the iframe |
| A redirect action | The redirect happens inside the iframe, the host page does not move |

Checked on Jahia 8.2.3.7 and Formidable 0.6.0: the header on a first and a cached response, the iframe on another origin
(resize, submission, event on the host), a host not on the list refused by the browser. 0.1.1 checked on Jahia 8.2.3.11 and
Formidable 0.6.0 (Jahia Cloud, classic-templates): a three-step form with a Turnstile CAPTCHA submitted from a page on
another origin, the PDF copy link shown, the site's look applied.
