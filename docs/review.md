# formidable-review: approve answers before they go to the CRM or ERP

A reviewer approves or rejects each answer of a form, and only the **approved** answers are sent on. The answers stay
where Formidable already keeps them (the **Save to JCR** action); this module adds a review status to each answer, a
second list of actions that run **on approval**, a permission and a role, a GraphQL extension and a screen on the
**Results** page. It changes nothing in the Formidable core and nothing at submission: an answer with no status is
**new**, and the actions of the form run as before. Module `formidable-review`, Java and a UI extension (React 18,
Moonstone). Requires `formidable-engine` 0.6, `graphql-dxm-provider` and app-shell 4.0 or later.

## How it works

1. The visitor submits the form. The form's own actions run (the **actions** list): **Save to JCR** stores the answer,
   an e-mail may tell the team. Nothing else changes.
2. A reviewer opens **Form Results**, selects the form and clicks **Review answers**. The screen lists the answers with
   their status and a filter by status (new, in review, approved, rejected), paged.
3. The reviewer opens an answer and can **assign** it (to himself or to another reviewer: the answer goes *in
   review*), then **approve** or **reject** it, with notes. A decision is final.
4. On **approve**, the module runs the actions of the form's second list, **Actions on approval**, in order, with the
   values the answer stored. On **reject** no action runs.
5. The screen shows what each action did: done, failed (with the error), or not run yet. A failed action can be run
   again by the reviewer; an action that succeeded never runs again for that answer.

Put the CRM or ERP actions (Salesforce, HubSpot, Efficy, or any form action) in **Actions on approval** instead of in
the form's **actions** list: the data then leaves Jahia only once a person approved it.

## Set up

1. Deploy the bundle and enable **Formidable Review** on the site (Modules and extensions of the site).
2. On the form, turn on **Approval before the CRM** (the mixin `fmdbrvmix:approvalActions`, a switch in the form's
   editor; it creates the list **Actions on approval**) and add the actions to that list: in the Page Builder, from the
   zone **Actions on approval** under the form (its own **New** button, then the action type), or from the content
   tree of the form. Keep **Save to JCR** in the
   **actions** list: without stored answers there is nothing to review. Publish the form: the review reads the form
   in the live workspace and refuses to approve an answer whose form is not published.
3. Give the reviewers the permission. The module ships the permission `formidableReviewResults` (under *site-admin*,
   so site administrators hold it) and the role **Form results reviewer** (`form-results-reviewer`: opens jContent,
   reads the site, holds the permission, writes no content). Grant the role **to a group, on the site**.
4. Let the group see the results of the form: grant it Formidable's own role **Form Results Reader**
   (`fmdb-results-reader`) on the form and publish the form. The engine copies that grant to the form's results entry
   when the form is published.

The two rights are **both required, on every call**: **seeing** the results of a form (the engine's role, per form, kept
on its results entry) and **deciding** on them (this module's permission, per site). A reviewer with the permission but
without the reader role on a form cannot list, read, assign, decide or retry its answers: each call reads the answer
in the **caller's own live session**, and the platform refuses what that session cannot read (*Permission denied*).
Neither right implies the other.

The permission file is imported before the role file, so the role's grant is not empty. If you grant the permission to
a role created by an earlier script, flush the caches or restart Jahia: a role stored before its permission existed
answers *no* to everyone until then.

## The actions on approval

- **Where they show.** In the Page Builder, a zone **Actions on approval** follows the form, under Formidable's own
  zone of the actions on submission, with the same look: the actions in their run order, each one selectable to edit
  it, the button that adds one, and a call-out when the list is empty. The zone exists in edit mode only; preview and
  live render the form unchanged.
- **Which actions.** Any form action installed on the server (the engine's e-mail actions, Create content, the CRM
  connectors, a custom one). They run in list order, with the stored values and files, **once** per answer; the first
  failure stops the list, and **Run the failed actions again** continues from there.
- **What they receive.** The actions read their settings and the submitted values, as at submission. Each action
  runs in **its own live session of the guest user** (never a system session, and never the reviewer's: the engine API
  hands an action the visitor's session, and an action such as Create content reads its user and its read rights from
  it). While the action runs, the platform's current user is the guest too (restored afterwards), and the request it
  receives is the reviewer's request wrapped so that it has no HTTP session, no principal and no remote user; its
  headers, parameters and address are still the reviewer's call. The submitter is not recorded, so there is nothing
  else to hand. The language is the answer's.
- **Actions that cannot run on approval.** There is no browser response (the response is null) and no visitor. The
  module refuses, by node type, **Create content** (`fmdbcnt:createContentAction`), **Create account**
  (`fmdbacc:createAccountAction`), **Sign in** (`fmdbacc:signInAction`), **Redirect** (`fmdbred:redirectAction`, and the engine's own `fmdb:redirectAction`) and the
  engine's **Save to JCR** (`fmdb:save2jcrAction`, which would store a second answer), and formidable-cases' **Case
  step** (`fmdbcs:caseStepAction`, which checks the signed-in user's group). The screen marks them in the
  list ("Needs the visitor who submitted"), and a run of one is recorded as failed with that reason, in the reviewer's
  language, instead of running. Leave them in the form's **actions** list.
- **Sensitive values.** A value marked **Sensitive** (the Sensitive switch) is never stored, so an action that needs
  one (Create account, Sign in) **cannot wait for approval**. The screen marks such an action ("Needs a sensitive
  value, which is never stored") and a run of it fails with that message instead of running without the value.
- **An action that hides its errors.** The CRM connectors have a *failSubmissionOnError* setting: off, they log an error
  and report success. The review then shows *Done*. Leave it on for the actions on approval, so a failure is seen and
  can be retried.
- **One session per action.** An action that fails leaves nothing unsaved behind: its session is discarded, and the
  record of the failure is written without the writes of the failed action.
- **Another reviewer holds the run.** When another call is running an action of the same answer, this call stops at
  that action and the screen says so ("Another reviewer is running an action of this answer right now"); reload and
  retry later.
- **Not run twice.** Each action has a run record on the answer (`run-<action id>`, type `fmdbrv:actionRun`) saved as
  *running* before the action starts. Approving twice is a no-op; two reviewers who approve or retry at the same moment
  run each action once (calls for one answer are serialised, and the repository refuses a second record of the same
  name across cluster nodes). A record left *running* for more than ten minutes (the server stopped in the middle)
  counts as failed and can be retried: an action interrupted at that moment may have reached the CRM, so check there
  before retrying.

## The statuses

| Status | Meaning |
|---|---|
| new | No status stored: every answer is new at submission, nothing was written |
| in review | Assigned to a reviewer, not decided |
| approved | Approved; the actions on approval ran or can be retried. Final |
| rejected | Rejected; no action ran. Final |

A decision cannot be reversed: approving a rejected answer, or the reverse, is refused. Approving an approved answer
again does nothing and shows the actions' state.

## Security model

- **The permission is checked on the server, on the site node, before anything is read or written.** Every GraphQL
  field of the extension, query and mutation, asks the calling user's own session whether he holds
  `formidableReviewResults` on `/sites/<site>`; a guest, an unknown site and a missing permission get the same
  *Permission denied*. The check is in the code and not in `@GraphQLRequiresPermission`, which checks the root node. A
  user who holds an editor role on the site but not this permission is refused.
- **Reads are the caller's.** After the permission check, the list, the count, the answer and the list of actions on
  approval are read in the **caller's own live session**: a reviewer who may not read the answers of a form in Results
  (no reader role on the form, so none on its results entry) gets *Permission denied*, the same as for a form that does
  not exist.
- **Writes are the system's, after that read.** The answers are written by visitors and the reviewer has no write
  right on them, so the module writes the review fields with a **system session, only after the caller's read of that
  answer succeeded** (the one case where a system session writes on behalf of the user), only the review fields and the
  run records, each value validated (status from a fixed
  list, notes limited to 4000 characters with control characters removed, the assignee a valid username who himself
  holds the permission). **The username of the reviewer is recorded** on every decision (`reviewDecidedBy`) and run
  (`ranBy`), since a system session leaves no trace of its own.
- **Only an answer of the site's results can be reached.** An identifier is accepted only for a `fmdb:formSubmission`
  under `/sites/<site>/formidable-results/`; any other node answers *Permission denied*, so the answer does not tell what
  it found. The answers of a form are found from its results entry, which is read by walking the entries (the
  `parentForm` property is not indexed).
- **CSRF.** The module adds no endpoint besides GraphQL. The writes are mutations of the `Mutation` root, taken by
  `POST` behind the platform's same-origin check on the `Origin` header and the session cookie; nothing is whitelisted.
  The screen calls them from jContent with the user's session. Every write also needs the permission above, so a
  forged request from a user without it is refused.
- **Actions never get a system session** (see the actions on approval): a guest live session, so that an action that
  checks the user's rights protects something.
- **Notes and values are text.** The screen shows submitted values and notes as text only (never as HTML).
- **Personal data.** The review fields and the run records are on the answers, so an export of the site with its live
  workspace carries them, like the answers.

## The screen

**Form Results**, select a form: the toolbar has **Review answers**, shown only to a user who holds the permission.
It opens a dialog with the filter buttons (each with its count), the answers (date, status, assigned to, the first
answers' values) and, on the right, the selected answer: its values, files, the **Actions on approval** and their
state, and **Your decision** (notes, **Approve**, **Reject**, **Assign to me**, assign to a username, **Release**). **Approve** and **Reject** ask for a
confirmation first (a decision is final). When the form has an action that cannot wait for approval, the screen says so
above the buttons. Dates follow the language of the back-office; the texts of the server's refusals and of a failed
run are translated by code. Texts: namespace
`formidable-review`, key `review` (English, French, Portuguese).

## GraphQL

Root field `formidableReview` (queries and mutations are separate classes).

```graphql
{ formidableReview {
    canReview(siteKey: "<site>")
    answers(siteKey: "<site>", formId: "<form id>", status: "approved", offset: 0, limit: 25) {
      totalCount  counts { status count }
      answers { id status submittedAt assignee decidedBy preview { name values } } }
    answer(siteKey: "<site>", answerId: "<id>") { id status notes files actionsProblem notice values { name values }
      actions { actionId name type state message messageKey attempts ranBy needsSensitiveValue dependsOnSubmitter handlerAvailable } }
    approvalActions(siteKey: "<site>", formId: "<form id>") { actionId name type needsSensitiveValue dependsOnSubmitter handlerAvailable } } }

mutation { formidableReview {
    assign(siteKey: "<site>", answerId: "<id>", assignee: "<username or empty to release>") { id status }
    decide(siteKey: "<site>", answerId: "<id>", decision: "approved", notes: "...") { id status notice actions { name state message } }
    retryActions(siteKey: "<site>", answerId: "<id>") { notice actions { name state message attempts } } } }
```

`decision` is `approved` or `rejected`. `limit` is capped at 100. A row of a list carries its values **cut**, as
`preview`; the single answer carries them **in full**, as `values` (two names, so that a client cache never replaces the
full values with the cut ones). Actions are keyed by `actionId`, not `id`, for the same reason. A refusal carries a
`code` in the error `extensions` (and `params`): `denied`, `decisionFinal`, `changedElsewhere`, `formNotPublished`,
`onlyApprovedRetry`, `assigneeCannotReview`, `invalidUsername`, `invalidStatus`, `invalidDecision`, `notesTooLong`,
`repository`; the message is English. The `messageKey` of a failed run is `dependsOnSubmitter`, `needsSensitive`,
`noHandler` or `guestCannotRead`; `notice` is `busy` when another call holds an action. Dates are ISO 8601 strings. An action's `state` is
`pending`, `running`, `success` or `error`.

## Limits

- **A decision is final**, and an action of a CRM is not undone by anything here.
- **The form must be published** to approve an answer and to list its actions on approval.
- **Sensitive values are not stored**, so the actions that need them cannot be on approval; nor can the actions that need the visitor (listed above).
- **The answers must be kept** (the **Save to JCR** action): there is nothing to review otherwise.
- **The list of actions on approval is read when the answer is approved.** Changing the list afterwards does not change
  an answer already approved, except that a retry runs the actions the list holds then and have not succeeded.
- **One results entry per form.** An answer stored before the form was moved or re-created is reviewed under the entry
  it is in.

## Install

Built for Formidable 0.6 (`formidable-engine=0.6` in `Jahia-Depends`), Jahia 8.2.2.0+, app-shell 4.0+, Java 17.

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
mvn clean package -pl formidable-review -am
curl -u root:<password> -F 'script=[{"installOrUpgradeBundle":"formidable-review-<version>.jar","autoStart":true},{"enable":"formidable-review","site":"<site key>"}]' \
  -F "file=@formidable-review/target/formidable-review-<version>.jar" http://localhost:8080/modules/api/provisioning
```

Nothing else to configure.
