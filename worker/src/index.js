// Serves the Mimir showcase page (static assets) and forwards /api/* to the Java backend.
// The browser only ever talks to this Worker. The backend address and key stay in Worker secrets.

const MAX_BODY = 64 * 1024;
const BACKEND_TIMEOUT_MS = 28000;
const WEBHOOK_MAX_CALLS = 120;

const ROUTES = {
  "/api/policies": "GET",
  "/api/check": "POST",
  "/api/simulate": "POST",
  "/api/compare": "POST",
};
const QUERY_KEYS = ["days", "zones", "seed", "fault", "budget", "webhook"];
const NUMBER = /^-?\d{1,12}(\.\d{1,6})?$/;

function json(status, body, extra = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      ...extra,
    },
  });
}

/** Reads a request body, giving up as soon as it is larger than the cap. Returns null if too large. */
async function readCapped(request) {
  const declared = Number(request.headers.get("Content-Length"));
  if (declared > MAX_BODY) return null;
  if (!request.body) return "";
  const reader = request.body.getReader();
  const chunks = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > MAX_BODY) {
      await reader.cancel();
      return null;
    }
    chunks.push(value);
  }
  const all = new Uint8Array(size);
  let at = 0;
  for (const c of chunks) {
    all.set(c, at);
    at += c.byteLength;
  }
  return new TextDecoder().decode(all);
}

/** Keeps only the settings the backend knows, and only if they look like numbers. */
function cleanQuery(url, env) {
  const out = new URLSearchParams();
  for (const key of QUERY_KEYS) {
    const value = url.searchParams.get(key);
    if (value === null || value === "") continue;
    if (key === "webhook") {
      if (value !== "1") continue;
      if (env.ALLOW_WEBHOOK !== "1") throw new Error("the n8n webhook is switched off on this site");
      const days = Number(url.searchParams.get("days") || 90);
      const zones = Number(url.searchParams.get("zones") || 4);
      if (days * zones > WEBHOOK_MAX_CALLS) {
        throw new Error("with the webhook on, days x zones must be at most " + WEBHOOK_MAX_CALLS);
      }
      out.set(key, "1");
      continue;
    }
    if (!NUMBER.test(value)) throw new Error(key + " must be a number");
    out.set(key, value);
  }
  return out.toString();
}

async function api(request, env) {
  const url = new URL(request.url);
  const wanted = ROUTES[url.pathname];
  if (!wanted) return json(404, { error: "not found" });
  if (request.method !== wanted) return json(405, { error: "use " + wanted }, { Allow: wanted });

  if (!env.BACKEND_URL || !env.BACKEND_KEY) {
    console.error(JSON.stringify({ event: "backend_not_configured" }));
    return json(503, { error: "the simulation backend is not set up yet" });
  }

  if (env.LIMITER) {
    const who = request.headers.get("CF-Connecting-IP") || "anonymous";
    const { success } = await env.LIMITER.limit({ key: who });
    if (!success) return json(429, { error: "too many requests, wait a minute" }, { "Retry-After": "60" });
  }

  let query;
  try {
    query = cleanQuery(url, env);
  } catch (e) {
    return json(400, { error: e.message });
  }

  let body;
  if (wanted === "POST") {
    body = await readCapped(request);
    if (body === null) return json(413, { error: "the policy is larger than " + MAX_BODY + " bytes" });
  }

  const target = new URL(url.pathname + (query ? "?" + query : ""), env.BACKEND_URL);
  let upstream;
  try {
    upstream = await fetch(target, {
      method: wanted,
      headers: { "Content-Type": "text/plain; charset=utf-8", "X-Mimir-Key": env.BACKEND_KEY },
      body,
      redirect: "manual",
      signal: AbortSignal.timeout(BACKEND_TIMEOUT_MS),
    });
  } catch (e) {
    const timedOut = e && (e.name === "TimeoutError" || e.name === "AbortError");
    console.error(JSON.stringify({ event: "backend_unreachable", timedOut, path: url.pathname }));
    return json(timedOut ? 504 : 502, { error: timedOut ? "the simulation took too long" : "the simulation backend is not reachable" });
  }

  if (upstream.status === 401 || upstream.status === 403) {
    console.error(JSON.stringify({ event: "backend_rejected_key", path: url.pathname }));
    return json(502, { error: "the simulation backend refused this site" });
  }
  const type = upstream.headers.get("Content-Type") || "";
  if (!type.startsWith("application/json")) {
    console.error(JSON.stringify({ event: "backend_bad_reply", status: upstream.status, path: url.pathname }));
    return json(502, { error: "the simulation backend sent an unexpected reply" });
  }
  return new Response(upstream.body, {
    status: upstream.status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" },
  });
}

export default {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    if (pathname.startsWith("/api/")) return api(request, env);
    return env.ASSETS.fetch(request);
  },
};
