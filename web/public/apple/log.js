"use strict";
(function() {
  var VERSION = "20.0", CODE = 20;
  var q = [], crumbs = [], sent = 0, timer = 0, session = PK.uuid().slice(0, 8), seen = {};
  function ios() {
    var m = /OS (\d+)_(\d+)(?:_(\d+))?/.exec(navigator.userAgent || "");
    return m ? m[1] + "." + m[2] + (m[3] ? "." + m[3] : "") : "";
  }
  function model() {
    var w = Math.min(screen.width, screen.height), hh = Math.max(screen.width, screen.height), r = window.devicePixelRatio || 1;
    return "iPhone " + w + "x" + hh + "@" + r + (PK.standalone ? " app" : " safari");
  }
  function screenName() {
    var s = document.querySelectorAll("#app .screen");
    var top = s[s.length - 1];
    var h1 = top && top.querySelector(".bar h1");
    return h1 && h1.textContent ? "screen" : "start";
  }
  function stackOf(e) {
    var s = e && e.stack ? String(e.stack) : "";
    return s.split("\n").map(function(x) {
      return x.trim().replace(/https?:\/\/[^/]+/g, "");
    }).filter(Boolean).slice(0, 30);
  }
  function add(level, type, msg, where, stack, extra) {
    var key = level + "|" + type + "|" + where + "|" + msg;
    if (seen[key] && Date.now() - seen[key].at < 6e4) {
      seen[key].ev.count++;
      return;
    }
    var ev = { t: Date.now(), level, type: String(type || "Error"), msg: String(msg || "").slice(0, 500), where: String(where || "").slice(0, 160), screen: screenName(), stack: stack || [], crumbs: crumbs.slice(-20), session, count: 1, extra: extra || {} };
    seen[key] = { at: Date.now(), ev };
    q.push(ev);
    if (q.length > 80) q.shift();
    schedule(level === "crash" || level === "error" ? 3e3 : 2e4);
  }
  var due = 0;
  function schedule(ms) {
    var at = Date.now() + ms;
    if (timer && due <= at) return;
    clearTimeout(timer);
    due = at;
    timer = setTimeout(flush, ms);
  }
  function flush() {
    timer = 0;
    if (!q.length || sent > 40) return;
    var events = q.splice(0, 50);
    sent++;
    var body = { app: { version: VERSION, code: CODE }, device: { maker: "Apple", model: model(), ios: ios(), lang: PK.lang }, events };
    PK.raw("POST", "/v1/logs", body).then(function(r) {
      if (!r.ok && r.status === 0) {
        q = events.concat(q).slice(0, 80);
        schedule(3e4);
      }
    });
  }
  window.addEventListener("error", function(e) {
    if (!e || !e.error && !e.message) return;
    var where = (e.filename || "").replace(/^.*\//, "") + ":" + (e.lineno || 0) + ":" + (e.colno || 0);
    add("crash", e.error && e.error.name || "Error", e.message || e.error && e.error.message, where, stackOf(e.error));
  });
  window.addEventListener("unhandledrejection", function(e) {
    var r = e && e.reason;
    if (r === "ios_only") return;
    add("error", r && r.name || "UnhandledRejection", r && r.message || String(r), "promise", stackOf(r));
  });
  document.addEventListener("visibilitychange", function() {
    if (document.hidden) flush();
  });
  window.PKLog = { net: function(path, status, err) {
    add("net", "Http" + status, String(err || ""), String(path).replace(/\d{6,}/g, "#"), [], { status: String(status) });
  }, caught: function(where, e) {
    add("caught", e && e.name || "Error", e && e.message || String(e), where, stackOf(e));
  }, warn: function(where, msg) {
    add("warn", "Warn", msg, where, []);
  }, crumb: function(s) {
    crumbs.push((new Date()).toISOString().slice(11, 19) + " " + String(s).slice(0, 100));
    if (crumbs.length > 30) crumbs.shift();
  }, flush };
  add("info", "session_start", PK.standalone ? "app" : "safari", "start", []);
})();
