(function() {
  "use strict";
  var API = "https://passkalapp.passkalapp.workers.dev";
  var PKG = "com.Passkalchannel";
  var T = { ar: { subs: function(n) {
    return fmt(n) + " مشترك";
  }, priv: "قناة خاصة", ver: "الإصدار ", direct: "مباشرة من الموقع الرسمي", title: " — Passkal" }, en: { subs: function(n) {
    return fmt(n) + (n === 1 ? " subscriber" : " subscribers");
  }, priv: "Private channel", ver: "Version ", direct: "Straight from the official website", title: " — Passkal" } };
  var COLORS = ["#E57373", "#F06292", "#BA68C8", "#9575CD", "#7986CB", "#64B5F6", "#4FC3F7", "#4DD0E1", "#4DB6AC", "#81C784", "#AED581", "#FFD54F", "#FFB74D", "#FF8A65"];
  var data = null, app = null;
  function $(id) {
    return document.getElementById(id);
  }
  function L() {
    return T[window.passkalLang === "en" ? "en" : "ar"];
  }
  function fmt(n) {
    try {
      return Number(n).toLocaleString("en-US");
    } catch (e) {
      return String(n);
    }
  }
  var raw = decodeURIComponent(location.pathname.replace(/^\/c\/?/, "").replace(/\/+$/, ""));
  var link = { u: "", i: "" };
  if (/^\+[A-Za-z0-9]{8,32}$/.test(raw)) link.i = raw.slice(1);
  else if (/^@?[A-Za-z][A-Za-z0-9_]{4,14}$/.test(raw)) link.u = raw.replace(/^@/, "");
  function hash(s) {
    var h = 0;
    for (var i = 0; i < s.length; i++) h = h * 31 + s.charCodeAt(i) | 0;
    return Math.abs(h);
  }
  function initials(t) {
    var m = String(t || "").match(/[\p{L}\p{N}]/u);
    return m ? m[0].toUpperCase() : "?";
  }
  function missing() {
    $("card").classList.add("hidden");
    $("missing").classList.remove("hidden");
  }
  function draw() {
    if (!data) return;
    var c = $("card");
    c.classList.remove("loading");
    $("title").textContent = data.title;
    $("title").classList.remove("sk");
    document.title = data.title + L().title;
    $("verified").classList.toggle("hidden", !data.verified);
    var hd = $("handle");
    hd.classList.remove("sk", "sm");
    hd.textContent = data.private ? L().priv : "@" + data.username;
    hd.dir = data.private ? "auto" : "ltr";
    $("count").textContent = L().subs(data.subscribers);
    $("about").textContent = data.about || "";
    $("about").classList.toggle("hidden", !data.about);
    var ph = $("photo");
    if (!ph.querySelector("img")) {
      ph.style.background = "linear-gradient(160deg," + COLORS[hash(data.title) % COLORS.length] + ", #2B2D31)";
      $("initials").textContent = initials(data.title);
    }
    if (app) $("ver").textContent = L().ver + app.name + " · " + (app.size / 1048576).toFixed(1) + " MB";
    else $("ver").textContent = L().direct;
  }
  function photo() {
    var q2 = link.u ? "u=" + encodeURIComponent(link.u) : "i=" + encodeURIComponent(link.i);
    fetch(API + "/v1/public/chphoto?" + q2, { credentials: "omit" }).then(function(r) {
      if (!r.ok) throw 0;
      return r.blob();
    }).then(function(b) {
      if (!/^image\//.test(b.type || "image/jpeg") || b.size > 3e6) return;
      var img = new Image();
      img.alt = "";
      img.onload = function() {
        var ph = $("photo");
        ph.style.background = "";
        $("initials").textContent = "";
        ph.appendChild(img);
        ph.classList.add("in");
      };
      img.src = URL.createObjectURL(b);
    }).catch(function() {
    });
  }
  function open() {
    var path = "c/" + (link.u ? link.u : "+" + link.i);
    var ua = navigator.userAgent || "";
    $("hint").classList.remove("hidden");
    if (/android/i.test(ua)) {
      var back = location.origin + location.pathname + "#get";
      location.href = "intent://" + path + "#Intent;scheme=passkal;package=" + PKG + ";S.browser_fallback_url=" + encodeURIComponent(back) + ";end";
    } else {
      location.href = "passkal://" + path;
    }
    setTimeout(function() {
      if (!document.hidden) pulseGet();
    }, 1600);
  }
  function pulseGet() {
    var g = $("get");
    g.classList.remove("pulse");
    void g.offsetWidth;
    g.classList.add("pulse");
  }
  if (!link.u && !link.i) return missing();
  $("open").addEventListener("click", open);
  if (location.hash === "#get") {
    $("hint").classList.remove("hidden");
    setTimeout(pulseGet, 400);
  }
  if (/Instagram|FBAN|FBAV|FB_IAB|TikTok|musical_ly|Snapchat/i.test(navigator.userAgent || "")) $("hint").classList.remove("hidden");
  document.addEventListener("passkal-lang", draw);
  var q = link.u ? "u=" + encodeURIComponent(link.u) : "i=" + encodeURIComponent(link.i);
  fetch(API + "/v1/public/channel?" + q, { credentials: "omit" }).then(function(r) {
    if (r.status === 404 || r.status === 400) throw "missing";
    if (!r.ok) throw 0;
    return r.json();
  }).then(function(d) {
    data = d.channel;
    draw();
    if (data.photo) photo();
  }).catch(function(e) {
    if (e === "missing") missing();
    else {
      data = { title: link.u ? "@" + link.u : "Passkal", about: "", username: link.u, private: !link.u, subscribers: 0, verified: false };
      draw();
      $("count").textContent = "";
    }
  });
  fetch(API + "/v1/public/app", { credentials: "omit", cache: "no-store" }).then(function(r) {
    if (!r.ok) throw 0;
    return r.json();
  }).then(function(d) {
    if (d && !d.none) {
      app = d;
      draw();
    }
  }).catch(function() {
  });
})();
