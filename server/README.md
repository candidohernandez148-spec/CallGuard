# CallGuard Reputation API (Cloudflare Workers + D1)

This is an **optional reputation service**, not part of the call-screening critical path. Kotlin + Rust remain authoritative on the device. A network outage, timeout, malformed response, or unavailable API must never block or reject a call.

## Endpoints

- `GET /healthz` — service health.
- `GET /v1/reputation?numbers=%2B14155552671,%2B442071838750` — batch lookup; 1–20 canonical E.164 numbers.
- `POST /v1/reports` — submit a community report. Requires a valid Cloudflare Turnstile token.

The API returns only aggregated category counts from the last 180 days. A `reported_spam` signal requires at least three reports and at least 60% agreement in one category. Otherwise the result is `insufficient_consensus` or `unknown`. **Unknown does not mean safe. A community signal is advisory and must never automatically block a call.**

Supported categories: `SCAM`, `TELEMARKETING`, `ROBOCALL`, `OTHER`.

## Deploy from a phone with GitHub Actions

No computer, terminal, Node.js, or Wrangler installation is required. The repository includes a manual deployment workflow at `.github/workflows/deploy-reputation-api.yml`.

1. In the Cloudflare dashboard, open **Workers & Pages → D1 SQL Database** and create a database named `callguard-reputation`. Copy its database ID.
2. In Cloudflare, create a Turnstile widget for the eventual app reporting flow. Keep its secret key private; the site key is public.
3. Create a Cloudflare API token with only the permissions needed to deploy Workers and manage D1 for this account. Do not use the Global API Key.
4. In the GitHub repository, open **Settings → Secrets and variables → Actions**.
5. Under **Variables**, add:
   - `CLOUDFLARE_ACCOUNT_ID` = your Cloudflare account ID.
   - `CALLGUARD_D1_DATABASE_ID` = the D1 database ID from step 1.
6. Under **Secrets**, add:
   - `CLOUDFLARE_API_TOKEN` = the scoped API token from step 3.
7. Open the repository's **Actions** tab, choose **Deploy CallGuard reputation API**, press **Run workflow**, and confirm.
8. After deployment, open the Worker `callguard-reputation-api` in Cloudflare, add `TURNSTILE_SECRET` under **Settings → Variables and Secrets** as an encrypted secret, and configure rate limiting for `POST /v1/reports`.
9. Check the deployed `/healthz` endpoint. Do not enable report submission in the app until Turnstile and rate limiting are configured and the app has an explicit consent flow.

The workflow applies the checked-in D1 migration and deploys the Worker. It does not create your Cloudflare account, D1 database, Turnstile widget, API token, or GitHub secrets/variables. Those steps require you to use your own authenticated dashboards. Never send passwords, API tokens, Turnstile secrets, or account credentials in chat or commit them to Git.

The free plan is subject to Cloudflare's current quotas and terms; this repository does not guarantee zero cost. Monitor usage and configure billing limits/alerts in the Cloudflare dashboard.

## Privacy and abuse controls

- The Worker application does not write contacts, call history, device identifiers, or IP addresses to its D1 reports table. Cloudflare may process technical request data under its own service terms.
- A report intentionally transmits the selected phone number and category to Cloudflare after the user explicitly chooses to submit it. Do not submit reports silently.
- Turnstile is required for each report. Configure Cloudflare rate limiting on the report route as an additional abuse control.
- Reports are community assertions, not verified facts. Keep the minimum consensus threshold and never auto-block solely from this API.
- Provide a clear in-app explanation and consent before any number is transmitted.
- The Android app is not connected to this API yet. No INTERNET permission or network dependency has been added to the Android app in this change.

## Local development

```sh
npm install
cp .dev.vars.example .dev.vars
# Fill TURNSTILE_SECRET only if testing report submission
npm run db:local
npm test
npm run typecheck
npm run dev
```

D1 schema is versioned in `migrations/`. Never put secrets in `wrangler.toml`, source code, or Git.
