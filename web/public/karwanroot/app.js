(function() {
  "use strict";
  var API = "https://passkalapp.passkalapp.workers.dev";
  var OFFICIAL_ID = 999999999999;
  var LINK_MAX = 30;
  var root = document.getElementById("root");
  function h(tag, attrs) {
    var e = document.createElement(tag);
    if (attrs) {
      Object.keys(attrs).forEach(function(k) {
        var v = attrs[k];
        if (v == null || v === false) return;
        if (k === "class") e.className = v;
        else if (k.slice(0, 2) === "on" && typeof v === "function") e.addEventListener(k.slice(2), v);
        else if (k === "value" || k === "checked" || k === "disabled" || k === "type" || k === "placeholder" || k === "maxLength" || k === "rows") e[k] = v;
        else e.setAttribute(k, v === true ? "" : String(v));
      });
    }
    for (var i = 2; i < arguments.length; i++) add(e, arguments[i]);
    return e;
  }
  function add(e, k) {
    if (k == null || k === false) return;
    if (Array.isArray(k)) {
      k.forEach(function(x) {
        add(e, x);
      });
      return;
    }
    e.appendChild(k instanceof Node ? k : document.createTextNode(String(k)));
  }
  function clear(e) {
    while (e.firstChild) e.removeChild(e.firstChild);
    return e;
  }
  function u16(b, o) {
    return b[o] | b[o + 1] << 8;
  }
  function u32(b, o) {
    return (b[o] | b[o + 1] << 8 | b[o + 2] << 16 | b[o + 3] << 24) >>> 0;
  }
  function inflateRaw(bytes) {
    var ds = new DecompressionStream("deflate-raw");
    return new Response(new Blob([bytes]).stream().pipeThrough(ds)).arrayBuffer().then(function(ab) {
      return new Uint8Array(ab);
    });
  }
  function apkManifest(b) {
    var eocd = -1;
    for (var i = b.length - 22; i >= Math.max(0, b.length - 65557); i--) {
      if (u32(b, i) === 101010256) {
        eocd = i;
        break;
      }
    }
    if (eocd < 0) return Promise.resolve(null);
    var cdSize = u32(b, eocd + 12), cdOff = u32(b, eocd + 16), p = cdOff, stop = cdOff + cdSize;
    while (p + 46 <= stop && u32(b, p) === 33639248) {
      var method = u16(b, p + 10), csize = u32(b, p + 20), nlen = u16(b, p + 28), xlen = u16(b, p + 30), clen = u16(b, p + 32);
      var local = u32(b, p + 42);
      var nm = new TextDecoder().decode(b.subarray(p + 46, p + 46 + nlen));
      p += 46 + nlen + xlen + clen;
      if (nm !== "AndroidManifest.xml") continue;
      var data = local + 30 + u16(b, local + 26) + u16(b, local + 28);
      var raw = b.subarray(data, data + csize);
      if (method === 8) return inflateRaw(raw).then(axmlManifest);
      if (method === 0) return Promise.resolve(axmlManifest(raw));
      return Promise.resolve(null);
    }
    return Promise.resolve(null);
  }
  function axmlStrings(x, o) {
    var count = u32(x, o + 8), flags = u32(x, o + 16), start = u32(x, o + 20), utf8 = (flags & 256) !== 0, offs = o + u16(x, o + 2), base = o + start, out = [];
    for (var i = 0; i < count; i++) {
      var p = base + u32(x, offs + i * 4);
      if (utf8) {
        var n = x[p++];
        if (n & 128) n = (n & 127) << 8 | x[p++];
        var bl = x[p++];
        if (bl & 128) bl = (bl & 127) << 8 | x[p++];
        out.push(new TextDecoder().decode(x.subarray(p, p + bl)));
      } else {
        var m = u16(x, p);
        p += 2;
        if (m & 32768) {
          m = (m & 32767) << 16 | u16(x, p);
          p += 2;
        }
        var str = "";
        for (var k = 0; k < m; k++) str += String.fromCharCode(u16(x, p + k * 2));
        out.push(str);
      }
    }
    return out;
  }
  function axmlManifest(x) {
    if (!x || x.length < 8 || u16(x, 0) !== 3) return null;
    var strings = [], resIds = [], o = u16(x, 2);
    while (o + 8 <= x.length) {
      var type = u16(x, o), hsize = u16(x, o + 2), size = u32(x, o + 4);
      if (size < 8 || o + size > x.length) return null;
      if (type === 1) strings = axmlStrings(x, o);
      else if (type === 384) {
        for (var i = o + hsize; i + 4 <= o + size; i += 4) resIds.push(u32(x, i));
      } else if (type === 258) {
        if (strings[u32(x, o + 20)] !== "manifest") return null;
        var attrStart = u16(x, o + 24), attrSize = u16(x, o + 26), count = u16(x, o + 28), out = { pkg: "", code: 0, name: "" };
        for (var j = 0; j < count; j++) {
          var a = o + 16 + attrStart + j * attrSize, an = u32(x, a + 4), raw = u32(x, a + 8), dtype = x[a + 15], d = u32(x, a + 16);
          var key = strings[an] || "", rid = resIds[an] || 0;
          if (key === "versionCode" || rid === 16843291) out.code = dtype === 3 ? Number(strings[d] || 0) : d;
          else if (key === "versionName" || rid === 16843292) out.name = raw !== 4294967295 ? strings[raw] || "" : String(d);
          else if (key === "package") out.pkg = raw !== 4294967295 ? strings[raw] || "" : "";
        }
        return out;
      }
      o += size;
    }
    return null;
  }
  var ICONS = { home: "M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z", video: "M17 10.5V7c0-.55-.45-1-1-1H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.55 0 1-.45 1-1v-3.5l4 4v-11l-4 4z", power: "M13 3h-2v10h2V3zm4.83 2.17l-1.42 1.42A6.92 6.92 0 0 1 19 12c0 3.87-3.13 7-7 7A6.995 6.995 0 0 1 7.58 6.58L6.17 5.17A8.932 8.932 0 0 0 3 12a9 9 0 0 0 18 0c0-2.74-1.23-5.18-3.17-6.83z", upload: "M9 16h6v-6h4l-7-7-7 7h4zm-4 2h14v2H5z", mic: "M12 14a3 3 0 0 0 3-3V5a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zm5.3-3a5.3 5.3 0 0 1-10.6 0H5a7 7 0 0 0 6 6.9V21h2v-3.1A7 7 0 0 0 19 11z", users: "M16 11c1.66 0 2.99-1.34 2.99-3S17.66 5 16 5c-1.66 0-3 1.34-3 3s1.34 3 3 3zm-8 0c1.66 0 2.99-1.34 2.99-3S9.66 5 8 5C6.34 5 5 6.34 5 8s1.34 3 3 3zm0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5c0-2.33-4.67-3.5-7-3.5zm8 0c-.29 0-.62.02-.97.05 1.16.84 1.97 1.97 1.97 3.45V19h6v-2.5c0-2.33-4.67-3.5-7-3.5z", bell: "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z", ads: "M18 11v2h4v-2h-4zm-2 6.61c.96.71 2.21 1.65 3.2 2.39.4-.53.8-1.07 1.2-1.6-.99-.74-2.24-1.68-3.2-2.4-.4.54-.8 1.08-1.2 1.61zM20.4 5.6c-.4-.53-.8-1.07-1.2-1.6-.99.74-2.24 1.68-3.2 2.4.4.53.8 1.07 1.2 1.6.96-.72 2.21-1.65 3.2-2.4zM4 9c-1.1 0-2 .9-2 2v2c0 1.1.9 2 2 2h1v4h2v-4h1l5 3V6L8 9H4zm11.5 3c0-1.33-.58-2.53-1.5-3.35v6.69c.92-.81 1.5-2.01 1.5-3.34z", pulse: "M3.5 18.49l6-6.01 4 4L22 6.92l-1.41-1.41-7.09 7.97-4-4L2 16.99z", flag: "M14.4 6L14 4H5v17h2v-7h5.6l.4 2h7V6z", doc: "M14 2H6c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V8l-6-6zm2 16H8v-2h8v2zm0-4H8v-2h8v2zm-3-5V3.5L18.5 9H13z", shield: "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4zm7 10c0 4.52-2.98 8.69-7 9.93-4.02-1.24-7-5.41-7-9.93V6.3l7-3.11 7 3.11V11z", back: "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z", refresh: "M17.65 6.35A7.958 7.958 0 0 0 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08A5.99 5.99 0 0 1 12 18c-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z", trash: "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z", block: "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM4 12c0-4.42 3.58-8 8-8 1.85 0 3.55.63 4.9 1.69L5.69 16.9A7.902 7.902 0 0 1 4 12zm8 8c-1.85 0-3.55-.63-4.9-1.69L18.31 7.1A7.902 7.902 0 0 1 20 12c0 4.42-3.58 8-8 8z", photo: "M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z", send: "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z", edit: "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a.996.996 0 0 0 0-1.41l-2.34-2.34a.996.996 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z", logout: "M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z", close: "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z", info: "M11 7h2v2h-2zm0 4h2v6h-2zm1-9C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z", chat: "M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 9h12v2H6V9zm8 5H6v-2h8v2zm4-6H6V6h12v2z", copy: "M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z" };
  function icon(name) {
    var ns = "http://www.w3.org/2000/svg";
    var s = document.createElementNS(ns, "svg");
    s.setAttribute("viewBox", "0 0 24 24");
    s.setAttribute("width", "20");
    s.setAttribute("height", "20");
    s.setAttribute("aria-hidden", "true");
    var p = document.createElementNS(ns, "path");
    p.setAttribute("fill", "currentColor");
    p.setAttribute("d", ICONS[name] || "");
    s.appendChild(p);
    return s;
  }
  function svgEl(tag, attrs) {
    var e = document.createElementNS("http://www.w3.org/2000/svg", tag);
    Object.keys(attrs || {}).forEach(function(k) {
      e.setAttribute(k, String(attrs[k]));
    });
    return e;
  }
  var NUM = new Intl.NumberFormat("en-US");
  function num(n) {
    return n == null || isNaN(n) ? "—" : NUM.format(Math.round(n));
  }
  function pct(n, d) {
    return d > 0 ? (Math.round(n / d * 1e3) / 10).toFixed(1) + "%" : "—";
  }
  function fmtDate(ms) {
    if (!ms) return "—";
    try {
      return new Intl.DateTimeFormat("ar-u-nu-latn", { year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" }).format(new Date(ms));
    } catch (e) {
      return new Date(ms).toISOString();
    }
  }
  function ago(ms) {
    if (!ms) return "—";
    var s = Math.max(0, (Date.now() - ms) / 1e3);
    if (s < 60) return "الآن";
    if (s < 3600) return "قبل " + Math.floor(s / 60) + " د";
    if (s < 86400) return "قبل " + Math.floor(s / 3600) + " س";
    return "قبل " + Math.floor(s / 86400) + " يوم";
  }
  function left(ms) {
    var s = Math.max(0, (ms - Date.now()) / 1e3);
    var hh = Math.floor(s / 3600), mm = Math.floor(s % 3600 / 60);
    return hh + " س " + mm + " د";
  }
  function flag(cc) {
    cc = String(cc || "").toUpperCase();
    if (!/^[A-Z]{2}$/.test(cc) || cc === "XX") return "🏳️";
    return String.fromCodePoint(127462 + cc.charCodeAt(0) - 65, 127462 + cc.charCodeAt(1) - 65);
  }
  var regionNames = null;
  try {
    regionNames = new Intl.DisplayNames(["ar"], { type: "region" });
  } catch (e) {
  }
  function country(cc) {
    cc = String(cc || "").toUpperCase();
    if (!/^[A-Z]{2}$/.test(cc) || cc === "XX") return "غير معروفة";
    try {
      return regionNames && regionNames.of(cc) || cc;
    } catch (e) {
      return cc;
    }
  }
  function initial(name) {
    var t = String(name || "?").trim();
    return t ? Array.from(t)[0].toUpperCase() : "?";
  }
  function shortId(id) {
    id = String(id || "");
    return id.length > 16 ? id.slice(0, 8) + "…" + id.slice(-6) : id;
  }
  function toast(msg, err) {
    var t = h("div", { class: "toast" + (err ? " err" : "") }, msg);
    document.getElementById("toasts").appendChild(t);
    setTimeout(function() {
      t.remove();
    }, err ? 5200 : 3e3);
  }
  function copy(text) {
    if (navigator.clipboard) navigator.clipboard.writeText(text).then(function() {
      toast("تم النسخ");
    }, function() {
    });
  }
  function modal(build) {
    return new Promise(function(resolve) {
      var shade = h("div", { class: "modal-shade" });
      var box = h("div", { class: "modal", role: "dialog", "aria-modal": "true" });
      function close(v) {
        shade.remove();
        document.removeEventListener("keydown", onKey);
        resolve(v);
      }
      function onKey(e) {
        if (e.key === "Escape") close(null);
      }
      shade.addEventListener("click", function(e) {
        if (e.target === shade) close(null);
      });
      document.addEventListener("keydown", onKey);
      build(box, close);
      shade.appendChild(box);
      document.body.appendChild(shade);
      var f = box.querySelector("input, textarea");
      if (f) f.focus();
    });
  }
  function confirmBox(title, body, okLabel, danger) {
    return modal(function(box, close) {
      add(box, [h("h3", null, title), h("p", null, body), h("div", { class: "actions" }, h("button", { class: "btn ghost", onclick: function() {
        close(false);
      } }, "إلغاء"), h("button", { class: "btn " + (danger ? "danger" : "primary"), onclick: function() {
        close(true);
      } }, okLabel))]);
    }).then(function(v) {
      return !!v;
    });
  }
  function askText(title, body, opts) {
    opts = opts || {};
    return modal(function(box, close) {
      var input = h(opts.multi ? "textarea" : "input", { class: opts.multi ? "textarea" : "input", value: opts.value || "", placeholder: opts.placeholder || "", maxLength: opts.max || 200 });
      if (opts.password) {
        input.type = "password";
        input.setAttribute("autocomplete", "current-password");
        input.setAttribute("dir", "ltr");
      }
      if (opts.ltr) input.setAttribute("dir", "ltr");
      var hint = h("div", { class: "hint small muted" }, opts.hint || "");
      function ok() {
        var v = input.value.trim();
        if (opts.check) {
          var bad = opts.check(v);
          if (bad) {
            hint.textContent = bad;
            hint.className = "hint small bad";
            return;
          }
        }
        close(v);
      }
      input.addEventListener("keydown", function(e) {
        if (e.key === "Enter" && !opts.multi) ok();
      });
      add(box, [h("h3", null, title), body ? h("p", null, body) : null, h("div", { class: "field" }, input, hint), h("div", { class: "actions" }, h("button", { class: "btn ghost", onclick: function() {
        close(null);
      } }, "إلغاء"), h("button", { class: "btn " + (opts.danger ? "danger" : "primary"), onclick: ok }, opts.ok || "موافق"))]);
    });
  }
  function viewer(url) {
    var v = h("div", { class: "viewer", onclick: function() {
      v.remove();
    } }, h("img", { src: url, alt: "" }));
    document.body.appendChild(v);
  }
  function spinner() {
    return h("div", { class: "spin" });
  }
  var S = { token: "", exp: 0, email: "" };
  try {
    var kept = JSON.parse(sessionStorage.getItem("pk_admin") || "null");
    if (kept && kept.exp > Date.now()) S = kept;
  } catch (e) {
  }
  function saveSession() {
    try {
      sessionStorage.setItem("pk_admin", JSON.stringify(S));
    } catch (e) {
    }
  }
  function dropSession() {
    S = { token: "", exp: 0, email: "" };
    try {
      sessionStorage.removeItem("pk_admin");
    } catch (e) {
    }
    mediaCache.forEach(function(u) {
      URL.revokeObjectURL(u);
    });
    mediaCache.clear();
  }
  var ERR = { bad_login: "البريد أو كلمة المرور غير صحيحة.", rate_limited: "محاولات كثيرة. انتظر 15 دقيقة ثم حاول.", admin_not_set: "اللوحة غير مفعّلة بعد: أضف FIREBASE_API_KEY و ADMIN_EMAILS في إعدادات الـ Worker.", auth_unreachable: "تعذّر الوصول إلى Firebase. حاول بعد قليل.", origin: "هذا الموقع غير مسموح له باستخدام اللوحة (ADMIN_ORIGINS).", admin_expired: "انتهت الجلسة. سجّل الدخول من جديد.", network: "لا يوجد اتصال بالخادم.", not_found: "غير موجود.", already: "تم تنفيذه مسبقاً.", bad_link: "الرابط يجب أن يبدأ بـ https:// وبالطول المسموح.", bad_format: "تنسيق غير صالح.", bad_text: "النص غير صالح أو طويل جداً.", bad_title: "العنوان غير صالح.", bad_hours: "المدة 24 أو 48 ساعة فقط.", bad_password: "كلمة مرور اللوحة غير صحيحة. لم يُحذف شيء.", bad_media: "الصورة غير صالحة.", not_a_picture: "الملف ليس صورة JPEG صالحة.", too_big: "الصورة كبيرة جداً.", empty: "لا يوجد محتوى.", busy: "تعارض لحظي، حاول مرة أخرى.", store: "مشكلة مؤقتة في قاعدة البيانات.", server: "خطأ في الخادم.", not_apk: "الملف ليس APK.", apk_unsigned: "الـ APK غير موقّع.", apk_unofficial: "الـ APK موقّع بمفتاح غير مفتاحنا الرسمي — رُفض.", version_old: "رقم الإصدار (Version code) لازم يكون أكبر من الإصدار المنشور.", bad_apk: "ما قدرت أقرأ معلومات التطبيق من داخل الملف.", wrong_package: "هذا الملف ليس تطبيق Passkal.", version_mismatch: "رقم الإصدار ما يطابق الملف.", links_needed: "لازم رابط متجر واحد على الأقل قبل إيقاف التحميل من الموقع.", bad_link: "الرابط ليس رابط متجر رسمي (Google Play أو AppGallery).", bad_version: "رقم أو اسم الإصدار غير صالح.", no_release: "ارفع إصداراً أولاً.", no_room: "لا توجد غرفة مباشرة.", bad_cap: "الحد غير صالح.", mail_off: "إرسال البريد غير مفعّل: أضف أسرار Gmail في إعدادات الـ Worker (GMAIL_CLIENT_ID و GMAIL_CLIENT_SECRET و GMAIL_REFRESH_TOKEN).", mail_failed: "تعذّر إرسال البريد عبر Gmail. تحقق من الأسرار أو من حد الإرسال اليومي.", pay_settings: "أضف أولاً محفظة USDT TRC20 أو رقم السوبر كي في إعدادات الدفع أعلاه.", bad_wallet: "عنوان محفظة USDT TRC20 غير صحيح (يبدأ بحرف T وطوله 34).", bad_superkey: "رقم السوبر كي غير صحيح (أرقام فقط، من 8 إلى 20).", need_photo: "الطلب بلا صورة: ارفع صورة للإعلان أولاً.", already_done: "تم تنفيذه مسبقاً.", banned: "محظور.", bad_id: "المعرّف غير صحيح.", forbidden: "الرابط انتهت صلاحيته. اضغط تشغيل مرة أخرى.", feature_off: "هذه الميزة موقوفة." };
  function errText(e) {
    var c = e && e.code || "network";
    return ERR[c] || "خطأ: " + c;
  }
  function ApiErr(code) {
    this.code = code;
  }
  function headers(extra) {
    var o = { Authorization: "Bearer " + S.token };
    Object.keys(extra || {}).forEach(function(k) {
      o[k] = extra[k];
    });
    return o;
  }
  function api(path, body) {
    return fetch(API + path, { method: "POST", headers: headers({ "Content-Type": "application/json" }), body: JSON.stringify(body || {}), credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer" }).then(function(r) {
      return r.json().catch(function() {
        return null;
      }).then(function(d) {
        if (r.status === 401) {
          expired();
          throw new ApiErr("admin_expired");
        }
        if (!r.ok) throw new ApiErr(d && d.error || "http_" + r.status);
        return d || {};
      });
    }, function() {
      throw new ApiErr("network");
    });
  }
  function upload(kind, blob) {
    return fetch(API + "/v1/admin/media/upload", { method: "POST", headers: headers({ "X-Kind": kind, "Content-Type": "image/jpeg" }), body: blob, credentials: "omit" }).then(function(r) {
      return r.json().catch(function() {
        return null;
      }).then(function(d) {
        if (r.status === 401) {
          expired();
          throw new ApiErr("admin_expired");
        }
        if (!r.ok) throw new ApiErr(d && d.error || "http_" + r.status);
        return d;
      });
    }, function() {
      throw new ApiErr("network");
    });
  }
  var mediaCache = new Map();
  function media(id) {
    if (!id) return Promise.resolve(null);
    if (mediaCache.has(id)) return Promise.resolve(mediaCache.get(id));
    return fetch(API + "/v1/admin/media/" + encodeURIComponent(id), { headers: headers(), credentials: "omit" }).then(function(r) {
      if (!r.ok) throw 0;
      return r.blob();
    }).then(function(b) {
      var u = URL.createObjectURL(b);
      mediaCache.set(id, u);
      return u;
    }).catch(function() {
      return null;
    });
  }
  function expired() {
    if (!S.token) return;
    dropSession();
    toast(ERR.admin_expired, true);
    render();
  }
  function readImage(file) {
    return new Promise(function(resolve, reject) {
      if (!file || !/^image\//.test(file.type)) return reject(new ApiErr("not_a_picture"));
      if (file.size > 40 * 1024 * 1024) return reject(new ApiErr("too_big"));
      var url = URL.createObjectURL(file);
      var img = new Image();
      img.onload = function() {
        resolve(img);
        setTimeout(function() {
          URL.revokeObjectURL(url);
        }, 1e3);
      };
      img.onerror = function() {
        URL.revokeObjectURL(url);
        reject(new ApiErr("not_a_picture"));
      };
      img.src = url;
    });
  }
  function toJpeg(img, side, square, quality) {
    var w = img.naturalWidth, hgt = img.naturalHeight, sx = 0, sy = 0, sw = w, sh = hgt, cw, ch;
    if (square) {
      var m = Math.min(w, hgt);
      sx = (w - m) / 2;
      sy = (hgt - m) / 2;
      sw = sh = m;
      cw = ch = Math.min(side, m);
    } else {
      var k = Math.min(1, side / Math.max(w, hgt));
      cw = Math.max(1, Math.round(w * k));
      ch = Math.max(1, Math.round(hgt * k));
    }
    var c = document.createElement("canvas");
    c.width = cw;
    c.height = ch;
    var g = c.getContext("2d");
    g.fillStyle = "#fff";
    g.fillRect(0, 0, cw, ch);
    g.drawImage(img, sx, sy, sw, sh, 0, 0, cw, ch);
    return new Promise(function(resolve) {
      c.toBlob(function(b) {
        resolve({ blob: b, w: cw, h: ch, url: URL.createObjectURL(b) });
      }, "image/jpeg", quality || 0.86);
    });
  }
  function thumb(img) {
    var k = 40 / Math.max(img.naturalWidth, img.naturalHeight);
    var c = document.createElement("canvas");
    c.width = Math.max(1, Math.round(img.naturalWidth * k));
    c.height = Math.max(1, Math.round(img.naturalHeight * k));
    c.getContext("2d").drawImage(img, 0, 0, c.width, c.height);
    var b64 = c.toDataURL("image/jpeg", 0.45).split(",")[1] || "";
    return b64.length <= 3800 ? b64 : "";
  }
  function pickFile(accept) {
    return new Promise(function(resolve) {
      var i = h("input", { type: "file" });
      i.accept = accept || "image/*";
      i.addEventListener("change", function() {
        resolve(i.files && i.files[0]);
      });
      i.click();
    });
  }
  function linkOk(u) {
    if (typeof u !== "string" || u.length > LINK_MAX || !/^https:\/\/[^\s<>"'`\\]+$/.test(u)) return false;
    try {
      var p = new URL(u);
      return p.protocol === "https:" && /\./.test(p.hostname) && !p.username && !p.password;
    } catch (e) {
      return false;
    }
  }
  function adjustEnts(oldT, newT, ents) {
    if (!ents.length || oldT === newT) return ents;
    var p = 0;
    while (p < oldT.length && p < newT.length && oldT[p] === newT[p]) p++;
    var s = 0;
    while (s < oldT.length - p && s < newT.length - p && oldT[oldT.length - 1 - s] === newT[newT.length - 1 - s]) s++;
    var oldEnd = oldT.length - s, newEnd = newT.length - s, delta = newT.length - oldT.length;
    function map(i, isEnd) {
      return i <= p ? i : i >= oldEnd ? i + delta : isEnd ? newEnd : p;
    }
    return ents.map(function(e) {
      var a = map(e.o, false), b = map(e.o + e.n, true);
      return b > a ? { t: e.t, o: a, n: b - a, u: e.u } : null;
    }).filter(Boolean);
  }
  function linkClick(url) {
    return function(ev) {
      ev.preventDefault();
      confirmBox("فتح رابط", url, "فتح", false).then(function(ok) {
        if (ok) window.open(url, "_blank", "noopener,noreferrer");
      });
    };
  }
  function formatted(text, ents) {
    text = String(text || "");
    var list = (Array.isArray(ents) ? ents : []).filter(function(e) {
      return e.o >= 0 && e.n > 0 && e.o + e.n <= text.length;
    });
    var cuts = [0, text.length];
    list.forEach(function(e) {
      cuts.push(e.o, e.o + e.n);
    });
    cuts = cuts.filter(function(v, i2, a2) {
      return a2.indexOf(v) === i2;
    }).sort(function(a2, b2) {
      return a2 - b2;
    });
    var frag = document.createDocumentFragment();
    for (var i = 0; i < cuts.length - 1; i++) {
      var a = cuts[i], b = cuts[i + 1];
      if (b <= a) continue;
      var on = list.filter(function(e) {
        return e.o <= a && e.o + e.n >= b;
      });
      var node = document.createTextNode(text.slice(a, b));
      if (on.some(function(e) {
        return e.t === "b";
      })) node = h("strong", null, node);
      if (on.some(function(e) {
        return e.t === "s";
      })) node = h("span", { class: "spoiler", title: "اضغط للإظهار", onclick: function() {
        this.classList.add("shown");
      } }, node);
      var l = on.filter(function(e) {
        return e.t === "l";
      })[0];
      if (l && linkOk(l.u)) node = h("a", { class: "link-ent", href: l.u, title: l.u, rel: "noopener noreferrer", onclick: linkClick(l.u) }, node);
      frag.appendChild(node);
    }
    return frag;
  }
  var REASONS = { acc_fake: "حساب مزيف أو انتحال شخصية", acc_abuse: "إساءة أو مضايقة", acc_threat: "تهديد أو تخويف", acc_harass: "تحرش", acc_doxx: "نشر معلومات شخصية دون إذن", acc_spam: "رسائل مزعجة", acc_fraud: "احتيال أو نصب", acc_inapp: "محتوى غير لائق", acc_unethical: "سلوك غير أخلاقي", con_violating: "محتوى مخالف", con_media: "صور أو فيديوهات مسيئة", con_violence: "عنف", con_hate: "كراهية أو عنصرية", con_fake: "أخبار كاذبة", con_ads: "إعلانات مزعجة", con_stolen: "محتوى مسروق", con_illegal: "مخالف للقوانين", msg_threat: "رسائل تهديد", msg_harass: "رسائل تحرش", msg_links: "روابط مشبوهة", msg_scam: "رسائل احتيالية", msg_flood: "إزعاج وتكرار", msg_info: "طلب معلومات شخصية أو مالية", oth_terms: "مخالفة الشروط", oth_suspicious: "نشاط مشبوه", oth_misuse: "استغلال التطبيق", oth_privacy: "مشكلة خصوصية", oth_other: "سبب آخر" };
  var SEV = { 5: "خطير جداً", 4: "خطير", 3: "متوسط", 2: "منخفض", 1: "بسيط" };
  var LEVELS = { crash: "انهيار", anr: "تجمّد الشاشة", error: "خطأ", caught: "خطأ مُعالَج", net: "فشل اتصال", warn: "تحذير" };
  var LEVEL_CHIP = { crash: "red", anr: "red", error: "amber", caught: "", net: "accent", warn: "" };
  var SEVERITY = { critical: ["خطير جداً", "red"], high: ["عالي", "amber"], medium: ["متوسط", "accent"], low: ["بسيط", ""] };
  var SEV_RANK = { critical: 0, high: 1, medium: 2, low: 3 };
  var STATUS = { open: ["مفتوح", "amber"], regressed: ["عاد من جديد", "red"], resolved: ["محلول", "green"], muted: ["مكتوم", ""] };
  var ACTIONS = { login: "دخول", login_failed: "محاولة دخول فاشلة", logout: "خروج من كل الأجهزة", ban: "حظر حساب", unban: "فك حظر", unblock_device: "رفع حظر الجهاز", delete_post: "حذف منشور", delete_channel: "حذف قناة", official_save: "تعديل قناة Passkal", official_post: "منشور في قناة Passkal", official_edit: "تعديل منشور Passkal", ad_create: "نشر إعلان", ad_stop: "إيقاف إعلان", privacy_save: "تعديل سياسة الخصوصية", terms_save: "تعديل شروط الاستخدام", purge_now: "إزالة فورية", reports_close: "إغلاق بلاغات", error_resolved: "خطأ: محلول", error_muted: "خطأ: كتم", error_open: "خطأ: إعادة فتح" };
  var DETAILS = { password: "كلمة مرور خاطئة", not_admin: "بريد ليس من الإدارة", mismatch: "حساب غير مطابق", restored: "رجع كل شيء" };
  var USER_STATUS = { active: ["نشط", "green"], banned: ["محظور (مهلة 3 أيام)", "red"], purging: ["قيد الحذف النهائي", "red"], deleted: ["حذف حسابه", ""], purged: ["محذوف نهائياً", "red"] };
  var BAN_STATUS = { pending: ["محظور — خلال المهلة", "red"], final: ["حذف نهائي", "red"], lifted: ["فُكّ الحظر", "green"], unblocked: ["رُفع حظر الجهاز", "amber"], purging: ["قيد الحذف", "red"] };
  function chip(text, color) {
    return h("span", { class: "chip " + (color || "") }, text);
  }
  var NAV = [["home", "الرئيسية", "home"], ["users", "المستخدمين", "users"], ["active", "النشطين", "pulse"], ["official", "الإشعارات", "bell"], ["ads", "الإعلانات", "ads"], ["adaccounts", "الحسابات الإعلانية", "users"], ["verify", "التوثيق", "shield"], ["verreqs", "طلبات التوثيق", "video"], ["feedback", "الملاحظات", "chat"], ["thanks", "قائمة الشكر", "shield"], ["adreports", "بلاغات الإعلانات", "flag"], ["system", "الأخطاء واستقرار النظام", "pulse"], ["reports", "البلاغات", "flag"], ["purge", "إزالة فورية", "trash"], ["app", "رفع التطبيق", "upload"], ["features", "إيقاف الميزات", "power"], ["rooms", "الغرف الصوتية", "mic"], ["privacy", "سياسة الخصوصية", "shield"], ["terms", "شروط الاستخدام", "doc"]];
  var counts = { reports: 0, bans: 0 };
  var UP = null;
  function upPill() {
    var p = document.getElementById("up-pill");
    if (!UP) {
      if (p) p.remove();
      return;
    }
    if (!p) {
      p = h("div", { id: "up-pill", onclick: function() {
        go("#/app");
      } });
      p.style.cssText = "position:fixed;bottom:18px;left:18px;z-index:9999;padding:10px 16px;border-radius:22px;background:#1f6feb;color:#fff;font-weight:600;cursor:pointer;box-shadow:0 6px 20px rgba(0,0,0,.35)";
      document.body.appendChild(p);
    }
    p.textContent = "جارٍ رفع التطبيق " + UP.name + " · " + UP.pct + "%";
    p.style.display = route().name === "app" ? "none" : "";
  }
  window.addEventListener("beforeunload", function(e) {
    if (UP) {
      e.preventDefault();
      e.returnValue = "";
    }
  });
  var timers = [];
  function every(ms, fn) {
    timers.push(setInterval(fn, ms));
  }
  function stopTimers() {
    timers.forEach(clearInterval);
    timers = [];
  }
  function route() {
    var parts = (location.hash || "#/home").slice(2).split("/");
    return { name: parts[0] || "home", arg: decodeURIComponent(parts[1] || "") };
  }
  function go(hash) {
    if (location.hash === hash) render();
    else location.hash = hash;
  }
  window.addEventListener("hashchange", function() {
    render();
  });
  function render() {
    stopTimers();
    clear(root);
    if (!S.token || S.exp <= Date.now()) {
      if (S.token) dropSession();
      return viewLogin();
    }
    var r = route();
    var main = h("main", { class: "main" });
    var side = h("nav", { class: "side" }, h("div", { class: "side-brand" }, h("span", { class: "logo" }, h("img", { src: "/assets/mark-light.svg", alt: "" })), "Passkal"));
    var section = { user: "users", channel: "users", bans: "users", chlog: "users" }[r.name] || r.name;
    NAV.forEach(function(n) {
      var item = h("a", { class: "nav" + (section === n[0] ? " on" : ""), onclick: function() {
        go("#/" + n[0]);
      } }, icon(n[2]), h("span", null, n[1]));
      if (n[0] === "reports" && counts.reports) item.appendChild(h("span", { class: "count" }, counts.reports));
      side.appendChild(item);
    });
    var mins = Math.max(0, Math.round((S.exp - Date.now()) / 6e4));
    side.appendChild(h("div", { class: "side-foot" }, h("span", { class: "ltr" }, S.email), h("span", null, "الجلسة تنتهي بعد " + mins + " دقيقة"), h("button", { class: "btn sm", onclick: logoutAll }, icon("logout"), "خروج")));
    root.appendChild(h("div", { class: "app" }, side, main));
    var views = { active: viewActive, purge: viewPurge, home: viewHome, users: viewUsers, bans: viewBans, chlog: viewChannelsLog, user: viewUser, channel: viewChannel, official: viewOfficial, ads: viewAds, adaccounts: viewAdAccounts, verify: viewVerify, verreqs: viewVerreqs, feedback: viewFeedback, thanks: viewThanks, features: viewFeatures, adreports: viewAdReports, system: viewSystem, reports: viewReports, app: viewApp, rooms: viewRooms, privacy: viewPrivacy, terms: viewTerms };
    (views[r.name] || viewHome)(main, r.arg);
    upPill();
    every(3e4, function() {
      if (S.exp <= Date.now()) expired();
    });
  }
  function head(main, title, sub, extra) {
    main.appendChild(h("div", { class: "head" }, h("div", { class: "grow" }, h("h1", null, title), sub ? h("div", { class: "sub" }, sub) : null), extra || null));
  }
  function failBox(e, retry) {
    return h("div", { class: "card empty" }, h("p", null, errText(e)), retry ? h("button", { class: "btn", onclick: retry }, icon("refresh"), "إعادة المحاولة") : null);
  }
  function logoutAll() {
    confirmBox("تسجيل الخروج", "سيتم إنهاء جلسات لوحة الإدارة على كل الأجهزة.", "خروج", false).then(function(ok) {
      if (!ok) return;
      api("/v1/admin/logout").catch(function() {
      }).then(function() {
        dropSession();
        render();
      });
    });
  }
  function viewLogin() {
    var email = h("input", { class: "input", type: "email", placeholder: "البريد الإلكتروني", autocomplete: "username", dir: "ltr" });
    var pass = h("input", { class: "input", type: "password", placeholder: "كلمة المرور", autocomplete: "current-password", dir: "ltr" });
    var msg = h("div", { class: "hint small bad" });
    var btn = h("button", { class: "btn primary", type: "submit" }, "تسجيل الدخول");
    var form = h("form", { class: "col" }, email, pass, msg, btn);
    form.addEventListener("submit", function(ev) {
      ev.preventDefault();
      msg.textContent = "";
      btn.disabled = true;
      fetch(API + "/v1/admin/login", { method: "POST", headers: { "Content-Type": "application/json" }, credentials: "omit", cache: "no-store", body: JSON.stringify({ email: email.value.trim(), password: pass.value }) }).then(function(r) {
        return r.json().catch(function() {
          return {};
        }).then(function(d) {
          if (!r.ok) throw new ApiErr(d.error || "http_" + r.status);
          S = { token: d.token, exp: Date.now() + (d.ttl || 1800) * 1e3 - 15e3, email: d.email };
          saveSession();
          pass.value = "";
          go(location.hash && location.hash.length > 2 ? location.hash : "#/home");
        });
      }, function() {
        throw new ApiErr("network");
      }).catch(function(e) {
        msg.textContent = errText(e);
        btn.disabled = false;
      });
    });
    root.appendChild(h("div", { class: "login" }, h("div", { class: "login-card" }, h("div", { class: "login-logo" }, h("img", { src: "/assets/mark-light.svg", alt: "" })), h("h1", null, "لوحة إدارة Passkal"), h("p", null, "سجّل الدخول بحساب الإدارة."), form)));
    email.focus();
  }
  function viewHome(main) {
    head(main, "الرئيسية", "نظرة سريعة على المنصة");
    var body = h("div", null, spinner());
    main.appendChild(body);
    api("/v1/admin/overview").then(function(d) {
      counts.reports = d.reports_new || 0;
      clear(body);
      var cards = [["المستخدمون", d.users, "#/users"], ["القنوات (مع المحذوفة)", d.channels, "#/users"], ["محظورون خلال المهلة", d.bans_pending, "#/bans"], ["بلاغات جديدة", d.reports_new, "#/reports"], ["أنواع الأخطاء", d.error_groups, "#/system"]];
      body.appendChild(h("div", { class: "kpis" }, cards.map(function(c) {
        return h("div", { class: "kpi click", onclick: function() {
          go(c[2]);
        } }, h("div", { class: "label" }, c[0]), h("div", { class: "value" }, num(c[1])));
      })));
      body.appendChild(h("div", { class: "card" }, h("h2", null, "آخر إجراءات الإدارة"), logList(d.log)));
      var nav = document.querySelector(".nav:nth-child(" + (NAV.findIndex(function(n) {
        return n[0] === "reports";
      }) + 2) + ")");
      if (nav && counts.reports && !nav.querySelector(".count")) nav.appendChild(h("span", { class: "count" }, counts.reports));
    }).catch(function(e) {
      clear(body).appendChild(failBox(e, function() {
        render();
      }));
    });
  }
  function logList(log) {
    if (!log || !log.length) return h("div", { class: "empty" }, "لا يوجد شيء بعد.");
    return h("div", { class: "scroll-x" }, h("table", { class: "tbl" }, h("thead", null, h("tr", null, h("th", null, "الوقت"), h("th", null, "الإجراء"), h("th", null, "على"), h("th", null, "تفاصيل"), h("th", null, "IP"))), h("tbody", null, log.map(function(l) {
      return h("tr", null, h("td", { class: "small muted" }, fmtDate(l.at)), h("td", null, ACTIONS[l.action] || l.action), h("td", { class: "mono" }, shortId(l.target)), h("td", { class: "small" }, DETAILS[l.detail] || l.detail || ""), h("td", { class: "mono small" }, l.ip || ""));
    }))));
  }
  function usersTabs(on) {
    return h("div", { class: "seg" }, h("button", { class: on === "users" ? "on" : "", onclick: function() {
      go("#/users");
    } }, "المستخدمون"), h("button", { class: on === "bans" ? "on" : "", onclick: function() {
      go("#/bans");
    } }, "المحظورون"), h("button", { class: on === "chlog" ? "on" : "", onclick: function() {
      go("#/chlog");
    } }, "القنوات المنشأة"));
  }
  function viewChannelsLog(main) {
    head(main, "القنوات المنشأة", "تُحفظ هنا كل قناة تُنشأ (حتى لو حُذفت لاحقاً). الأحدث أولاً، آخر 100.", usersTabs("chlog"));
    var list = h("div", { class: "card" }, spinner());
    main.appendChild(list);
    var ST = { live: ["موجودة", "green"], deleted: ["محذوفة", ""], violation: ["محذوفة لمخالفة", "red"], gone: ["غير موجودة", ""] };
    api("/v1/admin/channels/log", {}).then(function(d) {
      clear(list);
      var rows = d.channels || [];
      if (!rows.length) return list.appendChild(h("div", { class: "empty" }, "لا توجد قنوات بعد."));
      list.appendChild(h("div", { class: "scroll-x" }, h("table", { class: "tbl" }, h("thead", null, h("tr", null, ["الاسم", "النوع", "المعرّف", "ID صاحبها", "المشتركون", "الإنشاء", "الحالة"].map(function(t) {
        return h("th", null, t);
      }))), h("tbody", null, rows.map(function(c) {
        var st = ST[c.state] || [c.state, ""];
        return h("tr", { class: "click", onclick: function() {
          go("#/channel/" + c.id);
        } }, h("td", null, h("b", null, c.title || "—")), h("td", null, c.is_public ? chip("عامة", "") : chip("خاصة", "")), h("td", { class: "ltr small" }, c.username ? "@" + c.username : "—"), h("td", { class: "mono" }, c.owner_pid || "—"), h("td", null, num(c.subscribers)), h("td", { class: "small muted" }, fmtDate(c.created_at)), h("td", null, chip(st[0], st[1])));
      })))));
    }).catch(function(e) {
      clear(list).appendChild(failBox(e, function() {
        clear(main);
        viewChannelsLog(main);
      }));
    });
  }
  function viewUsers(main) {
    head(main, "المستخدمين", "الاسم، الدولة، الهاتف، الـ IP وايدي الهاتف وتاريخ الانضمام", usersTabs("users"));
    var q = h("input", { class: "input", placeholder: "ابحث: ID البروفايل (12 رقم)، بداية الاسم، @اسم_قناة، أو ايدي الحساب (20 حرفاً)" });
    var list = h("div", { class: "card" }, spinner());
    var more = h("button", { class: "btn hidden" }, "عرض المزيد");
    main.appendChild(h("div", { class: "card" }, q));
    main.appendChild(list);
    main.appendChild(h("div", { class: "row" }, more));
    var next = "", rows = [], timer = 0, token = 0;
    function load(reset) {
      var my = ++token;
      if (reset) {
        rows = [];
        next = "";
        clear(list).appendChild(spinner());
      }
      var body = q.value.trim() ? { q: q.value.trim() } : next ? { after: Number(next) } : {};
      api("/v1/admin/users", body).then(function(d) {
        if (my !== token) return;
        rows = rows.concat(d.users || []);
        next = d.next || "";
        more.classList.toggle("hidden", !next || !!q.value.trim());
        draw();
      }).catch(function(e) {
        if (my === token) clear(list).appendChild(failBox(e, function() {
          load(true);
        }));
      });
    }
    function draw() {
      clear(list);
      if (!rows.length) return list.appendChild(h("div", { class: "empty" }, "لا يوجد مستخدمون."));
      list.appendChild(h("div", { class: "scroll-x" }, h("table", { class: "tbl" }, h("thead", null, h("tr", null, ["", "الاسم", "ID", "الدولة", "نوع الهاتف", "IP", "ايدي الهاتف", "الانضمام", "القنوات", "الحالة"].map(function(t) {
        return h("th", null, t);
      }))), h("tbody", null, rows.map(function(u) {
        var st = USER_STATUS[u.status] || [u.status, ""];
        return h("tr", { class: "click", onclick: function() {
          go("#/user/" + u.uid);
        } }, h("td", null, avatarOf(u.name, u.photo)), h("td", null, h("b", null, u.name || "—")), h("td", { class: "mono" }, u.pid || "—"), h("td", null, flag(u.country) + " " + country(u.country)), h("td", { class: "ltr small" }, u.device || "—"), h("td", { class: "mono" }, u.ip || "—"), h("td", { class: "mono", title: u.device_id }, shortId(u.device_id) || "—"), h("td", { class: "small muted" }, fmtDate(u.joined)), h("td", null, num(u.channels)), h("td", null, chip(st[0], st[1])));
      })))));
    }
    q.addEventListener("input", function() {
      clearTimeout(timer);
      timer = setTimeout(function() {
        load(true);
      }, 350);
    });
    more.addEventListener("click", function() {
      load(false);
    });
    load(true);
  }
  function avatarOf(name, photo, big) {
    var a = h("span", { class: "avatar" + (big ? " lg" : "") }, initial(name));
    if (photo) media(photo).then(function(u) {
      if (u) {
        clear(a).appendChild(h("img", { src: u, alt: "" }));
      }
    });
    return a;
  }
  function viewBans(main) {
    head(main, "المحظورون", "خلال 3 أيام يمكن فك الحظر وترجع كل الأشياء؛ بعدها يُحذف كل شيء نهائياً", usersTabs("bans"));
    var box = h("div", { class: "card" }, spinner());
    main.appendChild(box);
    function load() {
      api("/v1/admin/bans").then(function(d) {
        clear(box);
        var list = d.bans || [];
        if (!list.length) return box.appendChild(h("div", { class: "empty" }, "لا يوجد محظورون."));
        box.appendChild(h("div", { class: "scroll-x" }, h("table", { class: "tbl" }, h("thead", null, h("tr", null, ["الاسم", "الحالة", "السبب", "تاريخ الحظر", "الحذف النهائي", "محظور معه", ""].map(function(t) {
          return h("th", null, t);
        }))), h("tbody", null, list.map(function(b) {
          var st = BAN_STATUS[b.status] || [b.status, ""];
          var when = b.status === "pending" ? "بعد " + left(b.purge_at) : b.status === "final" ? fmtDate(b.purged_at) : "—";
          var act = b.status === "pending" ? h("button", { class: "btn sm accent", onclick: function(e) {
            e.stopPropagation();
            unban(b, load);
          } }, "فك الحظر") : b.status === "final" ? h("button", { class: "btn sm", onclick: function(e) {
            e.stopPropagation();
            unban(b, load);
          } }, "رفع حظر الجهاز") : null;
          return h("tr", { class: "click", onclick: function() {
            go("#/user/" + b.uid);
          } }, h("td", null, h("b", null, b.name || "—"), h("div", { class: "mono small muted" }, b.uid)), h("td", null, chip(st[0], st[1])), h("td", { class: "small" }, b.reason || "—"), h("td", { class: "small muted" }, fmtDate(b.banned_at)), h("td", { class: "small" }, when), h("td", { class: "small muted" }, b.devices + " هاتف · " + b.ip_model + " شبكة+موديل · " + b.channels + " قناة"), h("td", null, act));
        })))));
      }).catch(function(e) {
        clear(box).appendChild(failBox(e, load));
      });
    }
    load();
  }
  function unban(b, after) {
    var pending = b.status === "pending";
    confirmBox(pending ? "فك الحظر" : "رفع حظر الجهاز", pending ? "سيرجع الحساب وقنواته ومنشوراته وأسماؤها كما كانت، ويُرفع حظر الهاتف والشبكة." : "الحساب حُذف نهائياً ولا يمكن إرجاعه. هذا فقط يسمح لهذا الهاتف بإنشاء حساب جديد فارغ (استخدمه عند الخطأ فقط).", pending ? "فك الحظر" : "رفع حظر الجهاز", false).then(function(ok) {
      if (!ok) return;
      api("/v1/admin/unban", { uid: b.uid }).then(function() {
        toast(pending ? "تم فك الحظر وإرجاع كل شيء" : "رُفع حظر الجهاز");
        after();
      }).catch(function(e) {
        toast(errText(e), true);
      });
    });
  }
  function viewUser(main, uid) {
    var top = h("div", { class: "head" }, h("button", { class: "icon-btn", onclick: function() {
      history.length > 1 ? history.back() : go("#/users");
    } }, icon("back")), h("h1", { class: "grow" }, "مستخدم"));
    main.appendChild(top);
    var body = h("div", null, spinner());
    main.appendChild(body);
    function load() {
      api("/v1/admin/user", { uid }).then(function(d) {
        clear(body);
        var u = d.user, ban = d.ban;
        var st = USER_STATUS[u.status] || [u.status, ""];
        var actions = h("div", { class: "wrap-row" });
        if (u.status === "active") actions.appendChild(h("button", { class: "btn danger", onclick: function() {
          banUser(u, load);
        } }, icon("block"), "حظر الحساب"));
        if (u.status !== "purged") actions.appendChild(h("button", { class: "btn ghost red", onclick: function() {
          purgeUser(u, function() {
            go("#/users");
          });
        } }, icon("trash"), "إزالة فورية"));
        if (ban && (ban.status === "pending" || ban.status === "final")) actions.appendChild(h("button", { class: "btn " + (ban.status === "pending" ? "accent" : ""), onclick: function() {
          unban(Object.assign({}, ban, { uid: ban.uid || uid }), load);
        } }, ban.status === "pending" ? "فك الحظر" : "رفع حظر الجهاز"));
        body.appendChild(h("div", { class: "card" }, h("div", { class: "row" }, avatarOf(u.name, u.photo, true), h("div", { class: "grow" }, h("h1", { class: "ellipsis" }, u.name || "—"), h("div", { class: "wrap-row" }, chip(st[0], st[1]), ban && ban.status === "pending" ? chip("يُحذف نهائياً بعد " + left(ban.purge_at), "red") : null)), actions)));
        var kv = h("dl", { class: "kv" });
        function row(k, v, mono, copyable) {
          kv.appendChild(h("dt", null, k));
          kv.appendChild(h("dd", { class: mono ? "mono" : "" }, v == null || v === "" ? "—" : v, copyable && v ? h("button", { class: "icon-btn", title: "نسخ", onclick: function() {
            copy(String(v));
          } }, icon("copy")) : null));
        }
        row("ID البروفايل", u.pid, true, true);
        row("ايدي الحساب", u.uid, true, true);
        row("الدولة", flag(u.country) + " " + country(u.country) + (d.country_first && d.country_first !== u.country ? " (سجّل من " + country(d.country_first) + ")" : ""));
        row("آخر IP", u.ip, true, true);
        row("أول IP", d.ip_first, true);
        row("نوع الهاتف", u.device);
        row("ايدي الهاتف (هاش)", u.device_id, true, true);
        row("عدد الهواتف المستخدمة", num(u.devices));
        row("تاريخ الانضمام", fmtDate(u.joined));
        row("آخر دخول", fmtDate(u.last_login));
        row("عدد القنوات", num(u.channels));
        if (ban) {
          row("سبب الحظر", ban.reason);
          row("حُظر بواسطة", ban.by);
          row("المحظور معه", ban.devices + " هاتف، " + ban.ip_model + " (شبكة + موديل)، المفتاح");
        }
        body.appendChild(h("div", { class: "card" }, h("h2", null, "المعلومات"), kv));
        if (d.devices && d.devices.length) {
          body.appendChild(h("div", { class: "card" }, h("h2", null, "الهواتف"), h("div", { class: "scroll-x" }, h("table", { class: "tbl" }, h("thead", null, h("tr", null, ["ايدي الهاتف", "النوع", "آخر IP", "آخر ظهور", "حسابات أُنشئت منه"].map(function(t) {
            return h("th", null, t);
          }))), h("tbody", null, d.devices.map(function(x) {
            return h("tr", null, h("td", { class: "mono", title: x.id }, shortId(x.id)), h("td", { class: "ltr" }, x.name || "—"), h("td", { class: "mono" }, x.ip || "—"), h("td", { class: "small muted" }, fmtDate(x.last_seen)), h("td", null, num(x.accounts)));
          }))))));
        }
        var ch = h("div", { class: "list" });
        (d.channels || []).forEach(function(c) {
          ch.appendChild(channelItem(c));
        });
        body.appendChild(h("div", { class: "card" }, h("h2", null, "قنواته (" + (d.channels || []).length + ")"), (d.channels || []).length ? ch : h("div", { class: "empty" }, "لا توجد قنوات.")));
      }).catch(function(e) {
        clear(body).appendChild(failBox(e, load));
      });
    }
    load();
  }
  function purgeUser(u, after) {
    askText("إزالة فورية: " + (u.name || u.uid), "يُحذف الآن وبدون حظر: الحساب، مفتاحه، قنواته (تظهر للناس «قناة محذوفة»)، منشوراتها وصورها، اشتراكاته وجلساته، وأي حظر سابق عليه.\nمكانه على الهاتف يتحرر، فيقدر يسوي حساب جديد كأنه أول مرة.\nلا يمكن التراجع. أدخل كلمة مرور اللوحة للتأكيد:", { password: true, placeholder: "كلمة مرور اللوحة", ok: "إزالة نهائية", danger: true, max: 200 }).then(function(pw) {
      if (!pw) return;
      api("/v1/admin/purge", { uid: u.uid, password: pw }).then(function(d) {
        toast("أُزيل الحساب وكل ما يخصه (" + d.channels + " قناة).");
        after();
      }).catch(function(e) {
        toast(errText(e), true);
      });
    });
  }
  function span(ms) {
    var d = Math.floor(Math.abs(ms) / 864e5);
    function weeks(w2) {
      return w2 === 1 ? "أسبوع" : w2 === 2 ? "أسبوعين" : w2 + " أسابيع";
    }
    if (d < 1) {
      var hh = Math.floor(Math.abs(ms) / 36e5);
      return hh < 1 ? "أقل من ساعة" : hh === 1 ? "ساعة" : hh === 2 ? "ساعتين" : hh + (hh <= 10 ? " ساعات" : " ساعة");
    }
    if (d < 7) return d === 1 ? "يوم" : d === 2 ? "يومين" : d + " أيام";
    if (d < 30) {
      var w = Math.floor(d / 7);
      return weeks(w) + (d % 7 ? " و" + (d % 7 === 1 ? "يوم" : d % 7 === 2 ? "يومين" : d % 7 + " أيام") : "");
    }
    var mo = Math.floor(d / 30), rest = d % 30;
    var mos = mo === 1 ? "شهر" : mo === 2 ? "شهرين" : mo + (mo <= 10 ? " أشهر" : " شهر");
    return mos + (rest >= 7 ? " و" + weeks(Math.floor(rest / 7)) : rest ? " و" + (rest === 1 ? "يوم" : rest === 2 ? "يومين" : rest + " أيام") : "");
  }
  function viewActive(main) {
    var kind = "all";
    var tabs = h("div", { class: "seg" });
    head(main, "النشطين", "من يستخدم Passkal ومن غاب، ومن متى. الحساب الذي يغيب 6 أشهر يُحذف تلقائياً (القفل المنسي ما يعتبر حضور).", tabs);
    var kpis = h("div", { class: "kpis" });
    var list = h("div", { class: "card" }, spinner());
    var more = h("button", { class: "btn hidden" }, "عرض المزيد");
    main.appendChild(kpis);
    main.appendChild(list);
    main.appendChild(h("div", { class: "row" }, more));
    var next = 0, rows = [], token = 0, days = 180, activeDays = 7;
    [["all", "الكل"], ["active", "النشطين"], ["inactive", "غير النشطين"]].forEach(function(t) {
      tabs.appendChild(h("button", { class: kind === t[0] ? "on" : "", "data-k": t[0], onclick: function() {
        kind = t[0];
        load(true);
      } }, t[1]));
    });
    function drawTabs() {
      Array.prototype.forEach.call(tabs.children, function(b) {
        b.className = b.getAttribute("data-k") === kind ? "on" : "";
      });
    }
    function load(reset) {
      var my = ++token;
      drawTabs();
      if (reset) {
        rows = [];
        next = 0;
        clear(list).appendChild(spinner());
      }
      api("/v1/admin/activity", next ? { kind, after: next } : { kind }).then(function(d) {
        if (my !== token) return;
        days = d.days || 180;
        activeDays = d.active_days || 7;
        clear(kpis);
        kpis.appendChild(h("div", { class: "kpi click", onclick: function() {
          kind = "active";
          load(true);
        } }, h("div", { class: "label" }, "نشطين (آخر " + activeDays + " أيام)"), h("div", { class: "value green-text" }, num(d.active))));
        kpis.appendChild(h("div", { class: "kpi click", onclick: function() {
          kind = "inactive";
          load(true);
        } }, h("div", { class: "label" }, "غير نشطين"), h("div", { class: "value red-text" }, num(d.inactive))));
        rows = rows.concat(d.users || []);
        next = d.next || 0;
        more.classList.toggle("hidden", !next);
        draw();
      }).catch(function(e) {
        if (my === token) clear(list).appendChild(failBox(e, function() {
          load(true);
        }));
      });
    }
    function draw() {
      clear(list);
      if (!rows.length) return list.appendChild(h("div", { class: "empty" }, "لا يوجد."));
      var l = h("div", { class: "list" });
      rows.forEach(function(u) {
        var away = Date.now() - u.seen;
        var leftMs = u.delete_at - Date.now();
        var state = u.active ? chip("● نشط", "green") : chip("● غير نشط", "red");
        var when = u.active ? away < 36e5 ? "دخل قبل أقل من ساعة" : "آخر دخول قبل " + span(away) : "غائب منذ " + span(away);
        var del = leftMs <= 0 ? chip("يُحذف الآن", "red") : leftMs < 30 * 864e5 ? chip("يُحذف بعد " + span(leftMs), "red") : chip("يُحذف بعد " + span(leftMs), u.active ? "" : "amber");
        l.appendChild(h("div", { class: "item" }, avatarOf(u.name, u.photo), h("div", { class: "grow", onclick: function() {
          go("#/user/" + u.uid);
        } }, h("b", null, u.name || "—"), h("div", { class: "small " + (u.active ? "" : "red-text") }, when), h("div", { class: "small muted" }, flag(u.country) + " " + country(u.country) + " · انضم " + fmtDate(u.joined))), h("div", { class: "wrap-row" }, state, del), h("button", { class: "btn danger sm", onclick: function(ev) {
          ev.stopPropagation();
          purgeUser(u, function() {
            load(true);
          });
        } }, icon("trash"), "إزالة فورية")));
      });
      list.appendChild(l);
    }
    more.addEventListener("click", function() {
      load(false);
    });
    load(true);
  }
  function viewPurge(main) {
    head(main, "إزالة فورية", "حذف حساب وكل ما يخصه الآن بدون حظر، ليبدأ صاحبه من جديد. يطلب كلمة مرور اللوحة.");
    var q = h("input", { class: "input", placeholder: "ابحث: ID البروفايل، بداية الاسم، @اسم_قناة، أو ايدي الحساب" });
    var list = h("div", { class: "card" }, h("div", { class: "empty" }, "اكتب للبحث عن الحساب."));
    main.appendChild(h("div", { class: "card" }, q));
    main.appendChild(list);
    var timer = 0;
    function load() {
      var v = q.value.trim();
      if (!v) {
        clear(list).appendChild(h("div", { class: "empty" }, "اكتب للبحث عن الحساب."));
        return;
      }
      clear(list).appendChild(spinner());
      api("/v1/admin/users", { q: v }).then(function(d) {
        clear(list);
        var rows = (d.users || []).filter(function(u) {
          return u.status !== "purged";
        });
        if (!rows.length) return list.appendChild(h("div", { class: "empty" }, "لا يوجد."));
        var l = h("div", { class: "list" });
        rows.forEach(function(u) {
          var st = USER_STATUS[u.status] || [u.status, ""];
          l.appendChild(h("div", { class: "item" }, avatarOf(u.name, u.photo), h("div", { class: "grow" }, h("b", null, u.name || "—"), h("div", { class: "small muted" }, flag(u.country) + " " + (u.device || "—") + " · " + fmtDate(u.joined) + " · " + num(u.channels) + " قناة"), h("div", { class: "mono small muted" }, u.uid)), chip(st[0], st[1]), h("button", { class: "btn danger sm", onclick: function() {
            purgeUser(u, load);
          } }, icon("trash"), "إزالة")));
        });
        list.appendChild(l);
      }).catch(function(e) {
        clear(list).appendChild(failBox(e, load));
      });
    }
    q.addEventListener("input", function() {
      clearTimeout(timer);
      timer = setTimeout(load, 350);
    });
    q.focus();
  }
  function channelItem(c) {
    var state = c.removed === "violation" ? chip("محذوفة لمخالفة", "red") : c.removed ? chip("محذوفة", "") : c.banned ? chip("محظورة", "red") : null;
    return h("div", { class: "item", onclick: function() {
      go("#/channel/" + c.id);
    } }, avatarOf(c.title || "×", c.photo), h("div", { class: "grow" }, h("b", null, c.title || "قناة محذوفة"), h("div", { class: "small muted" }, (c.username ? "@" + c.username : c.removed ? "" : "قناة خاصة") + (c.removed ? "" : " · " + num(c.subscribers) + " مشترك · " + num(c.posts) + " منشور"))), state, c.is_public === false && !c.removed ? chip("خاصة", "") : null);
  }
  function banUser(u, after) {
    askText("حظر " + (u.name || "الحساب"), "سيُسجَّل خروجه فوراً، وتظهر قنواته للناس «محذوفة لمخالفة الشروط»، ويُحظر مفتاحه وهاتفه (وشبكته مع موديل هاتفه).\nلديك 3 أيام لفك الحظر وإرجاع كل شيء؛ بعدها تُحذف قنواته ومنشوراته وصوره وحسابه نهائياً، وتبقى أسماء قنواته محجوزة للأبد.", { placeholder: "سبب الحظر (اختياري، لا يراه المستخدم)", ok: "حظر", danger: true, max: 200 }).then(function(reason) {
      if (reason == null) return;
      api("/v1/admin/ban", { uid: u.uid, reason }).then(function(d) {
        toast("تم الحظر. الحذف النهائي بعد 3 أيام (" + d.channels + " قناة).");
        after();
      }).catch(function(e) {
        toast(errText(e), true);
      });
    });
  }
  function viewChannel(main, idStr) {
    var id = Number(idStr);
    main.appendChild(h("div", { class: "head" }, h("button", { class: "icon-btn", onclick: function() {
      history.length > 1 ? history.back() : go("#/users");
    } }, icon("back")), h("h1", { class: "grow" }, "قناة")));
    var body = h("div", null, spinner());
    main.appendChild(body);
    var posts = [], more = false;
    function load(before) {
      api("/v1/admin/channel", before ? { id, before } : { id }).then(function(d) {
        if (!before) {
          posts = [];
          clear(body);
          drawHead(d);
        }
        posts = posts.concat(d.posts || []);
        more = d.more;
        drawPosts(d.channel);
      }).catch(function(e) {
        clear(body).appendChild(failBox(e, function() {
          load();
        }));
      });
    }
    var list = h("div", { class: "posts" });
    var moreBtn = h("button", { class: "btn hidden", onclick: function() {
      load(posts[posts.length - 1].id);
    } }, "منشورات أقدم");
    function drawHead(d) {
      var c = d.channel;
      var acts = h("div", { class: "wrap-row" });
      if (!c.removed && c.id !== OFFICIAL_ID) acts.appendChild(h("button", { class: "btn danger", onclick: function() {
        deleteChannel(c);
      } }, icon("trash"), "حذف القناة"));
      if (d.owner) acts.appendChild(h("button", { class: "btn", onclick: function() {
        go("#/user/" + d.owner.uid);
      } }, "صاحب القناة: " + (d.owner.name || "")));
      var ADM_NAMES = { info: "معلومات القناة", post: "النشر", edit: "تعديل رسائل الآخرين", del: "حذف رسائل الآخرين", pin: "التثبيت", invite: "روابط الدعوة", live: "البث المباشر", ban: "الحظر", cmt: "التعليقات" };
      (d.admins || []).forEach(function(a) {
        acts.appendChild(h("button", { class: "btn", title: a.perms.map(function(k) {
          return ADM_NAMES[k] || k;
        }).join("، "), onclick: function() {
          go("#/user/" + a.uid);
        } }, "مشرف: " + (a.name || a.uid.slice(0, 8)) + " (" + a.perms.length + " صلاحيات)"));
      });
      body.appendChild(h("div", { class: "card" }, h("div", { class: "row" }, avatarOf(c.title || "×", c.photo, true), h("div", { class: "grow" }, h("h1", null, c.title || "قناة محذوفة"), h("div", { class: "muted" }, (c.username ? "passkal/" + c.username : c.is_public ? "" : "قناة خاصة") + " · " + num(c.subscribers) + " مشترك · " + num(c.posts) + " منشور · أُنشئت " + fmtDate(c.created)), c.about ? h("div", { class: "small" }, c.about) : null, h("div", { class: "wrap-row" }, c.removed === "violation" ? chip("محذوفة لمخالفة الشروط", "red") : c.removed ? chip("محذوفة", "") : c.banned ? chip("صاحبها محظور (مخفية)", "red") : chip("نشطة", "green"))), acts)));
      body.appendChild(h("div", { class: "card" }, h("h2", null, "المنشورات"), list, h("div", { class: "row" }, moreBtn)));
    }
    function drawPosts(c) {
      clear(list);
      if (!posts.length) list.appendChild(h("div", { class: "empty" }, c && c.removed ? "تم حذف محتوى هذه القناة." : "لا توجد منشورات."));
      posts.forEach(function(p) {
        list.appendChild(postRow(p, id, function() {
          posts = posts.filter(function(x) {
            return x !== p;
          });
          drawPosts(c);
        }));
      });
      moreBtn.classList.toggle("hidden", !more);
    }
    function deleteChannel(c) {
      askText("حذف القناة «" + c.title + "»", "تُحذف فوراً للجميع بدون مهلة: كل منشوراتها وصورها. المشتركون يرونها «قناة محذوفة» بلا محتوى. صاحبها لا يُحظر.", { placeholder: "السبب (اختياري)", ok: "حذف نهائي", danger: true }).then(function(reason) {
        if (reason == null) return;
        api("/v1/admin/channel/delete", { id: c.id, reason }).then(function() {
          toast("حُذفت القناة");
          load();
        }).catch(function(e) {
          toast(errText(e), true);
        });
      });
    }
    load();
  }
  function postRow(p, channel, onGone, onEdit) {
    var b = h("div", { class: "bubble" });
    if (p.media && p.media.id) {
      var img = h("img", { alt: "" });
      if (p.media.thumb) img.src = "data:image/jpeg;base64," + p.media.thumb;
      media(p.media.id).then(function(u) {
        if (u) {
          img.src = u;
          img.onclick = function() {
            viewer(u);
          };
        }
      });
      b.appendChild(img);
    }
    if (p.text) b.appendChild(h("div", { dir: "auto" }, formatted(p.text, p.ents)));
    b.appendChild(h("div", { class: "meta" }, fmtDate(p.date * 1e3), "👁 " + num(p.views), p.edited ? "معدّل" : null, h("span", { class: "mono" }, "#" + p.id)));
    var acts = h("div", { class: "col" });
    if (onEdit) acts.appendChild(h("button", { class: "icon-btn", title: "تعديل", onclick: function() {
      onEdit(p);
    } }, icon("edit")));
    acts.appendChild(h("button", { class: "icon-btn", title: "حذف المنشور", onclick: function() {
      confirmBox("حذف المنشور", "يُحذف المنشور وصورته نهائياً للجميع.", "حذف", true).then(function(ok) {
        if (!ok) return;
        api("/v1/admin/posts/delete", { channel, id: p.id }).then(function() {
          toast("حُذف المنشور");
          onGone();
        }).catch(function(e) {
          toast(errText(e), true);
        });
      });
    } }, icon("trash")));
    return h("div", { class: "post-row" }, b, acts);
  }
  function viewOfficial(main) {
    head(main, "الإشعارات — قناة Passkal", "قناة واحدة يملكها الجميع تلقائياً: اسم وصورة ووصف فقط، بلا عدد مشتركين أو مشرفين");
    var body = h("div", null, spinner());
    main.appendChild(body);
    var editing = null;
    api("/v1/admin/official/get").then(function(d) {
      clear(body);
      var c = d.channel;
      var photo = c.photo, photoUrl = null;
      var av = avatarOf(c.title, c.photo, true);
      var title = h("input", { class: "input", value: c.title || "Passkal", maxLength: 32 });
      var about = h("textarea", { class: "textarea", value: c.about || "", maxLength: 300, placeholder: "وصف القناة (يظهر في صفحة القناة)" });
      var pickBtn = h("button", { class: "btn", onclick: function() {
        pickFile().then(function(f) {
          if (!f) return;
          readImage(f).then(function(img) {
            return toJpeg(img, 640, true);
          }).then(function(j) {
            photoUrl = j.url;
            clear(av).appendChild(h("img", { src: j.url, alt: "" }));
            return upload("avatar", j.blob);
          }).then(function(u) {
            photo = u.id;
            toast("رُفعت الصورة — اضغط حفظ");
          }).catch(function(e) {
            toast(errText(e), true);
          });
        });
      } }, icon("photo"), "تغيير الصورة");
      body.appendChild(h("div", { class: "card" }, h("h2", null, "القناة"), h("div", { class: "row" }, av, h("div", { class: "col grow" }, h("div", { class: "field" }, h("label", null, "الاسم"), title), h("div", { class: "field" }, h("label", null, "الوصف"), about), h("div", { class: "wrap-row" }, pickBtn, h("button", { class: "btn primary", onclick: function() {
        api("/v1/admin/official/save", { title: title.value.trim(), about: about.value.trim(), photo: photo || "" }).then(function() {
          toast("حُفظت القناة");
        }).catch(function(e) {
          toast(errText(e), true);
        });
      } }, "حفظ"))))));
      var comp = composer({ max: 2e3, onSend: function(text, ents, pic) {
        if (editing) {
          return api("/v1/admin/official/edit", { id: editing.id, text, ents }).then(function(r) {
            Object.assign(editing, r.post);
            editing = null;
            comp.setMode(null);
            drawPosts();
            toast("عُدّل المنشور");
          });
        }
        var go2 = pic ? upload("photo", pic.blob).then(function(u) {
          return { id: u.id, thumb: pic.thumb };
        }) : Promise.resolve(null);
        return go2.then(function(m) {
          return api("/v1/admin/official/post", m ? { text, ents, media: m } : { text, ents });
        }).then(function(r) {
          posts.unshift(r.post);
          drawPosts();
          toast("نُشر لكل المستخدمين");
        });
      } });
      body.appendChild(h("div", { class: "card" }, h("h2", null, icon("send"), "رسالة جديدة لكل المستخدمين"), comp.el));
      var posts = d.posts || [];
      var list = h("div", { class: "posts" });
      function drawPosts() {
        clear(list);
        if (!posts.length) list.appendChild(h("div", { class: "empty" }, "لا توجد رسائل بعد."));
        posts.forEach(function(p) {
          list.appendChild(postRow(p, OFFICIAL_ID, function() {
            posts = posts.filter(function(x) {
              return x !== p;
            });
            drawPosts();
          }, function(pp) {
            editing = pp;
            comp.load(pp.text, pp.ents || []);
            comp.setMode("تعديل المنشور #" + pp.id);
            window.scrollTo({ top: 0, behavior: "smooth" });
          }));
        });
      }
      drawPosts();
      body.appendChild(h("div", { class: "card" }, h("h2", null, "الرسائل المنشورة"), list));
      comp.onCancel = function() {
        editing = null;
      };
    }).catch(function(e) {
      clear(body).appendChild(failBox(e, function() {
        render();
      }));
    });
  }
  function composer(opt) {
    var ents = [];
    var last = "";
    var pic = null;
    var mode = h("div", { class: "row hidden" }, h("span", { class: "chip accent grow" }, ""), h("button", { class: "btn sm ghost", onclick: function() {
      load("", []);
      setMode(null);
      if (api_.onCancel) api_.onCancel();
    } }, "إلغاء التعديل"));
    var ta = h("textarea", { class: "textarea", maxLength: opt.max, placeholder: "اكتب الرسالة… حدّد كلمات ثم اختر التنسيق", dir: "auto" });
    var counter = h("span", null, "0 / " + opt.max);
    var chips = h("div", { class: "ent-chips" });
    var preview = h("div", { class: "bubble" });
    var picBox = h("div", { class: "photo-pick" });
    var sendBtn = h("button", { class: "btn primary" }, icon("send"), "إرسال");
    function sel() {
      return [Math.min(ta.selectionStart, ta.selectionEnd), Math.max(ta.selectionStart, ta.selectionEnd)];
    }
    function setStyle(t) {
      var s = sel();
      if (s[1] <= s[0]) return toast("حدّد كلمات أولاً", true);
      if (t === "plain") {
        ents = cut(ents, s[0], s[1], null);
        return refresh();
      }
      if (t === "l") {
        return askText("إضافة رابط", "للكلمات المحددة: «" + ta.value.slice(s[0], s[1]).slice(0, 40) + "»", { value: "https://", ltr: true, max: LINK_MAX, ok: "إضافة", hint: "يبدأ بـ https:// فقط، و" + LINK_MAX + " حرفاً كحد أقصى", check: function(v) {
          return linkOk(v) ? null : "المسموح فقط روابط https:// وحتى " + LINK_MAX + " حرفاً.";
        } }).then(function(u) {
          if (!u) return;
          ents = cut(ents, s[0], s[1], "l");
          ents.push({ t: "l", o: s[0], n: s[1] - s[0], u });
          refresh();
        });
      }
      var covered = ents.some(function(e) {
        return e.t === t && e.o <= s[0] && e.o + e.n >= s[1];
      });
      if (covered) ents = cut(ents, s[0], s[1], t);
      else {
        ents = cut(ents, s[0], s[1], t);
        ents.push({ t, o: s[0], n: s[1] - s[0] });
      }
      refresh();
    }
    function cut(list, a, b, only) {
      var out = [];
      list.forEach(function(e) {
        if (only && e.t !== only || e.o + e.n <= a || e.o >= b) return out.push(e);
        if (e.o < a) out.push({ t: e.t, o: e.o, n: a - e.o, u: e.u });
        if (e.o + e.n > b) out.push({ t: e.t, o: b, n: e.o + e.n - b, u: e.u });
      });
      return out;
    }
    function refresh() {
      ents = ents.filter(function(e) {
        return e.n > 0 && e.o + e.n <= ta.value.length;
      }).sort(function(a, b) {
        return a.o - b.o;
      });
      counter.textContent = ta.value.length + " / " + opt.max;
      clear(chips);
      ents.forEach(function(e, i) {
        var label = { b: "عريض", s: "تشويش", l: "رابط" }[e.t] + ": «" + ta.value.slice(e.o, e.o + e.n).slice(0, 24) + "»" + (e.t === "l" ? " → " + e.u : "");
        chips.appendChild(h("span", { class: "chip accent" }, label, h("button", { class: "icon-btn", title: "إزالة", onclick: function() {
          ents.splice(i, 1);
          refresh();
        } }, icon("close"))));
      });
      clear(preview);
      if (pic) preview.appendChild(h("img", { src: pic.url, alt: "" }));
      preview.appendChild(h("div", { dir: "auto" }, ta.value ? formatted(ta.value, ents) : h("span", { class: "muted" }, "المعاينة تظهر هنا")));
      sendBtn.disabled = !ta.value.trim() && !pic;
    }
    ta.addEventListener("input", function() {
      ents = adjustEnts(last, ta.value, ents);
      last = ta.value;
      refresh();
    });
    function drawPic() {
      clear(picBox);
      if (pic) picBox.appendChild(h("img", { src: pic.url, alt: "" }), h("span", { class: "small muted" }, pic.w + "×" + pic.h), h("button", { class: "btn sm ghost red", onclick: function() {
        pic = null;
        drawPic();
        refresh();
      } }, "إزالة الصورة"));
      else picBox.appendChild(h("button", { class: "btn", onclick: function() {
        pickFile().then(function(f) {
          if (!f) return;
          readImage(f).then(function(img) {
            return toJpeg(img, 2048, false).then(function(j) {
              j.thumb = thumb(img);
              return j;
            });
          }).then(function(j) {
            pic = j;
            drawPic();
            refresh();
          }).catch(function(e) {
            toast(errText(e), true);
          });
        });
      } }, icon("photo"), "إضافة صورة"));
    }
    if (opt.noPhoto !== true) drawPic();
    sendBtn.addEventListener("click", function() {
      var raw = ta.value, text = raw.trim(), lead = raw.indexOf(text);
      if (!text && !pic) return;
      var out = ents.map(function(e) {
        var a = Math.max(0, e.o - lead), b = Math.min(text.length, e.o + e.n - lead);
        return b > a ? e.t === "l" ? { t: "l", o: a, n: b - a, u: e.u } : { t: e.t, o: a, n: b - a } : null;
      }).filter(Boolean);
      sendBtn.disabled = true;
      Promise.resolve(opt.onSend(text, out, pic)).then(function() {
        load("", []);
        pic = null;
        if (opt.noPhoto !== true) drawPic();
      }).catch(function(e) {
        toast(errText(e), true);
      }).then(function() {
        refresh();
      });
    });
    function load(text, list) {
      ta.value = text;
      last = text;
      ents = (list || []).map(function(e) {
        return { t: e.t, o: e.o, n: e.n, u: e.u };
      });
      refresh();
    }
    function setMode(label) {
      mode.classList.toggle("hidden", !label);
      mode.firstChild.textContent = label || "";
      picBox.classList.toggle("hidden", !!label);
    }
    var el = h("div", { class: "composer" }, mode, h("div", { class: "toolbar" }, h("button", { class: "btn", onclick: function() {
      setStyle("b");
    } }, h("b", null, "B"), " عريض"), h("button", { class: "btn", onclick: function() {
      setStyle("s");
    } }, "▒ تشويش"), h("button", { class: "btn", onclick: function() {
      setStyle("l");
    } }, "🔗 رابط"), h("button", { class: "btn", onclick: function() {
      setStyle("plain");
    } }, "عادي")), ta, h("div", { class: "field" }, h("div", { class: "hint" }, h("span", null, "حدّد كلمات ثم اختر: عريض، تشويش متحرك، رابط https (حتى " + LINK_MAX + " حرفاً)، أو عادي لإزالة التنسيق."), counter)), chips, picBox, h("div", { class: "field" }, h("label", null, "المعاينة (كما تظهر في التطبيق)"), preview), h("div", { class: "row" }, h("span", { class: "grow" }), sendBtn));
    refresh();
    var api_ = { el, load, setMode, onCancel: null };
    return api_;
  }
  function viewAds(main) {
    head(main, "الإعلانات", "يظهر الإعلان كرسالة إعلانية في آخر المحادثة، مع عدّاد حتى ينتهي: في كل القنوات، أو فقط في القنوات المهتمة إذا اخترت اهتمامات. لا يجمع أي معلومات عن المستخدمين.");
    var title = h("input", { class: "input ad-title-input", maxLength: 60, placeholder: "العنوان (يظهر بخط عريض فوق التفاصيل)", dir: "auto" });
    var details = h("textarea", { class: "textarea", maxLength: 500, placeholder: "التفاصيل", dir: "auto" });
    var link = h("input", { class: "input", maxLength: 200, placeholder: "https://… (اختياري)", dir: "ltr" });
    var linkHint = h("div", { class: "hint small muted" }, "الرابط يبدأ بـ https:// فقط. يُعرض كاملاً للمستخدم قبل فتحه.");
    var hours = 24;
    var seg = h("div", { class: "seg" });
    [24, 48, 72].forEach(function(n) {
      seg.appendChild(h("button", { class: n === hours ? "on" : "", onclick: function() {
        hours = n;
        Array.from(seg.children).forEach(function(b, i) {
          b.className = [24, 48, 72][i] === n ? "on" : "";
        });
      } }, n + " ساعة"));
    });
    var targets = {};
    var targetBox = h("div", { class: "wrap-row" }, spinner());
    var targetHint = h("div", { class: "hint small muted" }, "بدون اختيار: يظهر في كل القنوات. مع اختيار: يظهر فقط في القنوات المهتمة بهذه المواضيع.");
    var pic = null;
    var square = h("img", { class: "ad-square", alt: "" });
    var pickBtn = h("button", { class: "btn", onclick: function() {
      pickFile().then(function(f) {
        if (!f) return;
        readImage(f).then(function(img) {
          return toJpeg(img, 1080, true, 0.88);
        }).then(function(j) {
          pic = j;
          square.src = j.url;
          draw();
        }).catch(function(e) {
          toast(errText(e), true);
        });
      });
    } }, icon("photo"), "اختر صورة (أي حجم — تصير مربعة)");
    var prevBar = h("div", { class: "adbar" });
    var prevSheet = h("div", { class: "adsheet" });
    function draw() {
      clear(prevBar);
      add(prevBar, [h("span", { class: "stripe" }), h("img", { src: pic ? pic.url : "", alt: "" }), h("div", { class: "grow" }, h("div", { class: "ellipsis" }, h("span", { class: "chip accent" }, "إعلان"), " ", h("b", null, title.value || "العنوان")), h("div", { class: "small muted ellipsis" }, (details.value || "التفاصيل").replace(/\n/g, " ")))]);
      clear(prevSheet);
      add(prevSheet, [h("div", { class: "row" }, h("span", { class: "chip accent" }, "إعلان"), h("span", { class: "grow" }), h("span", { class: "icon-btn", title: "إعلانات Passkal لا تجمع معلومات عنك أو عن قنواتك" }, icon("info"))), h("img", { src: pic ? pic.url : "", alt: "" }), h("h3", { dir: "auto" }, title.value || "العنوان"), h("p", { dir: "auto" }, details.value || "التفاصيل"), link.value ? h("div", { class: "row" }, h("span", { class: "btn primary grow" }, "فتح الرابط")) : null]);
    }
    [title, details, link].forEach(function(x) {
      x.addEventListener("input", draw);
    });
    var publish = h("button", { class: "btn primary", onclick: function() {
      var t = title.value.trim(), l = link.value.trim();
      if (!t) return toast("اكتب العنوان", true);
      if (!pic) return toast("اختر صورة", true);
      if (l && (!/^https:\/\/[^\s<>"'`\\]+$/.test(l) || l.length > 200)) {
        linkHint.className = "hint small bad";
        return toast(ERR.bad_link, true);
      }
      confirmBox("نشر الإعلان", "سيظهر أعلى كل القنوات لكل المستخدمين لمدة " + hours + " ساعة.", "نشر", false).then(function(ok) {
        if (!ok) return;
        publish.disabled = true;
        upload("ad", pic.blob).then(function(u) {
          return api("/v1/admin/ads/create", { title: t, body: details.value.trim(), link: l, photo: u.id, hours, interests: Object.keys(targets).filter(function(k) {
            return targets[k];
          }) });
        }).then(function() {
          toast("نُشر الإعلان");
          title.value = "";
          details.value = "";
          link.value = "";
          pic = null;
          square.removeAttribute("src");
          draw();
          loadList();
        }).catch(function(e) {
          toast(errText(e), true);
        }).then(function() {
          publish.disabled = false;
        });
      });
    } }, icon("send"), "نشر الإعلان");
    main.appendChild(h("div", { class: "grid2" }, h("div", { class: "card col" }, h("h2", null, "إعلان جديد"), h("div", { class: "field" }, h("label", null, "العنوان"), title), h("div", { class: "field" }, h("label", null, "التفاصيل"), details), h("div", { class: "field" }, h("label", null, "الرابط"), link, linkHint), h("div", { class: "photo-pick" }, square, pickBtn), h("div", { class: "field" }, h("label", null, "المدة"), seg), h("div", { class: "field" }, h("label", null, "القنوات المستهدفة (حسب الاهتمام)"), targetBox, targetHint), h("div", { class: "row" }, h("span", { class: "grow" }), publish)), h("div", { class: "card col" }, h("h2", null, "المعاينة"), h("div", { class: "small muted" }, "داخل القناة (مثبّت أعلى المحادثة):"), prevBar, h("div", { class: "small muted" }, "عند الضغط عليه (الصورة تكبر بحجم النافذة):"), prevSheet)));
    draw();
    var interestsCard = h("div", { class: "card" }, spinner());
    main.appendChild(interestsCard);
    function loadInterests() {
      api("/v1/admin/interests").then(function(d) {
        clear(targetBox);
        (d.interests || []).forEach(function(x) {
          var b = h("button", { class: "chip", onclick: function() {
            targets[x.k] = !targets[x.k];
            b.className = "chip" + (targets[x.k] ? " accent" : "");
          } }, x.ar + " (" + x.n + ")");
          targetBox.appendChild(b);
        });
        clear(interestsCard).appendChild(h("h2", null, "الإعلانات المهتمين"));
        interestsCard.appendChild(h("div", { class: "small muted" }, "كل قناة جديدة تختار اهتماماً واحداً (إجباري). هذا عدد القنوات في كل اهتمام، والإعلان المستهدف يظهر فقط فيها."));
        var tb = h("table", { class: "tbl" }, h("thead", null, h("tr", null, h("th", null, "الاهتمام"), h("th", null, "عدد القنوات"))));
        var body = h("tbody");
        (d.interests || []).slice().sort(function(a, b2) {
          return b2.n - a.n;
        }).forEach(function(x) {
          body.appendChild(h("tr", null, h("td", null, x.ar), h("td", null, String(x.n))));
        });
        tb.appendChild(body);
        interestsCard.appendChild(h("div", { class: "scroll-x" }, tb));
        var rate = h("input", { class: "input", type: "number", min: 500, max: 1e4, value: d.rate || "", placeholder: "مثال: 1670", dir: "ltr" });
        interestsCard.appendChild(h("h2", null, "سعر الدولار اليوم"));
        interestsCard.appendChild(h("div", { class: "small muted" }, "سعر 1 دولار بالدينار العراقي (لكل 100 دولار تقريباً 167,000). تستخدمه صفحة Passkal Ads لحساب الأسعار بالدينار."));
        interestsCard.appendChild(h("div", { class: "row" }, rate, h("button", { class: "btn primary", onclick: function() {
          api("/v1/admin/ads/rate", { rate: Number(rate.value) }).then(function() {
            toast("حُفظ سعر الدولار");
          }).catch(function(e) {
            toast(errText(e), true);
          });
        } }, "حفظ")));
      }).catch(function(e) {
        clear(interestsCard).appendChild(failBox(e, loadInterests));
      });
    }
    loadInterests();
    var list = h("div", { class: "card" }, spinner());
    main.appendChild(list);
    function loadList() {
      api("/v1/admin/ads").then(function(d) {
        clear(list).appendChild(h("h2", null, "كل الإعلانات"));
        var ads = d.ads || [];
        if (!ads.length) return list.appendChild(h("div", { class: "empty" }, "لا توجد إعلانات."));
        var l = h("div", { class: "list" });
        ads.forEach(function(a) {
          var live = a.status === "active" && a.until > Date.now();
          var im = h("img", { class: "ad-square", alt: "" });
          media(a.photo).then(function(u) {
            if (u) im.src = u;
          });
          l.appendChild(h("div", { class: "item" }, im, h("div", { class: "grow" }, h("b", null, a.title), h("div", { class: "small muted" }, a.body.slice(0, 120)), h("div", { class: "wrap-row small" }, live ? chip("يعمل — ينتهي بعد " + left(a.until), "green") : a.status === "stopped" ? chip("أُوقف", "") : chip("انتهى", ""), h("span", { class: "muted" }, a.hours + " ساعة · " + fmtDate(a.created)), a.link ? h("span", { class: "ltr muted" }, a.link) : null)), live ? h("button", { class: "btn sm danger", onclick: function() {
            confirmBox("إيقاف الإعلان", "يختفي من كل القنوات خلال دقيقة.", "إيقاف", true).then(function(ok) {
              if (ok) api("/v1/admin/ads/stop", { id: a.id }).then(function() {
                toast("أُوقف الإعلان");
                loadList();
              }).catch(function(e) {
                toast(errText(e), true);
              });
            });
          } }, "إيقاف") : null));
        });
        list.appendChild(l);
      }).catch(function(e) {
        clear(list).appendChild(failBox(e, loadList));
      });
    }
    loadList();
  }
  function viewVerify(main) {
    head(main, "التوثيق", "وثّق أي قناة بالعلامة الذهبية. يظهر تحتها في التطبيق: تم التحقق بواسطة Passkal، مع توضيح أن Passkal غير مسؤولة عن محتواها.");
    var q = h("input", { class: "input", placeholder: "@username أو رقم القناة", dir: "ltr" });
    var found = h("div", { class: "col" });
    function showCh(c) {
      clear(found);
      var btn = h("button", { class: "btn " + (c.verified ? "danger" : "primary"), onclick: function() {
        api("/v1/admin/verify", { id: c.id, on: !c.verified }).then(function(d) {
          toast(d.channel.verified ? "وُثّقت القناة" : "أُلغي التوثيق");
          showCh(d.channel);
          loadList();
        }).catch(function(e) {
          toast(errText(e), true);
        });
      } }, c.verified ? "إلغاء التوثيق" : "توثيق القناة");
      found.appendChild(h("div", { class: "item" }, h("div", { class: "grow" }, h("b", null, c.title || "—"), " ", c.verified ? chip("موثّقة", "green") : null, h("div", { class: "small muted ltr" }, (c.username ? "@" + c.username + " · " : "") + c.id + " · " + c.subscribers + " مشترك")), btn, h("button", { class: "btn", onclick: function() {
        go("#/channel/" + c.id);
      } }, "فتح")));
    }
    var find = h("button", { class: "btn", onclick: function() {
      var v = q.value.trim();
      if (!v) return;
      var args = /^\d{10,16}$/.test(v) ? { id: Number(v) } : { username: v.replace(/^@/, "") };
      api("/v1/admin/verify", args).then(function(d) {
        showCh(d.channel);
      }).catch(function(e) {
        clear(found);
        toast(errText(e), true);
      });
    } }, icon("search"), "بحث");
    q.addEventListener("keydown", function(e) {
      if (e.key === "Enter") find.click();
    });
    main.appendChild(h("div", { class: "card col" }, h("h2", null, "توثيق قناة"), h("div", { class: "row" }, q, find), found));
    var list = h("div", { class: "card" }, spinner());
    main.appendChild(list);
    function loadList() {
      api("/v1/admin/verified").then(function(d) {
        clear(list).appendChild(h("h2", null, "القنوات الموثّقة (" + (d.channels || []).length + ")"));
        if (!(d.channels || []).length) return list.appendChild(h("div", { class: "empty" }, "لا توجد قنوات موثّقة بعد."));
        var l = h("div", { class: "list" });
        d.channels.forEach(function(c) {
          l.appendChild(h("div", { class: "item" }, h("div", { class: "grow" }, h("b", null, c.title), h("div", { class: "small muted ltr" }, (c.username ? "@" + c.username + " · " : "") + c.subscribers + " مشترك")), h("button", { class: "btn sm danger", onclick: function() {
            confirmBox("إلغاء التوثيق", "ستختفي العلامة الذهبية من «" + c.title + "».", "إلغاء التوثيق", true).then(function(ok) {
              if (ok) api("/v1/admin/verify", { id: c.id, on: false }).then(function() {
                toast("أُلغي التوثيق");
                loadList();
              }).catch(function(e) {
                toast(errText(e), true);
              });
            });
          } }, "إلغاء")));
        });
        list.appendChild(l);
      }).catch(function(e) {
        clear(list).appendChild(failBox(e, loadList));
      });
    }
    loadList();
    verifyUsersCard(main);
  }
  function verifyUsersCard(main) {
    var q = h("input", { class: "input", placeholder: "رقم الحساب (ID)", dir: "ltr" });
    var found = h("div", { class: "col" });
    var list = h("div", { class: "col" }, spinner());
    function showUser(u) {
      clear(found);
      var btn = h("button", { class: "btn " + (u.verified ? "danger" : "primary"), onclick: function() {
        api("/v1/admin/verify/user", { uid: u.uid, on: !u.verified }).then(function(d) {
          toast(d.user.verified ? "وُثّق الحساب" : "أُلغي توثيق الحساب");
          showUser(d.user);
          loadUsers();
        }).catch(function(e) {
          toast(errText(e), true);
        });
      } }, u.verified ? "إلغاء التوثيق" : "توثيق الحساب");
      found.appendChild(h("div", { class: "item" }, h("div", { class: "grow" }, h("b", null, u.name || "—"), " ", u.verified ? chip("موثّق", "green") : null, h("div", { class: "small muted ltr" }, "ID " + (u.pid || "—") + " · " + u.status)), btn, h("button", { class: "btn", onclick: function() {
        go("#/user/" + u.uid);
      } }, "فتح")));
    }
    var find = h("button", { class: "btn", onclick: function() {
      var v = q.value.replace(/\D/g, "");
      if (!v) return;
      api("/v1/admin/verify/user", { pid: v }).then(function(d) {
        showUser(d.user);
      }).catch(function(e) {
        clear(found);
        toast(errText(e), true);
      });
    } }, icon("search"), "بحث");
    q.addEventListener("keydown", function(e) {
      if (e.key === "Enter") find.click();
    });
    main.appendChild(h("div", { class: "card col" }, h("h2", null, "توثيق حساب"), h("p", { class: "small muted" }, "العلامة الذهبية تظهر بجانب اسم الحساب وفي ملفه الشخصي وتعليقاته، مع توضيح أن Passkal غير مسؤولة عن محتواه."), h("div", { class: "row" }, q, find), found, list));
    function loadUsers() {
      api("/v1/admin/verified/users").then(function(d) {
        clear(list).appendChild(h("h3", null, "الحسابات الموثّقة (" + (d.users || []).length + ")"));
        if (!(d.users || []).length) return list.appendChild(h("div", { class: "empty" }, "لا توجد حسابات موثّقة بعد."));
        var l = h("div", { class: "list" });
        d.users.forEach(function(u) {
          l.appendChild(h("div", { class: "item" }, h("div", { class: "grow" }, h("b", null, u.name), h("div", { class: "small muted ltr" }, "ID " + (u.pid || "—"))), h("button", { class: "btn sm danger", onclick: function() {
            confirmBox("إلغاء توثيق الحساب", "ستختفي العلامة الذهبية من «" + u.name + "».", "إلغاء التوثيق", true).then(function(ok) {
              if (ok) api("/v1/admin/verify/user", { uid: u.uid, on: false }).then(function() {
                toast("أُلغي التوثيق");
                loadUsers();
              }).catch(function(e) {
                toast(errText(e), true);
              });
            });
          } }, "إلغاء")));
        });
        list.appendChild(l);
      }).catch(function(e) {
        clear(list).appendChild(failBox(e, loadUsers));
      });
    }
    loadUsers();
  }
  var REQ_STATUS = { pending: ["بانتظار الرد", "amber"], replied: ["تم الرد", ""], invoiced: ["أُرسلت فاتورة الدفع", "amber"], proof: ["وصل إثبات الدفع", "green"], published: ["منشور", "green"], rejected: ["مرفوض", "red"], banned: ["محظور نهائياً", "red"] };
  var REQ_KINDS = { channel: "قناة على Passkal", site: "موقع إلكتروني أو مكان", tech: "تقنية أو تطبيق" };
  var REQ_SUBS = { shop: "متجر إلكتروني", food: "طبخ أو مطعم", realestate: "عقارات", crypto: "عملات رقمية", place: "مكان على أرض الواقع", instagram: "انستغرام", facebook: "فيسبوك", education: "تعليم", arts: "فنون جميلة", other: "أخرى", app: "تطبيق", service: "خدمة تقنية", device: "أجهزة" };
  function adreqImage(id, which) {
    return fetch(API + "/v1/admin/adreq/img/" + id + "/" + which, { headers: headers(), credentials: "omit", cache: "no-store" }).then(function(r) {
      if (!r.ok) throw 0;
      return r.blob();
    }).then(function(b) {
      return URL.createObjectURL(b);
    }).catch(function() {
      return null;
    });
  }
  function viewAdAccounts(main) {
    head(main, "الحسابات الإعلانية", "طلبات الإعلان من صفحة Passkal Ads بعد تأكيد البريد. أي رد منك يُرسل بالبريد بنفس التصميم، ويسمح لصاحب الطلب بإرسال طلب جديد.");
    var interestNames = {};
    var settings = h("div", { class: "card col" }, spinner());
    var listBox = h("div", { class: "col" }, spinner());
    main.appendChild(settings);
    main.appendChild(listBox);
    function paintSettings(cfg) {
      var usdt = h("input", { class: "input", value: cfg.usdt || "", placeholder: "T… (محفظة USDT على شبكة TRC20)", dir: "ltr", maxLength: 34 });
      var sk = h("input", { class: "input", value: cfg.superkey || "", placeholder: "رقم بطاقة السوبر كي", dir: "ltr", maxLength: 24 });
      clear(settings);
      add(settings, [h("h2", null, "إعدادات الدفع"), h("p", { class: "small muted" }, "تظهر في رسالة «ادفع الآن» وفي صفحة الدفع حسب طريقة الدفع التي اختارها المعلن."), h("div", { class: "field" }, h("label", null, "محفظة USDT (TRC20)"), usdt), h("div", { class: "field" }, h("label", null, "رقم ماستر كارد (سوبر كي)"), sk), h("div", { class: "row" }, h("button", { class: "btn primary", onclick: function() {
        api("/v1/admin/ads/pay", { save: true, usdt: usdt.value.trim(), superkey: sk.value.trim() }).then(function() {
          toast("حُفظت إعدادات الدفع");
        }).catch(function(e) {
          toast(errText(e), true);
        });
      } }, "حفظ"))]);
    }
    function autoText(r) {
      return r.lang === "en" ? "Welcome, your ad was accepted. It will show inside Passkal and end after " + r.hours + " hours." : "مرحباً بك، تم قبول إعلانك. سوف يظهر داخل Passkal وينتهي بعد " + r.hours + " ساعة.";
    }
    function line(k, v, ltr) {
      return h("div", { class: "kv" }, h("span", { class: "muted" }, k), h("b", { class: ltr ? "ltr" : null }, v == null || v === "" ? "—" : String(v)));
    }
    function pickImage() {
      return new Promise(function(resolve) {
        var inp = h("input", { type: "file" });
        inp.accept = "image/jpeg,image/png,image/webp";
        inp.addEventListener("change", function() {
          var f = inp.files && inp.files[0];
          if (!f) return resolve(null);
          var url = URL.createObjectURL(f), img = new Image();
          img.onload = function() {
            var side = Math.min(img.naturalWidth, img.naturalHeight), c = document.createElement("canvas");
            c.width = 512;
            c.height = 512;
            c.getContext("2d").drawImage(img, (img.naturalWidth - side) / 2, (img.naturalHeight - side) / 2, side, side, 0, 0, 512, 512);
            URL.revokeObjectURL(url);
            c.toBlob(function(b) {
              resolve(b);
            }, "image/jpeg", 0.88);
          };
          img.onerror = function() {
            URL.revokeObjectURL(url);
            resolve(null);
          };
          img.src = url;
        });
        inp.click();
      });
    }
    function card(r) {
      var st = REQ_STATUS[r.status] || [r.status, ""];
      var pic = h("div", { class: "req-pic" }, r.photo ? spinner() : h("span", { class: "muted small" }, "بلا صورة"));
      if (r.photo) adreqImage(r.id, "photo").then(function(u) {
        clear(pic);
        if (u) pic.appendChild(h("img", { src: u, alt: "", onclick: function() {
          viewer(u);
        } }));
      });
      var proof = null;
      if (r.proof) {
        var proofPic = h("div", null, spinner());
        proof = h("div", { class: "col" }, h("b", null, "إثبات الدفع (" + ago(r.proof) + ")"), proofPic);
        adreqImage(r.id, "proof").then(function(u) {
          clear(proofPic);
          if (u) proofPic.appendChild(h("img", { class: "proof", src: u, alt: "", onclick: function() {
            viewer(u);
          } }));
        });
      }
      var reply = h("textarea", { class: "textarea", placeholder: "اكتب ردك هنا… يُرسل إلى بريد المعلن بتصميم Passkal", maxLength: 2e3, rows: 3 });
      function act(path, body, done) {
        return api(path, body).then(function(d) {
          toast(done);
          load();
          return d;
        }).catch(function(e) {
          toast(errText(e), true);
        });
      }
      var open = r.status !== "published" && r.status !== "banned";
      var buttons = h("div", { class: "row wrap" }, h("button", { class: "btn primary", onclick: function() {
        var v = reply.value.trim();
        if (v.length < 2) return toast("اكتب الرد أولاً", true);
        act("/v1/admin/adreq/reply", { id: r.id, text: v }, "أُرسل الرد إلى بريد المعلن");
      } }, "إرسال الرد"), h("button", { class: "btn", onclick: function() {
        askText("إرسال رسالة إلى المستخدم", "رسالة جاهزة حسب مدة الإعلان، عدّلها كما تريد.", { multi: true, value: autoText(r), max: 2e3 }).then(function(v) {
          if (v) act("/v1/admin/adreq/reply", { id: r.id, text: v, kind: "message" }, "أُرسلت الرسالة");
        });
      } }, "إرسال رسالة إلى المستخدم"), open ? h("button", { class: "btn", onclick: function() {
        confirmBox("فاتورة الدفع", "تُرسل رسالة «تم قبول إعلانك» مع العنوان والصورة وتفاصيل الدفع وزر «ادفع الآن». الرابط صالح 24 ساعة، وبعد فتحه 3 دقائق لإرسال الإثبات.", "إرسال الفاتورة", false).then(function(ok) {
          if (ok) act("/v1/admin/adreq/invoice", { id: r.id }, "أُرسلت فاتورة الدفع");
        });
      } }, "إرسال فاتورة الدفع") : null, open ? h("button", { class: "btn primary", onclick: function() {
        confirmBox("نشر الإعلان", "يُنشر مباشرة بالصورة والعنوان والتفاصيل والرابط والمدة (" + r.hours + " ساعة)، ويصل للمعلن بريد بالنشر.", "نشر الآن", false).then(function(ok) {
          if (!ok) return;
          if (r.photo) return act("/v1/admin/adreq/publish", { id: r.id }, "نُشر الإعلان");
          pickImage().then(function(blob) {
            if (!blob) return;
            upload("ad", blob).then(function(up) {
              act("/v1/admin/adreq/publish", { id: r.id, photo: up.id }, "نُشر الإعلان");
            }).catch(function(e) {
              toast(errText(e), true);
            });
          });
        });
      } }, "نشر الإعلان") : null, r.status !== "banned" ? h("button", { class: "btn danger", onclick: function() {
        confirmBox("حظر نهائي", "إثبات دفع مزيّف أو احتيال: يُحظر البريد والشبكة والمتصفح نهائياً من طلب الإعلانات.", "حظر نهائي", true).then(function(ok) {
          if (ok) act("/v1/admin/adreq/ban", { id: r.id }, "حُظر نهائياً");
        });
      } }, "حظر نهائي") : null);
      return h("div", { class: "card col req" }, h("div", { class: "row" }, h("div", { class: "grow" }, h("h3", null, r.title), h("div", { class: "small muted ltr" }, r.no + " · " + ago(r.created))), chip(st[0], st[1])), h("div", { class: "req-body" }, pic, h("div", { class: "grow col" }, line("البريد", r.email, true), line("نوع الإعلان", (REQ_KINDS[r.kind] || r.kind) + (r.sub ? " — " + (REQ_SUBS[r.sub] || r.sub) : "")), line(r.kind === "channel" ? "القناة" : "الرابط / الموقع", r.where, true), line("المدة", r.hours + " ساعة"), line("السعر", "$" + r.usd + (r.iqd ? " (" + Number(r.iqd).toLocaleString("en-US") + " د.ع)" : ""), true), line("طريقة الدفع", r.pay === "usdt" ? "USDT (TRC20)" : "ماستر كارد (سوبر كي)"), line("القنوات المستهدفة", (r.interests || []).map(function(k) {
        return interestNames[k] || k;
      }).join("، ")), line("اللغة", r.lang === "en" ? "English" : "العربية"), r.invoiced ? line("فاتورة الدفع", ago(r.invoiced) + (r.pay_exp ? " · تنتهي " + new Date(r.pay_exp).toLocaleString("ar-IQ") : "")) : null, r.ad ? line("الإعلان المنشور", r.ad, true) : null)), h("div", { class: "req-text" }, r.body), r.reply ? h("div", { class: "small muted" }, "آخر رد: " + r.reply) : null, proof, reply, buttons);
    }
    function load() {
      api("/v1/admin/adreq/list").then(function(d) {
        paintSettings(d.settings || {});
        clear(listBox);
        var rows = d.requests || [];
        var order = { proof: 0, pending: 1, invoiced: 2, replied: 3, published: 4, rejected: 5, banned: 6 };
        rows.sort(function(a, b) {
          var x = a.status in order ? order[a.status] : 9, y = b.status in order ? order[b.status] : 9;
          return x - y || b.created - a.created;
        });
        if (!rows.length) return listBox.appendChild(h("div", { class: "card empty" }, "لا توجد طلبات إعلان بعد."));
        rows.forEach(function(r) {
          listBox.appendChild(card(r));
        });
      }).catch(function(e) {
        clear(listBox).appendChild(failBox(e, load));
      });
    }
    api("/v1/admin/interests").then(function(d) {
      (d.interests || []).forEach(function(x) {
        interestNames[x.k] = x.ar;
      });
    }).catch(function() {
    }).then(load);
  }
  var FEATURE_ROWS = [["files", "الملفات", "إرسال الملفات في القنوات والرسائل."], ["media", "الصور والفيديوهات", "إرسال الصور والفيديوهات والقصص."], ["voice", "الرسائل الصوتية", "تسجيل الرسائل الصوتية وإرسالها."], ["round", "الفيديوهات الدائرية", "تسجيل الفيديو الدائري وإرساله."], ["emoji2", "الإيموجي المتحركة الجديدة", "مجموعة الـ 341 إيموجي الجديدة (x264 فما فوق). عند الإيقاف تختفي من القوائم وتظهر كإيموجي عادي."]];
  function viewFeatures(main) {
    head(main, "إيقاف الميزات", "كل مفتاح يعمل فوراً لكل المستخدمين (خلال 20 ثانية). السيرفر نفسه يرفض الميزة الموقوفة، والتطبيق يخفي أزرارها.");
    var box = h("div", { class: "col" }, spinner());
    main.appendChild(box);
    var cur = null;
    function row(key, title, desc, danger) {
      var cb = h("input", { type: "checkbox" });
      cb.checked = cur[key] !== false;
      var state = h("span", { class: "small " + (cb.checked ? "muted" : "") });
      function paint() {
        clear(state).appendChild(cb.checked ? chip("مفعّلة", "green") : chip(danger ? "صيانة" : "موقوفة", "red"));
      }
      paint();
      cb.addEventListener("change", function() {
        var on = cb.checked;
        var body = {};
        body[key] = on;
        var ask = key === "app" ? on ? confirmBox("إعادة تشغيل التطبيق", "سيعود التطبيق للعمل لكل المستخدمين.", "تشغيل", false) : confirmBox("إيقاف التطبيق بالكامل", "سيظهر لكل المستخدمين: «التطبيق حالياً في وضع الصيانة» مع زر فتح الموقع الرسمي، وتتوقف كل الطلبات ما عدا لوحة التحكم.", "إيقاف التطبيق", true) : on ? Promise.resolve(true) : confirmBox("إيقاف " + title, desc + " سيتوقف فوراً لكل المستخدمين.", "إيقاف", true);
        ask.then(function(ok) {
          if (!ok) {
            cb.checked = !on;
            return;
          }
          cb.disabled = true;
          api("/v1/admin/features/set", body).then(function(d) {
            cur = d;
            toast(on ? "شُغّلت: " + title : "أُوقفت: " + title);
            paint();
          }).catch(function(e) {
            cb.checked = !on;
            toast(errText(e), true);
          }).then(function() {
            cb.disabled = false;
          });
        });
      });
      return h("label", { class: "item" + (danger ? " danger-row" : "") }, cb, h("div", { class: "grow" }, h("b", null, title), h("div", { class: "small muted" }, desc)), state);
    }
    function draw() {
      clear(box);
      var list = h("div", { class: "list" });
      FEATURE_ROWS.forEach(function(r) {
        list.appendChild(row(r[0], r[1], r[2], false));
      });
      box.appendChild(h("div", { class: "card col" }, h("h2", null, "الميزات"), list));
      var noteAr = h("textarea", { class: "input", maxLength: 300, rows: 2, placeholder: "التطبيق حالياً في وضع الصيانة، يرجى متابعة آخر الأخبار على الموقع الرسمي." });
      var noteEn = h("textarea", { class: "input ltr", maxLength: 300, rows: 2, placeholder: "The app is under maintenance. Follow the latest news on the official website." });
      var site = h("input", { class: "input ltr", maxLength: 200, placeholder: "https://passkalcom.web.app" });
      noteAr.value = cur.note_ar || "";
      noteEn.value = cur.note_en || "";
      site.value = cur.site || "";
      var save = h("button", { class: "btn primary", onclick: function() {
        save.disabled = true;
        api("/v1/admin/features/set", { note_ar: noteAr.value.trim(), note_en: noteEn.value.trim(), site: site.value.trim() }).then(function(d) {
          cur = d;
          toast("حُفظت رسالة الصيانة");
        }).catch(function(e) {
          toast(errText(e), true);
        }).then(function() {
          save.disabled = false;
        });
      } }, "حفظ الرسالة");
      box.appendChild(h("div", { class: "card col" }, h("h2", null, "التطبيق بالكامل"), h("div", { class: "list" }, row("app", "تشغيل التطبيق", "عند الإيقاف: صفحة صيانة لكل المستخدمين مع زر «فتح الموقع الرسمي».", true)), h("div", { class: "field" }, h("label", null, "رسالة الصيانة (عربي، اختيارية)"), noteAr), h("div", { class: "field" }, h("label", null, "رسالة الصيانة (إنكليزي، اختيارية)"), noteEn), h("div", { class: "field" }, h("label", null, "رابط زر «فتح الموقع»"), site), h("div", { class: "row" }, h("span", { class: "grow" }), save)));
    }
    function load() {
      api("/v1/admin/features/get", {}).then(function(d) {
        cur = d;
        draw();
      }).catch(function(e) {
        clear(box).appendChild(failBox(e, load));
      });
    }
    load();
  }
  var VR_STATUS = { "new": ["جديد", "amber"], answered: ["تم الرد", ""], approved: ["مقبول", "green"], banned: ["محظور من التوثيق", "red"] };
  var VR_KINDS = { passkal: "Passkal · 1000 منضمّ", youtube: "YouTube · 1000 مشترك", instagram: "Instagram · 1000 متابع", tiktok: "TikTok · 1000 متابع" };
  function viewVerreqs(main) {
    head(main, "طلبات التوثيق", "الطلبات من صفحة /verification بعد تأكيد البريد ورفع فيديو الإثبات. كل رد يُرسل لصاحب الطلب بالبريد. فيديو الإثبات يُحذف تلقائياً بعد 30 يوماً من القرار.");
    var box = h("div", { class: "col" }, spinner());
    main.appendChild(box);
    function mins(s) {
      s = Math.round(s || 0);
      return Math.floor(s / 60) + ":" + ("0" + s % 60).slice(-2);
    }
    function mb2(n) {
      return n >= 1073741824 ? (n / 1073741824).toFixed(2) + " GB" : (n / 1048576).toFixed(1) + " MB";
    }
    function linkEl(v) {
      var u = String(v || "");
      if (/^https:\/\//.test(u)) return h("a", { href: u, target: "_blank", rel: "noopener noreferrer", class: "ltr" }, u);
      return h("span", { class: "ltr" }, u);
    }
    function card(r) {
      var st = VR_STATUS[r.status] || [r.status, ""];
      var c = h("div", { class: "card col" });
      c.appendChild(h("div", { class: "row" }, h("h3", { class: "grow" }, r.channel_name || "—"), chip(st[0], st[1])));
      c.appendChild(h("div", { class: "small muted" }, new Date(r.at).toLocaleString("ar-u-nu-latn"), " · ", h("span", { class: "ltr" }, r.email), " · IP ", h("span", { class: "ltr" }, r.ip || "—"), " · ", r.lang === "en" ? "إنكليزي" : "عربي"));
      c.appendChild(h("div", { class: "kv" }, h("span", { class: "muted" }, "رابط القناة"), linkEl(r.channel_link)));
      (r.kinds || []).forEach(function(k) {
        c.appendChild(h("div", { class: "kv" }, h("span", { class: "muted" }, VR_KINDS[k] || k), linkEl((r.links || {})[k])));
      });
      var player = h("div", { class: "col" });
      if (r.video) {
        var play = h("button", { class: "btn", onclick: function() {
          play.disabled = true;
          api("/v1/admin/verreq/vurl", { id: r.id }).then(function(d) {
            var v = h("video", { controls: true, preload: "metadata", playsinline: true });
            v.style.cssText = "width:100%;max-height:70vh;background:#000;border-radius:12px";
            v.src = API + d.url;
            clear(player).appendChild(v);
          }).catch(function(e) {
            play.disabled = false;
            toast(errText(e), true);
          });
        } }, icon("video"), "تشغيل فيديو الإثبات (" + mins(r.video.sec) + " · " + mb2(r.video.size) + ")");
        c.appendChild(h("div", { class: "row" }, play, r.video.sec && r.video.sec < 300 ? chip("أقل من 5 دقائق", "red") : null));
      } else c.appendChild(h("div", { class: "small muted" }, "لا يوجد فيديو (حُذف بعد 30 يوماً من القرار)."));
      c.appendChild(player);
      (r.replies || []).forEach(function(x) {
        c.appendChild(h("div", { class: "note small" }, h("b", null, "ردّك: "), x.text || "", " ", h("span", { class: "muted" }, x.at ? new Date(x.at).toLocaleString("ar-u-nu-latn") : "")));
      });
      if (r.status !== "banned" && r.status !== "approved") {
        var msg = h("textarea", { class: "input", rows: 3, maxLength: 500, placeholder: "اكتب رداً لصاحب الطلب (يُرسل بالبريد بنفس التصميم)…" });
        var send = h("button", { class: "btn", onclick: function() {
          var t = msg.value.trim();
          if (!t) return;
          send.disabled = true;
          api("/v1/admin/verreq/reply", { id: r.id, text: t }).then(function() {
            toast("أُرسل الرد بالبريد");
            load();
          }).catch(function(e) {
            toast(errText(e), true);
          }).then(function() {
            send.disabled = false;
          });
        } }, "إرسال الرد");
        var ok = h("button", { class: "btn primary", onclick: function() {
          confirmBox("قبول طلب التوثيق", "سيُرسل بريد القبول إلى " + r.email + ". بعدها وثّق القناة نفسها من قسم التوثيق (العلامة الذهبية).", "قبول", false).then(function(yes) {
            if (yes) api("/v1/admin/verreq/approve", { id: r.id }).then(function() {
              toast("قُبل الطلب وأُرسل البريد");
              load();
              go("#/verify");
            }).catch(function(e) {
              toast(errText(e), true);
            });
          });
        } }, "قبول");
        var drop = h("input", { type: "checkbox" });
        var ban = h("button", { class: "btn danger", onclick: function() {
          confirmBox("حظر من التوثيق", "يُستبعد الطلب، ويُمنع البريد وعنوان IP والجهاز من التقديم على التوثيق فقط (لا الإعلانات ولا غيرها)." + (drop.checked ? " وسيُحذف الفيديو الآن." : ""), "حظر", true).then(function(yes) {
            if (yes) api("/v1/admin/verreq/ban", { id: r.id, drop_video: drop.checked }).then(function() {
              toast("حُظر من التوثيق");
              load();
            }).catch(function(e) {
              toast(errText(e), true);
            });
          });
        } }, "حظر من التوثيق");
        c.appendChild(msg);
        c.appendChild(h("div", { class: "row" }, send, h("span", { class: "grow" }), h("label", { class: "row small" }, drop, h("span", null, "حذف الفيديو الآن")), ban, ok));
      }
      return c;
    }
    function load() {
      api("/v1/admin/verreq/list", {}).then(function(d) {
        clear(box);
        var items = d.items || [];
        if (!items.length) return box.appendChild(h("div", { class: "card empty" }, "لا توجد طلبات توثيق بعد."));
        var fresh = items.filter(function(x) {
          return x.status === "new";
        }).length;
        box.appendChild(h("div", { class: "small muted" }, "الطلبات: " + items.length + (fresh ? " · جديدة: " + fresh : "")));
        items.forEach(function(r) {
          box.appendChild(card(r));
        });
      }).catch(function(e) {
        clear(box).appendChild(failBox(e, load));
      });
    }
    load();
  }
  function viewThanks(main) {
    head(main, "قائمة الشكر", "الباحثون الأمنيون الذين اكتشفوا ثغرات في Passkal. تظهر في passkalcom.web.app/Thankspasskal بالاسم والصورة والملاحظة.");
    var photo = "";
    var av = h("div", { class: "avatar lg" }, "؟");
    var name = h("input", { class: "input", maxLength: 60, placeholder: "اسم الباحث" });
    var note = h("input", { class: "input", maxLength: 200, placeholder: "ماذا اكتشف (اختياري)" });
    var link = h("input", { class: "input ltr", maxLength: 200, placeholder: "https://… رابط حسابه (اختياري)" });
    var list = h("div", { class: "list" }, spinner());
    var pick = h("button", { class: "btn", onclick: function() {
      pickFile().then(function(f) {
        if (!f) return;
        readImage(f).then(function(img) {
          return toJpeg(img, 640, true);
        }).then(function(j) {
          clear(av).appendChild(h("img", { src: j.url, alt: "" }));
          return upload("avatar", j.blob);
        }).then(function(u) {
          photo = u.id;
          toast("رُفعت الصورة");
        }).catch(function(e) {
          toast(errText(e), true);
        });
      });
    } }, icon("photo"), "صورة الباحث");
    var add = h("button", { class: "btn primary", onclick: function() {
      if (!name.value.trim()) return toast("اكتب اسم الباحث", true);
      add.disabled = true;
      api("/v1/admin/thanks/add", { name: name.value.trim(), note: note.value.trim(), link: link.value.trim(), photo: photo }).then(function() {
        toast("أُضيف الباحث");
        name.value = note.value = link.value = "";
        photo = "";
        clear(av).appendChild(document.createTextNode("؟"));
        load();
      }).catch(function(e) {
        toast(errText(e), true);
      }).then(function() {
        add.disabled = false;
      });
    } }, "إضافة");
    main.appendChild(h("div", { class: "card" }, h("h2", null, "إضافة باحث"), h("div", { class: "row" }, av, h("div", { class: "col grow" }, name, note, link, h("div", { class: "wrap-row" }, pick, add)))));
    main.appendChild(h("div", { class: "card" }, h("h2", null, "الباحثون"), list));
    function load() {
      api("/v1/admin/thanks/list", {}).then(function(d) {
        clear(list);
        var items = d.items || [];
        if (!items.length) return list.appendChild(h("div", { class: "empty" }, "لا يوجد أحد بعد"));
        items.forEach(function(x) {
          var pic = h("div", { class: "avatar" }, x.name.charAt(0));
          if (x.photo) {
            fetch(API + "/v1/public/thanksphoto?id=" + encodeURIComponent(x.id), { credentials: "omit" }).then(function(r) {
              if (!r.ok) throw 0;
              return r.blob();
            }).then(function(b) {
              clear(pic).appendChild(h("img", { src: URL.createObjectURL(b), alt: "" }));
            }).catch(function() {
            });
          }
          list.appendChild(h("div", { class: "item" }, pic, h("div", { class: "grow" }, h("b", { dir: "auto" }, x.name), h("div", { class: "small muted", dir: "auto" }, x.note || "—"), x.link ? h("div", { class: "small ltr ellipsis" }, x.link) : null), h("button", { class: "btn sm danger", onclick: function() {
            confirmBox("حذف " + x.name + "؟", "يُحذف من قائمة الشكر مع صورته.", "حذف", true).then(function(yes) {
              if (yes) api("/v1/admin/thanks/delete", { id: x.id }).then(function() {
                toast("حُذف");
                load();
              }).catch(function(e) {
                toast(errText(e), true);
              });
            });
          } }, icon("trash"), "حذف")));
        });
      }).catch(function(e) {
        clear(list).appendChild(failBox(e, load));
      });
    }
    load();
  }
  function viewFeedback(main) {
    head(main, "الملاحظات", "ملاحظات المستخدمين من التطبيق (نص حتى 600 حرف وصورة واحدة، مرة كل 3 أيام لكل حساب) ومن الموقع (نص فقط، مرة كل 3 أيام لكل شبكة ولكل متصفح). تقارير الأعطال تظهر في قسم الأخطاء واستقرار النظام.");
    var filter = sessionStorage.getItem("pk_fb") || "all";
    var seg = h("div", { class: "seg" });
    [["all", "الكل"], ["app", "التطبيق"], ["web", "الموقع"], ["open", "غير المنجزة"]].forEach(function(x) {
      seg.appendChild(h("button", { class: filter === x[0] ? "on" : "", onclick: function() {
        filter = x[0];
        sessionStorage.setItem("pk_fb", filter);
        clear(main);
        viewFeedback(main);
      } }, x[1]));
    });
    main.appendChild(seg);
    var box = h("div", { class: "col" }, spinner());
    main.appendChild(box);
    function card(r) {
      var c = h("div", { class: "card col" });
      var who = r.kind === "app" ? h("span", null, r.name || "—", r.pid ? h("span", { class: "muted ltr" }, " · ID " + r.pid) : null) : h("span", null, "زائر الموقع");
      c.appendChild(h("div", { class: "row" }, h("h3", { class: "grow" }, who), chip(r.kind === "app" ? "التطبيق" : "الموقع", r.kind === "app" ? "green" : ""), r.done ? chip("منجزة", "") : chip("جديدة", "amber")));
      var meta = [new Date(r.at).toLocaleString("ar-u-nu-latn")];
      if (r.kind === "app") {
        if (r.ver) meta.push("الإصدار " + r.ver);
        if (r.device) meta.push(r.device);
      }
      c.appendChild(h("div", { class: "small muted" }, meta.join(" · ")));
      if (r.kind === "web") {
        c.appendChild(h("div", { class: "kv" }, h("span", { class: "muted" }, "عنوان IP"), h("span", { class: "ltr" }, r.ip || "—")));
        c.appendChild(h("div", { class: "kv" }, h("span", { class: "muted" }, "بصمة المتصفح"), h("span", { class: "ltr" }, r.fp || "—")));
        c.appendChild(h("div", { class: "kv" }, h("span", { class: "muted" }, "الدولة"), h("span", { class: "ltr" }, r.country || "—")));
        c.appendChild(h("div", { class: "kv" }, h("span", { class: "muted" }, "المتصفح"), h("span", { class: "ltr small" }, r.ua || "—")));
      }
      var t = h("div", { class: "note" }, r.text);
      t.style.whiteSpace = "pre-line";
      c.appendChild(t);
      var pic = h("div", { class: "col" });
      if (r.photo) {
        var show = h("button", { class: "btn", onclick: function() {
          show.disabled = true;
          fetch(API + "/v1/admin/feedback/photo", { method: "POST", headers: headers({ "Content-Type": "application/json" }), body: JSON.stringify({ id: r.id }), credentials: "omit", cache: "no-store" }).then(function(x) {
            if (!x.ok) throw new ApiErr("http_" + x.status);
            return x.blob();
          }).then(function(b) {
            var img = h("img", { alt: "" });
            img.style.cssText = "max-width:100%;max-height:60vh;border-radius:12px;background:#000";
            img.src = URL.createObjectURL(b);
            clear(pic).appendChild(img);
          }).catch(function(e) {
            show.disabled = false;
            toast(errText(e), true);
          });
        } }, icon("photo"), "عرض الصورة المرفقة");
        c.appendChild(show);
      }
      c.appendChild(pic);
      var done = h("button", { class: "btn", onclick: function() {
        api("/v1/admin/feedback/mark", { id: r.id, done: !r.done }).then(function() {
          load();
        }).catch(function(e) {
          toast(errText(e), true);
        });
      } }, r.done ? "إرجاعها كجديدة" : "تعليمها كمنجزة");
      var del = h("button", { class: "btn danger", onclick: function() {
        confirmBox("حذف الملاحظة", "ستُحذف الملاحظة وصورتها نهائياً.", "حذف", true).then(function(yes) {
          if (yes) api("/v1/admin/feedback/mark", { id: r.id, "delete": true }).then(function() {
            toast("حُذفت");
            load();
          }).catch(function(e) {
            toast(errText(e), true);
          });
        });
      } }, icon("trash"), "حذف");
      c.appendChild(h("div", { class: "row" }, h("span", { class: "grow" }), done, del));
      return c;
    }
    function load() {
      api("/v1/admin/feedback/list", {}).then(function(d) {
        clear(box);
        var items = (d.items || []).filter(function(x) {
          return filter === "all" || filter === x.kind || filter === "open" && !x.done;
        });
        if (!items.length) return box.appendChild(h("div", { class: "card empty" }, "لا توجد ملاحظات هنا بعد."));
        box.appendChild(h("div", { class: "small muted" }, "العدد: " + items.length));
        items.forEach(function(r) {
          box.appendChild(card(r));
        });
      }).catch(function(e) {
        clear(box).appendChild(failBox(e, load));
      });
    }
    load();
  }
  var GROUP_NAMES = { auth: "الدخول والتوكنات", accounts: "إنشاء الحسابات", me: "الملف الشخصي", channels: "القنوات", search: "البحث", posts: "المنشورات", media: "الصور والملفات", invite: "روابط الدعوة", reports: "البلاغات", logs: "سجل الأخطاء", admin: "لوحة الإدارة", public: "الموقع", ads: "الإعلانات", privacy: "سياسة الخصوصية", terms: "شروط الاستخدام", usernames: "الأسماء", health: "الفحص", other: "أخرى" };
  function viewSystem(main) {
    var hours = Number(sessionStorage.getItem("pk_hours") || 24) || 24;
    var seg = h("div", { class: "seg" });
    [[24, "24 ساعة"], [48, "48 ساعة"], [168, "7 أيام"]].forEach(function(x) {
      seg.appendChild(h("button", { class: x[0] === hours ? "on" : "", onclick: function() {
        try {
          sessionStorage.setItem("pk_hours", x[0]);
        } catch (e) {
        }
        render();
      } }, x[1]));
    });
    head(main, "الأخطاء واستقرار النظام", "ضغط الخادم، حالة كل جزء، الأخطاء والانهيارات من كل الهواتف", h("div", { class: "wrap-row" }, seg, h("button", { class: "btn", onclick: function() {
      load();
    } }, icon("refresh"), "تحديث")));
    var top = h("div", null, spinner());
    var errs = h("div", { class: "card" }, spinner());
    main.appendChild(top);
    main.appendChild(errs);
    function load() {
      api("/v1/admin/stats", { hours }).then(function(d) {
        drawStats(top, d);
      }).catch(function(e) {
        clear(top).appendChild(failBox(e, load));
      });
      loadErrors(errs);
    }
    load();
    every(6e4, load);
  }
  function sumOf(rows, f) {
    return rows.reduce(function(a, r) {
      return a + (Number(r[f]) || 0);
    }, 0);
  }
  function maxOf(rows, f) {
    return rows.reduce(function(a, r) {
      return Math.max(a, Number(r[f]) || 0);
    }, 0);
  }
  function drawStats(box, d) {
    clear(box);
    var all = d.series || [];
    var cur = all.slice(all.length / 2), prev = all.slice(0, all.length / 2);
    function agg(rows) {
      var req = sumOf(rows, "req"), s5 = sumOf(rows, "s5xx"), sess = sumOf(rows, "app_sessions"), crash = sumOf(rows, "app_crash");
      return { req, err: req ? s5 / req * 100 : 0, lat: req ? sumOf(rows, "ms_sum") / req : 0, slow: req ? (sumOf(rows, "lt3000") + sumOf(rows, "ge3000")) / req * 100 : 0, sess, cfree: sess ? Math.max(0, 100 - crash / sess * 100) : null, crash, anr: sumOf(rows, "app_anr"), reads: sumOf(rows, "fs_reads"), writes: sumOf(rows, "fs_writes"), kvw: sumOf(rows, "kv_put"), kvr: sumOf(rows, "kv_get"), r2: sumOf(rows, "r2_put") + sumOf(rows, "r2_get") + sumOf(rows, "r2_del"), fserr: sumOf(rows, "fs_err"), s4: sumOf(rows, "s4xx"), s429: sumOf(rows, "s429"), max: maxOf(rows, "ms_max") };
    }
    var a = agg(cur), b = agg(prev);
    var hl = d.health || {};
    var broken = ["firestore", "r2", "kv"].filter(function(k2) {
      return hl[k2] && !hl[k2].ok;
    });
    var level = "ok", why = [];
    if (broken.length) {
      level = "bad";
      why.push("لا يعمل: " + broken.join("، "));
    }
    if (a.err > 5) {
      level = "bad";
      why.push("أخطاء الخادم " + a.err.toFixed(1) + "%");
    } else if (a.err > 1) {
      if (level === "ok") level = "warn";
      why.push("أخطاء الخادم " + a.err.toFixed(1) + "%");
    }
    if (a.cfree != null && a.cfree < 95) {
      level = "bad";
      why.push("جلسات بلا انهيار " + a.cfree.toFixed(1) + "%");
    } else if (a.cfree != null && a.cfree < 99) {
      if (level === "ok") level = "warn";
      why.push("جلسات بلا انهيار " + a.cfree.toFixed(1) + "%");
    }
    if (a.lat > 1500) {
      if (level === "ok") level = "warn";
      why.push("الاستجابة بطيئة " + Math.round(a.lat) + "ms");
    }
    var day = agg(all.slice(-24));
    if (day.kvw > 800) {
      if (level === "ok") level = "warn";
      why.push("كتابات KV قريبة من الحد اليومي");
    }
    if (day.writes > 16e3 || day.reads > 4e4) {
      if (level === "ok") level = "warn";
      why.push("Firestore قريب من الحد المجاني اليومي");
    }
    var label = { ok: "كل الأنظمة تعمل بشكل طبيعي", warn: "يعمل، لكن يوجد ما يحتاج انتباه", bad: "توجد مشكلة الآن" }[level];
    box.appendChild(h("div", { class: "status-strip " + level }, h("span", { class: "dot " + (level === "ok" ? "green" : level === "warn" ? "amber" : "red") }), h("div", { class: "grow" }, h("b", null, label), why.length ? h("div", { class: "small" }, why.join(" · ")) : h("div", { class: "small" }, "آخر " + all.length / 2 + " ساعة"))));
    var hc = h("div", { class: "grid4" });
    [["Worker (الخادم)", hl.worker], ["Firestore (قاعدة البيانات)", hl.firestore], ["R2 (الصور)", hl.r2], ["KV (الحدود والحظر)", hl.kv]].forEach(function(x) {
      var v = x[1] || {};
      hc.appendChild(h("div", { class: "health" }, h("span", { class: "dot " + (v.ok === false ? "red" : v.ms > 800 ? "amber" : "green") }), h("div", { class: "grow" }, h("b", null, x[0]), h("span", { class: "small muted" }, v.ok === false ? "لا يستجيب: " + (v.error || "") : v.ms != null ? "يعمل · " + v.ms + "ms" : "يعمل"))));
    });
    box.appendChild(h("div", { class: "card" }, h("h2", null, "حالة كل جزء (فحص مباشر الآن)"), hc, h("div", { class: "small muted" }, "توكن Google: " + (hl.google && hl.google.expires_in ? "صالح لـ " + Math.round(hl.google.expires_in / 60) + " دقيقة" : "يُجدَّد عند الحاجة") + " · مهام تنظيف معلّقة: " + num(d.totals && d.totals.jobs) + " · نسخة الخادم الحالية تعمل منذ " + ago(d.server_copy && d.server_copy.started))));
    function trend(now, before, upIsBad, fmt) {
      if (!before && !now) return h("span", { class: "trend flat" }, "— 0");
      var diff = before ? (now - before) / before * 100 : 100;
      var dir = Math.abs(diff) < 2 ? "flat" : diff > 0 ? upIsBad ? "up-bad" : "up-good" : upIsBad ? "down-good" : "down-bad";
      return h("span", { class: "trend " + dir }, dir === "flat" ? "→" : diff > 0 ? "▲" : "▼", " " + Math.abs(diff).toFixed(0) + "% عن قبل" + (fmt ? " (" + fmt(before) + ")" : ""));
    }
    var k = h("div", { class: "grid4" });
    function kpi(labelText, value, tr, sub) {
      k.appendChild(h("div", { class: "kpi" }, h("div", { class: "label" }, labelText), h("div", { class: "value" }, value), tr, sub ? h("div", { class: "small muted" }, sub) : null));
    }
    kpi("الطلبات على الخادم", num(a.req), trend(a.req, b.req, false, num));
    kpi("أخطاء الخادم (5xx)", a.err.toFixed(2) + "%", trend(a.err, b.err, true), num(sumOf(cur, "s5xx")) + " طلب");
    kpi("متوسط زمن الاستجابة", Math.round(a.lat) + " ms", trend(a.lat, b.lat, true), "أبطأ طلب: " + num(a.max) + " ms");
    kpi("طلبات بطيئة (أكثر من 1 ثانية)", a.slow.toFixed(1) + "%", trend(a.slow, b.slow, true));
    kpi("جلسات التطبيق", num(a.sess), trend(a.sess, b.sess, false, num));
    kpi("جلسات بلا انهيار", a.cfree == null ? "—" : a.cfree.toFixed(2) + "%", a.cfree == null || b.cfree == null ? h("span", { class: "trend flat" }, "—") : trend(100 - a.cfree, 100 - b.cfree, true));
    kpi("الانهيارات", num(a.crash), trend(a.crash, b.crash, true, num), "تجمّد الشاشة (ANR): " + num(a.anr));
    kpi("رفض/حدود (4xx · 429)", num(a.s4) + " · " + num(a.s429), trend(a.s4, b.s4, true, num));
    box.appendChild(h("div", { class: "card" }, h("h2", null, "المؤشرات (مقارنة بالفترة التي قبلها)"), k));
    var lim = d.limits || {};
    function meter(name, used, max) {
      var p = max ? Math.min(100, used / max * 100) : 0;
      return h("div", { class: "col" }, h("div", { class: "row small" }, h("span", { class: "grow" }, name), h("span", { class: "ltr" }, num(used) + " / " + num(max))), h("div", { class: "bar-meter " + (p > 90 ? "bad" : p > 70 ? "warn" : "") }, h("span", { style: null })));
    }
    var meters = h("div", { class: "grid2" });
    [["طلبات الـ Worker اليوم", day.req, lim.worker_requests_day], ["قراءات Firestore", day.reads, lim.firestore_reads_day], ["كتابات Firestore", day.writes, lim.firestore_writes_day], ["قراءات KV", day.kvr, lim.kv_reads_day], ["كتابات KV", day.kvw, lim.kv_writes_day]].forEach(function(m) {
      var el = meter(m[0], m[1], m[2]);
      var p = m[2] ? Math.min(100, m[1] / m[2] * 100) : 0;
      el.querySelector(".bar-meter > span").style.width = p.toFixed(1) + "%";
      meters.appendChild(el);
    });
    var KVW = { rx: "التفاعلات", push: "تسجيل الإشعارات", vu: "رفع فيديو (قفل)", vslots: "رفع فيديو (أماكن)", an: "فحص التطبيق", google: "مفتاح Google", hms: "مفتاح Huawei", acc: "حسابات جديدة", kf: "دخول خاطئ", al: "دخول الداشبورد الخاطئ", ap: "كلمة سر الداشبورد الخاطئة", app: "نشر إصدار", rooms: "إعدادات المكالمات", pwa: "إعدادات الويب", banned: "قائمة الحظر", seen: "ترحيل قديم", pid: "ترحيل الأرقام", admin: "خروج الداشبورد", vapid: "مفتاح إشعارات الويب" };
    var kvParts = {};
    all.slice(-24).forEach(function(r) {
      Object.keys(r).forEach(function(k2) {
        if (k2.indexOf("kvw_") === 0) kvParts[k2.slice(4)] = (kvParts[k2.slice(4)] || 0) + (Number(r[k2]) || 0);
      });
    });
    var kvList = Object.keys(kvParts).filter(function(k2) {
      return kvParts[k2] > 0;
    }).sort(function(x, y) {
      return kvParts[y] - kvParts[x];
    });
    var kvLine = kvList.length ? "كتابات KV حسب السبب: " + kvList.map(function(k2) {
      return (KVW[k2] || k2) + " " + num(kvParts[k2]);
    }).join(" · ") : "كتابات KV حسب السبب: تظهر بعد أول ساعة من نشر وركر v28";
    box.appendChild(h("div", { class: "card" }, h("h2", null, "الاستهلاك خلال آخر 24 ساعة مقابل الحد المجاني"), meters, h("div", { class: "small muted" }, kvLine), h("div", { class: "small muted" }, "عمليات R2: " + num(day.r2) + " · أخطاء Firestore: " + num(day.fserr) + " · تشغيل الجدولة (Cron): " + num(sumOf(all.slice(-24), "cron_runs")) + (sumOf(all.slice(-24), "cron_runs") === 0 ? " ⚠️ الجدولة لا تعمل — فعّل Cron Trigger" : ""))));
    var hoursLabels = cur.map(function(r) {
      return r.hour.slice(8, 10);
    });
    box.appendChild(h("div", { class: "grid2" }, h("div", { class: "card" }, h("h2", null, "الطلبات بالساعة"), stackChart(hoursLabels, [{ name: "ناجح", color: "var(--accent)", values: cur.map(function(r) {
      return r.s2xx || 0;
    }) }, { name: "مرفوض 4xx", color: "var(--amber)", values: cur.map(function(r) {
      return (r.s4xx || 0) + (r.s429 || 0);
    }) }, { name: "خطأ خادم 5xx", color: "var(--red)", values: cur.map(function(r) {
      return r.s5xx || 0;
    }) }])), h("div", { class: "card" }, h("h2", null, "زمن الاستجابة (ms)"), lineChart(hoursLabels, [{ name: "المتوسط", color: "var(--accent)", values: cur.map(function(r) {
      return r.req ? (r.ms_sum || 0) / r.req : 0;
    }) }, { name: "الأبطأ", color: "var(--muted)", values: cur.map(function(r) {
      return r.ms_max || 0;
    }) }])), h("div", { class: "card" }, h("h2", null, "مشاكل التطبيق بالساعة"), stackChart(hoursLabels, [{ name: "انهيار", color: "var(--red)", values: cur.map(function(r) {
      return r.app_crash || 0;
    }) }, { name: "تجمّد", color: "var(--amber)", values: cur.map(function(r) {
      return r.app_anr || 0;
    }) }, { name: "خطأ", color: "var(--accent)", values: cur.map(function(r) {
      return (r.app_error || 0) + (r.app_net || 0);
    }) }])), h("div", { class: "card" }, h("h2", null, "Firestore بالساعة"), stackChart(hoursLabels, [{ name: "قراءات", color: "var(--accent)", values: cur.map(function(r) {
      return r.fs_reads || 0;
    }) }, { name: "كتابات", color: "var(--amber)", values: cur.map(function(r) {
      return r.fs_writes || 0;
    }) }, { name: "أخطاء", color: "var(--red)", values: cur.map(function(r) {
      return r.fs_err || 0;
    }) }]))));
    var groups = Object.keys(GROUP_NAMES).map(function(g) {
      return { g, req: sumOf(cur, "req_" + g), err: sumOf(cur, "err_" + g), ms: sumOf(cur, "ms_" + g), preq: sumOf(prev, "req_" + g) };
    }).filter(function(x) {
      return x.req > 0;
    }).sort(function(x, y) {
      return y.req - x.req;
    });
    box.appendChild(h("div", { class: "card" }, h("h2", null, "ماذا يعمل وماذا لا (حسب كل جزء)"), groups.length ? h("div", { class: "scroll-x" }, h("table", { class: "tbl" }, h("thead", null, h("tr", null, ["", "الجزء", "الطلبات", "التغيّر", "أخطاء 5xx", "المتوسط"].map(function(t) {
      return h("th", null, t);
    }))), h("tbody", null, groups.map(function(x) {
      var e = x.req ? x.err / x.req * 100 : 0;
      var avg = x.req ? x.ms / x.req : 0;
      return h("tr", null, h("td", null, h("span", { class: "dot " + (e > 5 ? "red" : e > 1 || avg > 1500 ? "amber" : "green") })), h("td", null, GROUP_NAMES[x.g] || x.g), h("td", null, num(x.req)), h("td", null, trend(x.req, x.preq, false)), h("td", null, x.err ? chip(num(x.err) + " (" + e.toFixed(1) + "%)", e > 5 ? "red" : "amber") : chip("0", "green")), h("td", { class: "ltr" }, Math.round(avg) + " ms"));
    })))) : h("div", { class: "empty" }, "لا توجد طلبات في هذه الفترة.")));
    var codes = {};
    cur.forEach(function(r) {
      Object.keys(r).forEach(function(f) {
        if (f.indexOf("code_") === 0) codes[f.slice(5)] = (codes[f.slice(5)] || 0) + Number(r[f] || 0);
      });
    });
    var cl = Object.keys(codes).sort(function(x, y) {
      return codes[y] - codes[x];
    }).slice(0, 12);
    var cf = d.cloudflare || {};
    box.appendChild(h("div", { class: "grid2" }, h("div", { class: "card" }, h("h2", null, "أكثر رموز الرفض والأخطاء"), cl.length ? h("div", { class: "wrap-row" }, cl.map(function(c) {
      return chip(c + " × " + num(codes[c]), /store|server|unhandled/.test(c) ? "red" : /rate_limited|banned/.test(c) ? "amber" : "");
    })) : h("div", { class: "empty" }, "لا شيء."), sumOf(cur, "unhandled") ? h("p", { class: "small" }, chip("أخطاء غير متوقعة في الكود: " + num(sumOf(cur, "unhandled")), "red")) : null), h("div", { class: "card" }, h("h2", null, "أرقام Cloudflare للـ Worker"), !cf.configured ? h("div", { class: "small muted" }, "اختياري: أضف CF_API_TOKEN و CF_ACCOUNT_ID في الـ Worker لترى زمن المعالج (CPU) والطلبات من Cloudflare نفسها.") : cf.ok === false ? h("div", { class: "small" }, chip("تعذّر: " + (cf.error || ""), "red")) : h("table", { class: "tbl" }, h("thead", null, h("tr", null, ["الحالة", "الطلبات", "الأخطاء", "طلبات فرعية", "CPU p50", "CPU p99"].map(function(t) {
      return h("th", null, t);
    }))), h("tbody", null, (cf.rows || []).map(function(r) {
      return h("tr", null, h("td", null, r.status), h("td", null, num(r.requests)), h("td", null, num(r.errors)), h("td", null, num(r.subrequests)), h("td", { class: "ltr" }, (r.cpu_p50 || 0).toFixed(1) + " µs"), h("td", { class: "ltr" }, (r.cpu_p99 || 0).toFixed(1) + " µs"));
    }))))));
  }
  function axisLabels(svg, labels, w, hgt, pad) {
    var step = Math.max(1, Math.ceil(labels.length / 12));
    labels.forEach(function(l, i) {
      if (i % step) return;
      var x = pad + (i + 0.5) * ((w - pad * 2) / labels.length);
      var t = svgEl("text", { x, y: hgt - 4, "text-anchor": "middle" });
      t.textContent = l;
      svg.appendChild(t);
    });
  }
  function scaleMax(v) {
    if (v <= 5) return 5;
    var p = Math.pow(10, Math.floor(Math.log10(v)));
    return Math.ceil(v / p) * p;
  }
  function legend(series) {
    return h("div", { class: "legend" }, series.map(function(s) {
      var i = h("i");
      i.style.background = s.color;
      return h("span", null, i, s.name);
    }));
  }
  function stackChart(labels, series) {
    var w = 600, hgt = 170, pad = 28, bottom = 18;
    var totals = labels.map(function(_, i) {
      return series.reduce(function(a, s) {
        return a + (s.values[i] || 0);
      }, 0);
    });
    var max = scaleMax(Math.max.apply(null, totals.concat([1])));
    var svg = svgEl("svg", { viewBox: "0 0 " + w + " " + hgt, class: "chart", preserveAspectRatio: "none", direction: "ltr" });
    [0, 0.5, 1].forEach(function(f) {
      var y = hgt - bottom - f * (hgt - bottom - 8);
      svg.appendChild(svgEl("line", { x1: pad, x2: w - 4, y1: y, y2: y, class: "axis" }));
      var t = svgEl("text", { x: 2, y: y + 3 });
      t.textContent = num(max * f);
      svg.appendChild(t);
    });
    var bw = (w - pad - 4) / labels.length;
    labels.forEach(function(_, i) {
      var y = hgt - bottom;
      series.forEach(function(s) {
        var v = s.values[i] || 0;
        var bh = v / max * (hgt - bottom - 8);
        if (bh > 0) {
          var r = svgEl("rect", { x: pad + i * bw + bw * 0.15, y: y - bh, width: Math.max(1, bw * 0.7), height: bh, rx: 2, fill: s.color });
          var tt = svgEl("title");
          tt.textContent = labels[i] + ":00 · " + s.name + ": " + num(v);
          r.appendChild(tt);
          svg.appendChild(r);
          y -= bh;
        }
      });
    });
    axisLabels(svg, labels, w, hgt, pad);
    return h("div", null, svg, legend(series));
  }
  function lineChart(labels, series) {
    var w = 600, hgt = 170, pad = 28, bottom = 18;
    var max = scaleMax(Math.max.apply(null, series.reduce(function(a, s) {
      return a.concat(s.values);
    }, [1])));
    var svg = svgEl("svg", { viewBox: "0 0 " + w + " " + hgt, class: "chart", preserveAspectRatio: "none" });
    [0, 0.5, 1].forEach(function(f) {
      var y = hgt - bottom - f * (hgt - bottom - 8);
      svg.appendChild(svgEl("line", { x1: pad, x2: w - 4, y1: y, y2: y, class: "axis" }));
      var t = svgEl("text", { x: 2, y: y + 3 });
      t.textContent = num(max * f);
      svg.appendChild(t);
    });
    var bw = (w - pad - 4) / labels.length;
    series.forEach(function(s) {
      var pts = s.values.map(function(v, i) {
        return (pad + (i + 0.5) * bw).toFixed(1) + "," + (hgt - bottom - v / max * (hgt - bottom - 8)).toFixed(1);
      });
      svg.appendChild(svgEl("polyline", { points: pts.join(" "), fill: "none", stroke: s.color, "stroke-width": 2, "stroke-linejoin": "round" }));
    });
    axisLabels(svg, labels, w, hgt, pad);
    return h("div", null, svg, legend(series));
  }
  function loadErrors(box) {
    var state = { pf: "android", level: "all", status: "active", q: "", sort: "severity" };
    api("/v1/admin/errors").then(function(d) {
      var groups = d.groups || [];
      clear(box);
      var pfs = h("div", { class: "seg" }), lv = h("div", { class: "seg" }), st = h("div", { class: "seg" }), so = h("div", { class: "seg" });
      var q = h("input", { class: "input", placeholder: "بحث في النوع أو الرسالة أو المكان" });
      function segs(el, items, key) {
        clear(el);
        items.forEach(function(x) {
          el.appendChild(h("button", { class: state[key] === x[0] ? "on" : "", onclick: function() {
            state[key] = x[0];
            segs(el, items, key);
            draw();
          } }, x[1]));
        });
      }
      var nA = groups.filter(function(g) {
        return g.platform !== "ios";
      }).length, nI = groups.length - nA;
      segs(pfs, [["android", "Android (" + nA + ")"], ["ios", "iPhone · PWA (" + nI + ")"]], "pf");
      segs(lv, [["all", "الكل"], ["crash", "انهيار"], ["anr", "تجمّد"], ["error", "خطأ"], ["caught", "مُعالَج"], ["net", "اتصال"], ["warn", "تحذير"]], "level");
      segs(st, [["active", "مفتوح + عاد"], ["resolved", "محلول"], ["muted", "مكتوم"], ["any", "الكل"]], "status");
      segs(so, [["severity", "الأخطر"], ["last", "الأحدث"], ["count", "الأكثر"], ["devices", "أكثر هواتف"]], "sort");
      q.addEventListener("input", function() {
        state.q = q.value.trim().toLowerCase();
        draw();
      });
      var list = h("div", { class: "list" });
      var idaBtn = h("button", { class: "btn", onclick: function() {
        idaExport(groups, idaBtn);
      } }, "تحميل ملف IDA (JSON)");
      box.appendChild(h("div", { class: "wrap-row" }, h("h2", { class: "grow" }, "الأخطاء والانهيارات (" + groups.length + " نوع)"), idaBtn));
      box.appendChild(h("div", { class: "col" }, h("div", { class: "wrap-row" }, pfs), h("div", { class: "wrap-row" }, lv), h("div", { class: "wrap-row" }, st, so), q));
      box.appendChild(list);
      function draw() {
        clear(list);
        var rows = groups.filter(function(g) {
          if ((g.platform === "ios" ? "ios" : "android") !== state.pf) return false;
          if (state.level !== "all" && g.level !== state.level) return false;
          if (state.status === "active" && !(g.status === "open" || g.status === "regressed")) return false;
          if (state.status === "resolved" && g.status !== "resolved") return false;
          if (state.status === "muted" && g.status !== "muted") return false;
          if (state.q && (g.type + " " + g.message + " " + g.where).toLowerCase().indexOf(state.q) < 0) return false;
          return true;
        }).sort(function(x, y) {
          return state.sort === "count" ? y.count - x.count : state.sort === "devices" ? y.devices - x.devices : state.sort === "severity" ? SEV_RANK[x.severity] - SEV_RANK[y.severity] || y.last - x.last : y.last - x.last;
        });
        if (!rows.length) return list.appendChild(h("div", { class: "empty" }, "لا توجد أخطاء هنا 🎉"));
        rows.slice(0, 200).forEach(function(g) {
          var s = STATUS[g.status] || [g.status, ""];
          list.appendChild(h("div", { class: "item", onclick: function() {
            errorDrawer(g, function() {
              loadErrors(box);
            });
          } }, chip(LEVELS[g.level] || g.level, LEVEL_CHIP[g.level]), chip((SEVERITY[g.severity] || SEVERITY.low)[0], (SEVERITY[g.severity] || SEVERITY.low)[1]), h("div", { class: "grow" }, h("div", { class: "mono ellipsis ltr" }, g.type.split(".").pop() + (g.where ? "  @ " + g.where : "")), h("div", { class: "small muted ellipsis", dir: "auto" }, g.message || "—")), h("div", { class: "col small", title: "مرات / هواتف" }, h("b", { class: "ltr" }, "× " + num(g.count)), h("span", { class: "muted" }, num(g.devices) + " هاتف")), h("div", { class: "col small" }, chip(s[0], s[1]), h("span", { class: "muted" }, ago(g.last)))));
        });
      }
      draw();
    }).catch(function(e) {
      clear(box).appendChild(failBox(e, function() {
        loadErrors(box);
      }));
    });
  }
  function idaExport(groups, btn) {
    var order = { crash: 0, anr: 1, error: 2, caught: 3, net: 4, warn: 5 };
    var pick = groups.filter(function(g) {
      return g.status === "open" || g.status === "regressed";
    }).sort(function(x, y) {
      return (order[x.level] == null ? 9 : order[x.level]) - (order[y.level] == null ? 9 : order[y.level]) || y.count - x.count;
    }).slice(0, 80);
    var out = [], i = 0;
    btn.disabled = true;
    function next() {
      if (i >= pick.length) return done();
      btn.textContent = "جارٍ التجهيز… " + (i + 1) + "/" + pick.length;
      var g = pick[i++];
      api("/v1/admin/errors/detail", { id: g.id }).then(function(d) {
        out.push({ group: d.group || g, sample: d.sample || null });
      }).catch(function() {
        out.push({ group: g, sample: null });
      }).then(next);
    }
    function done() {
      var file = {
        what_is_this: "Passkal IDA file: every open error and crash of the Passkal Android/iPhone app, exported from the admin dashboard for analysis by an AI assistant or a developer.",
        how_to_read: "Each item is one error group: level (crash = the app closed with a Java/Kotlin error, anr = frozen, error, caught = handled, net = network, warn = warning; exit_while_in_use = the app ended with no Java error: native crash or killed by the system), type, message, where (the code place), count (times), devices (phones), versions, first/last seen, status. 'sample' is the latest report: the stack trace (class names are shrunk by R8, use the mapping file of that version to read them), the last steps before the error (breadcrumbs, oldest first) and the phone's state.",
        ask: "Find the root cause of each crash from its stack and last steps, say which file/function in the Passkal source (package com.Passkalchannel) it most likely comes from, and propose a minimal fix. Start with crashes, then freezes, then errors.",
        app: "Passkal (Kotlin, package com.Passkalchannel), server: Cloudflare Worker + Firestore",
        exported_at: new Date().toISOString(),
        count: out.length,
        errors: out
      };
      var blob = new Blob([JSON.stringify(file, null, 2)], { type: "application/json" });
      var a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = "Passkal-IDA-" + new Date().toISOString().slice(0, 10) + ".json";
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(function() {
        URL.revokeObjectURL(a.href);
      }, 4000);
      btn.disabled = false;
      btn.textContent = "تحميل ملف IDA (JSON)";
    }
    next();
  }
  function errorDrawer(g, after) {
    var shade = h("div", { class: "shade" });
    var dr = h("div", { class: "drawer" }, spinner());
    shade.appendChild(dr);
    shade.addEventListener("click", function(e) {
      if (e.target === shade) shade.remove();
    });
    document.body.appendChild(shade);
    api("/v1/admin/errors/detail", { id: g.id }).then(function(d) {
      var x = d.group, smp = d.sample;
      var s = STATUS[x.status] || [x.status, ""];
      clear(dr);
      function mark(st, label, cls) {
        return h("button", { class: "btn " + (cls || ""), onclick: function() {
          api("/v1/admin/errors/mark", { id: x.id, status: st }).then(function() {
            toast("تم");
            shade.remove();
            after();
          }).catch(function(e) {
            toast(errText(e), true);
          });
        } }, label);
      }
      add(dr, [h("div", { class: "row" }, h("button", { class: "icon-btn", onclick: function() {
        shade.remove();
      } }, icon("close")), h("h2", { class: "grow mono ltr ellipsis" }, x.type || "—")), h("div", { class: "wrap-row" }, chip(LEVELS[x.level] || x.level, LEVEL_CHIP[x.level]), chip(s[0], s[1]), chip("× " + num(x.count)), chip(num(x.devices) + " هاتف")), h("p", { dir: "auto" }, x.message || "—")]);
      var kv = h("dl", { class: "kv" });
      function row(k, v) {
        kv.appendChild(h("dt", null, k));
        kv.appendChild(h("dd", null, v == null || v === "" ? "—" : v));
      }
      row("المكان", h("span", { class: "mono ltr" }, x.where));
      row("الشاشة", x.screen);
      row("أول ظهور", fmtDate(x.first));
      row("آخر ظهور", fmtDate(x.last) + " (" + ago(x.last) + ")");
      if (x.resolved) row("عُلّم محلولاً", fmtDate(x.resolved));
      row("إصدارات التطبيق", x.versions.join("، "));
      row("المنصة", x.platform === "ios" ? "iPhone (PWA)" : "Android");
      row("آخر هاتف", x.model + (x.platform === "ios" ? " · iOS " : " · Android ") + x.android + " · " + flag(x.country) + " " + country(x.country));
      row("موديلات الهواتف", x.models.join("، "));
      dr.appendChild(h("div", { class: "card" }, kv));
      var stack = (smp && smp.event && smp.event.stack && smp.event.stack.length ? smp.event.stack : x.top) || [];
      dr.appendChild(h("div", { class: "card" }, h("h2", null, "مسار الخطأ (Stack)"), h("div", { class: "stack" }, stack.join("\n") || "—")));
      if (smp && smp.event) {
        let exRow = function(k, v) {
          ex.appendChild(h("dt", null, k));
          ex.appendChild(h("dd", { class: "mono" }, v == null || v === "" ? "—" : String(v)));
        };
        var ev = smp.event;
        if (ev.crumbs && ev.crumbs.length) dr.appendChild(h("div", { class: "card" }, h("h2", null, "آخر الخطوات قبل الخطأ"), h("ol", { class: "crumbs" }, ev.crumbs.map(function(c) {
          return h("li", null, c.replace(/^\d+:/, ""));
        }))));
        var ex = h("dl", { class: "kv" });
        var dev = smp.device || {};
        exRow("الهاتف", (dev.maker || "") + " " + (dev.model || ""));
        exRow("Android", (dev.android || "") + " (SDK " + (dev.sdk || "") + ") · " + (dev.abi || ""));
        exRow("الذاكرة الكلية", dev.ram ? dev.ram + " MB" : "");
        exRow("الإصدار", (smp.app && smp.app.version) + " (" + (smp.app && smp.app.code) + ")");
        exRow("الخيط", ev.thread);
        exRow("ذاكرة متاحة للتطبيق", ev.mem ? ev.mem + " MB" : "");
        exRow("مسجّل دخول", smp.signed_in ? "نعم" : "لا");
        exRow("الوقت", smp.at);
        var EXTRA = { severity: "الخطورة", pss_mb: "ذاكرة التطبيق عند الإغلاق MB", rss_mb: "RSS MB", importance: "حالة التطبيق", status: "رمز الخروج", heap_used_mb: "ذاكرة مستخدمة MB", heap_max_mb: "أقصى ذاكرة MB", ram_free_mb: "رام متاحة للهاتف MB", ram_low: "ذاكرة منخفضة", storage_free_mb: "مساحة فارغة MB", battery: "البطارية %", charging: "يشحن", power_save: "توفير الطاقة", network: "الشبكة", screen: "الشاشة", orientation: "الاتجاه", font_scale: "حجم الخط", dark: "الوضع الداكن", locale: "لغة الهاتف", app_lang: "لغة التطبيق", open_for_s: "مدة فتح التطبيق (ث)", signed_in: "مسجّل دخول", screens_open: "الشاشات المفتوحة", threads: "عدد الخيوط", thread: "الخيط", fingerprint: "بصمة النظام", cold_start_ms: "زمن الفتح ms" };
        Object.keys(ev.extra || {}).forEach(function(kk) {
          exRow(EXTRA[kk] || kk, ev.extra[kk]);
        });
        dr.appendChild(h("div", { class: "card" }, h("h2", null, "حالة الهاتف لحظة الخطأ"), ex));
      } else {
        dr.appendChild(h("div", { class: "card small muted" }, "التقرير الكامل غير متوفر لهذا النوع."));
      }
      dr.appendChild(h("div", { class: "wrap-row" }, x.status !== "resolved" ? mark("resolved", "علّمه محلولاً", "primary") : null, x.status !== "muted" ? mark("muted", "اكتمه (لا يهم)", "") : null, x.status !== "open" ? mark("open", "إعادة فتح", "ghost") : null, h("button", { class: "btn ghost", onclick: function() {
        copy(stack.join("\n"));
      } }, icon("copy"), "نسخ الـ Stack")));
    }).catch(function(e) {
      clear(dr).appendChild(failBox(e));
    });
  }
  var AD_REASONS = { repeat: "إعلان مكرر", spam: "إعلان مزعج (سبام)", scam: "احتيال أو نصب", adult: "محتوى غير لائق", misleading: "مضلل", other: "سبب آخر" };
  function viewAdReports(main) {
    head(main, "بلاغات الإعلانات", "بلاغات المستخدمين على الإعلانات، مجمّعة لكل إعلان. اسم المبلّغ لا يُحفظ ولا يُعرض. الإعلان يختفي فوراً عند من بلّغ عنه.");
    var box = h("div", null, spinner());
    main.appendChild(box);
    function load() {
      api("/v1/admin/ads/reports").then(function(d) {
        clear(box);
        var list = d.ads || [];
        if (!list.length) return box.appendChild(h("div", { class: "card empty" }, "لا توجد بلاغات جديدة على الإعلانات."));
        list.forEach(function(g) {
          var reasons = Object.keys(g.reasons).sort(function(a, b) {
            return g.reasons[b] - g.reasons[a];
          });
          var live = g.status === "active" && g.until > Date.now();
          box.appendChild(h("div", { class: "card" }, h("div", { class: "row" }, h("div", { class: "grow" }, h("b", { dir: "auto" }, g.title || "إعلان محذوف"), h("div", { class: "small muted" }, g.count + " بلاغ · آخرها " + ago(g.last))), chip(live ? "يعمل" : "متوقف", live ? "green" : "")), h("div", { class: "wrap-row" }, reasons.map(function(k) {
            return chip((AD_REASONS[k] || k) + " × " + g.reasons[k], k === "scam" || k === "adult" ? "red" : "");
          })), h("div", { class: "wrap-row" }, live ? h("button", { class: "btn danger", onclick: function() {
            confirmBox("إيقاف الإعلان", "يتوقف الإعلان فوراً عند الجميع.", "إيقاف", true).then(function(ok) {
              if (ok) api("/v1/admin/ads/stop", { id: g.ad }).then(function() {
                toast("أُوقف الإعلان");
                load();
              }).catch(function(e) {
                toast(errText(e), true);
              });
            });
          } }, "إيقاف الإعلان") : null, h("button", { class: "btn ghost", onclick: function() {
            api("/v1/admin/ads/reports/close", { id: g.ad }).then(function() {
              toast("تمت المراجعة");
              load();
            }).catch(function(e) {
              toast(errText(e), true);
            });
          } }, "تمت المراجعة"))));
        });
      }).catch(function(e) {
        clear(box).appendChild(failBox(e, load));
      });
    }
    load();
  }
  function viewReports(main) {
    head(main, "البلاغات", "مصنّفة حسب الخطورة لكل قناة. اسم المبلّغ لا يُعرض أبداً.");
    var box = h("div", null, spinner());
    main.appendChild(box);
    function load() {
      api("/v1/admin/reports").then(function(d) {
        clear(box);
        var list = d.channels || [];
        counts.reports = list.reduce(function(a, r) {
          return a + r.count;
        }, 0);
        if (!list.length) return box.appendChild(h("div", { class: "card empty" }, "لا توجد بلاغات جديدة."));
        list.forEach(function(r) {
          var reasons = Object.keys(r.reasons).sort(function(a, b) {
            return r.reasons[b] - r.reasons[a];
          });
          box.appendChild(h("div", { class: "card" }, h("div", { class: "row" }, h("span", { class: "sev s" + r.severity, title: SEV[r.severity] }, r.severity), h("div", { class: "grow" }, h("b", null, r.title || (r.removed ? "قناة محذوفة" : "—")), h("div", { class: "small muted" }, (r.username ? "passkal/" + r.username : r.is_public ? "" : "قناة خاصة") + " · " + SEV[r.severity] + " · " + r.count + " بلاغ · آخرها " + ago(r.last))), r.removed ? chip(r.removed === "violation" ? "محذوفة لمخالفة" : r.removed === "gone" ? "غير موجودة" : "محذوفة", "") : null), h("div", { class: "wrap-row" }, reasons.map(function(k) {
            return chip((REASONS[k] || k) + " × " + r.reasons[k], (SEV_OF[k] || 1) >= 4 ? "red" : (SEV_OF[k] || 1) === 3 ? "amber" : "");
          })), r.notes.length ? h("div", { class: "col" }, r.notes.map(function(n) {
            return h("div", { class: "bubble small", dir: "auto" }, "«" + n + "»");
          })) : null, r.users && Object.keys(r.users).length ? h("div", { class: "wrap-row" }, h("span", { class: "small muted" }, "حسابات مُبلَّغ عنها من التعليقات:"), Object.keys(r.users).map(function(u) {
            return h("button", { class: "btn", onclick: function() {
              go("#/user/" + u);
            } }, u.slice(0, 10) + "… × " + r.users[u]);
          })) : null, h("div", { class: "wrap-row" }, h("button", { class: "btn primary", onclick: function() {
            go("#/channel/" + r.channel);
          } }, "فتح القناة"), r.owner && r.owner !== "__admin__" ? h("button", { class: "btn", onclick: function() {
            go("#/user/" + r.owner);
          } }, "صاحبها وحسابه") : null, h("button", { class: "btn ghost", onclick: function() {
            confirmBox("إغلاق البلاغات", "تُعلَّم بلاغات هذه القناة كمراجَعة وتختفي من هنا.", "إغلاق", false).then(function(ok) {
              if (ok) api("/v1/admin/reports/close", { channel: r.channel }).then(function() {
                toast("أُغلقت");
                load();
              }).catch(function(e) {
                toast(errText(e), true);
              });
            });
          } }, "تمت المراجعة"))));
        });
      }).catch(function(e) {
        clear(box).appendChild(failBox(e, load));
      });
    }
    load();
  }
  var SEV_OF = { acc_threat: 5, msg_threat: 5, con_violence: 5, con_illegal: 5, acc_doxx: 5, msg_info: 4, acc_fraud: 4, msg_scam: 4, con_hate: 4, acc_harass: 4, msg_harass: 4, con_media: 4, acc_abuse: 3, con_violating: 3, acc_inapp: 3, acc_unethical: 3, acc_fake: 3, con_fake: 3, msg_links: 3, oth_privacy: 3 };
  var LEGAL = { privacy: { title: "سياسة الخصوصية", ar: "اكتب سياسة الخصوصية بالعربية…", en: "Write the privacy policy in English…" }, terms: { title: "شروط الاستخدام", ar: "اكتب شروط الاستخدام بالعربية…", en: "Write the terms of use in English…" } };
  function mb(n) {
    return (n / 1048576).toFixed(1) + " MB";
  }
  function viewApp(main) {
    head(main, "رفع التطبيق", "ارفع APK موقّع بمفتاحك. السيرفر يتأكد من التوقيع قبل ما ينشره، ويظهر فوراً في صفحة التحميل. التخزين يحتفظ بآخر إصدار فقط: كل النسخ القديمة تنحذف تلقائياً مع كل رفع.");
    var now = h("div", { class: "card col" }, h("p", { class: "muted" }, "جارِ التحميل…"));
    main.appendChild(now);
    var current = null;
    function drawNow(d) {
      current = d && !d.none ? d : null;
      clear(now);
      now.appendChild(h("h3", null, "الإصدار المنشور"));
      if (!current) {
        now.appendChild(h("p", { class: "muted" }, "لا يوجد إصدار منشور بعد."));
        return;
      }
      var kv = h("dl", { class: "kv" });
      function row(k, v, mono) {
        kv.appendChild(h("dt", null, k));
        kv.appendChild(h("dd", { class: mono ? "mono ltr" : "" }, v == null || v === "" ? "—" : v));
      }
      row("الإصدار", current.name + "  (" + current.code + ")", true);
      row("الحجم", mb(current.size), true);
      row("تاريخ النشر", fmtDate(current.at));
      row("بصمة التوقيع", current.sig.slice(0, 16) + "…", true);
      row("SHA-256", current.sha256.slice(0, 16) + "…", true);
      row("أقل إصدار مسموح", current.min ? String(current.min) : "كل الإصدارات تعمل", true);
      row("ملاحظات", current.notes);
      row("التحميل من الموقع", current.site_on === false ? "متوقف" : "شغّال");
      row("Google Play", current.links && current.links.gp, true);
      row("AppGallery", current.links && current.links.ag, true);
      row("مطابقة Cloudflare و Firestore", current.agree === true ? "✓ متطابقة" : current.agree === false ? "✗ غير متطابقة" : "—");
      now.appendChild(kv);
      gp.value = current.links && current.links.gp || "";
      ag.value = current.links && current.links.ag || "";
      siteOff.checked = current.site_on === false;
      syncSwitch();
      now.appendChild(h("div", { class: "row" }, h("span", { class: "grow" }), h("a", { href: "/download", target: "_blank", rel: "noopener" }, "فتح صفحة التحميل")));
    }
    function load() {
      fetch(API + "/v1/public/app", { credentials: "omit", cache: "no-store" }).then(function(r) {
        return r.json();
      }).then(drawNow).catch(function() {
        clear(now);
        now.appendChild(failBox(new ApiErr("network"), load));
      });
    }
    var gp = h("input", { class: "input ltr", placeholder: "https://play.google.com/store/apps/details?id=com.Passkalchannel" });
    var ag = h("input", { class: "input ltr", placeholder: "https://appgallery.huawei.com/app/C..." });
    var siteOff = h("input", { type: "checkbox" });
    var switchNote = h("span", { class: "small muted" });
    function syncSwitch() {
      var any = !!(gp.value.trim() || ag.value.trim());
      siteOff.disabled = !any;
      if (!any) siteOff.checked = false;
      switchNote.textContent = any ? "" : "لازم تضيف رابط Google Play أو AppGallery قبل إيقاف التحميل من الموقع.";
    }
    gp.addEventListener("input", syncSwitch);
    ag.addEventListener("input", syncSwitch);
    var saveLinks = h("button", { class: "btn primary", onclick: function() {
      var body = { gp: gp.value.trim(), ag: ag.value.trim(), site_on: !siteOff.checked };
      var msg = body.site_on ? "تُحفظ روابط المتاجر، ويبقى التحميل من الموقع متاحاً." : "سيتوقف التحميل من الموقع، والتطبيق يوجّه المستخدمين للمتجر للتحديث.";
      confirmBox("روابط المتاجر", msg, "حفظ", !body.site_on).then(function(ok) {
        if (!ok) return;
        saveLinks.disabled = true;
        api("/v1/admin/app/links", body).then(function(d) {
          toast("حُفظ");
          drawNow(d);
        }).catch(function(e) {
          toast(errText(e), true);
        }).then(function() {
          saveLinks.disabled = false;
        });
      });
    } }, "حفظ الروابط");
    main.appendChild(h("div", { class: "card col" }, h("h3", null, "روابط المتاجر"), h("p", { class: "small muted" }, "بعد قبول نسختنا في Google Play أو AppGallery، ضع الرابط هنا. يُحدَّث التطبيق من المتجر نفسه الذي ثُبّت منه."), h("div", { class: "field" }, h("label", null, "رابط Google Play"), gp), h("div", { class: "field" }, h("label", null, "رابط AppGallery"), ag), h("label", { class: "row" }, siteOff, h("span", null, "إيقاف التحميل من الموقع (يبقى التحديث من المتاجر فقط)")), switchNote, h("div", { class: "row" }, h("span", { class: "grow" }), saveLinks)));
    syncSwitch();
    var pwaOn = h("input", { type: "checkbox" });
    var pwaNote = h("input", { class: "input", maxLength: 300, placeholder: "الميزة حالياً بوضع صيانة يرجى الانتظار" });
    var pwaState = h("span", { class: "small muted" }, "…");
    function pwaDraw(d) {
      pwaOn.checked = d.on !== false;
      pwaNote.value = d.note || "";
      pwaState.textContent = d.on !== false ? "شغّالة لمستخدمي iPhone" : "بوضع صيانة: مستخدمو iPhone يشوفون رسالة الصيانة";
    }
    api("/v1/admin/pwa/get", {}).then(pwaDraw).catch(function() {
      pwaState.textContent = "تعذّر التحميل";
    });
    var pwaSave = h("button", { class: "btn primary", onclick: function() {
      var body = { on: pwaOn.checked, note: pwaNote.value.trim() };
      confirmBox("نسخة iPhone (PWA)", body.on ? "ستعمل النسخة لجميع مستخدمي iPhone." : "سيرى جميع مستخدمي iPhone رسالة الصيانة فوراً (خلال 15 ثانية).", "حفظ", !body.on).then(function(ok) {
        if (!ok) return;
        pwaSave.disabled = true;
        api("/v1/admin/pwa", body).then(function(d) {
          toast("حُفظ");
          pwaDraw(d);
        }).catch(function(e) {
          toast(errText(e), true);
        }).then(function() {
          pwaSave.disabled = false;
        });
      });
    } }, "حفظ");
    main.appendChild(h("div", { class: "card col" }, h("h3", null, "نسخة iPhone (PWA)"), h("p", { class: "small muted" }, "passkalcom.web.app/apple: تشتغل فقط على Safari بالآيفون. إيقافها يحطها بوضع صيانة بدون ما يأثر على Android."), h("label", { class: "row" }, pwaOn, h("span", null, "تشغيل نسخة iPhone")), h("div", { class: "field" }, h("label", null, "رسالة الصيانة (اختياري)"), pwaNote), h("div", { class: "row" }, pwaState, h("span", { class: "grow" }), pwaSave)));
    var file = h("input", { type: "file", accept: ".apk,application/vnd.android.package-archive", class: "input" });
    var name = h("input", { class: "input ltr", placeholder: "يُقرأ من الملف تلقائياً", maxLength: 20, readOnly: true });
    var code = h("input", { class: "input ltr", type: "number", placeholder: "يُقرأ من الملف تلقائياً", readOnly: true });
    var pkg = h("input", { class: "input ltr", placeholder: "يُقرأ من الملف تلقائياً", readOnly: true });
    var size = h("input", { class: "input ltr", placeholder: "—", readOnly: true });
    var sha = h("input", { class: "input ltr mono", placeholder: "—", readOnly: true });
    file.addEventListener("change", function() {
      var f = file.files && file.files[0];
      name.value = "";
      code.value = "";
      pkg.value = "";
      size.value = "";
      sha.value = "";
      if (!f) return;
      size.value = mb(f.size);
      f.arrayBuffer().then(function(ab) {
        var b = new Uint8Array(ab);
        crypto.subtle.digest("SHA-256", ab).then(function(d) {
          sha.value = Array.from(new Uint8Array(d)).map(function(x) {
            return x.toString(16).padStart(2, "0");
          }).join("");
        });
        return apkManifest(b);
      }).then(function(m) {
        if (!m || !m.code) return toast("ما قدرت أقرأ معلومات التطبيق من الملف", true);
        name.value = m.name || String(m.code);
        code.value = String(m.code);
        pkg.value = m.pkg || "";
        if (m.pkg && m.pkg !== "com.Passkalchannel") toast("هذا ليس تطبيق Passkal (" + m.pkg + ")", true);
        if (current && m.code <= current.code) toast(ERR.version_old, true);
      }).catch(function() {
        toast("ما قدرت أقرأ الملف", true);
      });
    });
    var notes = h("textarea", { class: "textarea", rows: 3, maxLength: 500, placeholder: "ما الجديد في هذا الإصدار (اختياري)" });
    var fill = h("span");
    var bar = h("div", { class: "bar-meter" }, fill);
    bar.style.display = "none";
    fill.style.width = "0";
    var send = h("button", { class: "btn primary", onclick: doUpload }, icon("upload"), "رفع ونشر");
    if (UP) {
      send.disabled = true;
      bar.style.display = "";
      fill.style.width = UP.pct + "%";
      UP.fill = fill;
    }
    main.appendChild(h("div", { class: "card col" }, h("h3", null, "إصدار جديد"), h("div", { class: "field" }, h("label", null, "ملف APK (موقّع بمفتاحك الرسمي)"), file), h("div", { class: "wrap-row" }, h("div", { class: "field grow" }, h("label", null, "اسم الإصدار (Version name)"), name), h("div", { class: "field grow" }, h("label", null, "رقم الإصدار (Version code)"), code)), h("div", { class: "wrap-row" }, h("div", { class: "field grow" }, h("label", null, "اسم الحزمة"), pkg), h("div", { class: "field grow" }, h("label", null, "الحجم"), size)), h("div", { class: "field" }, h("label", null, "SHA-256"), sha), h("div", { class: "field" }, h("label", null, "ملاحظات"), notes), bar, h("div", { class: "row" }, h("span", { class: "small muted grow" }, "الأرقام تنقرأ من داخل ملف APK نفسه، والسيرفر يقراها مرة ثانية ويتأكد. لازم الرقم يكون أكبر من المنشور."), send)));
    function doUpload() {
      var f = file.files && file.files[0];
      if (!f) return toast("اختر ملف APK", true);
      if (f.size > 95 * 1048576) return toast("الملف أكبر من 95 MB", true);
      var c = parseInt(code.value, 10);
      if (!(c > 0)) return toast("انتظر حتى تنقرأ معلومات الملف", true);
      if (current && c <= current.code) return toast(ERR.version_old, true);
      if (UP) return toast("في رفع شغال، انتظر يخلص", true);
      send.disabled = true;
      bar.style.display = "";
      fill.style.width = "0";
      var x = new XMLHttpRequest();
      UP = { x, pct: 0, name: name.value || String(c), fill };
      x.open("POST", API + "/v1/admin/app/upload");
      x.setRequestHeader("Authorization", "Bearer " + S.token);
      x.setRequestHeader("Content-Type", "application/vnd.android.package-archive");
      x.setRequestHeader("X-Ver-Code", String(c));
      x.setRequestHeader("X-Notes", encodeURIComponent(notes.value.trim()));
      x.upload.onprogress = function(e) {
        if (!e.lengthComputable || !UP) return;
        UP.pct = Math.min(99, Math.round(e.loaded * 100 / e.total));
        if (UP.fill) UP.fill.style.width = UP.pct + "%";
        upPill();
      };
      function finished() {
        UP = null;
        upPill();
        if (route().name === "app") render();
      }
      x.onload = function() {
        var d = null;
        try {
          d = JSON.parse(x.responseText);
        } catch (e) {
        }
        finished();
        if (x.status === 401) return expired();
        if (x.status === 413) return toast("الملف كبير جداً", true);
        if (x.status < 200 || x.status >= 300) return toast(errText({ code: d && d.error || "http_" + x.status }), true);
        toast("نُشر الإصدار " + d.name + " ✓ التوقيع رسمي" + (d.removed ? " · حُذفت " + d.removed + " نسخة قديمة من التخزين" : ""));
      };
      x.onerror = function() {
        finished();
        toast(ERR.network || "network", true);
      };
      x.send(f);
    }
    var min = h("input", { class: "input ltr", type: "number", placeholder: "0 = كل الإصدارات" });
    var saveMin = h("button", { class: "btn", onclick: function() {
      var v = parseInt(min.value || "0", 10);
      if (!(v >= 0)) return toast(ERR.bad_version, true);
      var msg = v === 0 ? "ستعمل جميع الإصدارات." : "أي نسخة رقمها أقل من " + v + " ستتوقف وتطلب التحديث من الموقع.";
      confirmBox("أقل إصدار مسموح", msg, "تأكيد", v > 0).then(function(ok) {
        if (!ok) return;
        saveMin.disabled = true;
        api("/v1/admin/app/min", { min: v }).then(function(d) {
          toast("حُفظ");
          drawNow(d);
        }).catch(function(e) {
          toast(errText(e), true);
        }).then(function() {
          saveMin.disabled = false;
        });
      });
    } }, "حفظ");
    main.appendChild(h("div", { class: "card col" }, h("h3", null, "أقل إصدار مسموح"), h("p", { class: "small muted" }, 'أي نسخة أقدم من هذا الرقم (أو نسخة ما ترسل رقمها) تتوقف وتظهر لها شاشة "التحديث مطلوب" مع رابط الموقع الرسمي. لا تفعّله إلا بعد ما ينزل إصدار فيه تحديث v15، وإلا النسخ الحالية كلها تتوقف.'), h("div", { class: "row" }, h("div", { class: "field grow" }, min), saveMin)));
    load();
  }
  function viewRooms(main) {
    head(main, "الغرف الصوتية", "غرف القنوات المباشرة: الإيقاف للكل، الحد الشهري، والغرف الشغالة الآن. لا يوجد تسجيل ولا تنصت على أي مكالمة.");
    var box = h("div", { class: "col" }, h("p", { class: "muted" }, "جارِ التحميل…"));
    main.appendChild(box);
    function fmtDur(ms) {
      var s = Math.max(0, Math.floor(ms / 1e3)), hh = Math.floor(s / 3600), mm = Math.floor(s % 3600 / 60), ss = s % 60;
      function p(n) {
        return (n < 10 ? "0" : "") + n;
      }
      return (hh ? hh + ":" + p(mm) : p(mm)) + ":" + p(ss);
    }
    function draw(d) {
      clear(box);
      if (!d.ready) {
        box.appendChild(h("div", { class: "card col" }, h("h3", null, "غير مربوطة بعد"), h("p", { class: "small muted" }, "لتشغيل الغرف: أنشئ تطبيق Realtime SFU في Cloudflare وأضف SFU_APP_ID و SFU_APP_TOKEN، وشغّل سكربت deploy_rooms.sh مرة واحدة (يضيف ROOMS).")));
      }
      var on = !d.off;
      var sw = h("button", { class: "btn " + (on ? "danger" : "primary"), onclick: function() {
        var next = on;
        confirmBox(next ? "إيقاف الغرف للجميع" : "تشغيل الغرف", next ? "كل الغرف الشغالة تنتهي فوراً، وزر الغرفة يختفي من التطبيق عند الجميع." : "زر الغرفة يرجع يظهر بالقنوات.", next ? "إيقاف" : "تشغيل", next).then(function(ok) {
          if (!ok) return;
          sw.disabled = true;
          api("/v1/admin/rooms/cfg", { off: next }).then(function(x) {
            toast(next ? "توقفت الغرف" : "اشتغلت الغرف");
            draw(x);
          }).catch(function(e) {
            toast(errText(e), true);
            sw.disabled = false;
          });
        });
      } }, icon("mic"), on ? "إيقاف الغرف للجميع" : "تشغيل الغرف");
      box.appendChild(h("div", { class: "card col" }, h("h3", null, "مايك"), h("p", { class: "small muted" }, on ? "الغرف شغالة." : "الغرف متوقفة: الزر مخفي من التطبيق."), h("div", { class: "row" }, h("span", { class: "grow" }), sw)));
      var used = d.used_bytes / 1e9;
      var pct2 = Math.min(100, Math.round(used * 100 / d.cap_gb));
      var fill = h("span");
      fill.style.width = pct2 + "%";
      var capIn = h("input", { class: "input ltr", type: "number", value: String(d.cap_gb) });
      var saveCap = h("button", { class: "btn", onclick: function() {
        var v = Number(capIn.value);
        if (!(v >= 1)) return toast(ERR.bad_cap, true);
        saveCap.disabled = true;
        api("/v1/admin/rooms/cfg", { cap_gb: v }).then(function(x) {
          toast("حُفظ");
          draw(x);
        }).catch(function(e) {
          toast(errText(e), true);
          saveCap.disabled = false;
        });
      } }, "حفظ");
      box.appendChild(h("div", { class: "card col" }, h("h3", null, "الاستهلاك هذا الشهر (تقديري)"), h("p", { class: "mono ltr" }, used.toFixed(2) + " GB / " + d.cap_gb + " GB  (" + pct2 + "%)"), h("div", { class: "bar-meter" }, fill), h("p", { class: "small muted" }, "المجاني من Cloudflare 1000 GB بالشهر. عند الوصول للحد تتوقف الغرف الجديدة تلقائياً حتى الشهر الجاي."), h("div", { class: "row" }, h("div", { class: "field grow" }, h("label", null, "الحد الشهري (GB)"), capIn), saveCap)));
      var list = h("div", { class: "card col" }, h("h3", null, "الغرف الشغالة الآن (" + d.rooms.length + ")"));
      if (!d.rooms.length) list.appendChild(h("p", { class: "muted" }, "لا توجد غرف مباشرة."));
      d.rooms.forEach(function(r) {
        var end = h("button", { class: "btn danger", onclick: function() {
          confirmBox("إنهاء الغرفة", 'تنتهي غرفة "' + (r.title || r.ch) + '" عند الجميع الآن.', "إنهاء", true).then(function(ok) {
            if (!ok) return;
            end.disabled = true;
            api("/v1/admin/rooms/end", { channel: r.ch }).then(function(x) {
              toast("انتهت");
              draw(x);
            }).catch(function(e) {
              toast(errText(e), true);
              end.disabled = false;
            });
          });
        } }, "إنهاء");
        list.appendChild(h("div", { class: "row" }, h("div", { class: "grow col" }, h("b", null, r.title || String(r.ch)), h("span", { class: "small muted" }, (r.type === "pass" ? "🔒 بكلمة مرور" : "عامة") + " · " + r.count + " / " + r.cap + " · " + r.speakers + " مايك · " + fmtDur(Date.now() - r.started))), end));
      });
      box.appendChild(list);
    }
    function load() {
      api("/v1/admin/rooms", {}).then(draw).catch(function(e) {
        clear(box);
        box.appendChild(failBox(e, load));
      });
    }
    load();
  }
  function viewPrivacy(main) {
    viewLegal(main, "privacy");
  }
  function viewTerms(main) {
    viewLegal(main, "terms");
  }
  function viewLegal(main, kind) {
    var L = LEGAL[kind];
    head(main, L.title, "صفحتان: عربي وإنكليزي، بلا حد للطول (اكتب ما تريد، والأسطر تبقى كما كتبتها). أي تعديل يظهر فوراً في التطبيق والموقع.");
    var tab = "ar";
    var texts = { ar: "", en: "" };
    var ta = h("textarea", { class: "textarea", rows: 22 });
    var count = h("span", { class: "ltr" });
    var updated = h("span", { class: "small muted" });
    var seg = h("div", { class: "seg" });
    function segDraw() {
      clear(seg);
      [["ar", "العربية"], ["en", "English"]].forEach(function(x) {
        seg.appendChild(h("button", { class: tab === x[0] ? "on" : "", onclick: function() {
          texts[tab] = ta.value;
          tab = x[0];
          show();
        } }, x[1]));
      });
    }
    function show() {
      segDraw();
      ta.value = texts[tab];
      ta.dir = tab === "ar" ? "rtl" : "ltr";
      ta.placeholder = L[tab];
      counter();
    }
    function counter() {
      count.textContent = Array.from(ta.value).length.toLocaleString("en-US") + " حرف";
    }
    ta.addEventListener("input", function() {
      texts[tab] = ta.value;
      counter();
    });
    var save = h("button", { class: "btn primary", onclick: function() {
      texts[tab] = ta.value;
      save.disabled = true;
      api("/v1/admin/" + kind + "/save", { ar: texts.ar.trim(), en: texts.en.trim() }).then(function() {
        toast("حُفظت — تظهر الآن في التطبيق والموقع");
        updated.textContent = "آخر تحديث: " + fmtDate(Date.now());
      }).catch(function(e) {
        toast(errText(e), true);
      }).then(function() {
        save.disabled = false;
      });
    } }, "حفظ الصفحتين");
    main.appendChild(h("div", { class: "card col" }, h("div", { class: "row" }, seg, h("span", { class: "grow" }), updated), ta, h("div", { class: "row" }, count, h("span", { class: "grow" }), h("a", { href: "/" + kind, target: "_blank", rel: "noopener" }, "فتح صفحة الموقع"), save)));
    fetch(API + "/v1/public/" + kind, { credentials: "omit", cache: "no-store" }).then(function(r) {
      return r.json();
    }).then(function(d) {
      texts = { ar: d.ar || "", en: d.en || "" };
      updated.textContent = d.updated ? "آخر تحديث: " + fmtDate(d.updated) : "لم تُكتب بعد";
      show();
    }).catch(function() {
      show();
      toast("تعذّر جلب النص الحالي", true);
    });
    show();
  }
  render();
})();
