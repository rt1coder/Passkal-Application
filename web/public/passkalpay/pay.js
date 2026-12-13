(function() {
  "use strict";
  var BASE = "https://passkalapp.passkalapp.workers.dev/v1/public/adreq/";
  var T = { ar: { title: "إثبات الدفع", lead: "ادفع المبلغ إلى الحساب أدناه، ثم صوّر إيصال الدفع أو اختر صورته.", no: "رقم الطلب", ad: "الإعلان", amount: "المبلغ", method: "طريقة الدفع", account: "الحساب", copy: "نسخ", copied: "تم النسخ", camera: "الكاميرا المباشرة", gallery: "المعرض", cancel: "إلغاء", sending: "جارٍ إرسال إثبات الدفع…", sentTitle: "تم إرسال إثبات الدفع", sentText: "سوف يتم نشر إعلانك خلال 15 دقيقة إلى ساعة إذا كان كل شيء على ما يرام.", closedTitle: "سوف يتم غلق هذا الرابط", closedText: "لا حاجة للدخول مرة أخرى. سنبلغك على البريد الإلكتروني الخاص بك:", goneTitle: "هذا الرابط مغلق", goneText: "انتهت صلاحية رابط الدفع أو أنه غير صحيح. إذا احتجت المساعدة راسلنا على بريد الإعلانات.", timeTitle: "انتهت مهلة 3 دقائق", timeText: "لم يصل إثبات الدفع خلال المهلة. يمكنك فتح الصفحة من جديد ما دام الرابط صالحاً.", reopen: "فتح من جديد", privacy: "الخصوصية", terms: "الشروط", usdt: "USDT (شبكة TRC20)", card: "ماستر كارد (سوبر كي)", pageTitle: "Passkal Ads — الدفع", camDenied: "لم يُسمح باستخدام الكاميرا. اسمح بها من إعدادات المتصفح أو اختر صورة من المعرض.", noCam: "لا توجد كاميرا متاحة. اختر صورة من المعرض.", badPhoto: "اختر صورة JPEG أو PNG أو WebP (حتى 20 ميغابايت).", e: { session_over: "انتهت المهلة. افتح الصفحة من جديد.", link_closed: "هذا الرابط مغلق.", bad_photo: "الصورة غير مقبولة. جرّب صورة أوضح.", slow_down: "محاولات كثيرة. انتظر قليلاً.", network: "تعذّر الاتصال. تحقق من الإنترنت وحاول مجدداً.", other: "حدث خطأ. حاول مجدداً." } }, en: { title: "Payment proof", lead: "Pay the amount to the account below, then take a photo of the receipt or pick its picture.", no: "Request number", ad: "Ad", amount: "Amount", method: "Payment method", account: "Account", copy: "Copy", copied: "Copied", camera: "Live camera", gallery: "Gallery", cancel: "Cancel", sending: "Sending the payment proof…", sentTitle: "Payment proof sent", sentText: "Your ad will be published within 15 minutes to an hour if everything is fine.", closedTitle: "This link will be closed", closedText: "No need to come back. We'll let you know by e-mail at:", goneTitle: "This link is closed", goneText: "The payment link has expired or isn't right. If you need help, write to the ads e-mail.", timeTitle: "The 3 minutes are over", timeText: "The payment proof didn't arrive in time. You can open the page again while the link is valid.", reopen: "Open again", privacy: "Privacy", terms: "Terms", usdt: "USDT (TRC20 network)", card: "MasterCard (Super Key)", pageTitle: "Passkal Ads — Payment", camDenied: "The camera wasn't allowed. Allow it in the browser settings or pick a picture from the gallery.", noCam: "No camera is available. Pick a picture from the gallery.", badPhoto: "Pick a JPEG, PNG or WebP picture (up to 20 MB).", e: { session_over: "Time is over. Open the page again.", link_closed: "This link is closed.", bad_photo: "The picture isn't accepted. Try a clearer one.", slow_down: "Too many tries. Wait a little.", network: "Couldn't connect. Check the internet and try again.", other: "Something went wrong. Try again." } } };
  var L = "ar";
  try {
    L = localStorage.getItem("pk_lang") === "en" ? "en" : "ar";
  } catch (e) {
  }
  var $ = function(id) {
    return document.getElementById(id);
  };
  var t = function(k) {
    return T[L][k];
  };
  var parts = location.pathname.split("/").filter(Boolean);
  var ID = parts[1] || "";
  var TOK = new URLSearchParams(location.search).get("t") || "";
  var info = null, fp = "", stream = null, timer = 0, sentAt = 0, left = 0, busy = false;
  function apply() {
    document.documentElement.lang = L;
    document.documentElement.dir = L === "ar" ? "rtl" : "ltr";
    document.title = t("pageTitle");
    Array.prototype.forEach.call(document.querySelectorAll("[data-t]"), function(n) {
      var v = t(n.getAttribute("data-t"));
      if (typeof v === "string") n.textContent = v;
    });
    $("lang").textContent = L === "ar" ? "English" : "العربية";
    if (info) fill();
  }
  function show(id) {
    ["loading", "pay", "camBox", "sending", "sent", "closed"].forEach(function(x) {
      $(x).hidden = x !== id;
    });
  }
  function hex(buf) {
    return Array.prototype.map.call(new Uint8Array(buf), function(x) {
      return ("0" + x.toString(16)).slice(-2);
    }).join("");
  }
  function fingerprint() {
    try {
      var kept = localStorage.getItem("pk_fp");
      if (/^[0-9a-f]{64}$/.test(kept || "")) return Promise.resolve(kept);
    } catch (e) {
    }
    var p = [navigator.userAgent, navigator.language, (navigator.languages || []).join(","), navigator.platform || "", navigator.hardwareConcurrency || 0, navigator.deviceMemory || 0, screen.width + "x" + screen.height + "x" + screen.colorDepth, window.devicePixelRatio || 1, (new Date()).getTimezoneOffset(), navigator.maxTouchPoints || 0];
    try {
      p.push(Intl.DateTimeFormat().resolvedOptions().timeZone || "");
    } catch (e) {
    }
    try {
      var c = document.createElement("canvas");
      c.width = 260;
      c.height = 60;
      var x = c.getContext("2d");
      x.textBaseline = "top";
      x.font = "16px Arial";
      x.fillStyle = "#f60";
      x.fillRect(10, 10, 100, 30);
      x.fillStyle = "#069";
      x.fillText("Passkal ✓ إعلان 123", 4, 18);
      x.strokeStyle = "rgba(120,30,200,.7)";
      x.beginPath();
      x.arc(180, 30, 22, 0, Math.PI * 1.7);
      x.stroke();
      p.push(c.toDataURL());
    } catch (e) {
    }
    try {
      var g = document.createElement("canvas").getContext("webgl");
      var d = g && g.getExtension("WEBGL_debug_renderer_info");
      if (d) p.push(g.getParameter(d.UNMASKED_VENDOR_WEBGL) + "|" + g.getParameter(d.UNMASKED_RENDERER_WEBGL));
    } catch (e) {
    }
    return crypto.subtle.digest("SHA-256", new TextEncoder().encode(p.join("||"))).then(function(b) {
      var h = hex(b);
      try {
        localStorage.setItem("pk_fp", h);
      } catch (e) {
      }
      return h;
    });
  }
  function api(path, body) {
    return fetch(BASE + path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }).then(function(r) {
      return r.json().catch(function() {
        return { error: "other" };
      }).then(function(d) {
        d._ok = r.ok;
        return d;
      });
    }).catch(function() {
      return { error: "network", _ok: false };
    });
  }
  function closed(kind, email) {
    stopCam();
    clearInterval(timer);
    show("closed");
    $("reopen").hidden = kind !== "time";
    if (kind === "done") {
      $("closedTitle").textContent = t("closedTitle");
      $("closedText").textContent = t("closedText");
      $("closedEmail").textContent = email || "";
    } else if (kind === "time") {
      $("closedTitle").textContent = t("timeTitle");
      $("closedText").textContent = t("timeText");
      $("closedEmail").textContent = "";
    } else {
      $("closedTitle").textContent = t("goneTitle");
      $("closedText").textContent = t("goneText");
      $("closedEmail").textContent = "";
    }
  }
  function money(n) {
    return String(Math.round(n)).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  }
  function fill() {
    $("no").textContent = info.no;
    $("ad").textContent = info.title;
    $("amount").textContent = "$" + info.usd + (info.iqd ? "  (" + money(info.iqd) + " IQD)" : "");
    $("method").textContent = info.pay === "usdt" ? t("usdt") : t("card");
    $("account").textContent = info.account;
  }
  function open() {
    show("loading");
    if (!/^rq[A-Za-z0-9]{18}$/.test(ID) || !/^[A-Za-z0-9]{40}$/.test(TOK)) return closed("gone");
    fingerprint().then(function(h) {
      fp = h;
      return api("pay/open", { id: ID, t: TOK, fp });
    }).then(function(d) {
      if (!d._ok) return closed("gone");
      if (d.done) return closed("done", d.email);
      info = d;
      if (d.lang === "en" || d.lang === "ar") {
        try {
          if (!localStorage.getItem("pk_lang")) L = d.lang;
        } catch (e) {
          L = d.lang;
        }
      }
      apply();
      show("pay");
      sentAt = Date.now();
      left = d.left || 18e4;
      clearInterval(timer);
      tick();
      timer = setInterval(tick, 500);
    });
  }
  function tick() {
    var ms = Math.max(0, left - (Date.now() - sentAt));
    var s = Math.ceil(ms / 1e3);
    $("timer").textContent = Math.floor(s / 60) + ":" + ("0" + s % 60).slice(-2);
    $("timer").classList.toggle("low", s <= 30);
    if (ms === 0 && !busy) closed("time");
  }
  function err(msg) {
    $("error").hidden = !msg;
    $("error").textContent = msg || "";
  }
  function stopCam() {
    if (stream) stream.getTracks().forEach(function(tr) {
      tr.stop();
    });
    stream = null;
  }
  function camera() {
    err("");
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) return err(t("noCam"));
    navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: "environment" }, width: { ideal: 1920 }, height: { ideal: 1440 } }, audio: false }).then(function(s) {
      stream = s;
      $("video").srcObject = s;
      show("camBox");
    }).catch(function(e) {
      err(e && e.name === "NotAllowedError" ? t("camDenied") : t("noCam"));
    });
  }
  function toJpeg(src, w, h) {
    var max = 1600, sc = Math.min(1, max / Math.max(w, h));
    var c = document.createElement("canvas");
    c.width = Math.round(w * sc);
    c.height = Math.round(h * sc);
    var x = c.getContext("2d");
    x.fillStyle = "#fff";
    x.fillRect(0, 0, c.width, c.height);
    x.drawImage(src, 0, 0, c.width, c.height);
    var q = 0.86, data = c.toDataURL("image/jpeg", q);
    while (data.length > 5e6 && q > 0.4) {
      q -= 0.1;
      data = c.toDataURL("image/jpeg", q);
    }
    return data;
  }
  function shoot() {
    var v = $("video");
    if (!v.videoWidth) return;
    var data = toJpeg(v, v.videoWidth, v.videoHeight);
    stopCam();
    send(data);
  }
  function pick(file) {
    err("");
    if (!file || file.size > 20 * 1024 * 1024 || !/^image\/(jpeg|png|webp)$/.test(file.type)) return err(t("badPhoto"));
    var url = URL.createObjectURL(file);
    var img = new Image();
    img.onload = function() {
      var data = toJpeg(img, img.naturalWidth, img.naturalHeight);
      URL.revokeObjectURL(url);
      send(data);
    };
    img.onerror = function() {
      URL.revokeObjectURL(url);
      err(t("badPhoto"));
    };
    img.src = url;
  }
  function send(data) {
    busy = true;
    $("thumb").src = data;
    show("sending");
    api("pay/proof", { id: ID, t: TOK, s: info.s, fp, image: data.split(",")[1] }).then(function(d) {
      busy = false;
      if (!d._ok) {
        if (d.error === "session_over" || d.error === "link_closed") return closed(d.error === "session_over" ? "time" : "gone");
        show("pay");
        return err(T[L].e[d.error] || T[L].e.other);
      }
      clearInterval(timer);
      show("sent");
      setTimeout(function() {
        closed("done", d.email || info.email);
      }, 3800);
    });
  }
  $("lang").addEventListener("click", function() {
    L = L === "ar" ? "en" : "ar";
    try {
      localStorage.setItem("pk_lang", L);
    } catch (e) {
    }
    apply();
  });
  $("cam").addEventListener("click", camera);
  $("file").addEventListener("change", function() {
    pick(this.files && this.files[0]);
    this.value = "";
  });
  $("shoot").addEventListener("click", shoot);
  $("camClose").addEventListener("click", function() {
    stopCam();
    show("pay");
  });
  $("reopen").addEventListener("click", open);
  $("copy").addEventListener("click", function() {
    if (!info) return;
    var b = $("copy");
    var done = function() {
      b.textContent = t("copied");
      setTimeout(function() {
        b.textContent = t("copy");
      }, 1500);
    };
    if (navigator.clipboard) navigator.clipboard.writeText(info.account).then(done).catch(function() {
    });
  });
  window.addEventListener("pagehide", stopCam);
  apply();
  open();
})();
