import { describe, expect, it } from "vitest";
import worker, {
  buildReputation,
  isE164,
  normalizeCommunityPhoneNumber,
  isSpamCategory,
  getTurnstileFailureCode,
  isTrustedTurnstileResult,
  isValidTurnstileSitekey,
  renderReportPage,
  renderAdminPage,
  isAuthorizedAdmin,
  validateExternalImportPayload,
  verifyTurnstile,
  type ReputationRow,
  type Env,
} from "../src/index";

describe("E.164 validation", () => {
  it("accepts canonical international numbers", () => {
    expect(isE164("+14155552671")).toBe(true);
    expect(isE164("+5215512345678")).toBe(true);
  });

  it("rejects malformed, local and overlong values", () => {
    for (const value of ["5551234567", "++14155552671", "\\+14155552671", "+0123456789", "+123", "+1234567890123456", " +14155552671"]) {
      expect(isE164(value)).toBe(false);
    }
  });
});


describe("international community phone normalization", () => {
  it("normalizes national Mexican formatting to one E.164 value", () => {
    expect(normalizeCommunityPhoneNumber("55 9973 5011", "MX")).toBe("+525599735011");
    expect(normalizeCommunityPhoneNumber("(55) 9973-5011", "mx")).toBe("+525599735011");
  });

  it("accepts international input even when a different country is selected", () => {
    expect(normalizeCommunityPhoneNumber("+52 55 9973 5011", "US")).toBe("+525599735011");
  });

  it("rejects invalid numbers and invalid region codes", () => {
    expect(normalizeCommunityPhoneNumber("123", "MX")).toBe(null);
    expect(normalizeCommunityPhoneNumber("55 9973 5011", "MEX")).toBe(null);
    expect(normalizeCommunityPhoneNumber("", "MX")).toBe(null);
    expect(normalizeCommunityPhoneNumber(5599735011, "MX")).toBe(null);
  });
});

describe("report categories", () => {
  it("accepts only the supported categories", () => {
    for (const category of ["SCAM", "IMPERSONATION", "TELEMARKETING", "ROBOCALL", "DEBT_COLLECTION", "SURVEY", "SILENT_CALL", "HARASSMENT", "OTHER"]) {
      expect(isSpamCategory(category)).toBe(true);
    }
    expect(isSpamCategory("spam")).toBe(false);
    expect(isSpamCategory("UNKNOWN")).toBe(false);
  });
});

describe("Turnstile report token validation", () => {
  const hostname = "reports.example.com";

  it("accepts only successful tokens with the expected action and hostname", () => {
    expect(isTrustedTurnstileResult({
      success: true,
      action: "community_report",
      hostname,
    }, hostname)).toBe(true);
  });

  it("returns safe diagnostic codes for common Siteverify failures", () => {
    expect(getTurnstileFailureCode({ success: false, "error-codes": ["invalid-input-secret"] }, hostname))
      .toBe("turnstile_secret_invalid");
    expect(getTurnstileFailureCode({ success: false, "error-codes": ["timeout-or-duplicate"] }, hostname))
      .toBe("turnstile_token_expired");
    expect(getTurnstileFailureCode({ success: false, "error-codes": ["invalid-input-response"] }, hostname))
      .toBe("turnstile_token_invalid");
    expect(getTurnstileFailureCode({ success: true, action: "community_report", hostname: "wrong.example" }, hostname))
      .toBe("turnstile_hostname_mismatch");
    expect(getTurnstileFailureCode({ success: true, action: "login", hostname }, hostname))
      .toBe("turnstile_action_mismatch");
    expect(getTurnstileFailureCode({ success: true, action: "community_report", hostname }, hostname))
      .toBe(null);
  });

  it("retries a transient provider response once with the same idempotency key", async () => {
    const requests: RequestInit[] = [];
    let calls = 0;
    const fetcher = (async (_input: RequestInfo | URL, init?: RequestInit) => {
      calls += 1;
      requests.push(init ?? {});
      if (calls === 1) {
        return new Response(JSON.stringify({ success: false, "error-codes": ["internal-error"] }), { status: 200 });
      }
      return new Response(JSON.stringify({
        success: true, action: "community_report", hostname,
      }), { status: 200 });
    }) as typeof fetch;

    expect(await verifyTurnstile("fresh-token-value", "secret-not-returned", hostname, fetcher)).toBe(null);
    expect(calls).toBe(2);
    const firstKey = new URLSearchParams(String(requests[0].body)).get("idempotency_key");
    const secondKey = new URLSearchParams(String(requests[1].body)).get("idempotency_key");
    expect(firstKey).toBeTruthy();
    expect(secondKey).toBe(firstKey);
  });

  it("retries one HTTP 5xx response using the same validation idempotency key", async () => {
    const requests: RequestInit[] = [];
    let calls = 0;
    const fetcher = (async (_input: RequestInfo | URL, init?: RequestInit) => {
      calls += 1;
      requests.push(init ?? {});
      return calls === 1
        ? new Response("temporarily unavailable", { status: 503 })
        : new Response(JSON.stringify({
            success: true, action: "community_report", hostname,
          }), { status: 200 });
    }) as typeof fetch;

    expect(await verifyTurnstile("fresh-token-value", "secret", hostname, fetcher)).toBe(null);
    expect(calls).toBe(2);
    expect(new URLSearchParams(String(requests[0].body)).get("idempotency_key"))
      .toBe(new URLSearchParams(String(requests[1].body)).get("idempotency_key"));
  });

  it("does not retry permanent token rejection", async () => {
    let calls = 0;
    const fetcher = (async () => {
      calls += 1;
      return new Response(JSON.stringify({
        success: false, "error-codes": ["invalid-input-response"],
      }), { status: 200 });
    }) as typeof fetch;

    expect(await verifyTurnstile("invalid-token-value", "secret", hostname, fetcher))
      .toBe("turnstile_token_invalid");
    expect(calls).toBe(1);
  });

  it("rejects failed tokens, wrong actions, and unexpected hostnames", () => {
    expect(isTrustedTurnstileResult({
      success: false,
      action: "community_report",
      hostname,
    }, hostname)).toBe(false);
    expect(isTrustedTurnstileResult({
      success: true,
      action: "login",
      hostname,
    }, hostname)).toBe(false);
    expect(isTrustedTurnstileResult({
      success: true,
      action: "community_report",
      hostname: "attacker.example",
    }, hostname)).toBe(false);
    expect(isTrustedTurnstileResult({
      success: true,
      hostname,
    }, hostname)).toBe(false);
  });
});

describe("community reputation thresholds", () => {
  const rows = (...items: [ReputationRow["category"], number][]): ReputationRow[] =>
    items.map(([category, report_count]) => ({
      phone_e164: "+14155552671",
      category,
      report_count,
    }));

  it("counts every expanded category without dropping report totals", () => {
    const result = buildReputation("+14155552671", rows(
      ["SCAM", 1], ["IMPERSONATION", 1], ["TELEMARKETING", 1],
      ["ROBOCALL", 1], ["DEBT_COLLECTION", 1], ["SURVEY", 1],
      ["SILENT_CALL", 1], ["HARASSMENT", 1], ["OTHER", 1],
    ));
    expect(result.reportCount).toBe(9);
    expect(result.categories.IMPERSONATION).toBe(1);
    expect(result.categories.HARASSMENT).toBe(1);
    expect(result.signal).toBe("insufficient_consensus");
  });

  it("never labels a number with fewer than three reports", () => {
    expect(buildReputation("+14155552671", rows(["SCAM", 2])).signal)
      .toBe("insufficient_consensus");
  });

  it("requires at least 60 percent agreement", () => {
    expect(buildReputation("+14155552671", rows(["SCAM", 2], ["ROBOCALL", 2])).signal)
      .toBe("insufficient_consensus");
  });

  it("returns a community signal when threshold and agreement are met", () => {
    expect(buildReputation("+14155552671", rows(["SCAM", 3], ["ROBOCALL", 1])).signal)
      .toBe("reported_spam");
  });

  it("aggregates varying reasons under the same unique phone number", () => {
    const result = buildReputation("+14155552671", rows(
      ["SCAM", 2], ["TELEMARKETING", 1], ["ROBOCALL", 1],
    ));
    expect(result.number).toBe("+14155552671");
    expect(result.reportCount).toBe(4);
    expect(result.categories.SCAM).toBe(2);
    expect(result.categories.TELEMARKETING).toBe(1);
    expect(result.categories.ROBOCALL).toBe(1);
    expect(result.signal).toBe("insufficient_consensus");
  });

  it("does not call an unreported number safe", () => {
    expect(buildReputation("+14155552671", []).signal).toBe("unknown");
  });
});

describe("Turnstile report page", () => {
  it("accepts plausible public sitekeys and rejects unsafe values", () => {
    expect(isValidTurnstileSitekey("0x4AAAAAAExamplePublicSitekey123")).toBe(true);
    expect(isValidTurnstileSitekey("<script>alert(1)</script>")).toBe(false);
    expect(isValidTurnstileSitekey("")).toBe(false);
  });

  it("renders an explicit-consent form bound to the community_report action", () => {
    const html = renderReportPage("0x4AAAAAAExamplePublicSitekey123", "nonce123");
    expect(html).toContain('action: "community_report"');
    expect(html).toContain('id="consent" type="checkbox" required');
    expect(html).toContain('fetch("/v1/reports"');
    expect(html).toContain("turnstileToken");
    expect(html).toContain('initialCountry: "mx"');
    expect(html).toContain("formatAsYouType: true");
    expect(html).toContain("phoneInput.getNumber()");
    expect(html).toContain("phoneInput.getSelectedCountryData().iso2");
    expect(html).toContain("intl-tel-input@29.5.12");
    expect(html).toContain('value="IMPERSONATION"');
    expect(html).toContain('value="DEBT_COLLECTION"');
    expect(html).toContain('value="HARASSMENT"');
    expect(html).not.toContain("TURNSTILE_SECRET");
  });

  it("escapes the public sitekey before inserting it into HTML", () => {
    const html = renderReportPage("0x4AAAAAAExamplePublicSitekey123", "nonce123");
    expect(html).toContain('const sitekey = "0x4AAAAAAExamplePublicSitekey123"');
    expect(html).toContain('phoneLibraryScript.nonce = "nonce123"');
    expect(html).not.toContain("<script>alert");
  });
});

describe("private admin access", () => {
  const token = "a-long-random-admin-token-with-at-least-32-characters";

  it("requires a configured long token and exact bearer authorization", () => {
    expect(isAuthorizedAdmin("Bearer " + token, token)).toBe(true);
    expect(isAuthorizedAdmin("Bearer wrong-token", token)).toBe(false);
    expect(isAuthorizedAdmin(null, token)).toBe(false);
    expect(isAuthorizedAdmin("Bearer " + token, undefined)).toBe(false);
    expect(isAuthorizedAdmin("Bearer short", "short")).toBe(false);
  });

  it("renders a private no-index panel without embedding the admin token", () => {
    const html = renderAdminPage("adminnonce");
    expect(html).toContain('name="robots" content="noindex,nofollow"');
    expect(html).toContain('/v1/admin/reports?');
    expect(html).toContain("Acoso o amenazas");
    expect(html).toContain("Cada número aparece una sola vez");
    expect(html).toContain("no personas únicas");
    expect(html).toContain("Suplantación de identidad");
    expect(html).toContain('Authorization:"Bearer "+secret');
    expect(html).not.toContain(token);
  });
});

describe("authorized external signal imports", () => {
  const base = {
    sourceId: "mx-authorized-source",
    sourceName: "Official source",
    sourceUrl: "https://example.gov.mx/data",
    reuseBasis: "Written permission to reuse this dataset",
    records: [{ number: "55 9973 5011", country: "MX", category: "SCAM", signalType: "official_warning" }],
  };
  it("normalizes international phone numbers and requires source reuse basis", () => {
    const result = validateExternalImportPayload(base);
    expect(result?.records[0].number).toBe("+525599735011");
    expect(result?.sourceId).toBe("mx-authorized-source");
    expect(validateExternalImportPayload({ ...base, reuseBasis: "unknown" })).toBe(null);
  });
  it("rejects insecure source URLs, invalid categories, and oversized imports", () => {
    expect(validateExternalImportPayload({ ...base, sourceUrl: "http://example.gov.mx" })).toBe(null);
    expect(validateExternalImportPayload({ ...base, records: [{ ...base.records[0], category: "UNKNOWN" }] })).toBe(null);
    expect(validateExternalImportPayload({ ...base, records: Array(501).fill(base.records[0]) })).toBe(null);
  });
});

describe("admin API rate limiting", () => {
  it("blocks admin report and import requests when the dedicated limiter denies them", async () => {
    const keys: string[] = [];
    const env = {
      ADMIN_RATE_LIMITER: {
        limit: async ({ key }: { key: string }) => {
          keys.push(key);
          return { success: false };
        },
      },
    } as unknown as Env;

    const reports = await worker.fetch(
      new Request("https://callguard.example/v1/admin/reports", {
        headers: { "cf-connecting-ip": "203.0.113.10" },
      }),
      env,
    );
    const imports = await worker.fetch(
      new Request("https://callguard.example/v1/admin/import", {
        method: "POST",
        headers: { "cf-connecting-ip": "203.0.113.10", "content-type": "application/json" },
        body: JSON.stringify({}),
      }),
      env,
    );

    expect(reports.status).toBe(429);
    expect(imports.status).toBe(429);
    expect(keys).toEqual(["203.0.113.10", "203.0.113.10"]);
  });

  it("fails closed if Cloudflare does not provide a client IP", async () => {
    const env = {
      ADMIN_RATE_LIMITER: { limit: async () => ({ success: true }) },
    } as unknown as Env;
    const response = await worker.fetch(
      new Request("https://callguard.example/v1/admin/reports"),
      env,
    );
    expect(response.status).toBe(503);
  });
});

describe("public report endpoint abuse and payload validation", () => {
  it("applies the public rate limit before parsing or verifying a report", async () => {
    const keys: string[] = [];
    const env = {
      REPORT_RATE_LIMITER: {
        limit: async ({ key }: { key: string }) => {
          keys.push(key);
          return { success: false };
        },
      },
    } as unknown as Env;
    const response = await worker.fetch(
      new Request("https://callguard.example/v1/reports", {
        method: "POST",
        headers: { "cf-connecting-ip": "203.0.113.11", "content-type": "application/json" },
        body: JSON.stringify({ invalid: true }),
      }),
      env,
    );
    expect(response.status).toBe(429);
    expect(keys).toEqual(["203.0.113.11"]);
  });

  it("fails closed when Cloudflare does not provide a report rate-limit key", async () => {
    let called = false;
    const env = {
      REPORT_RATE_LIMITER: {
        limit: async () => { called = true; return { success: true }; },
      },
    } as unknown as Env;
    const response = await worker.fetch(
      new Request("https://callguard.example/v1/reports", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: "{}",
      }),
      env,
    );
    expect(response.status).toBe(503);
    expect(called).toBe(false);
  });

  it("returns a client error for JSON null instead of a server error", async () => {
    const env = {
      REPORT_RATE_LIMITER: { limit: async () => ({ success: true }) },
      TURNSTILE_SECRET: "test-secret",
      TURNSTILE_EXPECTED_HOSTNAME: "callguard.example",
    } as unknown as Env;
    const response = await worker.fetch(
      new Request("https://callguard.example/v1/reports", {
        method: "POST",
        headers: { "cf-connecting-ip": "203.0.113.12", "content-type": "application/json" },
        body: "null",
      }),
      env,
    );
    expect(response.status).toBe(400);
    await expect(response.json()).resolves.toMatchObject({ error: "A JSON object with report details is required." });
  });

  it("rejects oversized streamed bodies even without a Content-Length header", async () => {
    const env = {
      REPORT_RATE_LIMITER: { limit: async () => ({ success: true }) },
      TURNSTILE_SECRET: "test-secret",
      TURNSTILE_EXPECTED_HOSTNAME: "callguard.example",
    } as unknown as Env;
    const response = await worker.fetch(
      new Request("https://callguard.example/v1/reports", {
        method: "POST",
        headers: { "cf-connecting-ip": "203.0.113.13", "content-type": "application/json" },
        body: JSON.stringify({ padding: "x".repeat(5000) }),
      }),
      env,
    );
    expect(response.status).toBe(413);
  });
});
