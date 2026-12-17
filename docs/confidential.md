# formidable-confidential: a Sensitive switch on any field

The **Sensitive** switch (`fmdbcfmix:sensitive`) lets an author mark a form field as confidential: the visitor's
answer is checked, then thrown away. It is never stored, so it is in no answer, no result and no export; it is never
sent in an e-mail, to analytics or to jExperience, and never written to a log. Only a form action built to receive
sensitive values gets it. Module `formidable-confidential`, no Java: a node type definition, its labels and one
Content Editor layout. Requires `formidable-engine` 0.6, `formidable-elements` and `formidable-extended-inputs`
(the mixin extends their field types).

## For the contributor

Edit a field, open **Field settings** and turn on **Sensitive** (after *Field actions*). Publish the form. The
switch is on a text, e-mail, phone or text area field, a number, a slider, a rating, a scale, a date, a date and time,
a colour, a choice (list, radio buttons, checkboxes, cards) and a switch. Turn it off to store the answer again; the
answers already received are not changed, and the ones received while it was on are gone for good.

The field still behaves as a field for the visitor: it is required if you say so, and the format, the length, the
pattern and the options are checked at submission as for any other field.

## What it does not store

| Where | A sensitive field's value |
|---|---|
| The stored answer (**Save to JCR**), the Results page and its CSV and JSON exports | Not stored |
| The notification e-mails (**Email notification**, **Email Form Content**, `${fieldName}` in a subject or a body) | Left out: `${fieldName}` renders as nothing |
| **Forward Data** and every other action that does not opt in | Not given |
| The submission response, and so jExperience | Not in it |
| The logs | Not written |

**The limit: the value is gone after the submission.** Nobody, an administrator included, can read it afterwards, and
a visitor cannot be sent it back. Use it for what you only need to look at once (an identifier checked by an action,
a password), never for what you must keep (a consent: that field type is not offered).

## Which actions receive it

Only a form action that opts in from Java (`ContextualFormAction#sensitiveFieldsConsumed`), or a field action that
declares `consumesSensitiveValues`. Today:

- **Create account** and **Sign in** (`formidable-accounts`): they read the password from a sensitive field. A field
  marked **Sensitive** is offered in their *Password field* list, a plain field is not. Such a field leaves their
  *E-mail field* and *Login field* lists.
- The actions of the Formidable core and of the other modules of this repository (Save to JCR, e-mails, Forward Data,
  Create content, Redirect, PDF copy, the CRM connectors, the flight check) do not receive it. The PDF copy lists no
  sensitive field.

With none of them on the form, a sensitive field is checked and dropped, which is what you want for a value that must
not leave the browser's request.

## What changes on the field

The Formidable engine treats a field carrying the marker as it treats a password:

- it is never a source of the **Conditional display** rules (see the warning below);
- its **Map to the visitor profile** setting is ignored (nothing is sent to jExperience);
- the engine logs a warning **once per field type, and once per rule, for as long as the server runs** (a static set,
  not one line per submission): `declares both fmdbmix:sensitiveField and fmdbmix:textField` on a text or text area
  field, the same with `fmdbmix:profileMappableField` on most types, and `Broken logic source` for a rule. They are
  expected: the field types are not sensitive by design, only the field is;
- a **field action** on the field runs only if its type opts in, its verdict is not cached and `${value}` in its
  message is empty.

**Warning: do not turn it on for a field that other fields depend on.** A choice field (list, radio buttons,
checkboxes, cards) is the usual source of a **Conditional display** rule. When the source is sensitive, the engine
treats the rule as broken and the fields that depend on it as hidden, **and skips their required check**: a field you
made mandatory can then arrive empty and the submission is accepted. The editor shows nothing: only the server log
says `Broken logic source for logicId ...`. Checked live: a required text area shown only when a list says
*support*: without the switch, *support* and no text is refused (HTTP 400); with the switch on the list, the same
submission is accepted (HTTP 200). The tooltip of the switch says so. The module does not refuse the switch on such a
field: a check at save would only catch the field saved after its rule, not the rule added later, and the engine's
rules are stored in a format the core does not publish.

## A WARN in the log is expected

With Formidable engine 0.6.0 the startup or form check logs a WARN from `FormFieldMetadataCollector`, such as
`declares both ... Remove fmdbmix:textField`, on a text-like field that carries the Sensitive switch. This is expected with
this module and is not a misconfiguration: the Sensitive mixin is added on purpose to a field that is also a text field.
Do not remove either mixin to silence it.

## Field types left out

| Type | Why |
|---|---|
| **File** (`fmdb:inputFile`) | The engine hands the uploads of a sensitive field to no action: the file would be received and thrown away |
| **Hidden** (`fmdb:inputHidden`) | Its value is set by a script or a profile prefill, not typed by the visitor |
| **Consent** (`fmdbext:consent`) | Its value is the proof the visitor agreed, which a form has to keep |
| **Password** (`fmdbext:password`) | Sensitive already |

## How it works

The engine tests `fmdbmix:sensitiveField` with `isNodeType` on the field, mixins included. The module's mixin
extends it, so adding `fmdbcfmix:sensitive` to a field makes that field sensitive; no code runs in the module. The
mixin declares no property. Its layout, `META-INF/jahia-content-editor-forms/forms/fmdbcfmix_sensitive.json`, puts the
switch in the *Field settings* section after *Field actions*; the label and the tooltip are in
`formidable-confidential{,_fr,_pt}.properties`.

Adding or removing the mixin changes the field in the edit workspace; publish the form for the live site to follow.

## Not done

- No warning in the editor when a sensitive field sits in a form that stores answers: the answer is simply left out.
- No refusal of the switch on a field that is the source of a conditional display rule (see the warning above).
- Marking a field type sensitive for good is the job of the type's own module (`> fmdbmix:sensitiveField` in its CND).
