# Cases (formidable-cases)

Multi-party processes on a public site: a case passes through several forms, filled in turn by different groups, with an
optional approval, and the applicant follows it in a **My applications** page. Back to the [documentation index](README.md).
Sending a finished case to a CRM or ERP is out of scope (the CRM connector actions can follow the last step form).

| Piece | What it is |
|---|---|
| **Case step** (`fmdbcs:caseStepAction`) | a form action, one per step form: which case type, which step, which group may fill it, where the case goes next |
| **Case summary** (`fmdbcs:caseSummary`) | a field of the step form (server-rendered, never cached): shows the earlier steps the user may read and carries the case reference |
| **My applications** (`fmdbcs:myApplications`) | a component: the signed-in user's cases and the cases waiting for the user's groups, with a link to the step page |

A case is stored as visitor data, **written straight to `live` and never published**, under
`/sites/<site>/formidable-cases/<year>/<reference>/step-<n>`: reference `PREFIX-YYYY-NNNNNN` (a yearly sequence), the
applicant, the status and, per step, the values, who filled it and when.

Statuses: **In progress**, **Waiting for approval**, **Approved**, **Rejected**, **Completed**. The step a case is at is
stored on the case (`currentStep`) and decides which form may be filled; the lists show the status, not the step number.
The language of the submission that started the case is stored too: the applicant's mails are sent in it.

## Set-up for the editor

Build one form per step (the required fields are the same for every user of a step). Enable `formidable-cases` on the site.

1. **Step 1 form.** Add the **Case step** action as the **first** action of the form. The actions run in list order: when
   it is not first, **every submission is refused (500) but the actions placed before it have already run** (a Save to
   JCR above it would have kept the data). The Case summary field of a later step shows a warning in the editor when
   its form's action is not first, is missing, or is misconfigured; a step 1 form has no such field, so check the order
   there by hand. Set: case type key (1 to 40 of `[a-z0-9-]`, the same on every step form of the process), reference
   prefix (1 to 8 capitals, default `CASE`),
   step position **1**, the group the case goes to next, and the page of the next step form (a page: the picker offers
   pages only). Tick **Next step is an approval** when the next group approves. When that page is deleted later, the case
   still moves and the mails go out without a link.
2. **Later step forms.** Add the same action with its step position (2, 3, ...), the **allowed group**, and the next
   group and page (none on the last step). Add a **Case summary** field to the form: it carries the case
   reference, which the page receives as `<step page>.html?case=<reference>` (My applications and the mails build that
   link). Tick **May read earlier steps** to let that group see the earlier steps in the summary.
3. **Approval step.** Tick **Approval step** and name the decision field (a select with the values `approve` and
   `reject`) and optionally the comment field. Approve moves the case on (or ends it as Approved on the last step);
   reject ends it as Rejected. The applicant cannot approve their own case.
4. **Applicant visibility.** The applicant always sees step 1; tick **Shown to the applicant** on a step to let them see it.
5. Put a **My applications** component on a page, and (recommended) require authentication on every step form with the
   Authenticated only form mixin. A guest is refused either way, with a different answer: **401** from the engine when the
   form has the mixin, **403** from the action when it does not.
6. **Mail.** Optional. Set `linkOrigin` (below) to have a link in the mails to the next group; without it the mails
   carry no link.

Groups are Jahia groups (site or global); a user is a member through nesting too. Roles are not used.

## Security model

* **CSRF.** A step is submitted through the Formidable engine's endpoint (`/modules/formidable-engine/form-submit`), not
  through a `.do` action of this module, and the engine's API scope grants that endpoint only to requests whose `Origin`
  or `Referer` is the Jahia server itself (`origin: hosted`). A cross-origin request, such as a page on another site
  posting an approval with the approver's cookie, is refused before the action runs (403, `FMDB-011`). This module adds
  no endpoint of its own and no servlet.
* The server decides, always: the group of the step, the case reference, the case being at that step, the case type.
  A non-member gets 403 whether or not the reference exists (nothing is disclosed). A case at another step, or finished,
  gets 409; a malformed reference 400; an unknown reference of a member 404; an applicant approving their own case 403.
* The case reference is read from the submitted summary field and checked against a strict pattern before it reaches a
  path or a query; queries use escaped literals.
* The write is made by a system session on `live` after those checks (visitor data written by an action for users who do
  not own the node); every step records the username. The case folder is created with ACL inheritance broken and nothing
  granted, so no site reader, editor or guest can read it: a read with the user's own session finds no node there (checked
  on 8.2.3.7 for the applicant, an approver, a step user, an outsider and a guest, with a system session as the
  control), and GraphQL answers "Permission denied". Only this module's code reads it, with a system session, after its
  own checks, and then shows each user only what the rules above allow. Administrators with the root role can read it.
* Sensitive fields (`fmdbmix:sensitiveField`) never reach the module and are never copied.
* The applicant reads their own cases; a step's group reads the earlier steps only when **May read earlier steps** is set.
* Links in mails: only from `linkOrigin`; never from Host, X-Forwarded-Host or Origin.
* Limits: cases started per user and hour (429), size of one answer and number of answers (413).
* The summary and My applications views are never cached (`cache.expiration=0`): their output depends on the user.

## Configuration

`org.jahia.modules.formidable.cases.cfg` (deployed once to `karaf/etc`): `linkOrigin` (empty = no link in mails),
`maxMailRecipients` (50), `casesPerUserPerHour` (20), `maxValueLength` (10000), `maxFields` (300).

## Limits and notes

* A case's data is in the repository and in a site export that includes live: treat it as personal data. There is no
  retention: delete old cases yourself.
* Files are not stored by this module. Mails are plain text: the mails to a group are in the language of the
  submission that moved the case, the applicant's mails in the language of the submission that started it.
* The per-user limit on new cases counts a case once it is created, per JVM: parallel requests of one user can overshoot
  it slightly, and on a cluster each node counts for itself.
* Step order is by the position number; skipping a step is not supported; a rejected case cannot be reopened.
* The Case step action must be the first action of its form (see the set-up: earlier actions have already run when it refuses). It must also come first so the case is saved before later actions run: when a later action fails, the case
  already exists and a resubmission creates a second case.
* A group name means the global group of that name when there is one, else the site's group; membership, the waiting list
  and the mails all use that one group.
* Texts: `formidable-cases{,_fr,_pt}.properties`.
