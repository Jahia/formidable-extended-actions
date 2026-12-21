# Changelog

## 0.1.1 (2026-12-21)

### New features

* **Review** - the Page Builder shows a form's **Actions on approval** in a zone under the form, like Formidable's own
  zone of the actions on submission: the actions in run order, each one selectable, the button that adds one, and a
  call-out when the list is empty. Until now that list was reachable from the content tree only, so an editor looking
  at the form in the Page Builder saw the actions on submission and no sign of a CRM action waiting for approval. Edit
  mode only; preview and live are unchanged.
* **Drafts** - a signed-in visitor's server draft now keeps the **attachments** too: after Save and continue later, the
  files come back in their fields on the next visit, from any device, and the notice says so. Until now a draft kept the
  answers only, so a visitor had to attach every file again before sending. Files are stored as `fmdbdr:draftFile`
  children of the draft (same closed ACL, deleted with the draft), sent one per request as `application/octet-stream`
  behind the endpoint's existing barriers, and given back only as a download. Guests and browser drafts still keep no
  file. Two new settings in `org.jahia.modules.formidable.drafts.cfg`: `maxDraftFiles` (10; 0 switches attachments off)
  and `maxFileBytes` (10 MiB). An existing deployed file does not get them and the defaults apply.

### Compatibility

* The UI extensions are built with `@jahia/vite-federation-plugin` 0.2 and Vite 8, and take React, i18next and
  `@jahia/ui-extender` from app-shell 4 instead of bundling them. The five modules that have one (content, the three CRMs
  and review) declare `app-shell=4.0` in `Jahia-Depends` and no longer start on an earlier app-shell. App-shell 4.0 runs on every
  Jahia 8.2.2.0 or later.

### formidable-embed

- **The form's scripts now load in the embed page.** On an `.ajax` address Jahia writes the scripts a form asks for (its
  CAPTCHA, the PDF copy button, personalization) only when the request carries `includeJavascripts`: `embed.js` adds it, and
  the embed page defers those scripts so they run once the form is in the page. Before, a form with a CAPTCHA could not be
  submitted from another website.
- **The embedded forms can take the site's look.** Two settings beside the allowed websites: **Stylesheets of the embedded
  forms** (paths on the Jahia server, such as the template set's stylesheet) and **Classes around the embedded forms** (the
  class the template set's form rules hang on, `ctpl-addon` for classic-templates). Labels in EN, FR and PT.

## 0.1.0 (2026-12-14)

First release of `formidable-extended-actions`: the form actions that no longer live in the Formidable core repository
(`Jahia/formidable`), gathered in one repository as independent modules, one per family. Node types, properties,
PIDs, GraphQL fields, selector types and module ids are those of the separate modules.

### Compatibility

* **Built against the released `formidable-engine` 0.6.0.** The modules were written against a pre-release build whose
  API changed before the release: `PageLinks.pathOf` became `urlOf`, `RedirectTargets.pathOfReferer` became
  `pathOnServer`, `consumesSensitiveValues()` became `sensitiveFieldsConsumed()`, and `VisitorMessages`,
  `RedirectTargets.returnPath` and the visitor text of a refusal are gone. On 0.6.0 the Create account and Sign in
  actions failed to start (`NoSuchMethodError`). Accounts, Content and Redirect are ported; a refusal now shows the
  form's own error message, since the engine sends no text with a failed action.

### New features

* **Drafts** - a new module (`formidable-drafts`, form mixin `fmdbdrmix:drafts`) lets a visitor leave a form and come
  back: answers kept in the browser as they type, and a Save and continue later button that keeps a draft on the server
  (one per signed-in user and form, restored automatically; for a guest a secret resume link with the token in the URL
  fragment, which can be e-mailed under rate limits). Passwords, sensitive fields, files and hidden inputs are never
  kept; drafts are deleted on submission and after `retentionDays` (default 30,
  `org.jahia.modules.formidable.drafts.cfg`). The e-mailed link uses the configured origin whose host serves the page
  (`resumeLinkOrigin` takes a comma-separated list); a host with none is not offered the e-mail. See [docs/drafts.md](docs/drafts.md).
* **Offline forms** - a new module (`formidable-offline`, form mixin `fmdboffmix:offline`, **Available offline**) lets a
  signed-in person open a long form once and fill it on a device with no network. Only for a form that requires sign-in
  (`fmdbmix:authenticatedOnlyForm`) and has no CAPTCHA; the block is added on the live site only. A service worker (served by
  the module, registered with the scope of the one page, and answering only that page) keeps the page; the answers and attached
  files wait in the browser (IndexedDB), restored on an offline reload, with a visible list "N answers waiting to be sent".
  Back online the person **loads** a waiting answer into the form (only when the server confirms they are the person who saved
  it; a stepped form goes to its last step), checks it and **submits it as usual**, so every server check and action applies:
  an ended session keeps the answer and asks to sign in, a refusal keeps it with the message, a failure that may have run
  actions keeps it as "may have been partly sent" and asks a confirmation. Passwords, Sensitive fields and hidden inputs are never
  kept. When the owner endpoint answers anything but its own 200, nothing of the device is restored or listed. The cache is per
  signed-in person; another person signing in on the browser deletes the previous person's cached pages, and their answers too
  when the form has "Delete waiting answers at sign-out" on (the default). Limits in age and size, and the sign-in and sign-out
  paths, in `org.jahia.modules.formidable.offline.cfg`. See [docs/offline.md](docs/offline.md).
  Run in Chromium, Firefox and WebKit. The page notices a connection that comes back without an `online` event
  (Firefox), and a browser that cannot store an attached file in IndexedDB (WebKit) keeps the text and asks the person to
  attach the file again. A server that stops answering (a weak network, a paused server: the device still says it is
  online) no longer leaves the page blank or the form empty: the worker answers the page's kept files at once and gives up
  quickly on the ones it does not keep, and the page treats a server silent for 5 seconds as offline (answers kept, Submit
  queued), asking again every 15 seconds. While the device is online, the kept page opens only when the server confirmed its
  owner within the last 30 minutes, and answers in progress come back only in a tab that confirmed its owner, so a shared browser
  never shows a previous person's page or answers to the next one. A waiting answer loaded in one tab is read again before it
  fills the form, and the other tabs redraw their list. A visitor who is not signed in sees only the line asking to sign in, without an empty
  frame below it.
* **Embed a form on another website** - a new module (`formidable-embed`) serves one form as a bare page for an iframe
  at `<form path>.embed.html.ajax`, sends `Content-Security-Policy: frame-ancestors 'self' <allowed websites>` on those
  responses only (also from Jahia's cache), and ships `embed.js` for the host page (the iframe takes the form's title,
  its height follows the form, a `formidable:submitted` event fires on the iframe). The allowed websites are a setting
  of the site (`fmdbemb:embedSettings`, `allowedHosts`, origins only, `http` for localhost only). Guest forms only:
  browsers block third-party cookies. See [docs/embed.md](docs/embed.md).
* **Review of answers** - a new module (`formidable-review`) lets a reviewer approve or reject each answer of a form
  before it goes on. A form mixin (`fmdbrvmix:approvalActions`) adds a second list, **Actions on approval**, for the CRM
  or ERP actions: they run once, with the stored values, when an answer is approved, and never when it is rejected; a
  failed action is shown with its error and can be run again, one that succeeded never runs twice; a slow action holds up only its own answer. The answers get a
  status (new, in review, approved, rejected), an assignee, notes and the reviewer's name. A reviewer needs the
  permission `formidableReviewResults` (role **Form results reviewer**) on the site and the right to read the form's
  results: answers are read with the reviewer's own session, and a system session writes the review fields only after
  that read. Each action on approval runs in a guest session of its own, with the guest as the current user; actions that need the visitor who submitted
  (Create content, accounts, redirects, Save to JCR) are refused with a recorded message. A GraphQL extension (`formidableReview`) and a
  **Review answers** button on the Results page (English, French, Portuguese). An action that needs a sensitive value
  cannot wait for approval. See [docs/review.md](docs/review.md).
* **Sensitive switch** - a new module (`formidable-confidential`) adds a Sensitive switch (`fmdbcfmix:sensitive`) to a
  field. The value is checked, then never stored, mailed, logged or sent to analytics or jExperience; only an action
  that opts in (Create account, Sign in) receives it, and nobody can read it after the submission. File, hidden,
  consent and password fields are not offered. See [docs/confidential.md](docs/confidential.md).
* **Cases** - a new module (`formidable-cases`) for multi-party processes: a Case step form action (case type, step
  position, allowed group, next group and page, approval, may read earlier steps) makes step 1 create a case and later
  steps, filled by other groups, add to it; the server checks the group and that the case is at that step, and the applicant never decides their own case waiting for
  approval, whatever the step's settings. A Case summary
  field shows the earlier steps the user may read, and a My applications component lists the user's cases and the cases
  waiting for the user's groups, never from the HTML cache. Cases are visitor data written to `live`, not published;
  mails to the next group and to the applicant use only the origin set in `org.jahia.modules.formidable.cases.cfg`. See
  [docs/cases.md](docs/cases.md).
* **Flight number check** - a new field action (`fmdbflt:flightCheckAction`, module `formidable-flight-check`) checks
  a flight number as the visitor leaves the field and at submission: against the site's own airline schedule
  (`ownFlights`, empty by default) or AeroDataBox through RapidAPI (the operator's key in
  `org.jahia.modules.formidable.flightcheck.cfg`). With the flight date given, the page fills the departure and arrival
  airports into the fields the contributor picked and says the route. AeroDataBox is asked for the flight departing on
  that date. See [docs/flight-check.md](docs/flight-check.md).
* **Demo** - `demo/skylantern-forms`: a Formidable demo site seeded by script (contact, event registration with
  jExperience prefill, a three-step baggage claim with the flight check and the PDF copy), sample answers spread over
  four weeks, and a copy of the claim form restyled by its Custom CSS (Formidable's tokens, then layout).

* **PDF copy** - a new action (`fmdbpdf:pdfCopyAction`, module `formidable-pdf`) gives the visitor a PDF of what
  they submitted, with a reference and the time of the submission. A download button appears with the confirmation
  message, once every action of the form succeeded. The copy is kept in memory for 30 minutes by default
  (`org.jahia.modules.formidable.pdf.cfg`) and nothing is written to the repository. See [docs/pdf.md](docs/pdf.md).

* **Accounts** - `signInBackOfficeAccounts` (off by default) lets the Sign in action sign in back-office accounts by their
  user name, for instances where they have neither a second factor nor SSO on the platform's login (a demonstration).
* **Accounts** - Create account (`fmdbacc:createAccountAction`) and Sign in (`fmdbacc:signInAction`), with optional e-mail
  activation, the abuse limits of `org.jahia.modules.formidable.accounts.cfg`, the `allowedGroups` allow list and the
  `formidableAccountsActions` permission. From Jahia/formidable#406 (branch `feat/create-content-action`, the reviewed
  state).
* **Content** - Create content (`fmdbcnt:createContentAction`): a signed-in submitter's form becomes a content node of a chosen
  type with its uploaded files, written in a folder their group is entitled to, then published. From Jahia/formidable#415.
* **Redirect** - Redirect (`fmdbred:redirectAction`): once the submission is accepted, sends the visitor to a page of the site
  (a weak reference, its URL built in the visitor's language) or a same-origin path; never another host. Proposed in
  Jahia/formidable#432 as `fmdb:redirectAction`, which keeps only the mechanism (`FormActionResult.redirect`, `RedirectTargets`,
  `PageLinks`, the island's navigation).
* **Salesforce** - Create Salesforce Lead (`fmdbsfdc:createLeadAction`), the `SalesforceLeadMapping` selector and the
  `formidableSalesforce` GraphQL query. From the CRM connector branch of Jahia/formidable
  (`feature/crm-connector-actions`, commit 336c045).
* **HubSpot** - Create HubSpot Contact (`fmdbhs:createContactAction`), `HubspotContactMapping`, `formidableHubspot`. Same origin.
* **Efficy** - Create Efficy Opportunity (`fmdbeff:createOpportunityAction`), `EfficyOpportunityMapping`, `formidableEfficy`.
  Same origin.

* **Content Editor layouts** for Create account, Sign in and Create content: what defines the action first (Content), the
  rest in an **Action settings** section (rank 1.07) of titled fieldsets: after sign-up or sign-in, password rule, e-mail
  activation, messages; files, who owns it, companion files, publication. `scripts/check-editor-forms.mjs`, run by the build,
  fails when a property of a laid-out action is not placed exactly once.
* **Create content mapping selector** (`ContentMapping`): one row per property of the chosen content type, then of the stored
  files, each filled from a form field, the files of an upload field, a fixed value, the submitter, their organization or the
  page the form was sent from; stored as one JSON document, `mapping`, which replaces the eight text settings `titleField`,
  `fieldMappings`, `fileMappings`, `fileProperties`, `fixedValues`, `submitterProperty`, `organizationProperty`,
  `pageProperty`. A field is remembered by node, field key and name: a renamed field keeps its row. The content type and the
  file mixin are chosen from the types of the site's modules (`formidableContentTypes`, `formidableContentFileMixins`).

* **Content stories** - the Create content mapping fills a full editorial story (`docs/content.md`, "Stories"):
  * **Categories**: a **Categories** row (`j:defaultCategory`, listed for every content type; the action adds
    `jmix:categorized`) filled from a choice field in category mode (`fmdbmix:categoryOptions`: the submitted node names are
    looked up among the direct `jnt:category` children of the field's root, read as the system user in live; an unknown name
    refuses the submission, a category is never created) and/or from the page's own categories (`source: "pageCategories"`,
    copied as they are); several rows are united.
  * **Rich text**: a form field that fills a rich-text property (`richtext` selector) is converted from plain text to escaped
    HTML (`<p>` per blank-line paragraph, `<br>` for a single break).
  * **The submitter's profile**: the mixin `fmdbcntmix:submitterProfile` (`submitterUser`, addable to any content in the Content
    Editor; labels and tooltips in English, French and Portuguese) and the row source `submitterProfile`, which references the
    submitter's profile content (a bound JCR-SQL2 query under `/sites/<site of the content folder>`, node type constraints
    applied; none found writes nothing; several for a single property write none).
  * **A single image**: a file stored for a single weak reference with a node type constraint (`image < jmix:image`) is checked
    against it before the write (a PDF is refused with the invalid-value sentence instead of failing the save); every `image/*`
    file is stored as a `jmix:image`, also WebP and SVG, which the JDK cannot size.
  * The selector offers the Categories row, the two category sources and the profile source, and its labels are shipped in
    English, French and Portuguese (`locales/pt.json` is new).

### Changes against the separate modules

* **Six independent modules**, not one bundle: `formidable-accounts`, `formidable-content`, `formidable-redirect`, `formidable-salesforce`,
  `formidable-hubspot`, `formidable-efficy` (group `org.jahia.community.modules`; the `dev-unsigned` profile is gone). A Jahia
  installs only the families it uses. The root `formidable-extended-actions` is the aggregator pom and the Yarn workspace root;
  no jar of that name is built.
* Module ids, resource bundles (`resources/<module id>{,_fr,_pt}.properties`, labels and visitor sentences together) and UI
  extension i18n namespaces are those of the separate modules: the accounts guard checks that the site enabled
  `formidable-accounts`, the selectors read the namespaces `formidable-salesforce`, `formidable-hubspot`, `formidable-efficy`
  and `formidable-content`.
* One `definitions.cnd` per module (its namespaces declared once, only its types) and one UI extension per module that has a
  selector (content, salesforce, hubspot, efficy), each registering only its own selector types.
* `Jahia-Required-Version` is per module: 8.2.3.0 for `formidable-accounts` (the sign-in needs `AuthenticationService`, so
  it is compiled against Jahia 8.2.3.2), 8.2.2.0 for the others. `Jahia-Depends` is what each family needs: `graphql-dxm-provider`
  only on the three CRMs.
* `scripts/check-editor-forms.mjs` checks the forms of every module against that module's own `definitions.cnd`.
* The UI extensions are built with the versions the Formidable core resolves (`@jahia/vite-federation-plugin` 0.1.1,
  `@jahia/ui-extender` 1.2.0, `graphql` 16.13.2, `@module-federation/vite` 1.12.3), pinned exactly; `@apollo/client` stays
  at the host's 3.14.0. A lock resolved from scratch (plugin 0.1.3, ui-extender 1.3.0) broke jContent on a real Jahia.
