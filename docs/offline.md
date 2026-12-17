# Offline forms (formidable-offline)

Lets a **signed-in** person open a long Formidable form once, then fill it on a device with no network, and send it when the
device is back online. Back to the [documentation index](README.md).

It is an installable-page approach, not an app: a service worker keeps the form page available offline, the answers (files
included) wait in the browser, and each waiting answer is **loaded back into the form** once the device is online and the person
is signed in as the person who saved it. The person checks it and **submits it as usual**, through the normal form endpoint
(`/modules/formidable-engine/form-submit`), so every server check and every action of the form runs exactly as for an
answer typed online. The module never submits for the person. No change to the Formidable core.

## What works offline, and what waits

| | Offline | When the device is back online |
|---|---|---|
| Opening the form page again (reload, new tab, closed browser) | works, from the copy kept on the device | the page is read from the network first |
| Typing, conditional logic, steps, field validation done in the page | works | |
| Attaching files | works, the file is kept with the answer | |
| Working copy of the answer | kept in the browser while typing, restored on the next visit | |
| **Submit** | the answer is **queued** ("1 answer waiting to be sent"), nothing is sent | the person **loads** a waiting answer into the form, checks it and submits it |
| Field actions that call the server (flight check, lookups) | do nothing | work again |
| CAPTCHA | the form cannot be offline | |
| Form actions (e-mail, store, CRM, PDF...), engine checks, the permission to submit | not run | run when the person submits |
| Passwords (any password input), fields marked **Sensitive**, hidden inputs | **never kept**: the person types them again when they submit | |

A server that **stops answering** while the device still says it is online (a weak or captive network, a server that hangs)
is handled as offline, **but only for a person who was confirmed online in the last 30 minutes** (the default length of a Jahia
session). The page opens from the kept copy after about 6 seconds when the server last confirmed the signed-in person less
than 30 minutes ago; later than that, the page keeps waiting for the server (or shows the browser's error when it refuses),
because the person at the keyboard may no longer be the one who left the copy. A device that reports itself offline is not
concerned: it always opens the kept copy. Once one request of the page went that way,
the worker answers the page's other kept files at once and gives up after 1.5 seconds on what it does not keep (such as the
CSRF script), instead of letting it block the page. The page waits 5 seconds for the server to say who is signed in, then
works offline (the status line says so, Submit queues the answer) and asks the server again every 15 seconds. It restores the
working copy and queues the answer **only in a tab that itself saw the server confirm that person** (kept for the tab in
`sessionStorage`); a tab opened since, or in a browser another person now uses, shows the status line and nothing more.

## Set-up

1. Deploy `formidable-offline` and enable it on the site (**Modules** of the site). It needs `formidable-engine` 0.6.
2. In Content Editor, open the form, **Advanced options**, add **Require authentication** (`fmdbmix:authenticatedOnlyForm`) and
   **Available offline** (`fmdboffmix:offline`). **Offline use needs a form that is for signed-in people only**: the answers wait
   in the browser of one person and are sent under that person's session. A form that accepts guests has no such person
   (whoever opens the browser next would read or send what a guest left), so it is refused, as a form with a CAPTCHA is.
3. Two settings on the mixin:

| Setting | Default | |
|---|---|---|
| **Keep attached files on the device** (`keepFiles`) | on | off: a file is never kept and is attached again when the answer is submitted |
| **Delete waiting answers at sign-out** (`clearOnSignOut`) | on | on: signing out from the page deletes the waiting answers and the cached pages, after a confirmation, and another person signing in on the same browser deletes the previous person's. Recommended for shared devices |

4. Publish the form, **flush the HTML cache** of the site if the form was already rendered before the module was enabled (Jahia
   keeps the rendered fragment, which lacks the offline block until it is rebuilt), and open the page online once as a
   signed-in person. The status line then reads "This form is available offline on this device."

**When a form cannot be offline.** A form with a **CAPTCHA** (the token needs the network at the moment of the submission) and a
form that **accepts guests** (see above). In both cases the module emits nothing on the live site, the endpoint answers
`enabled: false` with the reason (`captcha` or `guests`), and in edit mode an authoring note above the form says so. The note is
the only refusal: adding the mixin to such a form is not blocked, it has no effect. The block is added on the live site only,
never in preview.

The page must be served over **HTTPS** (or `localhost`): browsers refuse service workers on plain HTTP. A page whose address
ends with a slash (`/en/home/`) cannot have a worker of its own: it keeps its working copy but is not available offline.

## What the person sees

* A status line above the form: ready, offline ("Your answers are kept on this device and can be sent when you are back
  online"), "Sign in to use this form offline", or "Could not check who is signed in" when the server answered something
  else than its own answer.
* Offline, **Submit** runs the form's own validation, then says "Saved on this device. Nothing has been sent yet.". The form is
  emptied and the answer joins the list **N answers waiting to be sent**, each with its date and counts. Offline the list can
  be read but nothing in it can be loaded or deleted.
* Online and signed in, each waiting answer has **Load in the form** and **Delete**. **Load** asks the server who is signed in,
  **right before** loading, and puts the answer in the form only when that is the person who saved it; otherwise it says
  "Sign in as the person who saved it". The form is emptied first (with a confirmation when it holds something), the answer is
  put back, and **on a form with steps the form is taken to its last step** by pressing the island's own **Next** (its
  validation applies; it stops where the island does). A message says "Check it, then submit it as usual: nothing has been
  sent yet".
* The person then presses **Submit**. The island's validation, field actions and messages apply and the engine's checks and
  actions run. The module watches that request:
  * accepted: the answer leaves the list;
  * session ended (HTTP 401, a redirect to the sign-in page, or a 403 that is not the engine's own refusal **and** the server
    no longer sees the person signed in): the answer stays, with **Sign in**; after signing in again it can be loaded. A 403
    while the person is still signed in is shown as a refusal, not as a sign-in loop;
  * refused (HTTP 400, 413, 422, or the engine's own 403): the answer stays with the server's message;
  * **may have been partly sent** (a server failure whose answer says some actions already ran, `actionsCompleted` greater than
    0, or a whole request that left the device and got no answer): the answer stays marked "May have been partly sent: check
    before sending it again" and asks an explicit confirmation before it can be loaded again, because an action (an e-mail, a
    CRM record) may already have happened;
  * server unreachable, or an answer that is not the engine's JSON (a hotel Wi-Fi login page answers 200): the answer stays.
* A loaded answer is held by a lock of the browser (`navigator.locks`), so two tabs never open the same answer. Load reads the
  answer again once it holds the lock and refuses it when another tab sent, deleted or changed it; the lock is given back only
  once the deletion or the new state is stored, and the other tabs redraw their list (`BroadcastChannel`). An answer
  older than the retention is neither listed nor loaded, offline as well as online.
* Texts come from `formidable-offline{,_fr,_pt}.properties` (keys `fmdboff.*`), English for any other language.

## Security model

**Who may call the module**
* `POST /modules/formidable-offline/api` is the only endpoint (operation `owner`: is the person signed in, a hash of who, can
  this form be offline and why not). It sits in the Security Filter scope `formidable-offline` (`origin: hosted`), requires the
  header `X-Requested-With` (403), the exact media type `application/json` (415), `POST` only (405), a body under 4 KB (413),
  and is rate limited per client address (429, `requestsPerMinute`). The form is read with the caller's own live session: a
  form the caller cannot read, or without the mixin, is a 404. It changes nothing, so it is outside the CSRF guard's URL
  patterns. The page treats **any answer that is not its own 200 JSON** (a 429 when the budget is used up, a 404, a proxy page)
  as "owner unknown": nothing is restored, listed or written, whatever another person left on the device. Only a failed request
  (no answer at all) or a device that reports itself offline lets the last owner's data stand in.
* `GET /modules/formidable-offline/sw.js` serves the worker, with `Service-Worker-Allowed: <web context>/`,
  `Cache-Control: no-cache` and `nosniff`. It is public, holds no secret, and carries only a version stamp.
* The answer is submitted through the **form's own endpoint**: nothing in this module writes to the repository, so the form's
  permission checks, rate limits, Sensitive handling and actions are the ones of an online submission.

**What the worker covers, exactly.** The page registers the worker with **its own path** as the scope. A browser matches a scope
as a path prefix (the scope `/a/p.html` also reaches `/a/p.html.print`), so the worker itself checks: it answers a navigation
only when the path **equals** the scope path, and a script, style, font or image only when the page that asked for it (its
client) has that path. Every other request goes to the network untouched. The worker handles only `GET`, only the same origin,
and never: the back office and its frames (`/jahia/`, `/cms/edit`, `/cms/editframe`, `/cms/adminframe`, `/cms/dashboardframe`,
`/cms/settingsframe`, `/cms/studio`, `/cms/contribute`, `/cms/render/default|edit|preview`), GraphQL, the provisioning and tools
APIs (`/modules/api/`, `/modules/tools/`, `/tools`), the CSRF servlet, the form endpoint, this module's and the drafts module's
endpoints, JCR REST, any address ending in `.do` (an action; not `.docx`), and the configured sign-in and sign-out paths. It
never stores a `POST`, honours `Cache-Control: no-store` for the scripts, styles and fonts it caches as they pass, and keeps the
page itself under its path with no query string (a query may carry a token). It keeps the page HTML and the assets the page
loaded, in a cache **per owner** (`fmdboff-<SHA-256 of the user>`), limited in size (`maxCacheBytes`, oldest first) and age
(`retentionDays`). Network first: a kept copy answers when the network fails or the device is offline, and after six seconds
of network silence **only if there is a fresh copy**; with none the worker keeps waiting for the network.

**Data at rest on the device.** The waiting answers and the working copies are stored **unencrypted** in the browser
(IndexedDB, files as Blobs): any script of that origin can read them. For forms that hold personal data:
* Anyone who can use the browser profile, or read the disk, can read them. Keep `clearOnSignOut` on, keep `retentionDays`
  short, and prefer managed devices for sensitive forms.
* Fields marked **Sensitive**, **every password input** (by its name, in the working copy and in the queue) and hidden inputs
  are never stored. A form whose data cannot be left on a device at all should not be offline.
* The owner of what is stored is a hash of the signed-in user, obtained online. **Data isolation between people depends on
  going online:** when another person signs in on the same browser and opens the page online, the previous owner's cached pages
  are deleted at once, and, **when the form has `clearOnSignOut` on**, their working copy and waiting answers too. With it off,
  the previous owner's answers stay in the database (the new person never gets them: the list shows only the signed-in owner's
  and only the owner can load or delete them) until their retention ends or they sign in again.
* **Offline, the device cannot know who is using it**: whoever opens the browser offline sees the last owner's cached page,
  working copy and the list of their waiting answers (dates and counts, never values in the list). They cannot load, delete or
  send anything (that needs the server to confirm the owner), but the page restores the working copy into the form. This is
  inherent to offline use and is why shared devices need `clearOnSignOut` and a sign-out.
* **A server that does not answer while the device is online is not offline.** There the module cannot tell either, so it
  serves the kept page only when the worker saw the owner confirmed by the server within the last **30 minutes** (a person who
  left a shared browser without signing out, and another who signs in and meets a hung server, get nothing of the first), and the
  page restores the working copy and queues an answer only in a tab that confirmed the owner itself. After 30 minutes the person
  must wait for the server.
* **Sign-out purge is best effort.** It runs when the person clicks a link **on this page** whose address is the configured
  sign-out path (`logoutPath`); it asks to confirm when answers wait, deletes the owner's data and the cached pages, and then
  always goes on to the sign-out address, even if the worker does not answer (the wait is bounded). A sign-out made elsewhere
  (another tab, the back office, a session timeout) is not seen: the data then stays until the next person signs in online or
  the retention ends.
* Safari removes script-written storage after seven days without a visit to the site. The page asks the browser for persistent
  storage, best effort.

## Configuration

`org.jahia.modules.formidable.offline.cfg` (a default file, first line `# default configuration - won't be overriden`):

| Key | Default | Range | |
|---|---|---|---|
| `retentionDays` | 14 | 1 - 365 | age limit of waiting answers, working copies and cached pages |
| `maxQueuedAnswers` | 20 | 1 - 100 | waiting answers per form, person and device |
| `maxAnswerMegabytes` | 50 | 1 - 500 | the largest answer kept, files included |
| `maxCacheMegabytes` | 50 | 1 - 500 | cached pages and assets per person and device |
| `requestsPerMinute` | 60 | 0 - | calls to the endpoint per address; 0 switches it off (and no form is offline) |
| `loginPath` | `/cms/login` | plain path | the sign-in page under the web context: never cached, linked from an answer waiting for a session |
| `logoutPath` | `/cms/logout` | plain path | the sign-out address: a click on a link to it on the form's page purges the device |

A value that is not a plain path (no space, quote, query or double slash) falls back to the default. **The settings are written
into the form's page: after a change of the file, flush the HTML cache** or the pages keep the old values. Behind a reverse
proxy, let the container read `X-Forwarded-For` (Tomcat `RemoteIpValve`), or every visitor shares one budget.

## Together with other modules

* **formidable-drafts** on the same form: nothing is doubled. The offline module restores its own working copy and stays silent
  when the drafts block is on the page, so the drafts notice and **Start again** are the only ones the person sees. Drafts need
  the network, so offline the working copy of this module is what comes back; online the drafts restore as usual. Queueing an
  answer offline, and loading one into the form, would look to the drafts module like a submission and a reset (the island
  empties the form after the answer it was given): the module holds both events back, so **the server draft survives** and is
  removed only when the person's own submission succeeds online. No module depends on the other.
  **Limit:** the drafts script learns who is signed in when the page loads online. A page that was opened offline and then
  went online without a reload gives it no owner, so the server draft is not removed by the person's real submission and is
  offered again at the next visit: reload the page online before loading a waiting answer when drafts are on the form.
* **formidable-confidential**: a field with the Sensitive switch is retyped when the answer is submitted.
* jExperience and embed listeners of `formidable:submitted` hear the submission when the person **submits it online**, not when
  it is queued.

## Limits

* After an answer is queued the island hides the form, as after any success on a form without a "New Form" button: reload the
  page to type another one. **Load** brings the form back on screen for the answer it loads and puts the island's success state
  back once the real submission succeeds.
* One owner per device and page at a time. Several answers can wait; the person loads and submits them one at a time.
* Nothing is sent without the person: no Background Sync, nothing while the page is closed.
* A weak or captive connection is not detected as offline: **a submission made then is not queued** (the island shows its own
  failure) and the person keeps only the working copy, which survives. When the request itself fails the page falls back to the
  working copy and the list of the last owner.
* The first visit must be online, signed in. A page never opened offline-ready cannot be opened offline.
* A form changed on the server after an answer was queued can refuse it (a new required field): the answer stays and the form
  shows the new field to complete.
* Only same-origin assets are kept: a script or image from another site is not available offline.
* Stepped forms: **Load** goes to the last step by pressing the island's **Next**. If the island refuses a step (its own
  validation) the form stops there and the person continues by hand.

## Tests and browsers

* **Java:** unit tests (`mvn clean package`) cover the bundles, the rules (CAPTCHA, guests), the settings, the endpoint
  (refusals and the answer for a guest, a signed-in person, an unreadable form), the render block (live, edit mode, preview,
  module disabled, escaping) and the form-field walk (steps, fieldsets, the Sensitive switch).
* **Scripts:** `node --test` runs, in the same build, the page script in jsdom with a fake IndexedDB and a fake worker (the
  owner endpoint answering 429 or 404 or a page, a failed request, a server that never answers, offline, queueing, loading, settling, sign-out, the XHR
  wrapper and the events it holds back) and the worker in a fake scope (messages, tidy, the scope check, the network timeout, a network that went silent, the 30-minute rule, a row changed by another tab).
  They need Node 22 and Yarn 4 (`yarn install` in the build fetches jsdom and fake-indexeddb as dev dependencies).
* **No Cypress spec** ships with the module: the repository's `tests/` folder is reference material that is not wired to a
  runner yet.
* **Live scenarios** were run with Playwright scripts kept outside the repository, headless, against a local Jahia 8.2.3.7, in
  three engines: **Chromium**, **Firefox** (151) and **WebKit** (Playwright's build, the engine of Safari). Each run covers the
  offline reload on the render, the language-prefixed and the live-render URL, the working copy with a file, the password and
  Sensitive fields never kept, the offline submit, Load and the real submit on a flat and a stepped form (one request, mail
  with the attachment), a session that ended (401 keeps the answer), the owner mismatch, the owner endpoint answering 429
  (nothing restored), drafts, the sign-out purge, the guest and CAPTCHA forms refused, and the worker not answering another
  page. The three engines also ran a server that **hangs** (a proxy that accepts and never answers) and one that refuses:
  the page opens from the device, the answers come back, Submit queues the answer, and **Load** returns when the server
  answers again. **iOS Safari** ran the reload with the server paused, Submit and the return of the server in the iOS
  Simulator (iOS 26), with an attached photo. Mac Safari and a physical iPhone were not run. A vanity URL was not run (it resolves only when the site owns
  its server name).

## Browser notes

What differs between engines, and what the module does about it:

| Engine | Difference | What the module does |
|---|---|---|
| Firefox (desktop) | `navigator.onLine` can switch back to `true` without an `online` event | besides the events, the page looks at `navigator.onLine` every 3 seconds, when the tab gets the focus and when it becomes visible, and acts once on a change |
| WebKit and Safari | IndexedDB can refuse to store a `File` (seen in an ephemeral or private profile) | the write is tried again without the files: the text is kept and the person is told to attach the files again before sending; **Load** gives back the text, not the file |
| WebKit and Safari | Playwright's own offline emulation fails every navigation, even one a service worker could answer, so the tests cut the network with a proxy | no change to the module |
| WebKit and Safari | script-written storage (IndexedDB, Cache API, worker registrations) is deleted after seven days without a visit; the persistent-storage request is not honoured by every version | the working copy and queue are bounded by `retentionDays` anyway: an answer left waiting for longer than a week on Safari can disappear |
| Firefox | `navigator.storage.persist()` can show a permission prompt to the person | the module asks once, best effort, and works without the permission |
| every engine | a server that hangs fails no request: a synchronous head script the worker does not keep (`/modules/CsrfServlet`) blocks the page for good, and the network requests a kept copy replaced hold the browser's few connections to the server; Safari keeps the previous page on screen or shows a blank one, and in every engine the page's own request for the signed-in person never ends | once the network was silent, kept files answer at once, the replaced requests are aborted, what is not kept fails after 1.5 seconds, and the page's own request gives up after 5 seconds (see "What works offline") |
| every engine | a service worker controls the page only after its first online visit | the status line reads "available offline" once the worker is registered; in the three engines tested the page was controlled after that visit |

## Troubleshooting

| Symptom | Cause |
|---|---|
| No status line on the page | the module is not enabled on the site in **both** workspaces, the form lacks the mixin, has a CAPTCHA or accepts guests, you are looking at a preview, or the cached fragment is old (flush the HTML cache) |
| "Sign in to use this form offline" | the person is a guest or the session ended; sign in and reload online |
| "Could not check who is signed in" | the server answered something else than its own answer (the budget `requestsPerMinute` used up, a proxy page): nothing of the device is shown until it answers |
| The offline reload shows the browser's error page | the page was never opened online signed in, the cache is older than `retentionDays`, the address ends with a slash, or the site is on plain HTTP |
| The worker is not registered | HTTPS is required, except on `localhost` |
| "You are offline" while the device is online | the server did not answer within 5 seconds; the page asks again every 15 seconds and offers **Load** once it answers. In a tab that did not itself see the server confirm who is signed in, the answers are not restored and Submit is not queued |
| The page does not open from the device while the server hangs | the person was last confirmed by the server more than 30 minutes ago (the kept page is served only within 30 minutes for a hung or refusing server); wait for the server, or open the page once online |
| An answer says "Sign in as the person who saved it" | another person is signed in on this browser now; sign out and sign in as the person who saved it |
| **Load** says the answer is open in another tab | close that tab, or use it |
