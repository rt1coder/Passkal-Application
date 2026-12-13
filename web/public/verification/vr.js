(function() {
  "use strict";
  var BASE = "https://passkalapp.passkalapp.workers.dev/v1/public/verreq/";
  var MIN_SEC = 300;
  var MAX_SIZE = 2 * 1024 * 1024 * 1024;
  var TYPES = { "video/mp4": 1, "video/webm": 1, "video/quicktime": 1, "video/x-matroska": 1, "video/3gpp": 1 };
  var EXT = { mp4: "video/mp4", webm: "video/webm", mov: "video/quicktime", mkv: "video/x-matroska", "3gp": "video/3gpp" };
  var KINDS = [{ k: "passkal", c: "#18191B", svg: '<path fill-rule="evenodd" d="M7 3h6.2a5.6 5.6 0 0 1 0 11.2H10V21H7zm3 3v5.2h3.2a2.6 2.6 0 0 0 0-5.2z"/>' }, { k: "youtube", c: "#E62117", svg: '<path fill-rule="evenodd" d="M21.6 7.2a2.5 2.5 0 0 0-1.8-1.8C18.2 5 12 5 12 5s-6.2 0-7.8.4a2.5 2.5 0 0 0-1.8 1.8C2 8.8 2 12 2 12s0 3.2.4 4.8a2.5 2.5 0 0 0 1.8 1.8c1.6.4 7.8.4 7.8.4s6.2 0 7.8-.4a2.5 2.5 0 0 0 1.8-1.8c.4-1.6.4-4.8.4-4.8s0-3.2-.4-4.8zM10 15V9l5.2 3z"/>' }, { k: "instagram", c: "#C13584", svg: '<path fill-rule="evenodd" d="M7.6 3h8.8A4.6 4.6 0 0 1 21 7.6v8.8a4.6 4.6 0 0 1-4.6 4.6H7.6A4.6 4.6 0 0 1 3 16.4V7.6A4.6 4.6 0 0 1 7.6 3zm0 1.8a2.8 2.8 0 0 0-2.8 2.8v8.8a2.8 2.8 0 0 0 2.8 2.8h8.8a2.8 2.8 0 0 0 2.8-2.8V7.6a2.8 2.8 0 0 0-2.8-2.8zM12 7.6a4.4 4.4 0 1 1 0 8.8 4.4 4.4 0 0 1 0-8.8zm0 1.8a2.6 2.6 0 1 0 0 5.2 2.6 2.6 0 0 0 0-5.2zm4.75-3.05a1.05 1.05 0 1 1 0 2.1 1.05 1.05 0 0 1 0-2.1z"/>' }, { k: "tiktok", c: "#111111", svg: '<path d="M16.6 5.8A4 4 0 0 1 15.5 3h-2.9v11.6a2.4 2.4 0 1 1-1.7-2.3V9.4a5.3 5.3 0 1 0 4.6 5.2V8.7a6.8 6.8 0 0 0 4 1.3V7.1a4 4 0 0 1-2.9-1.3z"/>' }];
  var T = { ar: { sub: "التوثيق", h1: "وثّق قناتك على Passkal", lead: "العلامة الذهبية تبيّن أن خلف القناة صانع محتوى حقيقي له جمهور. نراجع كل طلب يدوياً، والتقديم مجاني.", f1: "علامة ذهبية", f1s: "تظهر بجانب اسم قناتك", f2: "مراجعة يدوية", f2s: "يراجعها فريق Passkal", f3: "مجاني", f3s: "لا رسوم على التوثيق", reqTitle: "الشروط", req: [["قناة على Passkal فيها 1000 منضمّ أو أكثر", "ومحتوى مفيد يلتزم بشروط الاستخدام."], ["حضور خارج Passkal", "مثل قناة YouTube فيها 1000 مشترك، أو حساب Instagram أو TikTok فيه 1000 متابع وأنت صانع محتوى فيه."], ["فيديو إثبات لا يقل عن 5 دقائق", "دون أي قص، يثبت أنك صاحب هذه القنوات."]], rules: ["تقديم الطلب لا يضمن قبوله، والتوثيق لا يعني أن Passkal يؤيد محتوى القناة.", "طلب واحد قيد المراجعة في كل مرة لكل بريد وجهاز."], q1: "قناتك على Passkal", nameP: "اسم القناة", linkP: "https://passkalcom.web.app/c/username", linkHint: "رابط قناتك على Passkal، أو اسم المستخدم مثل ‎@username‎.", q2: "أنت صانع محتوى", q2h: "اختر ما ينطبق عليك (واحد أو أكثر)، وضع رابط كل حساب تختاره.", kinds: { passkal: "لدي 1000 منضمّ على Passkal", youtube: "لدي 1000 مشترك على YouTube", instagram: "لدي 1000 متابع على Instagram وأنا صانع محتوى", tiktok: "لدي 1000 متابع على TikTok وأنا صانع محتوى" }, kindP: { passkal: "رابط القناة أو ‎@username", youtube: "https://youtube.com/@…", instagram: "https://instagram.com/…", tiktok: "https://tiktok.com/@…" }, q3: "فيديو الإثبات", vrules: ["مدته 5 دقائق على الأقل، ودون أي قص نهائياً.", "يبدأ داخل تطبيق Passkal: افتح قناتك على Passkal، ثم انتقل إلى كل قناة أو حساب ذكرته.", "بجودة واضحة. إذا ثبت القص أو التلاعب يُستبعد طلبك.", "قد يطلب فريق Passkal تفاصيل إثبات أخرى."], videoPick: "اختيار الفيديو", videoChange: "تغيير الفيديو", q4: "بريدك الإلكتروني", email2P: "أعد كتابة البريد للتأكيد", emailHint: "نرسل إليه كود تحقق، ثم نتواصل معك عليه بخصوص طلبك فقط. لا يُستخدم لاستعادة أي حساب.", capTitle: "للتأكد أنك لست برنامجاً آلياً: ما ناتج الجمع؟", capP: "الناتج", capGo: "تأكيد", go: "إرسال الطلب", codeTitle: "أدخل كود التحقق", codeSent: "أرسلنا كوداً من 6 أرقام إلى", codeGo: "تأكيد الكود", back: "تعديل البريد أو الطلب", spamTitle: "لم يصلك الكود؟", spamTitle2: "تأكد من مجلد Spam", spamText: "افتح مجلد الرسائل غير المرغوب فيها (Spam أو Junk) في بريدك. إذا وجدت رسالتنا هناك، اضغط «ليس رسالة غير مرغوب فيها» حتى تصلك رسائلنا القادمة في البريد الوارد.", resend: "إعادة إرسال الكود ({n} متبقية)", resendIn: "إعادة الإرسال بعد {s} ثانية", resendNone: "لا يمكن إعادة الإرسال الآن", timeUp: "انتهت صلاحية الكود. أعد إرساله.", upTitle: "جارٍ رفع فيديو الإثبات", upText: "لا تغلق الصفحة حتى يكتمل الرفع.", retry: "المحاولة مرة أخرى", sending: "جارٍ إرسال الطلب…", okTitle: "وصل طلبك", okText: "سيراجع فريق Passkal طلبك وفيديو الإثبات، ونبلغك بالنتيجة على بريدك، ونتواصل معك من هناك. قد نطلب تفاصيل إثبات أخرى.", warnTitle: "قبل إرسال الطلب", warn1: "التوثيق يبيّن أنك صاحب جمهور حقيقي، لكنه لا يعفيك من المخالفات: إذا خالفت تُطبَّق عليك سياسة المنصة، وقد نسحب التوثيق أو نحذف الحساب بالكامل.", warn2: "إذا ثبت التلاعب بالطلب أو بالفيديو يُستبعد الطلب، ويُمنع عنوان IP والبريد من التقديم على التوثيق مستقبلاً.", warn3: "تعرّف على", and: "و", cancel: "إلغاء", agree: "أوافق، متابعة", privacyLink: "سياسة الخصوصية", termsLink: "شروط الاستخدام", home: "الرئيسية", os: "مفتوح المصدر", min: "دقيقة", sec: "ثانية", short: "أقل من 5 دقائق", good: "المدة مناسبة", e: { name: "اكتب اسم قناتك.", link: "ضع رابط قناتك على Passkal أو اسم المستخدم.", kinds: "اختر حساباً واحداً على الأقل.", kindLink: "ضع رابطاً صحيحاً لكل حساب اخترته.", video: "اختر فيديو الإثبات.", video_short: "الفيديو أقل من 5 دقائق. يجب ألا تقل مدته عن 5 دقائق.", too_big: "الفيديو أكبر من 2 غيغابايت.", bad_type: "اختر فيديو بصيغة MP4 أو WebM أو MOV أو MKV أو 3GP.", email: "اكتب بريداً إلكترونياً صحيحاً.", email_mismatch: "البريدان غير متطابقين.", bad_email: "هذا البريد غير مقبول. استخدم بريداً حقيقياً دائماً.", captcha_wrong: "الناتج غير صحيح. جرّب العملية الجديدة.", captcha_expired: "انتهت صلاحية العملية. هذه عملية جديدة.", slow_down: "محاولات كثيرة. انتظر قليلاً ثم حاول.", banned: "هذا البريد أو الجهاز أو عنوان IP ممنوع من التقديم على التوثيق.", blocked_24h: "محاولات كثيرة. حاول مرة أخرى بعد 24 ساعة.", pending_request: "لديك طلب توثيق قيد المراجعة. سنرد عليك على بريدك.", code_wrong: "الكود غير صحيح. المحاولات المتبقية: {n}", code_expired: "انتهت صلاحية الكود. أعد إرساله.", too_many_tries: "محاولات خاطئة كثيرة. ابدأ من جديد.", expired: "انتهت الجلسة. ابدأ من جديد.", bad_device: "تغيّر الجهاز أو المتصفح. ابدأ من جديد.", wait: "انتظر {s} ثانية ثم أعد الإرسال.", already_done: "أُرسل هذا الطلب من قبل.", bad_part: "انقطع الرفع. حاول مرة أخرى.", no_video: "ارفع فيديو الإثبات أولاً.", bad_channel: "تحقق من اسم القناة ورابطها.", bad_kinds: "اختر حساباً واحداً على الأقل.", bad_link: "رابط غير صحيح لأحد الحسابات.", not_verified: "أكّد بريدك أولاً.", mail_failed: "تعذّر إرسال البريد الآن. حاول بعد قليل.", network: "تعذّر الاتصال. تحقق من الإنترنت وحاول مرة أخرى.", other: "حدث خطأ. حاول مرة أخرى." } }, en: { sub: "Verification", h1: "Get your channel verified on Passkal", lead: "The gold badge shows a real creator with a real audience behind the channel. Every request is reviewed by hand, and applying is free.", f1: "A gold badge", f1s: "Next to your channel's name", f2: "Reviewed by hand", f2s: "By the Passkal team", f3: "Free", f3s: "No fees for verification", reqTitle: "Requirements", req: [["A Passkal channel with 1,000 members or more", "and useful content that follows the Terms of Use."], ["A presence outside Passkal", "such as a YouTube channel with 1,000 subscribers, or an Instagram or TikTok account with 1,000 followers where you create content."], ["A proof video of at least 5 minutes", "with no cuts, proving the channels are yours."]], rules: ["Applying does not guarantee approval, and verification does not mean Passkal endorses the channel's content.", "One request under review at a time for each e-mail and device."], q1: "Your Passkal channel", nameP: "Channel name", linkP: "https://passkalcom.web.app/c/username", linkHint: "Your channel's Passkal link, or its username like @username.", q2: "You are a content creator", q2h: "Choose what applies to you (one or more), and add the link of each account you choose.", kinds: { passkal: "I have 1,000 members on Passkal", youtube: "I have 1,000 subscribers on YouTube", instagram: "I have 1,000 followers on Instagram and create content there", tiktok: "I have 1,000 followers on TikTok and create content there" }, kindP: { passkal: "Channel link or @username", youtube: "https://youtube.com/@…", instagram: "https://instagram.com/…", tiktok: "https://tiktok.com/@…" }, q3: "Proof video", vrules: ["At least 5 minutes long, with no cuts at all.", "It starts inside the Passkal app: open your Passkal channel, then go to each channel or account you listed.", "Clear quality. If cutting or manipulation is proven, your request is excluded.", "The Passkal team may ask for other proof."], videoPick: "Choose the video", videoChange: "Change the video", q4: "Your e-mail", email2P: "Type the e-mail again to confirm", emailHint: "We send it a verification code, then contact you there about your request only. It's never used to recover any account.", capTitle: "To make sure you're not a bot: what's the sum?", capP: "The sum", capGo: "Confirm", go: "Send the request", codeTitle: "Enter the verification code", codeSent: "We sent a 6-digit code to", codeGo: "Confirm the code", back: "Change the e-mail or the request", spamTitle: "Didn't get the code?", spamTitle2: "Check your Spam folder", spamText: 'Open the Spam or Junk folder in your mailbox. If our message is there, tap "Not spam" so our next messages reach your inbox.', resend: "Send the code again ({n} left)", resendIn: "Send again in {s} seconds", resendNone: "Can't send again now", timeUp: "The code has expired. Send it again.", upTitle: "Uploading the proof video", upText: "Don't close the page until the upload finishes.", retry: "Try again", sending: "Sending the request…", okTitle: "Your request arrived", okText: "The Passkal team will review your request and proof video, tell you the result by e-mail, and talk with you there. We may ask for more proof.", warnTitle: "Before you send", warn1: "Verification shows you have a real audience, but it doesn't exempt you from violations: the platform's policy applies to you, and we may remove the verification or delete the whole account.", warn2: "If manipulation of the request or the video is proven, the request is excluded and the IP address and e-mail are barred from applying for verification again.", warn3: "Read the", and: "and the", cancel: "Cancel", agree: "I agree, continue", privacyLink: "Privacy Policy", termsLink: "Terms of Use", home: "Home", os: "Open source", min: "min", sec: "s", short: "shorter than 5 minutes", good: "length is fine", e: { name: "Type your channel's name.", link: "Add your Passkal channel link or username.", kinds: "Choose at least one account.", kindLink: "Add a valid link for each account you chose.", video: "Choose the proof video.", video_short: "The video is shorter than 5 minutes. It must be at least 5 minutes long.", too_big: "The video is larger than 2 GB.", bad_type: "Choose an MP4, WebM, MOV, MKV or 3GP video.", email: "Type a valid e-mail.", email_mismatch: "The two e-mails don't match.", bad_email: "This e-mail isn't accepted. Use a real, lasting e-mail.", captcha_wrong: "Wrong answer. Try the new sum.", captcha_expired: "The sum expired. Here is a new one.", slow_down: "Too many tries. Wait a little, then try again.", banned: "This e-mail, device or IP address is barred from applying for verification.", blocked_24h: "Too many tries. Try again in 24 hours.", pending_request: "You already have a verification request under review. We'll answer by e-mail.", code_wrong: "Wrong code. Tries left: {n}", code_expired: "The code has expired. Send it again.", too_many_tries: "Too many wrong tries. Start again.", expired: "The session ended. Start again.", bad_device: "The device or browser changed. Start again.", wait: "Wait {s} seconds, then send again.", already_done: "This request was already sent.", bad_part: "The upload was interrupted. Try again.", no_video: "Upload the proof video first.", bad_channel: "Check the channel's name and link.", bad_kinds: "Choose at least one account.", bad_link: "One of the account links isn't valid.", not_verified: "Confirm your e-mail first.", mail_failed: "Couldn't send the e-mail right now. Try again shortly.", network: "Couldn't connect. Check the internet and try again.", other: "Something went wrong. Try again." } } };
  var L = "ar";
  try {
    L = new URLSearchParams(location.search).get("lang") === "en" ? "en" : localStorage.getItem("pk_lang") || "ar";
  } catch (e) {
    L = "ar";
  }
  if (L !== "en") L = "ar";
  var state = { sid: "", fp: "", cap: "", email: "", resends: 2, left: 0, sentAt: 0, file: null, dur: 0, type: "", kinds: {}, parts: [], busy: false };
  var $ = function(id) {
    return document.getElementById(id);
  };
  var t = function(k) {
    return T[L][k];
  };
  var fmt = function(s, o) {
    return String(s).replace(/\{(\w+)\}/g, function(_, k) {
      return o[k] != null ? o[k] : "";
    });
  };
  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  }
  function svgOf(markup) {
    var s = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    s.setAttribute("viewBox", "0 0 24 24");
    s.setAttribute("aria-hidden", "true");
    s.innerHTML = markup;
    return s;
  }
  function apply() {
    document.documentElement.lang = L;
    document.documentElement.dir = L === "ar" ? "rtl" : "ltr";
    $("lang").textContent = L === "ar" ? "English" : "العربية";
    document.title = L === "ar" ? "توثيق القنوات — Passkal" : "Channel verification — Passkal";
    Array.prototype.forEach.call(document.querySelectorAll("[data-t]"), function(n) {
      var v = t(n.getAttribute("data-t"));
      if (typeof v === "string") n.textContent = v;
    });
    Array.prototype.forEach.call(document.querySelectorAll("[data-tp]"), function(n) {
      n.placeholder = t(n.getAttribute("data-tp"));
    });
    var req = $("req");
    req.textContent = "";
    t("req").forEach(function(r) {
      var li = el("li");
      li.appendChild(svgOf('<circle cx="12" cy="12" r="11" fill="#E3A008"/><path fill="#fff" d="M10.1 16.7l-3.8-3.8 1.5-1.5 2.3 2.3 5.9-5.9 1.5 1.5z"/>'));
      var d = el("div");
      d.appendChild(el("b", null, r[0]));
      d.appendChild(el("span", null, r[1]));
      li.appendChild(d);
      req.appendChild(li);
    });
    var rules = $("rules");
    rules.textContent = "";
    t("rules").forEach(function(r) {
      rules.appendChild(el("li", null, r));
    });
    var vr = $("vrules");
    vr.textContent = "";
    t("vrules").forEach(function(r) {
      vr.appendChild(el("li", null, r));
    });
    kinds();
    videoInfo();
    resendLabel();
  }
  function kinds() {
    var box = $("kinds");
    var keep = {};
    Array.prototype.forEach.call(box.querySelectorAll("input.input"), function(i) {
      keep[i.getAttribute("data-k")] = i.value;
    });
    box.textContent = "";
    KINDS.forEach(function(k) {
      var on = !!state.kinds[k.k];
      var card = el("div", "kind" + (on ? " on" : ""));
      var lab = el("label");
      var cb = el("input");
      cb.type = "checkbox";
      cb.checked = on;
      var ic = el("span", "ic");
      ic.style.background = k.c;
      ic.appendChild(svgOf(k.svg));
      lab.appendChild(cb);
      lab.appendChild(ic);
      lab.appendChild(el("span", null, t("kinds")[k.k]));
      card.appendChild(lab);
      var inp = el("input", "input lk");
      inp.dir = "ltr";
      inp.maxLength = 300;
      inp.placeholder = t("kindP")[k.k];
      inp.setAttribute("data-k", k.k);
      inp.value = keep[k.k] || "";
      inp.hidden = !on;
      card.appendChild(inp);
      cb.addEventListener("change", function() {
        state.kinds[k.k] = cb.checked;
        card.classList.toggle("on", cb.checked);
        inp.hidden = !cb.checked;
        if (cb.checked) inp.focus();
      });
      box.appendChild(card);
    });
  }
  function linkOk(v) {
    v = String(v || "").trim();
    return /^https:\/\/[^\s<>"']{4,300}$/.test(v) || /^@?[A-Za-z][A-Za-z0-9_]{3,31}$/.test(v);
  }
  function chosenKinds() {
    return KINDS.map(function(k) {
      return k.k;
    }).filter(function(k) {
      return state.kinds[k];
    });
  }
  function linkOf(k) {
    var i = document.querySelector('input.lk[data-k="' + k + '"]');
    return i ? i.value.trim() : "";
  }
  function mmss(s) {
    s = Math.round(s);
    return Math.floor(s / 60) + ":" + ("0" + s % 60).slice(-2);
  }
  function size(n) {
    return n >= 1073741824 ? (n / 1073741824).toFixed(2) + " GB" : (n / 1048576).toFixed(1) + " MB";
  }
  function videoInfo() {
    var f = state.file;
    if (!f) {
      $("videoBox").hidden = true;
      return;
    }
    $("videoBox").hidden = false;
    $("vName").textContent = f.name;
    var info = $("vInfo");
    info.textContent = size(f.size);
    if (state.dur > 0) {
      info.appendChild(document.createTextNode(" · " + mmss(state.dur) + " · "));
      info.appendChild(el("span", state.dur >= MIN_SEC ? "ok-tag" : "bad-tag", state.dur >= MIN_SEC ? t("good") : t("short")));
    }
    document.querySelector('[data-t="videoPick"]').textContent = t("videoChange");
  }
  function pickVideo(f) {
    if (!f) return;
    var ext = (f.name.split(".").pop() || "").toLowerCase();
    var type = TYPES[f.type] ? f.type : EXT[ext] || "";
    if (!type) return showError("error", t("e").bad_type);
    if (f.size > MAX_SIZE) return showError("error", t("e").too_big);
    if (f.size < 1024 * 1024) return showError("error", t("e").video_short);
    state.file = f;
    state.type = type;
    state.dur = 0;
    showError("error", "");
    var v = $("thumb");
    var url = URL.createObjectURL(f);
    v.onloadedmetadata = function() {
      state.dur = isFinite(v.duration) ? v.duration : 0;
      try {
        v.currentTime = Math.min(2, (v.duration || 4) / 2);
      } catch (e) {
      }
      videoInfo();
      if (state.dur > 0 && state.dur < MIN_SEC) showError("error", t("e").video_short);
    };
    v.onerror = function() {
      state.dur = 0;
      videoInfo();
    };
    v.src = url;
    videoInfo();
  }
  function errText(d) {
    var e = t("e");
    var k = d && d.error;
    if (k === "code_wrong") return fmt(e.code_wrong, { n: d.left != null ? d.left : "" });
    if (k === "wait") return fmt(e.wait, { s: d.retry || 60 });
    return e[k] || e.other;
  }
  function showError(id, msg) {
    var n = $(id);
    n.hidden = !msg;
    n.textContent = msg || "";
    if (msg) n.scrollIntoView({ block: "center", behavior: "smooth" });
  }
  function api(path, body) {
    return fetch(BASE + path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), credentials: "omit" }).then(function(r) {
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
  function hex(buf) {
    return Array.prototype.map.call(new Uint8Array(buf), function(x) {
      return ("0" + x.toString(16)).slice(-2);
    }).join("");
  }
  function fingerprint() {
    if (state.fp) return Promise.resolve(state.fp);
    try {
      var kept = localStorage.getItem("pk_fp");
      if (/^[0-9a-f]{64}$/.test(kept || "")) {
        state.fp = kept;
        return Promise.resolve(kept);
      }
    } catch (e) {
    }
    var parts = [navigator.userAgent, navigator.language, (navigator.languages || []).join(","), navigator.platform || "", navigator.hardwareConcurrency || 0, navigator.deviceMemory || 0, screen.width + "x" + screen.height + "x" + screen.colorDepth, window.devicePixelRatio || 1, (new Date()).getTimezoneOffset(), navigator.maxTouchPoints || 0];
    try {
      parts.push(Intl.DateTimeFormat().resolvedOptions().timeZone || "");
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
      parts.push(c.toDataURL());
    } catch (e) {
    }
    try {
      var g = document.createElement("canvas").getContext("webgl");
      var d = g && g.getExtension("WEBGL_debug_renderer_info");
      if (d) parts.push(g.getParameter(d.UNMASKED_VENDOR_WEBGL) + "|" + g.getParameter(d.UNMASKED_RENDERER_WEBGL));
    } catch (e) {
    }
    return crypto.subtle.digest("SHA-256", new TextEncoder().encode(parts.join("||"))).then(function(b) {
      state.fp = hex(b);
      try {
        localStorage.setItem("pk_fp", state.fp);
      } catch (e) {
      }
      return state.fp;
    });
  }
  function check() {
    var e = t("e");
    if (!$("chName").value.trim()) return e.name;
    if (!linkOk($("chLink").value)) return e.link;
    var ks = chosenKinds();
    if (!ks.length) return e.kinds;
    for (var i = 0; i < ks.length; i++) if (!linkOk(linkOf(ks[i]))) return e.kindLink;
    if (!state.file) return e.video;
    if (state.dur > 0 && state.dur < MIN_SEC) return e.video_short;
    var em = $("email").value.trim().toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(em)) return e.email;
    if ($("email2").value.trim().toLowerCase() !== em) return e.email_mismatch;
    return "";
  }
  function newCaptcha() {
    $("capAnswer").value = "";
    return fingerprint().then(function(fp) {
      return api("captcha", { fp });
    }).then(function(d) {
      if (!d._ok) return showError("error", errText(d));
      state.cap = d.id;
      $("capImg").src = d.svg;
      $("captcha").hidden = false;
      $("go").hidden = true;
      $("capAnswer").focus();
    });
  }
  function startVerify() {
    var a = $("capAnswer").value.trim();
    if (!/^\d{1,9}$/.test(a)) return showError("error", t("e").captcha_wrong);
    $("capGo").disabled = true;
    var email = $("email").value.trim().toLowerCase();
    api("start", { email, email2: $("email2").value.trim().toLowerCase(), fp: state.fp, cap: state.cap, answer: a, lang: L }).then(function(d) {
      $("capGo").disabled = false;
      if (!d._ok) {
        showError("error", errText(d));
        if (d.error === "captcha_wrong" || d.error === "captcha_expired" || d.error === "slow_down") newCaptcha();
        else {
          $("captcha").hidden = true;
          $("go").hidden = false;
        }
        return;
      }
      showError("error", "");
      state.sid = d.sid;
      state.email = email;
      state.resends = d.resends;
      startTimer(d.left || 18e4);
      $("codeEmail").textContent = email;
      $("form").hidden = true;
      $("codeStep").hidden = false;
      $("code").value = "";
      showError("codeError", "");
      $("codeStep").scrollIntoView({ block: "start" });
      $("code").focus();
    });
  }
  var timer = 0;
  function startTimer(ms) {
    state.left = ms;
    state.sentAt = Date.now();
    clearInterval(timer);
    tick();
    timer = setInterval(tick, 500);
  }
  function tick() {
    var left = Math.max(0, state.left - (Date.now() - state.sentAt));
    var s = Math.ceil(left / 1e3);
    $("timer").textContent = Math.floor(s / 60) + ":" + ("0" + s % 60).slice(-2);
    $("timer").classList.toggle("over", left === 0);
    if (left === 0 && !$("codeStep").hidden && !$("codeError").textContent) showError("codeError", t("timeUp"));
    resendLabel();
  }
  function resendLabel() {
    var b = $("resend");
    if (!state.sid) return;
    var since = Date.now() - state.sentAt;
    if (state.resends <= 0) {
      b.textContent = t("resendNone");
      b.disabled = true;
      return;
    }
    if (since < 6e4) {
      b.textContent = fmt(t("resendIn"), { s: Math.ceil((6e4 - since) / 1e3) });
      b.disabled = true;
      return;
    }
    b.textContent = fmt(t("resend"), { n: state.resends });
    b.disabled = false;
  }
  function resend() {
    $("resend").disabled = true;
    api("resend", { sid: state.sid, fp: state.fp }).then(function(d) {
      if (!d._ok) {
        showError("codeError", errText(d));
        if (d.error === "blocked_24h" || d.error === "expired") {
          state.resends = 0;
          clearInterval(timer);
        }
        resendLabel();
        return;
      }
      state.resends = d.resends;
      startTimer(d.left || 18e4);
      showError("codeError", "");
      $("code").value = "";
      $("code").focus();
    });
  }
  function confirmCode() {
    var code = $("code").value.replace(/\D/g, "");
    if (code.length !== 6) return;
    $("codeGo").disabled = true;
    api("verify", { sid: state.sid, code, fp: state.fp }).then(function(d) {
      $("codeGo").disabled = false;
      if (!d._ok) {
        showError("codeError", errText(d));
        if (d.error === "too_many_tries" || d.error === "expired" || d.error === "bad_device") {
          clearInterval(timer);
          setTimeout(restart, 1800);
        }
        return;
      }
      clearInterval(timer);
      $("codeStep").hidden = true;
      upload();
    });
  }
  function restart() {
    state.sid = "";
    state.parts = [];
    $("codeStep").hidden = true;
    $("upStep").hidden = true;
    $("form").hidden = false;
    $("captcha").hidden = true;
    $("go").hidden = false;
  }
  function setPct(p) {
    $("barFill").style.width = p.toFixed(1) + "%";
    $("pct").textContent = Math.floor(p) + "%";
  }
  function upload() {
    $("upStep").hidden = false;
    $("upRetry").hidden = true;
    showError("upError", "");
    $("upStep").scrollIntoView({ block: "start" });
    var f = state.file;
    setPct(0);
    api("upload", { sid: state.sid, fp: state.fp, size: f.size, type: state.type, dur: Math.round(state.dur || 0) }).then(function(d) {
      if (!d._ok) return upFail(d);
      var partSize = d.part, total = d.parts, n = 1;
      state.parts = [];
      function next() {
        if (n > total) return finish();
        var start = (n - 1) * partSize, end = Math.min(f.size, start + partSize);
        var tries = 0;
        function send() {
          var xhr = new XMLHttpRequest();
          xhr.open("PUT", BASE + "part?sid=" + encodeURIComponent(state.sid) + "&fp=" + encodeURIComponent(state.fp) + "&n=" + n);
          xhr.upload.onprogress = function(ev) {
            if (ev.lengthComputable) setPct((start + ev.loaded) / f.size * 100);
          };
          xhr.onload = function() {
            var r = {};
            try {
              r = JSON.parse(xhr.responseText);
            } catch (e) {
            }
            if (xhr.status === 200 && r.etag) {
              state.parts.push({ n, etag: r.etag });
              setPct(end / f.size * 100);
              n++;
              next();
            } else if (++tries < 3 && xhr.status >= 500) setTimeout(send, 1500 * tries);
            else upFail(r.error ? r : { error: "bad_part" });
          };
          xhr.onerror = function() {
            if (++tries < 3) setTimeout(send, 2e3 * tries);
            else upFail({ error: "network" });
          };
          xhr.send(f.slice(start, end));
        }
        send();
      }
      next();
    });
  }
  function finish() {
    $("pct").textContent = t("sending");
    api("finish", { sid: state.sid, fp: state.fp, parts: state.parts }).then(function(d) {
      if (!d._ok) return upFail(d);
      var links = {};
      chosenKinds().forEach(function(k) {
        links[k] = linkOf(k);
      });
      return api("submit", { sid: state.sid, fp: state.fp, channel_name: $("chName").value.trim(), channel_link: $("chLink").value.trim(), kinds: chosenKinds(), links }).then(function(r) {
        if (!r._ok) return upFail(r);
        $("upStep").hidden = true;
        $("okEmail").textContent = state.email;
        $("okStep").hidden = false;
        $("okStep").scrollIntoView({ block: "start" });
      });
    });
  }
  function upFail(d) {
    showError("upError", errText(d));
    var again = d.error === "bad_part" || d.error === "network" || d.error === "other";
    $("upRetry").hidden = !again;
    if (!again && d.error !== "already_done") setTimeout(restart, 2500);
  }
  $("lang").addEventListener("click", function() {
    L = L === "ar" ? "en" : "ar";
    try {
      localStorage.setItem("pk_lang", L);
    } catch (e) {
    }
    apply();
  });
  $("video").addEventListener("change", function(e) {
    pickVideo(e.target.files && e.target.files[0]);
  });
  $("form").addEventListener("submit", function(e) {
    e.preventDefault();
    var msg = check();
    if (msg) return showError("error", msg);
    showError("error", "");
    $("warn").hidden = false;
  });
  $("warnNo").addEventListener("click", function() {
    $("warn").hidden = true;
  });
  $("warnYes").addEventListener("click", function() {
    $("warn").hidden = true;
    newCaptcha();
  });
  $("capNew").addEventListener("click", newCaptcha);
  $("capGo").addEventListener("click", startVerify);
  $("capAnswer").addEventListener("keydown", function(e) {
    if (e.key === "Enter") {
      e.preventDefault();
      startVerify();
    }
  });
  $("code").addEventListener("input", function() {
    this.value = this.value.replace(/\D/g, "").slice(0, 6);
    if (this.value.length === 6) confirmCode();
  });
  $("codeGo").addEventListener("click", confirmCode);
  $("resend").addEventListener("click", resend);
  $("back").addEventListener("click", function() {
    clearInterval(timer);
    restart();
  });
  $("upRetry").addEventListener("click", upload);
  apply();
})();
