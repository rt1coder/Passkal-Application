(function() {
  "use strict";
  var DOC = document.body.getAttribute("data-doc") === "terms" ? "terms" : "privacy";
  var API = "https://passkalapp.passkalapp.workers.dev/v1/public/" + DOC;
  var EMPTY = { privacy: { ar: "سياسة الخصوصية غير متاحة الآن. حاول مرة أخرى لاحقاً.", en: "The privacy policy isn't available right now. Please try again later." }, terms: { ar: "شروط الاستخدام غير متاحة الآن. حاول مرة أخرى لاحقاً.", en: "The terms of use aren't available right now. Please try again later." } };
  var UPDATED = { ar: "آخر تحديث: ", en: "Last updated: " };
  var TOC = { ar: "المحتويات", en: "Contents" };
  var box = document.getElementById("policy");
  var upd = document.getElementById("updated");
  var toc = document.getElementById("toc");
  var tabAr = document.getElementById("tab-ar");
  var tabEn = document.getElementById("tab-en");
  var data = null;
  var tab = window.passkalLang === "en" ? "en" : "ar";
  var SITE = "https://passkalcom.web.app";
  var dateLine = "";
  var linkRx = /(https?:\/\/[^\s<>"')،]+|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,})/g;
  function emptyText() {
    return EMPTY[DOC][tab];
  }
  function addText(el, text) {
    var last = 0;
    text.replace(linkRx, function(m, _g, at) {
      if (at > last) el.appendChild(document.createTextNode(text.slice(last, at)));
      var a = document.createElement("a");
      var url = m.indexOf("@") > 0 && m.indexOf("://") < 0 ? "mailto:" + m : m;
      if (url.indexOf(SITE) === 0) url = url.slice(SITE.length) || "/";
      a.href = url;
      a.textContent = m;
      a.dir = "ltr";
      if (/^https?:/.test(url)) {
        a.target = "_blank";
        a.rel = "noopener";
      }
      el.appendChild(a);
      last = at + m.length;
      return m;
    });
    if (last < text.length) el.appendChild(document.createTextNode(text.slice(last)));
  }
  function slugFor(title) {
    if (/توثيق|verification/i.test(title)) return "verification";
    if (/الحظر|Bans/i.test(title)) return "bans";
    if (/الاحتفاظ|Retention/i.test(title)) return "retention";
    if (/مفتوح المصدر|Open source/i.test(title)) return "opensource";
    return "";
  }
  function render(text) {
    dateLine = "";
    box.textContent = "";
    toc.textContent = "";
    var lines = text.replace(/\r/g, "").split("\n");
    var sections = [];
    var list = null;
    var n = 0;
    lines.forEach(function(raw, i) {
      var line = raw.trim();
      if (!line) {
        list = null;
        return;
      }
      if (i === 0 && / — Passkal$/.test(line)) {
        var h = document.createElement("h1");
        h.className = "doc-title";
        h.textContent = line.replace(/ — Passkal$/, "");
        box.appendChild(h);
        return;
      }
      if (/^(آخر تحديث|Last updated)/.test(line)) {
        dateLine = line;
        return;
      }
      var m = /^(\d+)\)\s*(.+)$/.exec(line);
      if (m) {
        n++;
        var h3 = document.createElement("h3");
        var id = slugFor(m[2]) || "s" + m[1];
        h3.id = id;
        h3.textContent = m[2];
        var num = document.createElement("span");
        num.className = "num";
        num.textContent = m[1];
        h3.insertBefore(num, h3.firstChild);
        box.appendChild(h3);
        sections.push({ id, title: m[2], num: m[1] });
        list = null;
        return;
      }
      if (!sections.length) {
        var p0 = document.createElement("p");
        p0.className = "intro";
        addText(p0, line);
        box.appendChild(p0);
        return;
      }
      if (/[؟?]$/.test(line)) {
        var q = document.createElement("p");
        q.className = "q";
        addText(q, line);
        box.appendChild(q);
        list = null;
        return;
      }
      if (!list) {
        list = document.createElement("ul");
        box.appendChild(list);
      }
      var li = document.createElement("li");
      var colon = line.indexOf(":");
      if (colon > 0 && colon < 48 && !/https?$/.test(line.slice(0, colon))) {
        var b = document.createElement("b");
        b.textContent = line.slice(0, colon + 1);
        li.appendChild(b);
        addText(li, line.slice(colon + 1));
      } else addText(li, line);
      list.appendChild(li);
    });
    if (sections.length > 2) {
      var t = document.createElement("div");
      t.className = "toc-title";
      t.textContent = TOC[tab];
      toc.appendChild(t);
      sections.forEach(function(s) {
        var a = document.createElement("a");
        a.href = "#" + s.id;
        var nn = document.createElement("span");
        nn.textContent = s.num;
        a.appendChild(nn);
        a.appendChild(document.createTextNode(s.title));
        a.addEventListener("click", function(e) {
          var el = document.getElementById(s.id);
          if (!el) return;
          e.preventDefault();
          el.scrollIntoView({ behavior: "smooth", block: "start" });
          history.replaceState(null, "", "#" + s.id);
        });
        toc.appendChild(a);
      });
      toc.hidden = false;
    } else toc.hidden = true;
  }
  function show() {
    if (!data) return;
    var text = tab === "ar" ? data.ar || data.en : data.en || data.ar;
    box.removeAttribute("data-i18n");
    var dir = tab === "ar" ? "rtl" : "ltr";
    box.dir = dir;
    toc.dir = dir;
    if (text) render(text);
    else {
      box.textContent = emptyText();
      toc.hidden = true;
    }
    tabAr.setAttribute("aria-selected", String(tab === "ar"));
    tabEn.setAttribute("aria-selected", String(tab === "en"));
    upd.textContent = dateLine || (data.updated ? UPDATED[tab] + new Date(data.updated).toLocaleDateString(tab === "ar" ? "ar-u-nu-latn" : "en-GB", { year: "numeric", month: "long", day: "numeric" }) : "");
    var want = (location.hash || "").slice(1);
    if (want) {
      var el = document.getElementById(want);
      if (el) setTimeout(function() {
        el.scrollIntoView({ block: "start" });
      }, 60);
    }
  }
  tabAr.addEventListener("click", function() {
    tab = "ar";
    show();
  });
  tabEn.addEventListener("click", function() {
    tab = "en";
    show();
  });
  document.addEventListener("passkal-lang", function(e) {
    tab = e.detail === "en" ? "en" : "ar";
    show();
  });
  fetch(API, { method: "GET", credentials: "omit", cache: "no-store" }).then(function(r) {
    if (!r.ok) throw new Error(String(r.status));
    return r.json();
  }).then(function(d) {
    data = { ar: String(d.ar || ""), en: String(d.en || ""), updated: Number(d.updated) || 0 };
    show();
  }).catch(function() {
    box.removeAttribute("data-i18n");
    box.textContent = emptyText();
  });
})();
