"use strict";
(function() {
  var t = PK.t;
  function keyBytes(s) {
    var b = String(s || "").replace(/-/g, "+").replace(/_/g, "/");
    b += "=".repeat((4 - b.length % 4) % 4);
    return Uint8Array.from(atob(b), function(c) {
      return c.charCodeAt(0);
    });
  }
  function tokenOf(sub) {
    var j = sub.toJSON();
    var o = { e: j.endpoint, k: j.keys && j.keys.p256dh, a: j.keys && j.keys.auth };
    return PK.b64u(new TextEncoder().encode(JSON.stringify(o)));
  }
  function ready() {
    if (!("serviceWorker" in navigator) || !("PushManager" in window) || !window.Notification) return Promise.resolve(null);
    return navigator.serviceWorker.ready;
  }
  function register(sub) {
    var tok = tokenOf(sub);
    var muted = PK.S.get("chs_" + PK.uid(), []).filter(function(c) {
      return c.muted;
    }).map(function(c) {
      return c.id;
    });
    return PK.api("/v1/push/register", { p: "web", token: tok, muted }).then(function(r) {
      if (r.ok) {
        PK.S.set("push_on_" + PK.uid(), true);
        PK.S.set("push_tok_" + PK.uid(), tok.slice(-24));
      }
      return r.ok;
    });
  }
  function enable() {
    if (!PK.standalone) {
      PK.note(t("notifNeedApp"));
      return Promise.resolve(false);
    }
    if (!PK.vapid) {
      PK.note(t("generic"), true);
      return Promise.resolve(false);
    }
    return Notification.requestPermission().then(function(p) {
      if (p !== "granted") {
        PK.note(t("notifDenied"), true);
        return false;
      }
      return ready().then(function(reg) {
        if (!reg) {
          PK.note(t("notifNeedApp"));
          return false;
        }
        return reg.pushManager.getSubscription().then(function(old) {
          return old || reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(PK.vapid) });
        }).then(register);
      });
    }).catch(function(e) {
      if (window.PKLog) window.PKLog.caught("push", e);
      PK.note(t("generic"), true);
      return false;
    });
  }
  function disable() {
    return ready().then(function(reg) {
      PK.S.set("push_on_" + PK.uid(), false);
      if (!reg) return false;
      return reg.pushManager.getSubscription().then(function(s) {
        return s ? s.unsubscribe() : false;
      });
    }).catch(function() {
      return false;
    });
  }
  function toggle() {
    return PK.S.get("push_on_" + PK.uid(), false) ? disable() : enable();
  }
  function sync() {
    if (!PK.S.get("push_on_" + PK.uid(), false) || !window.Notification || Notification.permission !== "granted") return;
    ready().then(function(reg) {
      if (!reg) return;
      return reg.pushManager.getSubscription().then(function(s) {
        if (!s && PK.vapid) return reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(PK.vapid) }).then(register);
        if (s && PK.S.get("push_tok_" + PK.uid(), "") !== tokenOf(s).slice(-24)) return register(s);
      });
    }).catch(function() {
    });
  }
  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("/apple/sw.js", { scope: "/apple" }).catch(function(e) {
      if (window.PKLog) window.PKLog.caught("sw", e);
    });
    navigator.serviceWorker.addEventListener("message", function(e) {
      if (e.data && e.data.open && window.PKApp && window.PKApp.openId) window.PKApp.openId(Number(e.data.open));
    });
  }
  window.PKPush = { enable, disable, toggle, sync };
})();
