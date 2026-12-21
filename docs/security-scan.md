# Security scan baseline

Every release runs the Jahia semgrep rules (`jahia-security-scan`, `tools/semgrep-harness/rules/jahia`, a private
repository, so the scan is a local step of the release pull request) over the whole tree:

```bash
semgrep scan --metrics=off --config <jahia-security-scan>/tools/semgrep-harness/rules/jahia \
  --exclude node_modules --exclude target --exclude tests .
```

A release passes when the scan reports nothing beyond the findings below. A new finding is fixed, or read and added here
with its reason, in the same pull request. Lines are those of the 0.1.1 release (rules at `jahia-security-scan`
`efb6c898e`); when code moves, update the line, not the verdict, unless the code around it changed.

## 0.1.1: 40 findings, all false positives

The 36 of 0.1.0 below, with their lines updated, and four new `jahia-sys-session-attacker-key` in `DraftStore`, the draft
attachments of 0.1.1 (`files`, `retainFiles`, `saveFile`, `copyFile`): the same reasons as the other draft methods.

## 0.1.0: 36 findings, all false positives

Most findings are `jahia-sys-session-attacker-key`: a system session whose path or key the rule cannot prove server-side.
Each one below either writes visitor data on a node the visitor cannot own (the exception of AIStartupKit rule 1), with the
path built from server-side or pattern-checked values after a check on the caller, or only reads.

| Rule | Where | Why it is not a vulnerability |
|---|---|---|
| sys-session-attacker-key | `formidable-accounts/.../account/JahiaAccountDirectory.java:136` | A visitor signing up writes its own `jnt:user` under `/users`, which it cannot own. CAPTCHA or protected form, rate limits, address and password rules come first; the group is a plain name from the configuration's allow-list and is refused when it gives back-office access. |
| sys-session-attacker-key | `JahiaAccountDirectory.java:237` | Read-only, returns a boolean; a back-office account gets the same refusal as a wrong password, and the check is rate-limited. |
| sys-session-attacker-key | `JahiaAccountDirectory.java:396` | Removes the account this same request just created (identifier from the server), after a mail failure. |
| sys-session-attacker-key | `JahiaAccountDirectory.java:409` | The token must be `UUID.43 characters`; nothing is written unless the node is a pending `jnt:user`, not expired, and the SHA-256 of the secret matches in constant time. Rate-limited. |
| gqluser-getproperty-no-allowlist | `JahiaAccountDirectory.java:370` | The property name is the constant `activationExpires`, compared on the server, never returned. |
| action-param-echo, open-redirect | `formidable-accounts/.../activation/VerifyServlet.java:83` | `Location` is the activation page stored on the user (a contributor's page, resolved on the server), checked by `RedirectTargets.sameOriginPath`; nothing from `t` is echoed. |
| sys-session-attacker-key | `formidable-content/.../platform/JahiaCategories.java:50` | Read-only; the root is the author's category on the form field; submitted values are compared by name, never used as a path. |
| sys-session-attacker-key | `formidable-content/.../platform/JahiaSubmitterProfiles.java:62` | Guests refused; site key from the author's folder, pattern-checked; the user name is the session's own, a bind variable. |
| sys-session-attacker-key | `formidable-content/.../store/JcrContentWriter.java:139`, `:144` | A signed-in reader with no write right creates a submission (rule 1 exception); the folder comes from the action and must be readable in the user's own live session; node names are slugs; references come only from validated sources. |
| sys-session-attacker-key | `JcrContentWriter.java:179` | Publishes only the identifiers this call created (rule 2). |
| sys-session-attacker-key | `JcrContentWriter.java:420` | Rollback removes only the identifiers this call created. |
| gqluser-getproperty-no-allowlist | `formidable-content/.../platform/JahiaSubmitters.java:46` | The property name is the constant `j:organization` of the submitter's own user. |
| action-param-echo, mail-header-injection | `formidable-pdf/.../servlet/ReceiptServlet.java:74` | The token only selects a map entry; the file name is built on the server from `[A-Za-z0-9-]` and a hex reference; an HTTP header, not a mail header. |
| action-param-echo | `ReceiptServlet.java:76` | Writes the server-rendered PDF; nothing from the request is echoed. |
| sys-session-attacker-key | `formidable-cases/.../cases/CaseViews.java:312` | Site and form from the rendered field node; `?case=` must match `CaseRef` (`[A-Z]{1,8}-\d{4}-\d{6,9}`); nothing is shown before the group and step checks. |
| sys-session-attacker-key | `CaseViews.java:485` | Runs only after the caller is the case's applicant; reads labels of the form the server stored. |
| sys-session-attacker-key | `formidable-cases/.../cases/JahiaGroupDirectory.java:61`, `:72`, `:105` | Read-only lookups (group exists, members' addresses for a notification, the applicant's address) on names the server stored or the editor configured and a pattern checked. |
| sys-session-attacker-key | `formidable-cases/.../cases/JcrCaseRepository.java:113` | Site from the form node (`getResolveSite()` in the engine); the reference is built from a valid prefix, the year and a counted sequence, after the sign-in and group checks. |
| sys-session-attacker-key | `JcrCaseRepository.java:172`, `:183`, `:215` | `ref` is pattern-checked twice, so no path traversal; type, step, group and approver are checked before any change. |
| sys-session-attacker-key | `JcrCaseRepository.java:264` | Query values are the caller's own user name or group names (pattern-checked, quotes doubled), confined to the site folder. |
| sys-session-attacker-key | `formidable-drafts/.../drafts/DraftStore.java:141`, `:173`, `:200` | Site from a form the caller's live session read; the key must be 64 hex characters (SHA-256 of a 256-bit secret, or of the user and form); ownership also requires the form to match. |
| sys-session-attacker-key | `DraftStore.java:219`, `:245`, `:281`, `:355` (0.1.1) | Attachments of a signed-in visitor's own draft: the same key and site checks; the child node name is a hash of a field the published form declares as a file field and a position of at most three digits, so nothing from the request reaches a path. The servlet calls them only for a signed-in caller who owns the draft of this form; the file is returned as a download, never rendered. |
| sys-session-attacker-key | `DraftStore.java:434` | The form id must be a UUID, quotes doubled, site pattern-checked. |
| sys-session-attacker-key | `DraftStore.java:480` | Scheduled cleanup, no request input. |
| sys-session-attacker-key | `formidable-review/.../service/DefaultReviewService.java:96` | The `asSystem` wrapper; every call comes after `requireReviewer(site)` and a read of the same node in the caller's session; actions on approval run as guest. |
| graphql-admin-no-permission | `formidable-salesforce/.../graphql/GqlSalesforceField.java:71`, same in `formidable-hubspot` (`GqlHubspotField`) and `formidable-efficy` (`GqlEfficyField`) | The rule matched the `isCreateable()` getter by its name. The type is only built by `objectFields`, which calls `requireEditor(contextPath)` (signed in, the user's own session, `jcr:modifyProperties` on the action, list or form) first; it holds CRM schema metadata, no credential. |
