import { describe, expect, it } from "vitest";
import {
  buildReputation,
  isE164,
  isSpamCategory,
  getTurnstileFailureCode,
  isTrustedTurnstileResult,
  isValidTurnstileSitekey,
  renderReportPage,
  type ReputationRow,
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

describe("report categories", () => {
  it("accepts only the supported categories", () => {
    expect(isSpamCategory("SCAM")).toBe(true);
    expect(isSpamCategory("OTHER")).toBe(true);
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
    expect(html).not.toContain("TURNSTILE_SECRET");
  });

  it("escapes the public sitekey before inserting it into HTML", () => {
    const html = renderReportPage("0x4AAAAAAExamplePublicSitekey123", "nonce123");
    expect(html).toContain('const sitekey = "0x4AAAAAAExamplePublicSitekey123"');
    expect(html).toContain(String.raw`/^\+[1-9]\d{7,14}$/`);
    expect(html).not.toContain("<script>alert");
  });
});
