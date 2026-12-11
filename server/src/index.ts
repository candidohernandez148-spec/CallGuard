export type SpamCategory = "SCAM" | "TELEMARKETING" | "ROBOCALL" | "OTHER";

export interface Env {
  DB: D1Database;
  TURNSTILE_SECRET: string;
  TURNSTILE_EXPECTED_HOSTNAME: string;
  REPORT_RATE_LIMITER: RateLimit;
  MIN_REPORTS_FOR_SIGNAL?: string;
}

const CATEGORIES = new Set<SpamCategory>(["SCAM", "TELEMARKETING", "ROBOCALL", "OTHER"]);
const MAX_BATCH_SIZE = 20;
const MIN_REPORTS_DEFAULT = 3;
const TURNSTILE_REPORT_ACTION = "community_report";

export function isE164(value: unknown): value is string {
  return typeof value === "string" && /^\\+[1-9]\\d{7,14}$/.test(value);
}

export function isSpamCategory(value: unknown): value is SpamCategory {
  return typeof value === "string" && CATEGORIES.has(value as SpamCategory);
}

export interface ReputationRow {
  phone_e164: string;
  category: SpamCategory;
  report_count: number;
}

export function buildReputation(
  phoneNumber: string,
  rows: ReputationRow[],
  minimumReports = MIN_REPORTS_DEFAULT,
) {
  const counts: Record<SpamCategory, number> = {
    SCAM: 0,
    TELEMARKETING: 0,
    ROBOCALL: 0,
    OTHER: 0,
  };
  for (const row of rows) {
    if (isSpamCategory(row.category)) counts[row.category] += Number(row.report_count) || 0;
  }
  const totalReports = Object.values(counts).reduce((sum, count) => sum + count, 0);
  const leading = (Object.entries(counts) as [SpamCategory, number][])
    .sort((a, b) => b[1] - a[1])[0];
  const hasSignal = totalReports >= minimumReports && leading[1] / totalReports >= 0.6;

  return {
    number: phoneNumber,
    reportCount: totalReports,
    categories: counts,
    signal: hasSignal ? "reported_spam" : totalReports > 0 ? "insufficient_consensus" : "unknown",
  } as const;
}

export function isTrustedTurnstileResult(
  result: { success?: boolean; action?: string; hostname?: string },
  expectedHostname: string,
): boolean {
  return result.success === true &&
    result.action === TURNSTILE_REPORT_ACTION &&
    result.hostname === expectedHostname;
}

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
      "referrer-policy": "no-referrer",
    },
  });
}

async function verifyTurnstile(token: string, secret: string, expectedHostname: string): Promise<boolean> {
  const body = new URLSearchParams({ secret, response: token });
  const response = await fetch("https://challenges.cloudflare.com/turnstile/v0/siteverify", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body,
  });
  if (!response.ok) return false;
  const result = await response.json() as { success?: boolean; action?: string; hostname?: string };
  return isTrustedTurnstileResult(result, expectedHostname);
}

async function handleReputation(url: URL, env: Env): Promise<Response> {
  const raw = url.searchParams.get("numbers") ?? "";
  if (!raw || raw.length > 1200) return json({ error: "Provide 1 to 20 E.164 numbers." }, 400);

  const numbers = [...new Set(raw.split(",").map(value => value.trim()))];
  if (numbers.length === 0 || numbers.length > MAX_BATCH_SIZE || numbers.some(value => !isE164(value))) {
    return json({ error: "Numbers must be valid E.164 values; maximum batch is 20." }, 400);
  }

  const placeholders = numbers.map(() => "?").join(",");
  const result = await env.DB.prepare(
    `SELECT phone_e164, category, COUNT(*) AS report_count
     FROM spam_reports
     WHERE phone_e164 IN (${placeholders})
       AND created_at >= strftime('%Y-%m-%dT%H:%M:%fZ', 'now', '-180 days')
     GROUP BY phone_e164, category`,
  ).bind(...numbers).all<ReputationRow>();

  const grouped = new Map<string, ReputationRow[]>();
  for (const row of result.results ?? []) {
    const current = grouped.get(row.phone_e164) ?? [];
    current.push(row);
    grouped.set(row.phone_e164, current);
  }
  const minimum = Math.max(3, Number.parseInt(env.MIN_REPORTS_FOR_SIGNAL ?? "3", 10) || 3);
  return json({
    version: 1,
    generatedAt: new Date().toISOString(),
    reputation: numbers.map(number => buildReputation(number, grouped.get(number) ?? [], minimum)),
  });
}

async function handleReport(request: Request, env: Env): Promise<Response> {
  if (!env.TURNSTILE_SECRET || !env.TURNSTILE_EXPECTED_HOSTNAME) {
    return json({ error: "Reporting is not configured yet." }, 503);
  }
  if (!request.headers.get("content-type")?.toLowerCase().includes("application/json")) {
    return json({ error: "Content-Type must be application/json." }, 415);
  }

  const contentLength = Number(request.headers.get("content-length") ?? "0");
  if (contentLength > 4096) return json({ error: "Request body is too large." }, 413);

  let payload: { number?: unknown; category?: unknown; turnstileToken?: unknown };
  try {
    const rawBody = await request.text();
    if (rawBody.length > 4096) return json({ error: "Request body is too large." }, 413);
    payload = JSON.parse(rawBody) as typeof payload;
  } catch {
    return json({ error: "Invalid JSON body." }, 400);
  }

  if (!isE164(payload.number) || !isSpamCategory(payload.category) ||
      typeof payload.turnstileToken !== "string" || payload.turnstileToken.length < 10 ||
      payload.turnstileToken.length > 2048) {
    return json({ error: "A valid E.164 number, category and verification token are required." }, 400);
  }

  const verified = await verifyTurnstile(
    payload.turnstileToken,
    env.TURNSTILE_SECRET,
    env.TURNSTILE_EXPECTED_HOSTNAME,
  );
  if (!verified) return json({ error: "Report verification failed." }, 403);

  await env.DB.prepare(
    "INSERT INTO spam_reports (phone_e164, category) VALUES (?, ?)",
  ).bind(payload.number, payload.category).run();

  return json({ accepted: true, message: "Report received for community review." }, 202);
}

export default {
  async scheduled(_controller: ScheduledController, env: Env, context: ExecutionContext): Promise<void> {
    context.waitUntil(
      env.DB.prepare("DELETE FROM spam_reports WHERE created_at < strftime('%Y-%m-%dT%H:%M:%fZ', 'now', '-180 days')").run(),
    );
  },

  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/healthz") {
      return json({ status: "ok", service: "callguard-reputation-api", version: 1 });
    }
    if (request.method === "GET" && url.pathname === "/v1/reputation") {
      try {
        return await handleReputation(url, env);
      } catch {
        return json({ error: "Reputation service temporarily unavailable." }, 503);
      }
    }
    if (request.method === "POST" && url.pathname === "/v1/reports") {
      try {
        const clientIp = request.headers.get("cf-connecting-ip");
        if (!clientIp) return json({ error: "Request could not be rate limited." }, 503);
        const { success } = await env.REPORT_RATE_LIMITER.limit({ key: clientIp });
        if (!success) return json({ error: "Too many reports. Try again later." }, 429);
        return await handleReport(request, env);
      } catch {
        return json({ error: "Report service temporarily unavailable." }, 503);
      }
    }
    return json({ error: "Not found." }, 404);
  },
};
