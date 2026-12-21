# Drafts (formidable-drafts)

Lets a visitor leave a Formidable form and come back to it. Back to the [documentation index](README.md).

| | Where the answers wait | Who gets it | Restored |
|---|---|---|---|
| **Browser drafts** | the visitor's own browser (`localStorage`), nothing leaves the device | every visitor | on the next visit to the page, with a notice and a **Start again** button |
| **Server drafts** | the site's repository, behind a **Save and continue later** button in the form's action row | signed-in visitors, and guests when the form allows it | a signed-in visitor: automatically, from any device. A guest: by a secret link, shown to copy and e-mailed on request |

Both are off until a contributor adds the **Drafts** mixin to a form. Passwords, sensitive fields and hidden inputs are
**never** kept. **Attachments** (file fields) are kept only in a signed-in visitor's server draft (see Attachments); a
browser draft or a guest's draft never holds a file. The draft is deleted when the form is submitted.

## For the contributor

Open the form in Content Editor, **Advanced options** (the mixins), and add **Drafts**. The module must be enabled on
the site (the mixin is offered only there).

| Setting | Default | |
|---|---|---|
| **Keep answers in the browser** (`browserDrafts`) | on | autosave while the visitor types, restore on the next visit |
| **Save and continue later** (`serverDrafts`) | on | the button, and the draft on the server |
| **Offer it to guests** (`guestDrafts`) | on | off: only signed-in visitors see the button |

The form must be **published**: the draft endpoint reads the live form, so Page Builder's preview shows the feature but a
save needs the published copy. A form for signed-in visitors only (the *Require authentication* mixin) refuses guests,
as it does at submission.

## What the visitor sees

* **Restored answers.** After a restore, a notice above the form (a polite live region): "We restored the answers you
  had not sent yet (saved Dec 8, 2026, 1:53 PM)." with **Start again**, which resets the form, deletes the browser draft
  and the server draft, and says so. When a browser draft and a server draft both exist, the newer one is restored.
* **The button.** **Save and continue later** is a secondary Formidable button (`fmdb-btn fmdb-btn-secondary`) at the end of
  the form's action row, so it follows the form's styling and its `--fmdb-btn-*` variables.
* **Signed in:** "Draft saved. It will be here when you come back signed in." One draft per user and form, with its
  attachments: on the next visit, from any device, the files are back in their fields and the notice adds "Your
  attachments were restored too." A file that cannot be kept (too large, too many) is named in the status: "Your answers
  were saved, but 1 attachment(s) could not be kept: attach them again before sending."
* **Guest:** a panel under the form: "Your draft is saved. Use this link to come back and continue..." with the link in a
  read-only field and **Copy the link**; when the operator has set `resumeLinkOrigin` (see Configuration) also **Send the
  link to my e-mail address**, otherwise the e-mail choice is not shown and the copy is the way to carry the link. The
  panel sits outside the `<form>`, so Enter in the e-mail field never submits the answers. **Each save gives a new link**:
  the previous one stops working (see Guest tokens), so a link e-mailed earlier is replaced by the one the panel shows now.
* **The link** is `<page URL>#fmdbdr=<token>`. The secret is in the URL **fragment**, which the browser never sends to a
  server or in a `Referer`; the page script reads it, restores the draft and removes it from the address bar. The same
  browser keeps the token (`localStorage`) so later saves update the same draft (and replace the token, which the server
  rotates on every save).
* **Browser drafts belong to someone.** The server's `load` answer carries an `owner` (a hash of the signed-in user, or
  `guest`); each local entry records the owner it was saved for, and is restored only to that owner. On a shared browser a
  signed-in user never gets another user's or a guest's answers or token: such entries are deleted when the page opens.
  Without an answer from the endpoint (it is off or unreachable) the script neither restores from nor writes to the
  browser. Two guests on one browser cannot be told apart: use *Start again*, or sign in.
* **Multi-step forms:** every field is restored, the visitor starts again at step 1. Rules (conditional logic) are
  evaluated again after the restore.
* Texts come from the module's bundle in the page's language (English, French, Portuguese; any other language gets
  English): `formidable-drafts{,_fr,_pt}.properties`, keys `fmdbdr.*`.

### How values are written back

As the jExperience prefill does: the prototype's `value` setter (React's own setter would hide the change from a hydrated
island), then bubbling `input` and `change` events, then `fmdb:logic-invalidate`. A hidden input that mirrors an island's
state (the range slider) also gets `formidable:prefill`. Checkboxes, radios and multiple lists are matched on their
values. The script waits for `formidable:ready`.

### Deleting

On `formidable:submitted` the script deletes the browser draft, the token and the server draft (it hands the request to
the event's `waitUntil`, so a redirect waits for it); on a reset it does the same. A draft the visitor never sends or
resets is deleted by the retention below.

## Install

Built for Formidable 0.6 (`formidable-engine=0.6` in `Jahia-Depends`), Jahia 8.2.2.0+, Java 17.

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
mvn clean package -pl formidable-drafts
curl -u root:<password> -F 'script=[{"installOrUpgradeBundle":"formidable-drafts-<version>.jar","autoStart":true},{"enable":"formidable-drafts","site":"<site key>"}]' \
  -F "file=@formidable-drafts/target/formidable-drafts-<version>.jar" http://localhost:8080/modules/api/provisioning
```

Enable it on every site whose forms use it. Nothing else to configure: the security-filter scope `formidable-drafts` is
shipped (`org.jahia.bundles.api.authorization-formidable-drafts.yml`).

## Configuration

`karaf/etc/org.jahia.modules.formidable.drafts.cfg`, copied there at the first start and **never overwritten** (a key added
in a later build must be added to the deployed file by hand); a change applies without a restart. A value outside its
range moves to the nearest bound.

| Key | Default | Meaning |
|---|---|---|
| `retentionDays` | 30 | days a server draft is kept, from its last save (1 to 365). An older draft is never restored, even before the cleanup removes it |
| `cleanupIntervalMinutes` | 360 | minutes between two cleanups, on every node (first run 5 minutes after the module starts) |
| `maxDraftBytes` | 65536 | largest draft, bytes of JSON; over it: 413 |
| `maxValueLength`, `maxFields` | 10000, 300 | longest single answer (characters), most answers in a draft; over: 413 |
| `maxDraftsPerForm` | 5000 | most drafts a form keeps on a site; a new guest draft past it: 503 (a signed-in visitor's own draft is always updated) |
| `savesPerMinute`, `loadsPerMinute` | 30, 60 | per client address; `savesPerMinute=0` switches the endpoint off |
| `newGuestDraftsPerHour` | 20 | new guest drafts per client address |
| `emailsPerHourPerIp`, `emailsPerHourPerSession`, `emailsPerDayPerRecipient` | 5, 3, 3 | resume-link e-mails; a budget of 0 switches the e-mail off |
| `maxDraftFiles` | 10 | most attachments a signed-in visitor's draft keeps (0 to 50); **0 switches attachments off** |
| `maxFileBytes` | 10485760 | largest attachment kept, in bytes (1024 to 104857600); over it: 413 and the file is not kept |
| `resumeLinkOrigin` | empty | the origin (`https://www.example.com`, no path) the e-mailed link is built on. When the module is enabled on sites with different hosts, list one origin per host separated by commas (`https://a.example,https://b.example`): the one whose host is the request's server name is used. **Empty switches the e-mail of the link off**, and a request to a host that no origin names gets the same answer: the `mail` op answers 404 `off`. An entry that is not a plain http(s) origin is ignored |

The limits are counted **per JVM** (a cluster counts per node) and per the client address the servlet container reports:
behind a reverse proxy make the container read `X-Forwarded-For` (Tomcat's `RemoteIpValve`), or every visitor shares one
address and one budget. An IPv6 client is counted on its /64 prefix. The e-mail needs `resumeLinkOrigin` and Jahia's mail
service configured (administration, *Mail server*); without the mail service the panel says e-mail is unavailable and
offers the copy.

## Storage

`/sites/<site>/formidable-drafts/<2 hex>/<key>`, in the **live** workspace only, node types `fmdbdr:draftsFolder`,
`fmdbdr:bucket`, `fmdbdr:draft` (properties `formId`, `kind` = `user` or `guest`, `values` = the answers as JSON, `savedAt`).
An attachment is an `fmdbdr:draftFile` child of its draft (`field`, `position`, `fileName`, `mimeType`, `size`, the binary
`data`; the node name is a hash of the field and position), so it shares the draft's ACL and is deleted with it (submit,
*Start again*, retention).

* The node name is the **key**: for a guest the SHA-256 of the token (the token is never stored, so a read of the
  repository cannot resume a draft); for a signed-in visitor the SHA-256 of `user:<user key>:<form id>` (one per user and
  form, and no user name in the repository). The first two hex characters are a bucket folder, so no folder holds more
  than a few thousand drafts.
* **Nobody else can read it.** The folder breaks ACL inheritance at creation and grants nothing: the site's reader role,
  authors and site administrators see nothing; only the system session of the endpoint and root do.
* **Results and Analytics never see it.** They read `/sites/<site>/formidable-results` only; a draft is of another node
  type, in another tree.
* **A site export that includes the live workspace does contain the drafts.** Checked on Jahia 8.2.3.7 by exporting a site
  with the live content (`includeLive`): the archive's `live-repository.xml` holds the `formidable-drafts` folder, its
  buckets and the drafts (answers as saved, node names are the SHA-256 keys, never a token); the `default` content
  (`repository.xml`) holds none, since a draft is written to live only. So the export is as sensitive as the Results it
  also contains: it is made by a server administrator, and importing it into another site restores the drafts there.
  Treat such an archive as personal data, and prefer an export without the live content when drafts are not wanted.
* **Retention.** `DraftCleanup` deletes every draft older than `retentionDays` (a JCR-SQL2 query on `savedAt`, in batches of
  500). Deleting a form does not delete its drafts: they expire.

### Why a system session (CLAUDE.md rule 1's exception)

A draft is a **public write on a node the visitor does not own and cannot read**: a guest has no JCR right on the site,
and a signed-in visitor has the reader role (`jcr:read_live`), which writes nothing. The caller's own session cannot
create the node, so `DraftStore` uses a system session in `live`, as a vote or a registration does, and only after the
caller has been checked:

1. the request is in the security-filter scope (a same-origin page);
2. the form was read **through the caller's own live session**: a visitor who cannot see the form gets 404;
3. the form carries the mixin and the module is enabled on its site.

The store writes only the draft node and its two folders, under names it builds itself (SHA-256 digests, never a string
the visitor sent) and values the filter below accepted. It never reads or changes any other node.

## The endpoint

`POST /modules/formidable-drafts/api`, body `application/json`, `{"op": ..., "formId": "<form UUID>", ...}`; the answer is
JSON, `Cache-Control: no-store`, `Referrer-Policy: no-referrer`.

| `op` | Also sends | Answers |
|---|---|---|
| `load` | `token` (a guest), `lang` | `{"signedIn", "owner", "canSave", "email", "retentionDays", "draft": {"values", "savedAt"}}` (no `draft` when there is none, it is expired or the token opens nothing; `values` only holds the fields the form declares now; `email` tells whether the resume link can be mailed). Works on a form that has only browser drafts, which then never has a `draft` |
| `save` | `values`, `token` (a guest, to update), `lang` | `{"saved": true, "savedAt", "signedIn", "retentionDays", "token"}` (`token` for a guest only: **always a new one**, and the one that was sent is deleted) |
| `delete` | `token` (a guest) | `{"deleted": true | false}` (the same for a wrong token) |
| `mail` | `token`, `email`, `path`, `lang` | `{"sent": true}` (404 `off` when no `resumeLinkOrigin` is set or none names the request's host; 400 `invalid` when the address is rejected or `path` is not a live page of the form's site that shows the form) |
| `file` | `field`, `position`, `lang` | the bytes of one stored attachment, `application/octet-stream`, `Content-Disposition: attachment`, `X-Content-Type-Options: nosniff` (404 when there is none, for a guest, or when attachments are off) |

For a signed-in visitor on a form with file fields, `load` also answers `"files": true`, `maxDraftFiles`, `maxFileBytes`
and `draft.files` (`[{"field", "position", "name", "type", "size"}]`), and `save` takes `keepFiles`: the file fields
whose restored files the visitor kept; every other stored attachment is deleted.

### Attachments

After a successful save, the page sends each new file in a request of its own: `POST` to the same URL, body
`application/octet-stream` (the file's bytes, nothing else), headers `X-Requested-With`, `X-Fmdbdr-Form` (the form UUID),
`X-Fmdbdr-Lang`, `X-Fmdbdr-Field`, `X-Fmdbdr-Position` (0 to 999, the file's rank in a multiple field), `X-Fmdbdr-Name`
(URI-encoded) and `X-Fmdbdr-Type`. The answer is `{"saved": true}`, 401 `unauthorized` for a guest, 404 when there is no
draft yet or attachments are off, 413 `too-large` past `maxFileBytes` (checked on `Content-Length` before reading, and
again while reading: a body that lies about its length is cut at the limit and nothing is stored), 413 `too-many` past
`maxDraftFiles`.

* **Signed-in visitors only.** A guest's draft is opened by a link that can be passed on; a file there would travel with
  it. A guest still gets the answers back and attaches the files again.
* **Only declared file fields** (`fmdbmix:fileField`, read from the published form, the same walk as the answers); any
  other field name is 400. The name is cut to its last path segment, control characters removed, 200 characters at most;
  the type must look like a media type, else `application/octet-stream`. The server never trusts either to serve the file:
  it is given back as a download, never rendered.
* **Same barriers as the JSON ops** (scope, `X-Requested-With`, exact media type `application/octet-stream`, `POST` only),
  the same save budget per address.
* **Restore** writes the files back with `DataTransfer` into fields the visitor has not filled yet, then raises `change`
  and `fmdb:logic-invalidate`, so the form's own file list and rules see them.

Every op also reads the form in the language `lang` (a validated language code), else the default language of the form's
site. Errors are `{"error": "<code>"}`: `forbidden` (403, outside the scope: another origin), `header` (403), `media-type` (415),
`invalid` (400), `too-large` (413), `not-found` (404: no such form for this visitor, the mixin or the module is off),
`unauthorized` (401: a guest on an authenticated-only form), `guests` (403), `rate-limit` (429), `full` (503),
`unavailable` (503: no mail service), `off` (404), `server` (500).

### What a save may hold

Only answers to fields the form declares, the same list for every visitor, read from the published form: every
`fmdbmix:formElement` that is not `fmdbmix:nonSubmittable`, minus **sensitive fields** (`fmdbmix:sensitiveField`: a
password and any type that declares the marker), **file fields** (`fmdbmix:fileField`) and **hidden inputs**
(`fmdb:inputHidden`). A name outside that list **refuses the whole save** (400, nothing stored): a forged request stores
nothing. An answer is a string or a list of strings (a checkbox group); anything else is 400; empty answers are dropped;
sizes are capped (`maxFields`, `maxValueLength`, `maxDraftBytes`, a body past twice the cap plus a small envelope is
refused unread). The page script also sends only those names, and the list reaches it in the settings block.

## Security decisions

* **CSRF (CLAUDE.md rule 13).** The endpoint is **not under the CSRF guard's `urlPatterns`**: like Formidable's own submit
  and field-action endpoints it is called by a published page, which carries no guard token, and a signed-in visitor gets
  no extra right from it. Four barriers stand in for the token, each refusing before any work: the security-filter scope
  `formidable-drafts` (`origin: hosted`: another site's request gets 403, the same-origin check Formidable's submit
  endpoint uses); the custom header `X-Requested-With`, which a browser cannot add cross-site without a preflight the
  endpoint never grants; the exact media type `application/json` (compared on its essence, so `text/plain;application/json`
  is 415); `POST` only. What a forged request could still reach is a signed-in visitor's own draft of one form, and only
  from a same-origin script, which could submit the form as well. No guard whitelist is needed or shipped.
* **Guest tokens.** 256 random bits (`SecureRandom`), base64url, generated by the server, sent in the body only (never in a
  URL a log would keep, never logged), stored as SHA-256. **A token is replaced on every save** (token fixation): a visitor
  who opened a link somebody else gave them (an attacker's) and then saved gets a new token, and the old key is deleted, so
  the person who gave the link can no longer read what the visitor typed. A client can never choose a token: an unknown one
  is treated as no token. A guessed token needs 2^256 tries and every miss costs a request
  against the per-address budget. The token of another form's draft opens nothing on this form. The secret lives in the
  URL fragment, so it is in no server log and no `Referer`. Anyone holding the link can read **and overwrite** that draft
  until it expires or is submitted: the panel says so.
* **The e-mailed link (abuse).** "Send me the link" could be turned into a spam or phishing relay, so the **server builds
  the link from things the caller does not control**: the origin is the operator's `resumeLinkOrigin` (with several sites, the one whose host is the request's server name, the
  same server name the page path is resolved with) and **no request
  header takes part**: `Host`, `X-Forwarded-Host` and `Origin` are set freely by any non-browser client (checked: with all
  three set to another host the request reaches the endpoint, and the link in the mail still names the configured origin),
  and the site's server name is no fallback. While the setting is empty, or names no origin for the request's host, the e-mail is off (the copy of the link remains).
  The page path the browser sends is used only if Jahia's URL resolver maps it, in the live workspace and for the caller's
  rights, to a page of the form's own site that holds or references the form; any other path is 400 (so the link can only
  lead to a page where the draft is restored, never to a page chosen by the caller). The link's secret is a token the
  caller proved to hold (the draft must exist, on this form); the subject and text are the module's own, nothing the
  visitor wrote. The address is read narrowly (`name@domain.tld`, no whitespace, quote, bracket, comma or semicolon: no
  header injection, no second recipient), without a regular expression. **Limits:** per client address and hour (5), per
  browser session and hour (3), per recipient address and day (3; counted on a hash, no address is kept), so a mailbox
  cannot be flooded from many addresses; the recipient's budget is spent only by a request that passed the sender's two.
  A refusal is 429 and still costs the sender its budget. The recipient is told in the text that they can ignore the mail.
  A failure of the mail service is logged without the exception's message (it may quote the address). Guest drafts are
  further limited per address and hour (20) and per form (`maxDraftsPerForm`, counted by a query on `formId`).
* **Data kept.** Answers (and, for a signed-in visitor, attachments) the visitor chose to save, for at most `retentionDays` after the last save, no user name, no IP,
  no e-mail address. A signed-in visitor's draft is removed by *Start again* or at submission. Document the retention in
  the site's privacy notice: a draft is personal data while it exists.
* **The browser draft** is on the visitor's device in clear text, like any form autofill: on a shared computer the visitor
  should use *Start again* (the notice offers it). It holds no password, file or sensitive field.

## Styling and accessibility

The notice, the panel and the live region have their own classes (`fmdbdr-notice`, `fmdbdr-panel`, `fmdbdr-live`...) in
`formidable-drafts.css`, which reads Formidable's variables (`--fmdb-btn-secondary-border`, `--fmdb-btn-radius`,
`--fmdb-form-actions-mt`, `--fmdb-form-actions-gap`, `--fmdb-btn-focus-outline-*`, `--fmdb-validation-error-color`), with
fallbacks that meet WCAG 2.1 AA (text 14:1; the focus outline 5.2:1); `--fmdbdr-bg` and `--fmdbdr-color` set the panel's
colours. For WCAG 2.1 AA: the notice and the save confirmation are `role="status"` regions, errors `role="alert"`; every
input has a visible label; the panel takes the focus (its title) when it appears; the e-mail field's error is
`aria-invalid`; everything works from the keyboard; a forced-colours rule keeps the borders.

## Troubleshooting

| Symptom | Cause |
|---|---|
| No button, nothing restored | the module is not enabled on the site, the form has no **Drafts** mixin, or both options are off. View source: the form is followed by `<script data-fmdbdr="<form id>">` |
| The button shows but save answers 404 `not-found` | the form is not published, or the visitor cannot read it |
| `403 forbidden` | the request is not same-origin (a call from another host, or a page on a host the security filter does not treat as hosted) |
| `429 rate-limit` for everyone | every visitor shares one address behind a proxy: see the note under Configuration |
| No e-mail choice in the guest panel, or `mail` answers 404 `off` | `resumeLinkOrigin` is empty (the default), invalid or names no origin for the page's host, or an e-mail budget is 0 |
| E-mail says unavailable | Jahia's mail service is off or not configured |
| `mail` answers 400 `invalid` for a good address | the page is not a live page of the form's site that shows the form (an unpublished page, another site, a path that resolves to nothing) |
| A draft is not restored | older than `retentionDays`; the form's field names changed since the save (a name that no longer exists is skipped); browser storage is blocked |
| Two buttons or panels on a page that shows the form twice (an embed document) | the render filter skips the include, wrapper and option renderings and the page script sets each form up once; if it still happens, the same form id is present twice in one document with different markup |
| Draft saved, but not on another device | a guest draft opens only with its link: send it to yourself |
