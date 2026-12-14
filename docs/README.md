# Documentation of formidable-extended-actions

One page per family (one module each). The repository (requirements, build, layout) is described in the [README](../README.md); release notes
are in the [CHANGELOG](../CHANGELOG.md). Generic Formidable documentation (form pipeline, sensitive fields, error codes, the
form action SPI) stays in the [Formidable repository](https://github.com/Jahia/formidable/tree/main/docs).

| Page | For | What it covers |
|---|---|---|
| [accounts.md](accounts.md) | administrators, authors | Create account and Sign in: the configuration file, the permission `formidableAccountsActions`, the sign-up and sign-in forms, e-mail activation, what is and is not protected, troubleshooting |
| [content.md](content.md) | administrators, authors | Create content: the folder and group model, the mapping (a selector, one row per property), files, the security model, a worked example, troubleshooting, the Java layout |
| [redirect.md](redirect.md) | authors, developers | Redirect: send the visitor to a page or a path of the site after a submission, what is refused, troubleshooting |
| [flight-check.md](flight-check.md) | authors, administrators | Flight number check: the field action, airport autofill, the AeroDataBox key and the own airline's schedule, the lookup endpoint |
| [drafts.md](drafts.md) | administrators, authors | Drafts: answers kept in the browser, Save and continue later, the resume link, retention, the endpoint and its security |
| [offline.md](offline.md) | administrators, authors, developers | Offline forms: a signed-in person fills a form with no network, the answers wait in the browser and are sent when online; what works offline, set-up, the security model and data at rest, limits, browsers tested |
| [embed.md](embed.md) | administrators, authors, developers | Embed a form on another website: the embed address, the sites allowed to frame it, the host-page script and its event, guest forms only, troubleshooting |
| [confidential.md](confidential.md) | authors, administrators | Sensitive switch: mark any field so its value is checked, then never stored, mailed, logged or sent to analytics; which field types, which actions receive it, the limit |
| [cases.md](cases.md) | administrators, authors, developers | Cases: steps filled by different groups, approval, the summary field, My applications, the security model, the cfg, limits |
| [review.md](review.md) | administrators, reviewers, developers | Review of answers: approve or reject each answer before it goes to the CRM or ERP, the actions on approval, the permission and role, the Results screen, GraphQL, the security model, the limits |
| [crm-connectors.md](crm-connectors.md) | everyone | What the three CRM families share (connections as operator configuration, the mapping selector, the GraphQL extension, error policy, security) and how they differ |
| [salesforce.md](salesforce.md) | administrators, authors, developers | Create Salesforce Lead: Connected App and JWT setup, the connection file, authoring, value conversion, errors, security, troubleshooting |
| [hubspot.md](hubspot.md) | administrators, authors, developers | Create HubSpot Contact: private app token, the connection file, authoring, errors, security, troubleshooting |
| [efficy.md](efficy.md) | administrators, authors, developers | Create Efficy Opportunity: the tenant token, the field catalog, person lookup, authoring, errors, security, troubleshooting |

Test material (Cypress specs and mock CRM servers, not wired yet): [../tests/README.md](../tests/README.md). A demo site
that uses the PDF copy and the flight check: [../demo/skylantern-forms/README.md](../demo/skylantern-forms/README.md).

## Module ids, resource bundles, namespaces

Each family is a module of its own: enable on a site only the ones it uses.

| Family | Module id (enable it on the site) | Resource bundle (editor labels, tooltips, visitor sentences) | UI extension i18n namespace and keys |
|---|---|---|---|
| Accounts | `formidable-accounts` | `formidable-accounts{,_fr,_pt}.properties` | no UI extension |
| Content | `formidable-content` | `formidable-content{,_fr,_pt}.properties` | `formidable-content`: `contentMapping` |
| Redirect | `formidable-redirect` | `formidable-redirect{,_fr,_de,_es,_pt}.properties` | no UI extension |
| Flight check | `formidable-flight-check` | `formidable-flight-check{,_fr}.properties` | no UI extension (a script on the form's page) |
| Drafts | `formidable-drafts` | `formidable-drafts{,_fr,_pt}.properties` | no UI extension (a script on the form's page) |
| Offline | `formidable-offline` | `formidable-offline{,_fr,_pt}.properties` | no UI extension (a script and a service worker on the form's page) |
| Embed | `formidable-embed` | `formidable-embed{,_fr,_pt}.properties` | no UI extension (scripts on the form's embed page and on the host page) |
| Confidential | `formidable-confidential` | `formidable-confidential{,_fr,_pt}.properties` | no UI extension |
| Cases | `formidable-cases` | `formidable-cases{,_fr,_pt}.properties` | no UI extension |
| Review | `formidable-review` | `formidable-review{,_fr,_pt}.properties` | `formidable-review`: `review` |
| Salesforce | `formidable-salesforce` | `formidable-salesforce{,_fr}.properties` | `formidable-salesforce`: `leadMapping` |
| HubSpot | `formidable-hubspot` | `formidable-hubspot{,_fr}.properties` | `formidable-hubspot`: `contactMapping` |
| Efficy | `formidable-efficy` | `formidable-efficy{,_fr}.properties` | `formidable-efficy`: `opportunityMapping` |

Bundles are under `formidable-<name>/src/main/resources/resources/`, locale files (`en.json`, `fr.json`) under
`formidable-<name>/src/main/resources/javascript/locales/`.

| What | Value |
|---|---|
| Accounts activation link | `/modules/formidable-accounts/verify?t=...` |
| OSGi PIDs | `org.jahia.modules.formidable.accounts`, `...offline`, `...salesforce-<id>`, `...hubspot-<id>`, `...efficy-<id>` |

Security scan baseline of each release: [security-scan.md](security-scan.md).
