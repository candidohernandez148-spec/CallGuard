# CallGuard Reputation API (Cloudflare Workers + D1)

This is an **optional reputation service**, not part of the call-screening critical path. Kotlin + Rust remain authoritative on the device. A network outage, timeout, malformed response, or unavailable API must never block or reject a call.

## Cost and data-source policy

CallGuard is operated under a **free-only** rule:
- The CallGuard community database is the primary reputation source. One canonical E.164 number has one permanent aggregate record; repeat submissions increment counters and category totals.
- Do not purchase, subscribe to, scrape, or import paid commercial phone-number databases. Do not use Truecaller data or PROFECO/REPEP marketing-suppression lists as fraud intelligence.
- External signals are optional. Import them only when the data is genuinely available at no charge, its reuse terms explicitly permit this use, and the source can be accessed through an authorized method. Record the source and reuse basis; keep external signals separate from community votes.
- Do not infer permission merely because a website is publicly viewable. No paid API, account upgrade, or billable service may be enabled without the owner's explicit approval.
- Cloudflare's free allowances have quotas and can change. Monitor usage; if the service would require a paid tier or incur charges, pause the optional reputation service rather than upgrading automatically. This project cannot promise that a third-party host will remain free forever.


## Endpoints

- `GET /healthz` — service health.
- `GET /report` — Spanish-language community report form with Turnstile, explicit consent, searchable international country selector, and automatic phone formatting/validation powered by `intl-tel-input` and libphonenumber metadata. Mexico (`+52`) is selected by default; users can choose another country or paste a full international number.
- `POST /v1/reports` — normalizes and validates the submitted phone number server-side with `libphonenumber-js` before writing it. Formatting variants resolve to the same canonical E.164 key.
- `GET /admin` — private report review panel; requires the `ADMIN_API_TOKEN` Worker secret to use its API.
- `GET /v1/admin/reports` — authenticated, paginated list of unique numbers with total and per-category counts; requires `Authorization: Bearer <ADMIN_API_TOKEN>`.
- `GET /privacy` — privacy notice for report submission.
- `GET /v1/reputation?numbers=%2B14155552671,%2B442071838750` — batch lookup; 1–20 canonical E.164 numbers.
- `POST /v1/reports` — submit a community report. Requires a valid Cloudflare Turnstile token.

The API stores one permanent record per canonical phone number. The report form uses `intl-tel-input` (version pinned in the hosted page) for the searchable country selector and as-you-type formatting; its phone utilities are loaded from jsDelivr. The Worker independently validates and canonicalizes the received value with `libphonenumber-js`, so the browser is never trusted as the source of truth. Every accepted report increments that number's total and the counter for the selected category; different reports may select different categories. Existing per-submission data is consolidated by migration `0003_unique_permanent_numbers.sql`, preserving total and category counts. There is no scheduled expiry or 180-day retention limit. A `reported_spam` signal requires at least three submissions and at least 60% agreement in one category across the number's full report history. These are submission counts, not verified unique contributors: the service does not identify users, and repeated or coordinated submissions may exist. Therefore this threshold is a volume-based advisory signal, not proof of independent community consensus. Otherwise the result is `insufficient_consensus` or `unknown`. **Unknown does not mean safe. A community signal is advisory and must never automatically block a call.**

Supported categories: `SCAM` (possible fraud), `IMPERSONATION` (identity impersonation), `TELEMARKETING` (sales and advertising), `ROBOCALL` (automated calls), `DEBT_COLLECTION` (debt collection), `SURVEY` (surveys), `SILENT_CALL` (silent or abandoned calls), `HARASSMENT` (harassment or threats), and `OTHER` (other unwanted calls). Existing reports retain their original category codes when migration `0002_expand_report_categories.sql` is applied; no historical report is silently reclassified.

## Deploy from a phone with GitHub Actions

No computer, terminal, Node.js, or Wrangler installation is required. The repository includes a manual deployment workflow at `.github/workflows/deploy-reputation-api.yml`.

1. In the Cloudflare dashboard, open **Workers & Pages → D1 SQL Database** and create a database named `callguard-reputation`. Copy its database ID.
2. Create a Turnstile widget in Managed mode and allow the exact hostname `callguard-reputation-api.hernandezcm165.workers.dev`. The hosted form at `/report` supplies the `community_report` action in the widget markup. Turnstile does not run natively in Android; a future native-app flow would need a carefully reviewed WebView integration.
3. Create a Cloudflare API token with only the permissions needed to deploy Workers and manage D1 for this account. Do not use the Global API Key.
4. In the GitHub repository, open **Settings → Secrets and variables → Actions**.
5. Under **Variables**, add:
   - `CLOUDFLARE_ACCOUNT_ID` = your Cloudflare account ID.
   - `CALLGUARD_D1_DATABASE_ID` = the D1 database ID from step 1.
6. Under **Secrets**, add:
   - `CLOUDFLARE_API_TOKEN` = the scoped API token from step 3.
7. Open the repository's **Actions** tab, choose **Deploy CallGuard reputation API**, press **Run workflow**, and confirm.
8. In **Workers & Pages → callguard-reputation-api → Settings → Variables and Secrets**, add `ADMIN_API_TOKEN` as an encrypted secret. Generate a unique random token of at least 32 characters and keep it private. Open `https://callguard-reputation-api.hernandezcm165.workers.dev/admin` and enter that token to review individual reports. The panel keeps the token only in the page memory and sends it in the Authorization header; it is not stored in the browser.
9. `TURNSTILE_SITEKEY` is already configured as a public Worker variable in `server/wrangler.toml` and is deployed automatically. In **Workers & Pages → callguard-reputation-api → Settings → Variables and Secrets**, save `TURNSTILE_SECRET` as an encrypted secret. Set `TURNSTILE_EXPECTED_HOSTNAME` to `callguard-reputation-api.hernandezcm165.workers.dev` (hostname only, no scheme or path) if it is not already present. Never put the Secret key in a variable, source file, or Git.
10. Open `https://callguard-reputation-api.hernandezcm165.workers.dev/report`, complete a real test submission with a number you control, and confirm the API responds with success. Also check `/healthz`.

The Worker also has a built-in approximate rate limit of five report attempts per minute per source IP at each Cloudflare location. The private admin API has a separate approximate limit of 20 requests per minute per source IP, so administrative authentication attempts cannot consume the public report quota. The IP is used only as the rate-limit key; it is not inserted into D1 or written by application code. Mobile carrier NATs, workplaces, and shared Wi-Fi can cause multiple legitimate users to share one IP and therefore share this limit. Cloudflare's Workers Rate Limiting API is approximate and location-local, not a strict global quota.

The workflow applies the checked-in D1 migration and deploys the Worker. It does not create your Cloudflare account, D1 database, Turnstile widget, API token, or GitHub secrets/variables. Those steps require you to use your own authenticated dashboards. Never send passwords, API tokens, Turnstile secrets, or account credentials in chat or commit them to Git.

The free plan is subject to Cloudflare's current quotas and terms; this repository does not guarantee zero cost. Monitor usage and configure billing limits/alerts in the Cloudflare dashboard.

## Privacy and abuse controls

- The Worker application does not write contacts, call history, device identifiers, or IP addresses to its D1 reports table. Cloudflare may process technical request data under its own service terms.
- The administrative endpoints require a separate `ADMIN_API_TOKEN` encrypted Worker secret and have an independent approximate limit of 20 requests per minute per source IP. The IP is used transiently by Cloudflare's rate limiter and is not stored by the Worker. Never commit or share this token. The admin page is not indexed, uses no browser storage for the token, and returns unique numbers with aggregated counts only after authentication.
- A report intentionally transmits the selected phone number and category to Cloudflare after the user explicitly chooses to submit it. Repeated reports for the same number update its existing aggregate record instead of creating duplicate number entries. Do not submit reports silently.
- Turnstile is required for each report. The server validates token success, exact hostname, and the `community_report` action.
- The report endpoint is rate-limited before Turnstile verification. Request bodies are read with a strict streaming byte limit (4 KB for reports, 128 KB for admin imports), including when Content-Length is absent; malformed JSON roots and invalid UTF-8 are rejected as client errors. The IP is used transiently as the limiter key and is not persisted by this Worker.
- Reports are community assertions, not verified facts. Keep the minimum consensus threshold and never auto-block solely from this API.
- Provide a clear in-app explanation and consent before any number is transmitted.
- Android can perform optional, advisory-only reputation lookups after the user enables the in-app opt-in. Only the incoming caller's canonical E.164 number is sent for a lookup; no contacts, call history, device identifiers, or outgoing numbers are sent. The lookup runs after the Telecom decision, and its result must never block or silence a call. The hosted `/report` page remains the only report-submission client; Android opens it so Turnstile and explicit report consent remain in place.

## Local development

```sh
npm install
cp .dev.vars.example .dev.vars
# Fill TURNSTILE_SECRET, TURNSTILE_SITEKEY, and TURNSTILE_EXPECTED_HOSTNAME only if testing report submission
npm run db:local
npm test
npm run typecheck
npm run dev
```

D1 schema is versioned in `migrations/`. Apply migration `0003_unique_permanent_numbers.sql` to consolidate existing submissions; it preserves total and category counts before removing the old per-submission table. The Worker no longer runs scheduled data cleanup. Never put secrets in `wrangler.toml`, source code, or Git.


## Authorized external signal imports

- `POST /v1/admin/import` is a private, administrator-authenticated JSON import endpoint. It accepts 1–500 records per request and requires `Authorization: Bearer <ADMIN_API_TOKEN>`.
- Each import must declare a stable `sourceId`, human-readable `sourceName`, HTTPS `sourceUrl`, and a `reuseBasis` describing the explicit license, written authorization, or applicable public reuse terms. Each record contains `number`, `country`, `category`, and `signalType` (`reported_spam`, `do_not_call`, or `official_warning`).
- Numbers are validated and normalized server-side to E.164. Duplicate imports from the same source for the same number and category update the existing signal instead of creating duplicates.
- External signals are stored in `external_signals`, not `community_numbers`. They are returned separately as `externalSignals` in reputation lookups and never increase community report counts or satisfy the community consensus threshold.
- Do not import Truecaller data, CONDUSEF records, REPEP lists, SESNSP records, or third-party directories unless CallGuard has documented permission and a technically authorized data-access method. REPEP is a do-not-call/marketing suppression list, not a spam/fraud list; represent it only as `do_not_call` when the data has been lawfully obtained for an appropriate purpose. Do not use it to label a number as fraudulent or automatically block it.
- The endpoint is an ingestion mechanism, not a data source. No external phone records are bundled or imported by this change.
