import { parsePhoneNumberFromString, type CountryCode } from "libphonenumber-js";

export type SpamCategory = "SCAM" | "IMPERSONATION" | "TELEMARKETING" | "ROBOCALL" | "DEBT_COLLECTION" | "SURVEY" | "SILENT_CALL" | "HARASSMENT" | "OTHER";

export interface Env {
  DB: D1Database;
  TURNSTILE_SECRET: string;
  TURNSTILE_SITEKEY?: string;
  TURNSTILE_EXPECTED_HOSTNAME: string;
  REPORT_RATE_LIMITER: RateLimit;
  ADMIN_RATE_LIMITER: RateLimit;
  MIN_REPORTS_FOR_SIGNAL?: string;
  ADMIN_API_TOKEN?: string;
}

const CATEGORIES = new Set<SpamCategory>(["SCAM", "IMPERSONATION", "TELEMARKETING", "ROBOCALL", "DEBT_COLLECTION", "SURVEY", "SILENT_CALL", "HARASSMENT", "OTHER"]);
const MAX_BATCH_SIZE = 20;
const MIN_REPORTS_DEFAULT = 3;
const TURNSTILE_REPORT_ACTION = "community_report";

export function isE164(value: unknown): value is string {
  return typeof value === "string" && /^\+[1-9]\d{7,14}$/.test(value);
}

export function normalizeCommunityPhoneNumber(value: unknown, country: unknown): string | null {
  if (typeof value !== "string" || value.trim().length === 0 || value.length > 64) return null;
  const region = typeof country === "string" && /^[A-Za-z]{2}$/.test(country)
    ? country.toUpperCase() as CountryCode
    : undefined;
  try {
    const parsed = parsePhoneNumberFromString(value.trim(), region);
    return parsed?.isValid() ? parsed.number : null;
  } catch {
    return null;
  }
}

export function isSpamCategory(value: unknown): value is SpamCategory {
  return typeof value === "string" && CATEGORIES.has(value as SpamCategory);
}

export function isValidTurnstileSitekey(value: unknown): value is string {
  return typeof value === "string" && /^[A-Za-z0-9_-]{10,128}$/.test(value);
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
    IMPERSONATION: 0,
    TELEMARKETING: 0,
    ROBOCALL: 0,
    DEBT_COLLECTION: 0,
    SURVEY: 0,
    SILENT_CALL: 0,
    HARASSMENT: 0,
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


export function isAuthorizedAdmin(authorization: string | null, expectedToken: string | undefined): boolean {
  if (!expectedToken || expectedToken.length < 32 || !authorization?.startsWith("Bearer ")) return false;
  const supplied = authorization.slice(7);
  let difference = supplied.length ^ expectedToken.length;
  const length = Math.max(supplied.length, expectedToken.length);
  for (let i = 0; i < length; i += 1) {
    difference |= (supplied.charCodeAt(i) || 0) ^ (expectedToken.charCodeAt(i) || 0);
  }
  return difference === 0;
}

export function renderAdminPage(nonce: string): string {
  const safeNonce = escapeHtml(nonce);
  return `<!doctype html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex,nofollow"><meta name="referrer" content="no-referrer">
<meta name="theme-color" content="#101827"><title>Administración · CallGuard</title>
<style>
:root{color-scheme:dark;font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:#101827;color:#edf2f7}
*{box-sizing:border-box}body{margin:0;padding:24px}main{max-width:1000px;margin:auto}
header,.panel{background:#172235;border:1px solid #344256;border-radius:16px;padding:20px;margin-bottom:16px}
h1{margin:0 0 6px;font-size:1.5rem}p{color:#bdc9d8;line-height:1.5}
input,select,button{font:inherit;border-radius:9px;padding:11px;border:1px solid #52627a}
input,select{background:#0f1929;color:#fff}button{background:#d8e5f7;color:#142033;font-weight:700;cursor:pointer}
button:disabled{opacity:.5;cursor:wait}.controls{display:flex;gap:10px;flex-wrap:wrap}.controls input{flex:1;min-width:220px}
table{width:100%;border-collapse:collapse;margin-top:14px}th,td{text-align:left;padding:12px 9px;border-bottom:1px solid #344256;font-size:.92rem}
th{color:#bdc9d8}td{overflow-wrap:anywhere}.muted{color:#9eacc0}.status{min-height:1.5em;color:#bdc9d8}
@media(max-width:650px){body{padding:12px}.panel{overflow-x:auto}table{min-width:570px}}
</style></head><body><main>
<header><h1>CallGuard · Reportes comunitarios</h1><p>Panel privado. Los números solo se muestran después de autenticarte. No compartas el token de administración. Los conteos reflejan envíos, no personas únicas; pueden existir reportes repetidos o coordinados.</p>
<div class="controls"><input id="token" type="password" autocomplete="off" placeholder="Token de administración" aria-label="Token de administración"><button id="load">Acceder y cargar</button></div>
<p id="status" class="status" role="status" aria-live="polite"></p></header>
<section class="panel"><div class="controls"><strong id="total">Reportes recientes</strong><select id="category" aria-label="Filtrar por categoría"><option value="">Todas las categorías</option><option value="SCAM">Posible estafa o fraude</option><option value="IMPERSONATION">Suplantación de identidad</option><option value="TELEMARKETING">Ventas y publicidad</option><option value="ROBOCALL">Llamada automatizada</option><option value="DEBT_COLLECTION">Cobranza</option><option value="SURVEY">Encuestas y sondeos</option><option value="SILENT_CALL">Llamada silenciosa o abandonada</option><option value="HARASSMENT">Acoso o amenazas</option><option value="OTHER">Otro motivo no deseado</option></select><button id="refresh">Actualizar</button></div>
<table><thead><tr><th>Número</th><th>Total de reportes</th><th>Motivos y conteos</th><th>Último reporte (UTC)</th></tr></thead><tbody id="rows"><tr><td colspan="4" class="muted">Autentícate para consultar los números.</td></tr></tbody></table>
<div class="controls" style="justify-content:space-between;margin-top:14px"><button id="prev" disabled>Anterior</button><span id="page" class="muted">Página 1</span><button id="next" disabled>Siguiente</button></div></section>
<p class="muted">Cada número aparece una sola vez. Los conteos por motivo pueden variar y se conservan permanentemente. Los reportes son aportaciones comunitarias, no hechos verificados. El conteo representa envíos recibidos, no personas únicas; no demuestra que cada reporte provenga de un usuario diferente.</p>
</main><script nonce="${safeNonce}">
const token=document.getElementById("token"),status=document.getElementById("status"),rows=document.getElementById("rows");
const category=document.getElementById("category"),load=document.getElementById("load");
let offset=0,hasMore=false;
function cell(row,value){const td=document.createElement("td");td.textContent=value;row.appendChild(td);}
const categoryLabels={SCAM:"Posible estafa o fraude",IMPERSONATION:"Suplantación de identidad",TELEMARKETING:"Ventas y publicidad",ROBOCALL:"Llamada automatizada",DEBT_COLLECTION:"Cobranza",SURVEY:"Encuestas y sondeos",SILENT_CALL:"Llamada silenciosa o abandonada",HARASSMENT:"Acoso o amenazas",OTHER:"Otro motivo no deseado"};
async function fetchReports(){
 const secret=token.value.trim();if(!secret){status.textContent="Introduce el token de administración.";return;}
 load.disabled=true;status.textContent="Consultando reportes…";
 try{
  const params=new URLSearchParams({limit:"50",offset:String(offset)});if(category.value)params.set("category",category.value);
  const response=await fetch("/v1/admin/reports?"+params.toString(),{headers:{Authorization:"Bearer "+secret},cache:"no-store"});
  const data=await response.json();if(!response.ok)throw new Error(data.error||"No se pudo cargar el panel.");
  rows.replaceChildren();for(const item of data.numbers){const tr=document.createElement("tr");cell(tr,item.number);cell(tr,String(item.totalReports));const motives=Object.entries(item.categories).filter(([,count])=>count>0).map(([code,count])=>(categoryLabels[code]||code)+": "+count).join(" · ");cell(tr,motives||"Sin motivos");cell(tr,new Date(item.lastReportedAt).toLocaleString("es-MX",{timeZone:"UTC"})+" UTC");rows.appendChild(tr);}
  if(!data.numbers.length){const tr=document.createElement("tr"),td=document.createElement("td");td.colSpan=4;td.className="muted";td.textContent="No hay números para este filtro.";tr.appendChild(td);rows.appendChild(tr);}
  document.getElementById("total").textContent="Números únicos: "+data.total;
  hasMore=data.hasMore;document.getElementById("prev").disabled=offset===0;document.getElementById("next").disabled=!hasMore;
  document.getElementById("page").textContent="Página "+(Math.floor(offset/50)+1);status.textContent="Datos cargados correctamente.";
 }catch(error){status.textContent=error instanceof Error?error.message:"Error al consultar.";if(error instanceof Error&&error.message.includes("No autorizado"))token.value="";}
 finally{load.disabled=false;}
}
load.addEventListener("click",()=>{offset=0;fetchReports();});
document.getElementById("refresh").addEventListener("click",fetchReports);
category.addEventListener("change",()=>{offset=0;fetchReports();});
document.getElementById("prev").addEventListener("click",()=>{offset=Math.max(0,offset-50);fetchReports();});
document.getElementById("next").addEventListener("click",()=>{if(hasMore){offset+=50;fetchReports();}});
token.addEventListener("keydown",event=>{if(event.key==="Enter"){offset=0;fetchReports();}});
</script></body></html>`;
}

export type ExternalSignalType = "reported_spam" | "do_not_call" | "official_warning";
export interface ExternalImportRecord { number: string; category: SpamCategory; signalType: ExternalSignalType; }
export interface ExternalImportPayload {
  sourceId: string; sourceName: string; sourceUrl: string; reuseBasis: string;
  records: ExternalImportRecord[];
}
export function validateExternalImportPayload(value: unknown): ExternalImportPayload | null {
  if (!value || typeof value !== "object") return null;
  const input = value as Record<string, unknown>;
  if (typeof input.sourceId !== "string" || !/^[a-z0-9][a-z0-9_-]{1,63}$/.test(input.sourceId) ||
      typeof input.sourceName !== "string" || input.sourceName.trim().length < 2 || input.sourceName.length > 120 ||
      typeof input.sourceUrl !== "string" || input.sourceUrl.length > 500 ||
      typeof input.reuseBasis !== "string" || input.reuseBasis.trim().length < 10 || input.reuseBasis.length > 500 ||
      !Array.isArray(input.records) || input.records.length < 1 || input.records.length > 500) return null;
  try { if (new URL(input.sourceUrl).protocol !== "https:") return null; } catch { return null; }
  const records: ExternalImportRecord[] = [];
  for (const raw of input.records) {
    if (!raw || typeof raw !== "object") return null;
    const row = raw as Record<string, unknown>;
    const number = normalizeCommunityPhoneNumber(row.number, row.country);
    if (!number || !isSpamCategory(row.category) ||
        !["reported_spam", "do_not_call", "official_warning"].includes(String(row.signalType))) return null;
    records.push({ number, category: row.category, signalType: row.signalType as ExternalSignalType });
  }
  return { sourceId: input.sourceId, sourceName: input.sourceName.trim(), sourceUrl: input.sourceUrl,
    reuseBasis: input.reuseBasis.trim(), records };
}

async function handleExternalImport(request: Request, env: Env): Promise<Response> {
  if (!env.ADMIN_API_TOKEN || env.ADMIN_API_TOKEN.length < 32) return json({ error: "Admin import is not configured." }, 503);
  if (!request.headers.get("content-type")?.toLowerCase().includes("application/json")) {
    return json({ error: "Content-Type must be application/json." }, 415);
  }
  const contentLength = request.headers.get("content-length");
  if (contentLength !== null && (!/^\\d+$/.test(contentLength) || Number(contentLength) > 128 * 1024)) {
    return json({ error: "Import too large or invalid Content-Length; maximum 128 KB." }, 413);
  }
  if (!isAuthorizedAdmin(request.headers.get("authorization"), env.ADMIN_API_TOKEN)) return json({ error: "No autorizado." }, 401);
  const body = await readLimitedTextBody(request, 128 * 1024);
  if (!body.ok) return json({ error: body.reason === "too_large" ? "Import too large; maximum 128 KB." : "Invalid UTF-8 body." }, body.reason === "too_large" ? 413 : 400);
  let payload: unknown;
  try { payload = JSON.parse(body.text); } catch { return json({ error: "Invalid JSON." }, 400); }
  const validated = validateExternalImportPayload(payload);
  if (!validated) return json({ error: "Invalid import. Provide source metadata, documented reuse permission, and 1–500 valid records." }, 400);
  const now = new Date().toISOString();
  let imported = 0;
  for (const record of validated.records) {
    await env.DB.prepare(
      `INSERT INTO external_signals (phone_e164, source_id, source_name, source_url, reuse_basis, signal_type, category, first_seen_at, last_seen_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(phone_e164, source_id, category) DO UPDATE SET
         source_name = excluded.source_name, source_url = excluded.source_url,
         reuse_basis = excluded.reuse_basis, signal_type = excluded.signal_type,
         last_seen_at = excluded.last_seen_at`,
    ).bind(record.number, validated.sourceId, validated.sourceName, validated.sourceUrl,
      validated.reuseBasis, record.signalType, record.category, now, now).run();
    imported += 1;
  }
  return json({ accepted: true, imported, sourceId: validated.sourceId,
    note: "External signals remain separate from community report counts and consensus." }, 202);
}

async function enforceAdminRateLimit(request: Request, env: Env): Promise<Response | null> {
  const clientIp = request.headers.get("cf-connecting-ip");
  if (!clientIp) return json({ error: "Request could not be rate limited." }, 503);
  const { success } = await env.ADMIN_RATE_LIMITER.limit({ key: clientIp });
  return success ? null : json({ error: "Too many admin requests. Try again later." }, 429);
}

async function handleAdminReports(request: Request, url: URL, env: Env): Promise<Response> {
  if (!env.ADMIN_API_TOKEN || env.ADMIN_API_TOKEN.length < 32) {
    return json({ error: "Panel administrativo sin configurar. Añade ADMIN_API_TOKEN como secreto del Worker." }, 503);
  }
  if (!isAuthorizedAdmin(request.headers.get("authorization"), env.ADMIN_API_TOKEN)) {
    return json({ error: "No autorizado." }, 401);
  }
  const limitValue = Number(url.searchParams.get("limit") ?? "50");
  const offsetValue = Number(url.searchParams.get("offset") ?? "0");
  const category = url.searchParams.get("category");
  const categoryColumns: Record<SpamCategory, string> = {
    SCAM: "scam_count", IMPERSONATION: "impersonation_count",
    TELEMARKETING: "telemarketing_count", ROBOCALL: "robocall_count",
    DEBT_COLLECTION: "debt_collection_count", SURVEY: "survey_count",
    SILENT_CALL: "silent_call_count", HARASSMENT: "harassment_count",
    OTHER: "other_count",
  };
  if (!Number.isInteger(limitValue) || limitValue < 1 || limitValue > 100 ||
      !Number.isInteger(offsetValue) || offsetValue < 0 || offsetValue > 1000000 ||
      !(category === null || category === "" || isSpamCategory(category))) {
    return json({ error: "Parámetros de consulta no válidos." }, 400);
  }
  const filter = category ? `WHERE ${categoryColumns[category as SpamCategory]} > 0` : "";
  const countResult = await env.DB.prepare(
    `SELECT COUNT(*) AS total FROM community_numbers ${filter}`,
  ).first<{ total: number }>();
  const rowsResult = await env.DB.prepare(
    `SELECT phone_e164, total_reports, first_reported_at, last_reported_at,
      scam_count, impersonation_count, telemarketing_count, robocall_count,
      debt_collection_count, survey_count, silent_call_count, harassment_count, other_count
     FROM community_numbers ${filter}
     ORDER BY total_reports DESC, last_reported_at DESC
     LIMIT ? OFFSET ?`,
  ).bind(limitValue + 1, offsetValue).all<{
    phone_e164: string; total_reports: number; first_reported_at: string; last_reported_at: string;
    scam_count: number; impersonation_count: number; telemarketing_count: number;
    robocall_count: number; debt_collection_count: number; survey_count: number;
    silent_call_count: number; harassment_count: number; other_count: number;
  }>();
  const records = rowsResult.results ?? [];
  return json({
    total: Number(countResult?.total ?? 0),
    hasMore: records.length > limitValue,
    numbers: records.slice(0, limitValue).map(record => ({
      number: record.phone_e164,
      totalReports: record.total_reports,
      firstReportedAt: record.first_reported_at,
      lastReportedAt: record.last_reported_at,
      categories: {
        SCAM: record.scam_count, IMPERSONATION: record.impersonation_count,
        TELEMARKETING: record.telemarketing_count, ROBOCALL: record.robocall_count,
        DEBT_COLLECTION: record.debt_collection_count, SURVEY: record.survey_count,
        SILENT_CALL: record.silent_call_count, HARASSMENT: record.harassment_count,
        OTHER: record.other_count,
      },
    })),
  });
}

export type TurnstileFailureCode =
  | "turnstile_secret_invalid"
  | "turnstile_token_missing"
  | "turnstile_token_invalid"
  | "turnstile_token_expired"
  | "turnstile_action_mismatch"
  | "turnstile_hostname_mismatch"
  | "turnstile_provider_error"
  | "turnstile_rejected";

export function getTurnstileFailureCode(
  result: { success?: boolean; action?: string; hostname?: string; "error-codes"?: string[] },
  expectedHostname: string,
): TurnstileFailureCode | null {
  if (result.success === true) {
    if (result.action !== TURNSTILE_REPORT_ACTION) return "turnstile_action_mismatch";
    if (result.hostname !== expectedHostname) return "turnstile_hostname_mismatch";
    return null;
  }
  const codes = result["error-codes"] ?? [];
  if (codes.includes("missing-input-secret") || codes.includes("invalid-input-secret")) return "turnstile_secret_invalid";
  if (codes.includes("missing-input-response")) return "turnstile_token_missing";
  if (codes.includes("invalid-input-response")) return "turnstile_token_invalid";
  if (codes.includes("timeout-or-duplicate")) return "turnstile_token_expired";
  if (codes.includes("internal-error")) return "turnstile_provider_error";
  return "turnstile_rejected";
}

export function isTrustedTurnstileResult(
  result: { success?: boolean; action?: string; hostname?: string },
  expectedHostname: string,
): boolean {
  return result.success === true &&
    result.action === TURNSTILE_REPORT_ACTION &&
    result.hostname === expectedHostname;
}

function turnstileFailureMessage(code: TurnstileFailureCode): string {
  const messages: Record<TurnstileFailureCode, string> = {
    turnstile_secret_invalid: "La clave secreta de Turnstile no es válida. Comprueba que pertenece al mismo widget que la clave pública del formulario.",
    turnstile_token_missing: "Turnstile no recibió el token de verificación. Recarga el formulario y vuelve a intentarlo.",
    turnstile_token_invalid: "Turnstile rechazó el token. Recarga el formulario y completa una nueva verificación.",
    turnstile_token_expired: "La verificación expiró o ya se utilizó. Completa Turnstile otra vez y envía inmediatamente.",
    turnstile_action_mismatch: "La acción configurada en Turnstile no coincide con la acción esperada por CallGuard.",
    turnstile_hostname_mismatch: "El dominio del formulario no coincide con el dominio autorizado en la configuración de Turnstile.",
    turnstile_provider_error: "Turnstile tuvo un error temporal. Inténtalo más tarde.",
    turnstile_rejected: "Turnstile rechazó la verificación. Recarga el formulario y vuelve a intentarlo.",
  };
  return messages[code];
}

function escapeHtml(value: string): string {
  return value.replace(/[&<>"']/g, character => ({
    "&": "&amp;",
    "<": "&lt;",
    ">": "&gt;",
    '"': "&quot;",
    "'": "&#39;",
  })[character] ?? character);
}

export function renderReportPage(sitekey: string, nonce: string): string {
  const safeSitekey = escapeHtml(sitekey);
  const safeNonce = escapeHtml(nonce);
  return `<!doctype html>
<html lang="es">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="robots" content="noindex,nofollow">
  <meta name="theme-color" content="#101827">
  <title>Reportar número · CallGuard</title>
  <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/intl-tel-input@29.5.12/dist/css/intlTelInput.min.css">
  <style>
    :root{color-scheme:dark;font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:#101827;color:#edf2f7}
    *{box-sizing:border-box}body{margin:0;min-height:100vh;display:grid;place-items:center;padding:24px}
    main{width:min(100%,520px);padding:28px;border:1px solid #344256;border-radius:20px;background:#172235;box-shadow:0 18px 55px #0005}
    h1{font-size:1.6rem;margin:0 0 8px}p{color:#bdc9d8;line-height:1.55}
    label{display:block;margin:18px 0 7px;font-weight:600}
    input,select{width:100%;padding:13px;border:1px solid #52627a;border-radius:10px;background:#0f1929;color:#fff;font:inherit}
    .iti{width:100%;margin-bottom:4px}.iti input{width:100%;padding-top:13px;padding-bottom:13px}.iti__country-list{color:#172235}
    .consent{display:flex;gap:10px;align-items:flex-start;font-weight:400;line-height:1.45}
    .consent input{width:auto;margin-top:4px}.cf-turnstile{margin:20px 0}
    button{width:100%;padding:14px;border:0;border-radius:11px;background:#d8e5f7;color:#142033;font:700 1rem system-ui;cursor:pointer}
    button:disabled{opacity:.45;cursor:not-allowed}#status{min-height:1.5em;margin-top:16px}
    .notice{padding:12px;border-radius:10px;background:#0f1929;font-size:.92rem}
    a{color:#b9d5ff}
  </style>
</head>
<body>
<main>
  <h1>Reportar un número</h1>
  <p>Ayuda a la comunidad a identificar posibles llamadas no deseadas. Comparte únicamente un número que hayas recibido y una categoría que describa tu experiencia.</p>
  <p class="notice">El reporte es una señal comunitaria, no una verificación de fraude. El conteo refleja envíos, no personas únicas, y puede incluir reportes repetidos. No bloqueará llamadas automáticamente. No envíes nombres, contactos ni información personal adicional.</p>
  <form id="report-form">
    <label for="phone">País y número telefónico</label>
    <input id="phone" name="phone" type="tel" inputmode="tel" autocomplete="tel-national" placeholder="55 9973 5011" required aria-describedby="phone-help">
    <small id="phone-help">Elige el país, escribe el número como lo conoces y CallGuard lo normalizará automáticamente.</small>
    <label for="category">Motivo del reporte</label>
    <select id="category" name="category" required>
      <option value="SCAM">Posible estafa o fraude</option>
      <option value="IMPERSONATION">Suplantación de identidad</option>
      <option value="TELEMARKETING">Ventas y publicidad</option>
      <option value="ROBOCALL">Llamada automatizada</option>
      <option value="DEBT_COLLECTION">Cobranza</option>
      <option value="SURVEY">Encuestas y sondeos</option>
      <option value="SILENT_CALL">Llamada silenciosa o abandonada</option>
      <option value="HARASSMENT">Acoso o amenazas</option>
      <option value="OTHER">Otro motivo no deseado</option>
    </select>
    <div id="turnstile-widget" class="cf-turnstile" aria-label="Verificación antiabuso"></div>
    <label class="consent" for="consent">
      <input id="consent" type="checkbox" required>
      <span>Autorizo enviar este número y la categoría seleccionada a CallGuard para generar estadísticas comunitarias. Entiendo que el reporte no demuestra por sí solo que el número sea fraudulento.</span>
    </label>
    <button id="submit" type="submit" disabled>Enviar reporte</button>
    <p id="status" role="status" aria-live="polite"></p>
  </form>
  <p><small>El número se registra una sola vez y cada reporte incrementa su contador y el del motivo elegido. Los datos se conservan permanentemente. Consulta la <a href="/privacy">información de privacidad</a> antes de continuar.</small></p>
</main>
<script nonce="${safeNonce}">
  let turnstileToken = "";
  let phoneInput = null;
  let phoneReady = false;
  let turnstileWidgetId = null;
  const sitekey = "${safeSitekey}";
  const form = document.getElementById("report-form");
  const submit = document.getElementById("submit");
  const status = document.getElementById("status");
  const consent = document.getElementById("consent");
  const phoneElement = document.getElementById("phone");
  const phoneLibraryScript = document.createElement("script");
  phoneLibraryScript.src = "https://cdn.jsdelivr.net/npm/intl-tel-input@29.5.12/dist/js/intlTelInput.min.js";
  phoneLibraryScript.async = true;
  phoneLibraryScript.onload = () => {
    phoneInput = window.intlTelInput(phoneElement, {
      initialCountry: "mx",
      countryOrder: ["mx", "us", "ca"],
      separateDialCode: true,
      nationalMode: false,
      formatAsYouType: true,
      countrySelectorMode: "AUTO",
      loadUtils: () => import("https://cdn.jsdelivr.net/npm/intl-tel-input@29.5.12/dist/js/utils.js")
    });
    phoneInput.promise.then(() => { phoneReady = true; }).catch(() => {
      status.textContent = "No se pudo cargar la validación telefónica. Recarga el formulario e inténtalo de nuevo.";
    });
  };
  phoneLibraryScript.onerror = () => {
    status.textContent = "No se pudo cargar el selector internacional de países. Comprueba tu conexión y recarga.";
  };
  phoneLibraryScript.nonce = "${safeNonce}";
  document.head.appendChild(phoneLibraryScript);
  window.onTurnstileSuccess = token => { turnstileToken = token; updateSubmit(); };
  window.onTurnstileExpired = () => { turnstileToken = ""; updateSubmit(); };
  window.onTurnstileApiReady = () => {
    turnstileWidgetId = window.turnstile.render("#turnstile-widget", {
      sitekey, action: "community_report",
      callback: window.onTurnstileSuccess,
      "expired-callback": window.onTurnstileExpired,
      "error-callback": window.onTurnstileExpired
    });
  };
  const turnstileScript = document.createElement("script");
  turnstileScript.src = "https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=onTurnstileApiReady";
  turnstileScript.async = true; turnstileScript.defer = true; turnstileScript.nonce = "${safeNonce}";
  document.head.appendChild(turnstileScript);
  function updateSubmit() { submit.disabled = !(consent.checked && turnstileToken); }
  consent.addEventListener("change", updateSubmit);
  form.addEventListener("submit", async event => {
    event.preventDefault();
    const category = document.getElementById("category").value;
    if (!phoneReady || !phoneInput) { status.textContent = "Espera a que termine de cargar la validación telefónica."; return; }
    if (!phoneInput.isValidNumber()) {
      status.textContent = "El número no parece válido para el país seleccionado. Revisa el prefijo y los dígitos.";
      phoneElement.focus();
      return;
    }
    const number = phoneInput.getNumber();
    const country = phoneInput.getSelectedCountryData().iso2;
    if (!consent.checked || !turnstileToken) { status.textContent = "Acepta el envío y completa la verificación."; return; }
    submit.disabled = true; status.textContent = "Enviando reporte…";
    try {
      const response = await fetch("/v1/reports", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ number, country, category, turnstileToken }) });
      const result = await response.json();
      if (!response.ok) throw new Error(result.error || "No se pudo enviar el reporte.");
      status.textContent = "Reporte recibido. Gracias por ayudar a la comunidad.";
      form.reset(); phoneInput.setCountry("mx"); phoneInput.setNumber(""); turnstileToken = "";
      if (window.turnstile && turnstileWidgetId !== null) window.turnstile.reset(turnstileWidgetId);
    } catch (error) {
      status.textContent = error instanceof Error ? error.message : "Error temporal. Inténtalo más tarde.";
      turnstileToken = "";
      if (window.turnstile && turnstileWidgetId !== null) window.turnstile.reset(turnstileWidgetId);
    } finally { updateSubmit(); }
  });
</script>
</body>
</html>`;
}

type LimitedBodyResult =
  | { ok: true; text: string }
  | { ok: false; reason: "too_large" | "invalid_encoding" };

async function readLimitedTextBody(request: Request, maxBytes: number): Promise<LimitedBodyResult> {
  if (!request.body) return { ok: true, text: "" };
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let totalBytes = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      totalBytes += value.byteLength;
      if (totalBytes > maxBytes) {
        await reader.cancel();
        return { ok: false, reason: "too_large" };
      }
      chunks.push(value);
    }
  } catch {
    return { ok: false, reason: "invalid_encoding" };
  }
  const bytes = new Uint8Array(totalBytes);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  try {
    return { ok: true, text: new TextDecoder("utf-8", { fatal: true, ignoreBOM: false }).decode(bytes) };
  } catch {
    return { ok: false, reason: "invalid_encoding" };
  }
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

function reportPage(sitekey: unknown): Response {
  if (!isValidTurnstileSitekey(sitekey)) {
    return json({ error: "Community reporting is not configured. Add TURNSTILE_SITEKEY to the Worker variables." }, 503);
  }
  const nonce = crypto.randomUUID().replace(/-/g, "");
  return new Response(renderReportPage(sitekey, nonce), {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
      "referrer-policy": "no-referrer",
      "x-frame-options": "DENY",
      "content-security-policy": `default-src 'none'; script-src 'nonce-${nonce}' https://challenges.cloudflare.com https://cdn.jsdelivr.net; frame-src https://challenges.cloudflare.com; connect-src 'self' https://challenges.cloudflare.com https://cdn.jsdelivr.net; img-src data: blob: https://cdn.jsdelivr.net; font-src https://cdn.jsdelivr.net; style-src 'unsafe-inline' https://cdn.jsdelivr.net; base-uri 'none'; form-action 'self'; frame-ancestors 'none'`,
    },
  });
}

export async function verifyTurnstile(
  token: string,
  secret: string,
  expectedHostname: string,
  fetcher: typeof fetch = fetch,
): Promise<TurnstileFailureCode | null> {
  // Siteverify supports idempotency_key so a retry is treated as the same
  // validation attempt rather than consuming the single-use token twice.
  const idempotencyKey = crypto.randomUUID();
  for (let attempt = 0; attempt < 2; attempt += 1) {
    const body = new URLSearchParams({
      secret,
      response: token,
      idempotency_key: idempotencyKey,
    });
    let response: Response;
    try {
      response = await fetcher("https://challenges.cloudflare.com/turnstile/v0/siteverify", {
        method: "POST",
        headers: { "content-type": "application/x-www-form-urlencoded" },
        body,
        signal: AbortSignal.timeout(5000),
      });
    } catch {
      if (attempt === 0) continue;
      return "turnstile_provider_error";
    }

    if (!response.ok) {
      if (attempt === 0 && (response.status === 429 || response.status >= 500)) continue;
      return "turnstile_provider_error";
    }

    let result: {
      success?: boolean;
      action?: string;
      hostname?: string;
      "error-codes"?: string[];
    };
    try {
      result = await response.json() as typeof result;
    } catch {
      if (attempt === 0) continue;
      return "turnstile_provider_error";
    }

    const failure = getTurnstileFailureCode(result, expectedHostname);
    if (failure === "turnstile_provider_error" && attempt === 0) continue;
    return failure;
  }
  return "turnstile_provider_error";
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
    `SELECT * FROM community_numbers WHERE phone_e164 IN (${placeholders})`,
  ).bind(...numbers).all<Record<string, string | number>>();

  const grouped = new Map<string, ReputationRow[]>();
  const categoryColumns: [SpamCategory, string][] = [
    ["SCAM", "scam_count"], ["IMPERSONATION", "impersonation_count"],
    ["TELEMARKETING", "telemarketing_count"], ["ROBOCALL", "robocall_count"],
    ["DEBT_COLLECTION", "debt_collection_count"], ["SURVEY", "survey_count"],
    ["SILENT_CALL", "silent_call_count"], ["HARASSMENT", "harassment_count"],
    ["OTHER", "other_count"],
  ];
  for (const row of result.results ?? []) {
    const entries = categoryColumns.map(([category, column]) => ({
      phone_e164: row.phone_e164 as string,
      category,
      report_count: Number(row[column]) || 0,
    })).filter(item => item.report_count > 0);
    grouped.set(row.phone_e164 as string, entries);
  }
  const externalResult = await env.DB.prepare(
    `SELECT phone_e164, source_id, source_name, source_url, signal_type, category, first_seen_at, last_seen_at
     FROM external_signals WHERE phone_e164 IN (${placeholders}) ORDER BY source_name`,
  ).bind(...numbers).all<Record<string, string>>();
  const externalByNumber = new Map<string, Array<Record<string, string>>>();
  for (const signal of externalResult.results ?? []) {
    const list = externalByNumber.get(signal.phone_e164) ?? [];
    list.push({ sourceId: signal.source_id, sourceName: signal.source_name, sourceUrl: signal.source_url,
      signalType: signal.signal_type, category: signal.category, firstSeenAt: signal.first_seen_at,
      lastSeenAt: signal.last_seen_at });
    externalByNumber.set(signal.phone_e164, list);
  }
  const minimum = Math.max(3, Number.parseInt(env.MIN_REPORTS_FOR_SIGNAL ?? "3", 10) || 3);
  return json({
    version: 1,
    generatedAt: new Date().toISOString(),
    reputation: numbers.map(number => ({
      ...buildReputation(number, grouped.get(number) ?? [], minimum),
      externalSignals: externalByNumber.get(number) ?? [],
    })),
  });
}

async function handleReport(request: Request, env: Env): Promise<Response> {
  if (!env.TURNSTILE_SECRET || !env.TURNSTILE_EXPECTED_HOSTNAME) {
    return json({ error: "Reporting is not configured yet." }, 503);
  }
  const origin = request.headers.get("origin");
  if (origin && origin !== `https://${env.TURNSTILE_EXPECTED_HOSTNAME}`) {
    return json({ error: "Cross-origin report submission is not allowed." }, 403);
  }
  if (!request.headers.get("content-type")?.toLowerCase().includes("application/json")) {
    return json({ error: "Content-Type must be application/json." }, 415);
  }

  const contentLength = request.headers.get("content-length");
  if (contentLength !== null && (!/^\\d+$/.test(contentLength) || Number(contentLength) > 4096)) {
    return json({ error: "Request body is too large or Content-Length is invalid." }, 413);
  }

  const body = await readLimitedTextBody(request, 4096);
  if (!body.ok) return json({ error: body.reason === "too_large" ? "Request body is too large." : "Invalid UTF-8 body." }, body.reason === "too_large" ? 413 : 400);
  let payload: unknown;
  try { payload = JSON.parse(body.text); } catch { return json({ error: "Invalid JSON body." }, 400); }
  if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
    return json({ error: "A JSON object with report details is required." }, 400);
  }
  const report = payload as { number?: unknown; country?: unknown; category?: unknown; turnstileToken?: unknown };

  const normalizedNumber = normalizeCommunityPhoneNumber(report.number, report.country);
  if (!normalizedNumber || !isSpamCategory(report.category) ||
      typeof report.turnstileToken !== "string" || report.turnstileToken.length < 10 ||
      report.turnstileToken.length > 2048) {
    return json({ error: "A valid E.164 number, category and verification token are required." }, 400);
  }

  const verificationFailure = await verifyTurnstile(
    report.turnstileToken,
    env.TURNSTILE_SECRET,
    env.TURNSTILE_EXPECTED_HOSTNAME,
  );
  if (verificationFailure) {
    return json({
      error: turnstileFailureMessage(verificationFailure),
      code: verificationFailure,
    }, verificationFailure === "turnstile_provider_error" ? 503 : 403);
  }

  const categoryColumns: Record<SpamCategory, string> = {
    SCAM: "scam_count", IMPERSONATION: "impersonation_count",
    TELEMARKETING: "telemarketing_count", ROBOCALL: "robocall_count",
    DEBT_COLLECTION: "debt_collection_count", SURVEY: "survey_count",
    SILENT_CALL: "silent_call_count", HARASSMENT: "harassment_count",
    OTHER: "other_count",
  };
  const categoryColumn = categoryColumns[report.category as SpamCategory];
  const now = new Date().toISOString();
  await env.DB.prepare(
    `INSERT INTO community_numbers (phone_e164, total_reports, ${categoryColumn}, first_reported_at, last_reported_at)
     VALUES (?, 1, 1, ?, ?)
     ON CONFLICT(phone_e164) DO UPDATE SET
       total_reports = total_reports + 1,
       ${categoryColumn} = ${categoryColumn} + 1,
       last_reported_at = excluded.last_reported_at`,
  ).bind(normalizedNumber, now, now).run();

  return json({ accepted: true, message: "Report received for community review." }, 202);
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/healthz") {
      return json({ status: "ok", service: "callguard-reputation-api", version: 1 });
    }
    if (request.method === "GET" && url.pathname === "/admin") {
      const nonce = crypto.randomUUID().replace(/-/g, "");
      return new Response(renderAdminPage(nonce), {
        headers: {
          "content-type": "text/html; charset=utf-8",
          "cache-control": "no-store",
          "x-content-type-options": "nosniff",
          "referrer-policy": "no-referrer",
          "x-frame-options": "DENY",
          "content-security-policy": `default-src 'none'; script-src 'nonce-${nonce}'; connect-src 'self'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`,
        },
      });
    }
    if (request.method === "POST" && url.pathname === "/v1/admin/import") {
      try {
        const limited = await enforceAdminRateLimit(request, env);
        if (limited) return limited;
        return await handleExternalImport(request, env);
      } catch { return json({ error: "External import service temporarily unavailable." }, 503); }
    }
    if (request.method === "GET" && url.pathname === "/v1/admin/reports") {
      try {
        const limited = await enforceAdminRateLimit(request, env);
        if (limited) return limited;
        return await handleAdminReports(request, url, env);
      } catch {
        return json({ error: "Admin report service temporarily unavailable." }, 503);
      }
    }
    if (request.method === "GET" && url.pathname === "/report") {
      return reportPage(env.TURNSTILE_SITEKEY);
    }
    if (request.method === "GET" && url.pathname === "/privacy") {
      return new Response(
        "<!doctype html><html lang=\"es\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Privacidad · CallGuard</title><body style=\"font:16px system-ui;max-width:720px;margin:40px auto;padding:0 20px;line-height:1.6\"><h1>Privacidad de reportes comunitarios</h1><p>Al enviar un reporte, el número telefónico y la categoría seleccionada se transmiten a CallGuard y se almacenan en Cloudflare D1 como un único registro por número, con contadores agregados por motivo. Los datos se conservan permanentemente.</p><p>CallGuard no solicita ni almacena tu agenda, historial de llamadas o identificadores del dispositivo en este flujo. Cloudflare puede procesar datos técnicos de la solicitud conforme a sus propias condiciones de servicio. El formulario carga el selector telefónico y sus recursos de formato desde jsDelivr (un CDN externo), que puede recibir datos técnicos de conexión como la dirección IP del navegador.</p><p>La verificación Turnstile se utiliza para reducir el abuso. Los reportes son afirmaciones comunitarias y no hechos verificados. Ninguna señal comunitaria bloquea automáticamente llamadas.</p><p><a href=\"/report\">Volver al formulario</a></p></body></html>",
        { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff", "referrer-policy": "no-referrer", "x-frame-options": "DENY", "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'" } },
      );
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
