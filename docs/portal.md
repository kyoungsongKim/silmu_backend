# CB portal migration (0.1.19)

The business services from cb-portal are exposed as JSON APIs. Administration uses
the existing Silmu JWT and an active `silmu_users` ADMIN. The Next.js repository
provides the browser UI; Thymeleaf is used only for email and PDF rendering.

## Setup

1. Configure the existing DB/JWT settings plus `.env.example` portal settings.
   `CARD_ENCRYPTION_KEY` and `CARD_SEARCH_HASH_KEY` are independent base64-encoded
   32-byte secrets. Keep them stable and backed up: changing them makes existing
   encrypted card/account numbers, attachments, and links unreadable or unmatchable.
2. Start the backend. Flyway applies migrations through V28; V1 is unchanged.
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
  unknown-month legacy counts, configurable A–F thresholds; first-year grade F.
- `/api/portal/contracts/*`: versioned multilingual templates, seals, drafts,
  signed snapshots and annual history PDFs.
- `/api/portal/management/*`, settings and export-template routes: effective page
  permissions, schedules, mail templates, workbook mappings and category codes.
- `/api/card/*`: separate scoped short-lived card JWTs, PIN change, statement
  editing/submission and contract read acknowledgement/signature. Admin JWTs do
  not replace card authorization; link expiry and current status are checked.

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
