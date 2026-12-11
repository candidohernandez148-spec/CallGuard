# CallGuard Reputation API (Cloudflare Workers + D1)

This is an **optional reputation service**, not part of the call-screening critical path. Kotlin + Rust remain authoritative on the device. A network outage, timeout, malformed response, or unavailable API must never block or reject a call.

## Endpoints

- `GET /healthz` — service health.
- `GET /v1/reputation?numbers=%2B14155552671,%2B442071838750` — batch lookup; 1–20 canonical E.164 numbers.
- `POST /v1/reports` — submit a community report. Requires a valid Cloudflare Turnstile token.

The API returns only aggregated category counts from the last 180 days. A `reported_spam` signal requires at least three reports and at least 60% agreement in one category. Otherwise the result is `insufficient_consensus` or `unknown`. **Unknown does not mean safe. A community signal is advisory and must never automatically block a call.**

Supported categories: `SCAM`, `TELEMARKETING`, `ROBOCALL`, `OTHER`.

## Create the free Cloudflare resources

1. Create a Cloudflare account and a Turnstile widget for the reporting flow.
2. From this directory install dependencies with `npm install`.
3. Create the D1 database: `npx wrangler d1 create callguard-reputation`.
4. Copy the returned database ID into `wrangler.toml` in place of `REPLACE_WITH_DATABASE_ID`.
5. Apply schema locally: `npm run db:local`; apply to the hosted database: `npm run db:remote`.
6. Add the Turnstile secret as a Worker secret: `npx wrangler secret put TURNSTILE_SECRET`.
7. Set up a Cloudflare rate-limit rule for `POST /v1/reports` before making the endpoint public. Keep reporting disabled until Turnstile and rate limiting are configured.
8. Run `npm test`, `npm run typecheck`, then `npm run dev`. Deploy with `npm run deploy` only after reviewing the account limits and privacy notice.

The free plan is subject to Cloudflare's current quotas and terms; this repository does not create resources or guarantee zero cost. Monitor usage and configure billing limits/alerts in the Cloudflare dashboard.

## Privacy and abuse controls

- No accounts, contact uploads, call history, caller-ID logs, device identifiers, or IP addresses are stored by this Worker.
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
