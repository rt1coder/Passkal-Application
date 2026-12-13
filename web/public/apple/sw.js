"use strict";
var CACHE = "pk-apple-v20-1";
var SHELL = ["/apple", "/apple/app.css", "/apple/core.js", "/apple/log.js", "/apple/lock.js", "/apple/media.js", "/apple/channel.js", "/apple/room.js", "/apple/push.js", "/apple/app.js", "/apple/manifest.webmanifest", "/assets/mark-light.svg", "/assets/apple-touch-icon.png", "/assets/icon-192.png"];
self.addEventListener("install", function(e) {
  e.waitUntil(caches.open(CACHE).then(function(c) {
    return c.addAll(SHELL);
  }).then(function() {
    return self.skipWaiting();
  }));
});
self.addEventListener("activate", function(e) {
  e.waitUntil(caches.keys().then(function(keys) {
    return Promise.all(keys.filter(function(k) {
      return k.indexOf("pk-apple-") === 0 && k !== CACHE;
    }).map(function(k) {
      return caches.delete(k);
    }));
  }).then(function() {
    return self.clients.claim();
  }));
});
self.addEventListener("fetch", function(e) {
  var req = e.request;
  if (req.method !== "GET") return;
  var url = new URL(req.url);
  if (url.origin !== location.origin) return;
  if (url.pathname.indexOf("/apple") !== 0 && url.pathname.indexOf("/assets/") !== 0) return;
  var key = req.mode === "navigate" ? "/apple" : url.pathname;
  e.respondWith(fetch(req, { cache: "no-cache" }).then(function(res) {
    if (res.ok && res.type === "basic") {
      var copy = res.clone();
      caches.open(CACHE).then(function(c) {
        c.put(key, copy);
      });
    }
    return res;
  }).catch(function() {
    return caches.match(key).then(function(hit) {
      return hit || caches.match("/apple");
    });
  }));
});
self.addEventListener("push", function(e) {
  var d = {};
  try {
    d = e.data ? e.data.json() : {};
  } catch (x) {
    d = { t: "Passkal", b: e.data ? e.data.text() : "" };
  }
  var c = String(d.c || "");
  e.waitUntil(self.registration.showNotification(d.t || "Passkal", { body: d.b || "", tag: c ? "c" + c : "pk", renotify: true, icon: "/assets/icon-192.png", badge: "/assets/icon-192.png", data: { c } }));
});
self.addEventListener("notificationclick", function(e) {
  e.notification.close();
  var c = e.notification.data && e.notification.data.c;
  e.waitUntil(self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(function(list) {
    for (var i = 0; i < list.length; i++) {
      var w = list[i];
      if (new URL(w.url).pathname.indexOf("/apple") === 0) {
        if (c) w.postMessage({ open: c });
        return w.focus();
      }
    }
    return self.clients.openWindow("/apple" + (c ? "?c=" + encodeURIComponent(c) : ""));
  }));
});
