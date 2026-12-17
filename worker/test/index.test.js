import { test, beforeEach, afterEach } from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const realFetch = globalThis.fetch;
let seen;
let reply;

beforeEach(() => {
  seen = [];
  reply = () => new Response('{"ok":true}', { status: 200, headers: { "Content-Type": "application/json" } });
  globalThis.fetch = async (url, init) => {
    seen.push({ url: String(url), init });
    return reply();
  };
});
afterEach(() => {
  globalThis.fetch = realFetch;
});

const env = (extra = {}) => ({
  BACKEND_URL: "https://backend.example",
  BACKEND_KEY: "k-123",
  ALLOW_WEBHOOK: "0",
  ASSETS: { fetch: async () => new Response("<html>page</html>", { headers: { "Content-Type": "text/html" } }) },
  ...extra,
});
const call = (path, init, e = env()) => worker.fetch(new Request("https://site.test" + path, init), e);
const post = (path, body = "RULE r WHEN dryness >= 50 % THEN hold") => call(path, { method: "POST", body });

test("serves the page for any non-api path", async () => {
  const r = await call("/");
  assert.equal(r.status, 200);
  assert.match(await r.text(), /page/);
  assert.equal(seen.length, 0);
});

test("forwards a check with the secret key and the policy text", async () => {
  const r = await post("/api/check");
  assert.equal(r.status, 200);
  assert.equal(seen[0].url, "https://backend.example/api/check");
  assert.equal(seen[0].init.headers["X-Mimir-Key"], "k-123");
  assert.equal(seen[0].init.body, "RULE r WHEN dryness >= 50 % THEN hold");
  assert.equal(r.headers.get("Cache-Control"), "no-store");
});

test("never sends the browser's cookies or origin to the backend", async () => {
  await call("/api/check", { method: "POST", body: "x", headers: { Cookie: "a=b", Origin: "https://evil.test" } });
  const sent = Object.keys(seen[0].init.headers).map((h) => h.toLowerCase());
  assert.deepEqual(sent.sort(), ["content-type", "x-mimir-key"]);
});

test("passes only known numeric settings", async () => {
  await post("/api/simulate?days=30&zones=2&evil=1&seed=7");
  const q = new URL(seen[0].url).searchParams;
  assert.equal(q.get("days"), "30");
  assert.equal(q.get("seed"), "7");
  assert.equal(q.has("evil"), false);
});

test("rejects a setting that is not a number", async () => {
  const r = await post("/api/simulate?days=abc");
  assert.equal(r.status, 400);
  assert.equal(seen.length, 0);
});

test("unknown api path is 404 and the wrong method is 405", async () => {
  assert.equal((await call("/api/nope")).status, 404);
  const r = await call("/api/check");
  assert.equal(r.status, 405);
  assert.equal(r.headers.get("Allow"), "POST");
});

test("refuses a body over 64 KB without calling the backend", async () => {
  const r = await post("/api/check", "x".repeat(70 * 1024));
  assert.equal(r.status, 413);
  assert.equal(seen.length, 0);
});

test("webhook is refused while switched off", async () => {
  const r = await post("/api/simulate?webhook=1");
  assert.equal(r.status, 400);
  assert.equal(seen.length, 0);
});

test("webhook is allowed when on, but capped to 120 zone-days", async () => {
  const on = env({ ALLOW_WEBHOOK: "1" });
  assert.equal((await call("/api/simulate?webhook=1&days=30&zones=2", { method: "POST", body: "x" }, on)).status, 200);
  assert.equal((await call("/api/simulate?webhook=1&days=90&zones=4", { method: "POST", body: "x" }, on)).status, 400);
});

test("503 when the backend is not configured", async () => {
  const r = await call("/api/policies", {}, env({ BACKEND_URL: undefined }));
  assert.equal(r.status, 503);
});

test("429 when the rate limit is hit", async () => {
  const limited = env({ LIMITER: { limit: async () => ({ success: false }) } });
  const r = await call("/api/policies", {}, limited);
  assert.equal(r.status, 429);
  assert.equal(seen.length, 0);
});

test("502 when the backend cannot be reached", async () => {
  reply = () => {
    throw new TypeError("fetch failed");
  };
  assert.equal((await call("/api/policies")).status, 502);
});

test("504 when the backend takes too long", async () => {
  reply = () => {
    const e = new Error("timeout");
    e.name = "TimeoutError";
    throw e;
  };
  assert.equal((await call("/api/policies")).status, 504);
});

test("a backend 401 is hidden behind a 502", async () => {
  reply = () => new Response('{"error":"missing or wrong key"}', { status: 401, headers: { "Content-Type": "application/json" } });
  assert.equal((await call("/api/policies")).status, 502);
});

test("a backend reply that is not JSON is not passed on", async () => {
  reply = () => new Response("<html>oops</html>", { status: 200, headers: { "Content-Type": "text/html" } });
  assert.equal((await call("/api/policies")).status, 502);
});

test("passes the backend's own 400 message through", async () => {
  reply = () => new Response('{"error":"days must be between 1 and 400"}', { status: 400, headers: { "Content-Type": "application/json" } });
  const r = await post("/api/simulate?days=999");
  assert.equal(r.status, 400);
  assert.match(await r.text(), /days must be/);
});
