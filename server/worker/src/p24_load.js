
/* ---------------- v36: counters off KV (no daily write cap, no "one write per second per key") ---------------- */
// Rate limits, upload slots and "busy" marks live in a few Durable Objects (the same class as the rooms, under the
// names lim-0 … lim-7). Each key always goes to the same object, so counting is exact even when 100 phones hit it
// at the same moment. Short counters live in memory; anything kept an hour or more is also saved in the object's
// storage. Without the binding (or if the object fails) the old KV path is used, so nothing stops working.

const LIM_SHARDS = 8;

function limStub(env, k) {
  let h = 0;
  for (const c of String(k)) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  return env.ROOMS.get(env.ROOMS.idFromName(`lim-${h % LIM_SHARDS}`));
}

async function limCall(env, op, k, extra) {
  const r = await limStub(env, k).fetch(`https://lim/lim/${op}`, { method: "POST", body: JSON.stringify({ k, ...(extra || {}) }) });
  if (!r.ok) throw new Error("lim " + r.status);
  return r.json();
}

/** One more for [k]; false when [max] was already reached inside the window of [ttl] seconds. */
async function limHit(env, k, max, ttl) {
  if (env.ROOMS) {
    try {
      const r = await limCall(env, "hit", k, { max, ttl, keep: ttl >= 3600 });
      count("lim_do");
      return !!r.ok;
    } catch (e) {
      console.error("lim", e && e.message);
    }
  }
  const n = Number((await env.LIMITS.get(k)) || 0);
  if (n >= max) return false;
  await env.LIMITS.put(k, String(n + 1), { expirationTtl: Math.max(60, ttl) });
  return true;
}

async function softGet(env, k) {
  if (env.ROOMS) {
    try {
      const r = await limCall(env, "get", k, { keep: true });
      return r.v === undefined ? null : r.v;
    } catch (e) {
      console.error("lim", e && e.message);
    }
  }
  return env.LIMITS.get(k);
}

async function softPut(env, k, v, ttl) {
  if (env.ROOMS) {
    try {
      await limCall(env, "put", k, { v: String(v), ttl, keep: ttl >= 3600 });
      return;
    } catch (e) {
      console.error("lim", e && e.message);
    }
  }
  await env.LIMITS.put(k, String(v), { expirationTtl: Math.max(60, ttl) });
}

async function softDel(env, k) {
  if (env.ROOMS) {
    try {
      await limCall(env, "del", k, { keep: true });
      return;
    } catch (e) {
      console.error("lim", e && e.message);
    }
  }
  await env.LIMITS.delete(k);
}

/** Adds [d] to a number (never below 0) in one step, so two phones never read the same old value. */
async function softAdd(env, k, d, ttl) {
  if (env.ROOMS) {
    try {
      const r = await limCall(env, "add", k, { d, ttl, keep: ttl >= 3600 });
      return Number(r.v || 0);
    } catch (e) {
      console.error("lim", e && e.message);
    }
  }
  const n = Math.max(0, Number((await env.LIMITS.get(k)) || 0) + d);
  await env.LIMITS.put(k, String(n), { expirationTtl: Math.max(60, ttl) });
  return n;
}

/** The Durable Object side (called from PasskalRoom.fetch for /lim/…). */
async function limServe(obj, op, b) {
  if (!obj.lims) obj.lims = new Map();
  const m = obj.lims;
  const now = Date.now();
  const k = String(b.k || "").slice(0, 200);
  if (!k) return { error: "bad_key" };
  if (m.size > 50000) for (const [kk, e] of m) if (e.exp <= now) m.delete(kk);
  let e = m.get(k);
  if (e && e.exp <= now) {
    m.delete(k);
    e = null;
  }
  if (!e && b.keep) {
    const st = await obj.state.storage.get("l:" + k);
    if (st && st.exp > now) {
      e = st;
      m.set(k, e);
    }
  }
  const ttl = Math.max(1, Math.min(Number(b.ttl) || 60, 30 * 86400));
  const save = async (v) => {
    if (v === null) {
      m.delete(k);
      if (b.keep) await obj.state.storage.delete("l:" + k);
      return;
    }
    m.set(k, v);
    if (b.keep) await obj.state.storage.put("l:" + k, v);
  };
  if (op === "get") return { v: e ? e.v : undefined };
  if (op === "del") {
    await save(null);
    return { ok: true };
  }
  if (op === "put") {
    await save({ v: String(b.v), exp: now + ttl * 1000 });
    return { ok: true };
  }
  if (op === "hit") {
    const n = e ? Number(e.v) || 0 : 0;
    if (n >= Number(b.max)) return { ok: false, n };
    await save({ v: String(n + 1), exp: e ? e.exp : now + ttl * 1000 });
    return { ok: true, n: n + 1 };
  }
  if (op === "add") {
    const n = Math.max(0, (e ? Number(e.v) || 0 : 0) + (Number(b.d) || 0));
    await save({ v: String(n), exp: now + ttl * 1000 });
    return { v: n };
  }
  return { error: "bad_op" };
}
