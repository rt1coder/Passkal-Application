(function() {
  "use strict";
  var API = "https://passkalapp.passkalapp.workers.dev";
  var PKG = "com.Passkalchannel";
  var T = { ar: { views: function(n) {
    return fmt(n) + " مشاهدة";
  }, edited: "معدّل · ", title: " — Passkal", video: "فيديو", round: "فيديو دائري", voice: "رسالة صوتية", file: "ملف" }, en: { views: function(n) {
    return fmt(n) + (n === 1 ? " view" : " views");
  }, edited: "edited · ", title: " — Passkal", video: "Video", round: "Round video", voice: "Voice message", file: "File" } };
  var COLORS = ["#E57373", "#F06292", "#BA68C8", "#9575CD", "#7986CB", "#64B5F6", "#4FC3F7", "#4DD0E1", "#4DB6AC", "#81C784", "#AED581", "#FFD54F", "#FFB74D", "#FF8A65"];
  var data = null;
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
  var code = decodeURIComponent(location.pathname.replace(/^\/p\/?/, "").replace(/\/+$/, ""));
  if (!/^[A-Za-z0-9]{12}$/.test(code)) code = "";
  function hash(s) {
    var h = 0;
    for (var i = 0; i < s.length; i++) h = h * 31 + s.charCodeAt(i) | 0;
    return Math.abs(h);
  }
  function initials(t) {
    var m = String(t || "").match(/[\p{L}\p{N}]/u);
    return m ? m[0].toUpperCase() : "?";
  }
  function show(id) {
    $("card").classList.add("hidden");
    $(id).classList.remove("hidden");
  }
  function el(tag, cls, txt) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (txt != null) e.textContent = txt;
    return e;
  }
  function richText(text, ents) {
    var box = document.createDocumentFragment();
    var n = text.length;
    var flags = new Array(n);
    var link = new Array(n);
    var block = new Array(n);
    for (var i = 0; i < n; i++) flags[i] = "";
    (ents || []).forEach(function(e) {
      var o = Number(e.o), len = Number(e.n);
      if (!(o >= 0 && len > 0 && o + len <= n)) return;
      for (var k = o; k < o + len; k++) {
        if (e.t === "l" && /^https:\/\//.test(String(e.u || ""))) link[k] = String(e.u);
        else if (e.t === "p" || e.t === "q") block[k] = e.t + o;
        else if ("biuxc".indexOf(e.t) >= 0 && flags[k].indexOf(e.t) < 0) flags[k] += e.t;
      }
    });
    var i2 = 0;
    while (i2 < n) {
      var b = block[i2] || "";
      var j = i2;
      while (j < n && (block[j] || "") === b) j++;
      var host = b ? el(b.charAt(0) === "p" ? "pre" : "blockquote", "pp-" + b.charAt(0)) : box;
      var k2 = i2;
      while (k2 < j) {
        var f = flags[k2], u = link[k2] || "";
        var m = k2;
        while (m < j && flags[m] === f && (link[m] || "") === u) m++;
        var piece = document.createTextNode(text.slice(k2, m));
        var node = piece;
        "biuxc".split("").forEach(function(t) {
          if (f.indexOf(t) < 0) return;
          var w = el({ b: "b", i: "i", u: "u", x: "s", c: "code" }[t]);
          w.appendChild(node);
          node = w;
        });
        if (u) {
          var a = el("a");
          a.href = u;
          a.rel = "nofollow noopener noreferrer";
          a.target = "_blank";
          a.appendChild(node);
          node = a;
        }
        host.appendChild(node);
        k2 = m;
      }
      if (b) box.appendChild(host);
      i2 = j;
    }
    return box;
  }
  function thumb(m) {
    return m.thumb ? "data:image/jpeg;base64," + m.thumb : "";
  }
  function media(list) {
    var box = $("media");
    box.textContent = "";
    if (!list.length) return;
    box.classList.remove("hidden");
    box.classList.toggle("grid", list.length > 1);
    list.slice(0, 4).forEach(function(m, i) {
      var cell = el("div", "pp-cell" + (m.round ? " round" : ""));
      if (m.kind === "file") {
        cell.className = "pp-file";
        cell.appendChild(el("span", "pp-fico", "⎘"));
        cell.appendChild(el("span", "", m.name || L().file));
        box.appendChild(cell);
        return;
      }
      if (m.kind === "voice") {
        cell.className = "pp-file";
        cell.appendChild(el("span", "pp-fico", "♪"));
        cell.appendChild(el("span", "", L().voice));
        box.appendChild(cell);
        return;
      }
      var img = new Image();
      img.alt = "";
      var t = thumb(m);
      if (t) img.src = t;
      if (m.w > 0 && m.h > 0 && list.length === 1 && !m.round) cell.style.aspectRatio = m.w + " / " + m.h;
      cell.appendChild(img);
      if (m.kind === "photo") {
        cell.classList.add("blur");
        fetch(API + "/v1/public/pphoto?c=" + code + "&i=" + i, { credentials: "omit" }).then(function(r) {
          if (!r.ok) throw 0;
          return r.blob();
        }).then(function(b) {
          if (!/^image\//.test(b.type || "image/jpeg") || b.size > 8e6) return;
          img.src = URL.createObjectURL(b);
          cell.classList.remove("blur");
        }).catch(function() {
        });
      } else {
        cell.classList.add("blur");
        cell.appendChild(el("span", "pp-play", "▶"));
      }
      box.appendChild(cell);
    });
  }
  function draw() {
    if (!data) return;
    var c = data.channel, p = data.post;
    $("card").classList.remove("loading");
    $("title").textContent = c.title;
    $("title").classList.remove("sk");
    document.title = c.title + L().title;
    $("verified").classList.toggle("hidden", !c.verified);
    $("handle").textContent = c.username ? "@" + c.username : "";
    var ph = $("photo");
    if (!ph.querySelector("img")) {
      ph.style.background = "linear-gradient(160deg," + COLORS[hash(c.title) % COLORS.length] + ", #2B2D31)";
      $("initials").textContent = initials(c.title);
    }
    var tx = $("text");
    tx.textContent = "";
    tx.appendChild(richText(String(p.text || ""), p.ents));
    tx.classList.toggle("hidden", !p.text);
    $("views").textContent = L().views(p.views);
    var d = new Date(Number(p.date) * 1000);
    var when = "";
    try {
      when = d.toLocaleString(window.passkalLang === "en" ? "en-GB" : "ar-IQ-u-nu-latn", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });
    } catch (e) {
      when = d.toISOString().slice(0, 16).replace("T", " ");
    }
    $("date").textContent = (p.edited ? L().edited : "") + when;
  }
  function avatar() {
    fetch(API + "/v1/public/chphoto?u=" + encodeURIComponent(data.channel.username), { credentials: "omit" }).then(function(r) {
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
      };
      img.src = URL.createObjectURL(b);
    }).catch(function() {
    });
  }
  function open() {
    var path = "p/" + code;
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
  $("open").addEventListener("click", open);
  if (location.hash === "#get") {
    $("hint").classList.remove("hidden");
    setTimeout(pulseGet, 400);
  }
  if (!code) return show("missing");
  document.addEventListener("passkal-lang", draw);
  fetch(API + "/v1/public/post?c=" + code, { credentials: "omit" }).then(function(r) {
    if (r.status === 404 || r.status === 400) throw "missing";
    if (!r.ok) throw 0;
    return r.json();
  }).then(function(d) {
    if (d.private) return show("private");
    data = d;
    draw();
    media(d.post.media || []);
    if (d.channel.photo && d.channel.username) avatar();
  }).catch(function(e) {
    if (e === "missing") show("missing");
    else show("missing");
  });
})();
