# CB portal migration (0.1.24)

The business services from cb-portal are exposed as JSON APIs. Administration uses
the existing Silmu JWT and an active `silmu_users` ADMIN. The Next.js repository
provides the browser UI; Thymeleaf is used only for email and PDF rendering.

## Setup

1. Configure the existing DB/JWT settings plus `.env.example` portal settings.
   `CARD_ENCRYPTION_KEY` and `CARD_SEARCH_HASH_KEY` are independent base64-encoded
   32-byte secrets. Keep them stable and backed up: changing them makes existing
   encrypted card/account numbers, attachments, and links unreadable or unmatchable.
2. Start the backend. Flyway applies migrations through V36; V1 is unchanged.
   Use a dedicated Silmu database, not an existing cb-portal schema.
3. Create an ADMIN explicitly with the existing `createUser` command if necessary.
4. Link that exact JWT login to portal permissions explicitly:

   ```bash
   export CB_ADMIN_LOGIN=admin
   export CB_ADMIN_NAME='Portal administrator'
   export CB_ADMIN_EMAIL='operator@example.com'
   export CB_ADMIN_GROUP=SUPER_ADMIN
   ./gradlew createPortalAdmin --console=plain
   ```

   This command does not overwrite users or create login credentials. Later page
   overrides are managed in the administrator screen. JWT role ADMIN alone does
   not grant portal access. No accounts are seeded during startup or migration.
5. Set `PORTAL_BASE_URL` to the public Next.js URL so statement and contract links
   open the correct frontend. Configure SMTP including `SMTP_FROM` before enabling
   `SMTP_ENABLED`. Enable `PORTAL_SCHEDULER_ENABLED` only when ready for scheduled
   issuance/reminders. Both default to false.

Use a persistent absolute `PORTAL_FILES` directory, writable by the backend and
shared by red/blue slots. Back up this directory together with the database and
secret keys. Existing deployment configuration remains in `docs/deployment.md`;
add these settings to its backend environment file before deploying this version.

## API and behavior

- `/api/portal/bootstrap`: visible pages and effective permissions.
- `/api/portal/users`, `/units`: users, shared login emails, additional statement
  recipients, units, multiple cards, account mapping, dates, points, limits, PINs.
- `/api/portal/mappings`, `/uploads/*`: bank-specific CSV/XLSX imports and an
  actor-scoped, expiring preview ticket; matching uses encrypted account indexes.
- `/api/portal/statements/*`: previous-month issuance, submissions, attachments,
  approval, waivers, mail history, configured accounting-workbook downloads.
- `/api/portal/spending`, `/risks/*`: annual/monthly totals, monthly incidents,
  unknown-month legacy counts, configurable A–F thresholds. The current policy counts
  each occurrence once: A 0–1, B 2–3, C 4–5, D 6–7, E 8–9, F 10+. Registration year
  does not override the grade, and absent manual incident records contribute zero.
- `/api/portal/contracts/*`: versioned multilingual templates, seals, drafts,
  signed snapshots and annual history PDFs.
- `/api/portal/management/*`, settings and export-template routes: effective page
  permissions, schedules, mail templates, workbook mappings and category codes.
- `/api/card/*`: separate scoped short-lived card JWTs, PIN change, statement
  editing/submission and contract read acknowledgement/signature. Admin JWTs do
  not replace card authorization; link expiry and current status are checked.
  Statement and contract email links open without PIN entry, scoped to that
  document only; these sessions cannot change the account PIN.

Card statement `/draft` and `/submit` accept `{ version, lines: [...] }` so
all edited transaction rows can be saved atomically. Submission validates the
effective category, project and content for every row before applying changes.
Foreign row IDs, duplicate IDs and stale versions are rejected. Existing
version-only submissions remain supported for clients with saved rows.
After submission, card users post `{ version, amount }` to `/api/card/points-usage`.
Null means unanswered, zero means no points requested. Positive whole amounts
cannot exceed either registered remaining points or the statement total (1:1).
The request is editable while SUBMITTED, uses the current version, and records an
audit event. It does not debit card balances or alter the statement total.
Statement details expose the current registered remaining points for the cards
included in their transactions, counting each card once; unknown values stay null.

Voucher entry supports the supplied bank withdrawal/deposit XLS layout, up to nine
allocation lines with individual transaction dates, presets, and account-specific
statement imports. Payroll and healthcare remain placeholders.
Accounting workbook configuration is linked from voucher entry. Production data,
old local databases, Excel imports and credentials are not part of this migration.
Historical approved statements must be migrated separately with an agreed data map.

## Uploads, reissuance and email history

The bank grid XLSX format accepts the exported timestamp, deposit, withdrawal,
description and balance columns without an approval number. Select a registered
account and transaction month. Preview tickets belong to the authenticated actor,
expire after 30 minutes, and change when rows are removed or restored. Confirmation
imports only the retained rows. Deposits are shown separately and may be excluded
or deducted. Duplicate rows and rows in other months are reported.

An enabled SMS option adds 100 CAS to each newly issued/reissued statement.
Reissuance keeps statement and line IDs, written details and attachments, includes
new transactions, records revisions, and requires resubmission and approval.
An overdue statement retains its single missed-deadline occurrence after submission
or an extended reissuance deadline.

The email outbox runs when SMTP delivery is enabled, independently of automatic
statement issuance. Requests are immediate queue entries, not future reservations.
SMTP connections allow 15 seconds to connect and 30 seconds for responses/writes.
Application health checks the database without opening SMTP sessions. Mail-server
delivery failures remain visible in recipient history and attempts; an external
mail outage can delay the outbox without taking portal health down.
Statement subjects support `{{month}}` (transaction YYYY-MM) and `{{unit}}`.
Bodies also support `{{link}}` and `{{due}}` (Korea date/time). Custom text is
HTML-escaped and preserves line breaks, with explicit clickable link placeholders.
Link/deadline footers are retained when the custom body omits their placeholders.
The mail history API shows request, scheduled, next-attempt and sent timestamps
in Korea time, delivery attempts and retryable failures. Issuance snapshots are
available at `/api/portal/statements/issued-history`.
Operators with `CB-SET-04/SEND` can cancel pending or failed statement emails
individually at `/api/portal/mail/history/{id}/cancel` or in a selection at
`/api/portal/mail/cancel` with `{ "ids": [...] }`. Cancellation atomically marks
only unclaimed jobs `CANCELLED`, records the actor and time, and keeps statements
and delivery history. Sent and sending jobs are unchanged. Cancelled jobs are
excluded from the waiting queue and cannot be retried or dispatched.
Before delivery, the public backend health route must identify the same database
instance at `PORTAL_BASE_URL/backend/api/card/health`. Keep the production origin
and persistent card encryption keys configured; localhost links do not work for
external recipients. The frontend must be deployed before enabling delivery.

An active JWT ADMIN still needs an explicitly created `admin_user` permission
link. A 200 response from login followed by 403 from `/api/portal/bootstrap`
means the business permission link is unavailable; deploying application code
does not create or reactivate administrator accounts.

## Verification

Settlement-to-voucher previews build the allocation memo as `business unit account
name (user name)`, for both transactions and SMS fees. Original project/content/
attendee text is not used. Import defaults use the selected account-name override
when a memo is not explicitly supplied. Explicit memo edits are still supported.
Saved line memos are exported to column L of the quick-voucher workbook.

V27 stores skipped voucher candidates in `voucher_source_exclusion`, keyed by
statement and transaction/fee source key. POST `/api/portal/vouchers/settlements/exclusions`
accepts accountId, month, itemsJson (key/version pairs) and restore. It requires
ACC-01 CREATE plus VIEW on CB-SET-04/05, matching source import. Both operations
validate account/month, unique keys and current statement versions under the same
locks as voucher import. Excluded keys are omitted from candidate counts/pages
and cannot be imported through a direct request. Restore removes only exclusion
metadata. Source lines, statement totals and SMS fees remain intact. Audit records
track EXCLUDE/RESTORE actions. Already-imported rows cannot be excluded/restored.

### Expense documents (EXP-01)

The health-checkup page imports the supplied XLSX roster layout and downloads a
blank registration template. V28 stores recipient details encrypted and rejects
invalid or duplicate entries before committing the upload.

The expense menu supports business trip plans, reports and expense claims. V26
adds the page permissions, encrypted document payloads and encrypted evidence-file
references. It creates no accounts. VIEW/CREATE/EDIT/DOWNLOAD permissions and active
JWT accounts are checked by the backend on every request.

`GET/POST /api/portal/expenses` lists/creates documents; GET/PUT `/{id}` reads/updates
them using a version check. Multipart POST `/{id}/evidence` accepts multiple `files`
on expense claims. Limits are 20 files, 20 MB each, 40 MB total per document. File
metadata is scoped to the document, and the existing encrypted private-file store
cleans new files on a rolled-back transaction. Evidence is uploaded after saving.

GET `/{id}/download` generates the completed template, and `?bundle=true` returns
the generated file plus all original evidence in a ZIP. GET `/{id}/evidence/{file}`
downloads an individual proof. Output names use document type, author and the
explicit document date in YYYYMMDD format. Paths/control characters are removed
from file names. Accounting vouchers and their XLS exports are separate features.

The supplied legacy Word forms were converted offline into sanitized DOCX templates;
the server needs no Office installation. Daily rows expand up to 60 entries. The
expense XLSX preserves the supplied data-sheet layout and logos, supports up to 68
expense rows, and computes the total. PNG/JPEG evidence is embedded proportionally
on a proof sheet; PDF and other originals are included in the ZIP. No OCR is performed.
Sample employee names, claims, hidden data and receipt images were removed from
shipped templates. The original name-lookup formulas causing #N/A are not carried
over. Trip references are entered as text; original submitted examples are not seeds.

ExpenseRendererTest reopens generated Office files and checks layout/data, extended
trip rows, totals, proof images and sanitized template content. PortalIntegrationTest
covers encryption, versions, validation, batch evidence, scoped downloads and access.

Run `./gradlew test bootJar` with `TEST_DB_URL` pointing to a disposable loopback
`silmu_test` database. Integration tests are skipped if that guarded URL is absent.
They cover current JWT permissions, CRUD, actual upload and approval, export codes,
scoped card sessions and signed contract PDFs.

For the frontend's real browser suite, first explicitly create its test ADMIN,
set `SILMU_E2E_USER_ID`, `SILMU_E2E_FILES` and the isolated `DB_*`/card keys, then run
`./gradlew preparePortalBrowser`. The fixture tool rejects non-loopback/non-test
databases. `portalBrowserLinks` exposes synthetic `@example.invalid` links only
to local test files. Neither command runs on application startup.

## CB payment resolutions

V29 adds CB-PAY-01 under CB cards. GET `/api/portal/payment-resolutions` returns
all registered card accounts, including suspended/closed registrations, grouped
by canonical bank and account number. A shared account appears once with all its
registered user names and business units. The response is not cached.

The amount-only screen calculates whole-won totals. POST `/download/resolution`
and `/download/transfer` under that endpoint accept a date, catalog fingerprint,
and selected account IDs/fingerprints with positive whole-won amounts (15 digits
maximum). Generation requires VIEW, CREATE and DOWNLOAD; the server resolves bank
and account data from registration, rejects duplicates/stale catalogs, and audits
viewing and downloads without recording account numbers in audit targets.

The resolution workbook reproduces the supplied title, approval boxes, grey grouped
headers, business units, account rows, author, date and total; empty amounts remain
blank. The bank workbook retains the supplied nine-column input schema, description
and bank-code sheets, with sample input and personal document metadata removed.
Only positive selected amounts are transferred to the input sheet. Bank codes and
account numbers are text to preserve leading zeros. Optional bank-description fields
respect the template's MS949 byte limits. Recipient is fixed to (주)캐스트이즈 as
in the reference image. Unknown bank names must be corrected in basic information.

Both XLSX files are generated on demand and named form_author_YYYYMMDD.xlsx. This
page does not persist drafts. PaymentWorkbookTest reopens both workbooks and checks
schema, exact amounts, leading zeros, optional text limits and print layout;
PortalIntegrationTest covers registrations, duplicate accounts, inactive accounts,
stale details, invalid amounts, unsupported banks, permissions and disabled users.

## Annual health-checkup planning

V30 adds annual BASIC/ADVANCED product cost and sale prices, with optimistic
versions, and encrypted individual selections keyed by recipient/year. ADDITIONAL
has no shared price: each person receives independent cost and sale amounts.
Prices are not seeded or copied between years. Editing a product recalculates
existing selections for that same year. Zero is an explicit valid price; unknown
prices remain null. Negative margins are retained. All monetary response fields
are decimal strings to preserve whole-won precision in browser totals.

GET `/api/portal/checkups/dashboard?year=2026` returns products, people and summary
counts/cost/sale/margin. GET `/checkups?year=2026` remains an array compatible with
the roster response and now includes the selected plan and computed amounts.
PUT `/checkups/products/{BASIC|ADVANCED}?year=2026` accepts cost, price and version;
PUT `/checkups/{id}/selection?year=2026` accepts kinds, additionalCost,
additionalPrice and version. First saves use a null/omitted version; updates use
the returned version. VIEW and EDIT grants are required to save, and active JWT
administrator checks apply. A missing VIEW cannot be bypassed with EDIT alone.

People are counted once per registered recipient, regardless of how many products
are selected. Planned people have a nonempty plan. Legacy import text is retained
in its registration year until explicitly replaced or cleared. Exact supported
product labels can be priced; unknown text or missing prices produces an unpriced
warning and null overall money totals, rather than implying free checkups. Legacy
plans do not automatically carry into future years. Selections remain separate
for every year; the encrypted original roster is preserved.

CheckupPlanningServiceTest covers multi-product totals, individual extras, zero
and negative margins, missing configuration, legacy plans, year isolation and
large exact totals. PortalIntegrationTest verifies actual MariaDB persistence,
encryption, price recalculation, independent years, clearing plans, input limits,
optimistic conflicts, page grants and disabled accounts.

## Checkup history and annual roster imports

V31 scopes the imported roster itself by checkup_year and identity hash. The same
person may be imported in several years without replacing contact details, original
plan text or financial selections in another year. Same-year duplicates reject the
whole import. Existing rows are assigned their creation year. Any preexisting
selection for another year receives a copied encrypted annual roster row and its
selection foreign key is remapped, preserving payload and version. The default
current-year column value keeps the preceding backend slot compatible during a
rolling switch; all new imports supply the year explicitly.

POST `/api/portal/checkups/import?year=2024` uses the selected history year; omitting
the year keeps current-year behavior. Dashboard/list requests return only that
year's roster. Per-person updates require both the recipient ID and matching year,
so guessing an ID from another year's screen cannot modify it. Product prices and
selection amounts continue to be scoped by year. No historical data is seeded.

Integration tests import the same synthetic person into 2024, 2025 and 2026, verify
isolated headcounts/plans/amounts, reject repeat imports and cross-year updates, and
check that 2027 remains empty. V31 was also exercised on a disposable V30 database
with an existing cross-year selection; both annual encrypted snapshots, selection
payload, version and remapped ID were checked before removing that test fixture.

## Optional roster fields, editing and export

Every roster value is optional. Completely empty data rows are ignored; nonempty
birth dates, gender and mobile numbers keep their existing format validation.
Employee name and relationship may be supplied independently. New templates omit
the required-field asterisks and imports accept both new and legacy headers.
Incomplete name/birth/gender identities receive separate opaque hashes, preventing
unrelated partial rows from being merged or rejected as the same person. Complete
identities continue to use the existing annual duplicate protection.

V32 adds the roster details version. PUT `/api/portal/checkups/{id}/details?year=2024`
accepts version, name, birthDate, gender, phone, employeeName and relationship. VIEW
and EDIT are required. Rows are locked and versioned; another year's ID is rejected,
all six values may be cleared, and the encrypted payload/identity hash are updated
together. Existing planned checkups and personal additional amounts are preserved
and remain editable through the selection endpoint. Completing an identity that
would duplicate another recipient is rejected without overwriting either row.

GET `/api/portal/checkups/export?year=2024` requires VIEW and DOWNLOAD. It emits the
selected year's current roster in the import layout, including the effective saved
planned-checkup text. Empty fields stay empty, DOB/phone are text, and names beginning
with '=' remain literal text. The filename is 건강검진명단_year_YYYYMMDD.xlsx. It is a
current roster export, not the original uploaded binary. The response is no-store;
audit targets contain year/count/IDs without personal details.

Unit and MariaDB integration tests cover missing fields, independent relationship
values, partial duplicate rows, old headers, safe export/reimport, metadata editing,
encryption, stale edits, completed duplicate identities, cross-year access, retained
selections and download/edit permissions.

## Birth-date and mobile separators

Imports and metadata edits ignore dots/hyphens in birth dates and mobile numbers,
then validate and store canonical digits as before. Thus 1996.01.01, 1996-01-01 and
19960101 share the same identity hash. Existing data requires no migration or rehash.
New templates use the birth-date label without the misleading eight-digit suffix;
legacy headers containing that suffix and required asterisks remain accepted.

GET `/api/portal/checkups/export` accepts independent `birthFormat` and `phoneFormat`
query parameters: DOT, DASH or PLAIN, with DASH as the API default. They only affect
XLSX text cells; stored data, headcounts, amounts and identity keys do not change.
Both 010 four-digit middle groups and legacy three-digit middle groups are preserved.
Blank optional values stay blank. The file can be reimported using any combination
of the supported output formats. Unknown format names return a bad request.

Workbook and MariaDB tests check accepted separators, calendar validity, canonical
identity/duplicate behavior, metadata edits, all nine export combinations, leading
zeros, legacy phone grouping and export/reimport without data changes.
## Editable annual checkup catalog

V33 adds an annual product catalog without changing imported roster data.
GET dashboard includes product names, active flags and catalogVersion.
PUT /api/portal/checkups/products?year=2026 accepts {products, version};
each product contains kind (stable ID), name, cost and price. Both amounts may
be null (unconfigured). ADDITIONAL keeps its per-person amount behavior.
The batch is validated and saved atomically with optimistic version checks.
Omitted products are archived with their last name and prices, and cannot be
newly selected. Existing selections remain priced and can be cleared. Inferred
legacy selections are bound to stable IDs before catalog changes. Existing
annual BASIC/ADVANCED prices remain effective until the catalog is first saved.
Custom IDs use CUSTOM_ followed by a client-generated UUID. Names and prices
are isolated by year; catalog edits require the existing VIEW and EDIT grants.

Birth-date import and detail edits also accept one-digit months/days, such as
1996.1.1, 1996-1-1 and 1996.01.1. A four-digit year is required. Valid dates are
zero-padded to the same canonical eight digits and displayed as YYYY-MM-DD.
Impossible and future dates remain rejected; compact seven-digit dates are not
guessed. Download format selection is unchanged.

## Annual internal costs

V34 stores an independent annual internal-cost list and optimistic version.
PUT /api/portal/checkups/internal-costs?year=2026 accepts {items:[{name,percent}],version}.
Names must be nonempty and unique; percentages are 0 through 100 with at most
two decimal places. The complete list saves atomically; an empty list clears it.
VIEW and EDIT are both required. Dashboard includes internalCosts (name, percent,
calculated amount), internalCostVersion and totals.internalCost. Each item uses
the same aggregate totalCost, rounded HALF_UP to whole won before summing.
Total margin is totalPrice - totalCost - internalCost. Unpriced rosters retain
null totals and item amounts. Rows retain their individual gross checkup margin;
internal costs are calculated once at annual summary level. Existing years have
no internal cost items until an administrator saves them. No prices or rates
are seeded or copied to another year.

## Roster collection status and filters

V35 adds collected (default false) and collection_version to each annual roster
recipient. PUT /api/portal/checkups/{id}/collection?year=2024 accepts collected
and version, requires VIEW plus EDIT, checks the year and uses an independent
optimistic version. Collection edits do not change detail or selection versions.
Dashboard and export accept payment=ALL|PAID|UNPAID, repeated products IDs,
gender (empty, male/female Korean label, or UNSET), and search up to 100 characters.
Products use OR semantics, with NONE for unassigned/unrecognized products.
Different filters combine with AND. Catalog IDs include archived products.
Name, employee, relation, plan, date and phone text are searched case-insensitively.
Totals and internal costs are recalculated from matched recipients; exports use
the same filters. No filter retains the complete annual view.

## Composed menu mail

V36 adds menu-scoped recipient books (HEALTHCARE, CAS), immutable mail requests
and links to the existing mail_log outbox. STATEMENTS uses active statement
users? primary/additional emails. No contacts or messages are seeded. Endpoints
under /api/portal/message-mail/{STATEMENTS|HEALTHCARE|CAS} expose options,
contacts, send, history and delivery retry/cancel, using each page?s VIEW, EDIT
and SEND permissions. No SEND permission is granted automatically.
Subjects/bodies and recipient snapshots are frozen per request; body and
snapshots are encrypted. Request UUID plus canonical payload hash provides
idempotency per requesting actor. Different payloads cannot reuse the same key.
Up to 1,000 recipients and 5,000 expanded addresses are accepted atomically.
Each address has an independent delivery row. The existing dispatcher and
scheduler handle SMTP and retries. Registered addresses and active recipients
are rechecked at dispatch; removed or changed contacts are not delivered.
Statement messages renew expired links and expand name, month, unit, due and
link placeholders. Other menus support name replacement and no automatic
patient/payroll attachments. Text is HTML-escaped; no raw HTML is accepted.
Old statement deliveries are parsed to editable plain text and secret URLs are
replaced with link placeholders. Their original audit records remain unchanged.
Integration verification uses silmu_test and mock JavaMailSender only.
