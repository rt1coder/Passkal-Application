(function() {
  "use strict";
  var BASE = "https://passkalapp.passkalapp.workers.dev/v1/public/";
  var MAIL = "PasskalSupport@gmail.com";
  var PRICES = { 24: 10, 48: 20, 72: 35 };
  var RATE = 0;
  var INTERESTS = [];
  var state = { kind: "", sub: "", interests: {}, hours: 0, pay: "", photo: "", sid: "", email: "", fp: "", cap: "", resends: 2, left: 0, sentAt: 0 };
  var T = { ar: { h1: "أعلن على Passkal", lead: "إعلانك يظهر فقط في القنوات المهتمة بموضوعه، فيصل إلى الناس المهتمين فعلاً، ولا يزعج غيرهم. أسعار ثابتة، ولا نجمع أي معلومات عن المستخدمين.", f1: "حسب الاهتمام", f1s: "في القنوات المناسبة فقط", f2: "أسعار ثابتة", f2s: "24، 48 أو 72 ساعة", f3: "بدون تتبّع", f3s: "لا نعرف من شاهد إعلانك", q1: "ما نوع إعلانك؟", kChannel: "قناة على Passkal", kSite: "موقع إلكتروني أو مكان", kTech: "تقنية أو تطبيق", subQ: "ما الذي تعلن عنه بالتحديد؟", pick: "اختر…", q3: "ما وصف الإعلان؟", titleP: "عنوان قصير يظهر بخط عريض", q4: "ما تفاصيل الإعلان؟", bodyP: "ماذا تقدّم؟ ولماذا يهتم به الناس؟", q5: "صورة الإعلان", photoPick: "اختيار صورة", photoDel: "إزالة الصورة", photoHint: "اختيارية. تُقص تلقائياً لتصبح مربعة (512 × 512) وتُحذف منها معلومات الكاميرا والموقع.", q6: "ما القنوات المستهدفة؟", q6h: "اختر موضوعاً واحداً أو أكثر. يظهر إعلانك فقط في القنوات المهتمة بها.", loading: "جارٍ التحميل…", loadFail: "تعذّر تحميل القائمة. حاول لاحقاً.", q7: "كم مدة الإعلان؟", hours: " ساعة", atReview: "يُحدد عند المراجعة", iqd: " د.ع", rate: "سعر الدولار اليوم: 1$ = {r} دينار عراقي (100$ = {h} د.ع).", q8: "طريقة الدفع", payCard: "ماستر كارد (سوبر كي)", payUsdt: "USDT (شبكة TRC20)", agree: "أوافق على شروط الإعلان على Passkal", termsMore: "تعرّف على المزيد حول شروط الإعلانات", see: "راجع", termsLink: "شروط الاستخدام", privacyLink: "سياسة الخصوصية", reportMore: "تعرّف على المزيد حول الإبلاغ عن الإعلانات المخالفة", reportText: "أي مستخدم يستطيع الإبلاغ عن إعلان من زر ⋮ بجانبه (مكرر، مزعج، احتيال، غير لائق، مضلل). تصل البلاغات إلى فريق Passkal دون معرفة من أبلغ، ويُوقف الإعلان المخالف فوراً.", rules: ["ممنوع إعلانات القمار والمراهنات.", "ممنوع المحتوى الإباحي أو الجنسي بأي شكل.", "ممنوع إعلانات المخرّبين والجهات المخرّبة، والاحتيال والنصب.", "ممنوع التطرف والإرهاب، والقنوات أو المواقع المتطرفة.", "ممنوع الأسلحة والمخدرات وكل ما يخالف القانون.", "إعلانات العملات الرقمية والاستثمار تخضع لمراجعة إضافية، وقد تُرفض.", "يجب أن يكون الرابط أو الموقع حقيقياً ومطابقاً لوصف الإعلان.", "إثبات دفع مزيّف يعني حظراً دائماً للبريد والشبكة والمتصفح.", "يحق لفريق Passkal رفض أي إعلان أو إيقافه إذا خالف الشروط."], q9: "بريدك الإلكتروني", email2P: "أعد كتابة البريد للتأكيد", emailHint: "سنرسل إليه كود تحقق، ثم نتيجة المراجعة وطريقة الدفع. هذا البريد للإعلانات فقط ولا يُستخدم لاستعادة أي حساب.", capTitle: "للتأكد أنك لست برنامجاً آلياً: ما ناتج الجمع؟", capP: "الناتج", capGo: "تأكيد", verify: "تحقق", codeTitle: "أدخل كود التحقق", codeSent: "أرسلنا كوداً من 6 أرقام إلى", codeGo: "تأكيد الكود", resend: "إعادة إرسال الكود ({n} متبقية)", resendIn: "إعادة الإرسال بعد {s} ثانية", resendNone: "لا يمكن إرسال كود آخر", spamTitle: "لم يصلك الكود؟", spamTitle2: "تأكد من مجلد Spam", spamText: "افتح مجلد الرسائل غير المرغوب فيها (Spam أو Junk) في بريدك. إذا وجدت رسالتنا هناك، اضغط «ليس رسالة غير مرغوب فيها» حتى تصلك رسائلنا القادمة في البريد الوارد.", back: "تعديل البريد أو الطلب", okTitle: "تم التحقق من بريدك", okWait: "جارٍ إرسال طلبك إلى فريق Passkal…", okSent: "تم إرسال طلبك بنجاح", okSentText: "وصل طلبك إلى فريق Passkal وسنرد عليك بعد المراجعة.", okNo: "رقم الطلب:", okMail: "ستصلك كل التفاصيل على بريدك الإلكتروني:", onlyAds: "هذا البريد للإعلانات فقط، ولا يُستخدم لاستعادة أي حساب.", share: "حفظ نسخة الفاتورة", home: "الرئيسية", os: "مفتوح المصدر", chWhere: "معرّف قناتك على Passkal", chHint: "القنوات داخل Passkal لا تحتاج رابطاً: اكتب معرّف القناة فقط (القناة يجب أن تكون عامة).", placeWhere: "موقع المكان", placeP: "https://maps.google.com/… أو العنوان الكامل", placeHint: "مطلوب: رابط الموقع على الخريطة، أو العنوان الكامل (المدينة، المنطقة، الشارع).", linkWhere: "الرابط", linkHint: "مطلوب: رابط مباشر يبدأ بـ https:// ويطابق وصف الإعلان.", timeUp: "انتهت صلاحية الكود. اطلب كوداً جديداً.", e: { kind: "اختر نوع الإعلان.", sub: "اختر ما الذي تعلن عنه بالتحديد.", channel: "اكتب معرّف قناتك بالشكل الصحيح، مثل @mychannel.", place: "اكتب موقع المكان: رابط الخريطة أو العنوان الكامل.", placeLink: "رابط الموقع يجب أن يبدأ بـ https://.", link: "اكتب رابطاً صحيحاً يبدأ بـ https://.", title: "اكتب وصف الإعلان (3 أحرف على الأقل).", body: "اكتب تفاصيل الإعلان (10 أحرف على الأقل).", interests: "اختر قناة مستهدفة واحدة على الأقل.", hours: "اختر مدة الإعلان.", pay: "اختر طريقة الدفع.", agree: "يجب الموافقة على شروط الإعلان.", email: "اكتب بريدك الإلكتروني بالشكل الصحيح.", email_mismatch: "البريدان غير متطابقين.", photo: "تعذّر قراءة الصورة. اختر صورة JPEG أو PNG أو WebP (حتى 15 ميغابايت).", captcha_wrong: "الناتج غير صحيح. جرّب العملية الجديدة.", captcha_expired: "انتهت صلاحية العملية. هذه عملية جديدة.", bad_email: "هذا البريد غير مقبول. استخدم بريداً حقيقياً دائماً.", banned: "هذا البريد أو الجهاز محظور من الإعلان على Passkal.", blocked_24h: "تم إيقاف الطلبات من هذا البريد أو الجهاز لمدة 24 ساعة بسبب كثرة المحاولات.", pending_request: "لديك طلب قيد المراجعة. يمكنك إرسال طلب آخر بعد رد فريق Passkal.", slow_down: "محاولات كثيرة. انتظر قليلاً ثم حاول.", mail_off: "إرسال البريد متوقف مؤقتاً. حاول لاحقاً.", mail_failed: "تعذّر إرسال البريد. تأكد من العنوان وحاول لاحقاً.", code_wrong: "الكود غير صحيح ({n} محاولات متبقية).", code_expired: "انتهت صلاحية الكود. اطلب كوداً جديداً.", too_many_tries: "محاولات خاطئة كثيرة. ابدأ من جديد.", expired: "انتهت الجلسة. ابدأ من جديد.", bad_device: "تغيّر المتصفح. ابدأ من جديد من نفس المتصفح.", wait: "انتظر {s} ثانية قبل طلب كود جديد.", bad_photo: "الصورة غير مقبولة.", network: "تعذّر الاتصال. تحقق من الإنترنت وحاول مجدداً.", other: "حدث خطأ. حاول مجدداً." }, kinds: { channel: "قناة على Passkal", site: "موقع إلكتروني أو مكان", tech: "تقنية أو تطبيق" }, subs: { site: [["shop", "متجر إلكتروني أو موقع ملابس", "link"], ["food", "موقع طبخ أو مطعم", "link"], ["realestate", "موقع عقارات", "link"], ["crypto", "موقع عملات رقمية", "link", "إعلانات العملات الرقمية تخضع لمراجعة إضافية وقد تُرفض."], ["place", "مكان على أرض الواقع (محل، مطعم، شركة)", "place"], ["instagram", "حساب انستغرام", "link"], ["facebook", "صفحة أو حساب فيسبوك", "link"], ["education", "جامعة، كلية، مدرسة أو معهد", "link"], ["arts", "فنون جميلة", "link"], ["other", "موقع آخر", "link"]], tech: [["app", "ترويج لتطبيق", "link"], ["service", "خدمة تقنية أو برمجية", "link"], ["device", "أجهزة وإلكترونيات", "link"], ["other", "أخرى", "link"]] }, inv: { title: "أريد أعلن على Passkal", sub: "فاتورة طلب إعلان · Passkal Ads", kind: "نوع الإعلان", where: "الرابط / الموقع", chan: "القناة", ad: "وصف الإعلان", body: "التفاصيل", targets: "القنوات المستهدفة", hours: "المدة", pay: "طريقة الدفع", mail: "البريد", total: "المجموع", note: "يتم إكمال عملية الدفع بعد مراجعة فريق Passkal، وسوف يتم إرسال طريقة إكمال الدفع على بريدك الإلكتروني.", foot: "نسخة لك · Passkal Ads" }, sep: "، " }, en: { h1: "Advertise on Passkal", lead: "Your ad shows only in channels interested in its topic, so it reaches people who really care and doesn't bother others. Fixed prices, and we collect nothing about users.", f1: "By interest", f1s: "Only in matching channels", f2: "Fixed prices", f2s: "24, 48 or 72 hours", f3: "No tracking", f3s: "We don't know who saw your ad", q1: "What are you advertising?", kChannel: "A channel on Passkal", kSite: "A website or a place", kTech: "Technology or an app", subQ: "What exactly?", pick: "Choose…", q3: "Ad title", titleP: "A short title shown in bold", q4: "Ad details", bodyP: "What do you offer, and why will people care?", q5: "Ad picture", photoPick: "Choose a picture", photoDel: "Remove the picture", photoHint: "Optional. It's cut square automatically (512 × 512) and camera / location data is removed.", q6: "Which channels?", q6h: "Pick one or more topics. Your ad shows only in channels interested in them.", loading: "Loading…", loadFail: "Couldn't load the list. Try later.", q7: "How long?", hours: " hours", atReview: "Set at review", iqd: " IQD", rate: "Today's dollar: $1 = {r} Iraqi dinars ($100 = {h} IQD).", q8: "Payment method", payCard: "MasterCard (Super Key)", payUsdt: "USDT (TRC20 network)", agree: "I agree to the Passkal ad terms", termsMore: "More about the ad terms", see: "See", termsLink: "Terms of use", privacyLink: "Privacy policy", reportMore: "More about reporting ads", reportText: "Anyone can report an ad from the ⋮ button next to it (repeated, annoying, scam, inappropriate, misleading). Reports reach the Passkal team without telling who reported, and a breaking ad is stopped at once.", rules: ["No gambling or betting ads.", "No porn or sexual content of any kind.", "No ads for saboteurs or harmful groups, scams or fraud.", "No extremism or terrorism, or extremist channels / sites.", "No weapons, drugs or anything illegal.", "Crypto and investment ads get an extra review and may be refused.", "The link or place must be real and match the ad.", "A fake payment proof means a permanent ban of the e-mail, network and browser.", "The Passkal team may refuse or stop any ad that breaks the terms."], q9: "Your e-mail", email2P: "Type the e-mail again to confirm", emailHint: "We'll send a verification code to it, then the review result and how to pay. This e-mail is for ads only and is never used to recover any account.", capTitle: "To make sure you're not a robot: what is the sum?", capP: "Answer", capGo: "Confirm", verify: "Verify", codeTitle: "Enter the verification code", codeSent: "We sent a 6-digit code to", codeGo: "Confirm code", resend: "Send the code again ({n} left)", resendIn: "Send again in {s} s", resendNone: "No more codes can be sent", spamTitle: "No code yet?", spamTitle2: "Check your Spam folder", spamText: 'Open the Spam (Junk) folder of your mail. If our message is there, tap "Not spam" so our next messages land in your inbox.', back: "Change the e-mail or the request", okTitle: "Your e-mail is verified", okWait: "Sending your request to the Passkal team…", okSent: "Your request was sent", okSentText: "Your request reached the Passkal team. We'll answer after the review.", okNo: "Request number:", okMail: "All the details will come to your e-mail:", onlyAds: "This e-mail is for ads only and is never used to recover any account.", share: "Save a copy of the invoice", home: "Home", os: "Open source", chWhere: "Your channel's username on Passkal", chHint: "Passkal channels need no link: just type the channel's username (the channel must be public).", placeWhere: "Where is the place?", placeP: "https://maps.google.com/… or the full address", placeHint: "Required: a map link, or the full address (city, area, street).", linkWhere: "Link", linkHint: "Required: a direct link starting with https:// that matches the ad.", timeUp: "The code has expired. Ask for a new one.", e: { kind: "Choose what you're advertising.", sub: "Choose what exactly.", channel: "Type your channel's username correctly, like @mychannel.", place: "Type where the place is: a map link or the full address.", placeLink: "The map link must start with https://.", link: "Type a correct link starting with https://.", title: "Type the ad title (at least 3 letters).", body: "Type the ad details (at least 10 letters).", interests: "Pick at least one topic.", hours: "Choose how long.", pay: "Choose the payment method.", agree: "You must agree to the ad terms.", email: "Type your e-mail correctly.", email_mismatch: "The two e-mails don't match.", photo: "Couldn't read the picture. Choose a JPEG, PNG or WebP (up to 15 MB).", captcha_wrong: "Wrong answer. Try the new sum.", captcha_expired: "The sum expired. Here is a new one.", bad_email: "This e-mail isn't accepted. Use a real, lasting e-mail.", banned: "This e-mail or device is banned from advertising on Passkal.", blocked_24h: "Requests from this e-mail or device are stopped for 24 hours (too many tries).", pending_request: "You already have a request under review. You can send another after the Passkal team answers.", slow_down: "Too many tries. Wait a little and try again.", mail_off: "E-mail sending is paused. Try later.", mail_failed: "Couldn't send the e-mail. Check the address and try later.", code_wrong: "Wrong code ({n} tries left).", code_expired: "The code has expired. Ask for a new one.", too_many_tries: "Too many wrong codes. Start again.", expired: "The session ended. Start again.", bad_device: "The browser changed. Start again from the same browser.", wait: "Wait {s} seconds before asking for a new code.", bad_photo: "The picture isn't accepted.", network: "Couldn't connect. Check the internet and try again.", other: "Something went wrong. Try again." }, kinds: { channel: "A channel on Passkal", site: "A website or a place", tech: "Technology or an app" }, subs: { site: [["shop", "Online shop or clothes site", "link"], ["food", "Cooking site or restaurant", "link"], ["realestate", "Real estate site", "link"], ["crypto", "Crypto site", "link", "Crypto ads get an extra review and may be refused."], ["place", "A real place (shop, restaurant, company)", "place"], ["instagram", "Instagram account", "link"], ["facebook", "Facebook page or account", "link"], ["education", "University, college, school or institute", "link"], ["arts", "Fine arts", "link"], ["other", "Another site", "link"]], tech: [["app", "Promoting an app", "link"], ["service", "A tech or software service", "link"], ["device", "Devices and electronics", "link"], ["other", "Other", "link"]] }, inv: { title: "I want to advertise on Passkal", sub: "Ad request invoice · Passkal Ads", kind: "Type", where: "Link / place", chan: "Channel", ad: "Title", body: "Details", targets: "Channels", hours: "Duration", pay: "Payment", mail: "E-mail", total: "Total", note: "Payment is completed after the Passkal team's review; how to pay will be sent to your e-mail.", foot: "Your copy · Passkal Ads" }, sep: ", " } };
  var L = "ar";
  try {
    L = new URLSearchParams(location.search).get("lang") === "en" ? "en" : localStorage.getItem("pk_lang") || ((navigator.language || "").slice(0, 2) === "ar" ? "ar" : "ar");
  } catch (e) {
    L = "ar";
  }
  if (L !== "en") L = "ar";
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
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }
  function money(n) {
    return String(Math.round(n)).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  }
  function svgOf(markup) {
    var s = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    s.setAttribute("viewBox", "0 0 24 24");
    s.innerHTML = markup;
    return s;
  }
  function svgDollar() {
    return svgOf('<circle cx="12" cy="12" r="11" fill="#2E7D32"/><path fill="#fff" d="M12.8 18.6v1.6h-1.6v-1.6c-1.9-.2-3.3-1.4-3.4-3.2h1.9c.1.9.9 1.6 2.3 1.6 1.4 0 2.1-.6 2.1-1.5 0-.8-.6-1.2-2.2-1.6-2.3-.5-3.7-1.3-3.7-3.2 0-1.6 1.2-2.8 3-3.1V4.9h1.6v1.7c1.7.3 2.9 1.4 3 3.1h-1.9c-.1-.9-.8-1.5-2.1-1.5-1.2 0-1.9.6-1.9 1.4 0 .8.7 1.1 2.2 1.5 2.4.6 3.7 1.4 3.7 3.3 0 1.7-1.3 2.9-3 3.2z"/>');
  }
  function svgDinar() {
    return svgOf('<circle cx="12" cy="12" r="11" fill="#B7860B"/><text x="12" y="15.6" text-anchor="middle" font-size="9" font-weight="700" fill="#fff" font-family="Tahoma,Arial,sans-serif">IQD</text>');
  }
  function apply() {
    document.documentElement.lang = L;
    document.documentElement.dir = L === "ar" ? "rtl" : "ltr";
    document.title = L === "ar" ? "Passkal Ads — أعلن على Passkal" : "Passkal Ads — Advertise on Passkal";
    Array.prototype.forEach.call(document.querySelectorAll("[data-t]"), function(n) {
      var v = t(n.getAttribute("data-t"));
      if (typeof v === "string") n.textContent = v;
    });
    Array.prototype.forEach.call(document.querySelectorAll("[data-tp]"), function(n) {
      n.placeholder = t(n.getAttribute("data-tp"));
    });
    $("lang").textContent = L === "ar" ? "English" : "العربية";
    var rules = $("rules");
    rules.textContent = "";
    t("rules").forEach(function(r) {
      rules.appendChild(el("li", null, r));
    });
    var keep = state.sub;
    fillSubs();
    $("sub").value = keep;
    state.sub = keep;
    onSub();
    plans();
    interests();
    resendLabel();
  }
  function pickOne(box, onPick) {
    Array.prototype.forEach.call(box.querySelectorAll("button"), function(b) {
      b.addEventListener("click", function() {
        Array.prototype.forEach.call(box.querySelectorAll("button"), function(x) {
          x.classList.toggle("on", x === b);
        });
        onPick(b.getAttribute("data-v"));
      });
    });
  }
  function renumber() {
    var n = $("whereBox").hidden ? 2 : 3;
    ["n3", "n4", "n5", "n6", "n7", "n8", "n9"].forEach(function(id, i) {
      $(id).textContent = String(n + i);
    });
  }
  function subInfo() {
    return (t("subs")[state.kind] || []).filter(function(x) {
      return x[0] === state.sub;
    })[0];
  }
  function fillSubs() {
    var sel = $("sub");
    sel.textContent = "";
    var list = t("subs")[state.kind];
    $("subBox").hidden = !list;
    if (!list) return;
    var first = el("option", null, t("pick"));
    first.value = "";
    sel.appendChild(first);
    list.forEach(function(x) {
      var o = el("option", null, x[1]);
      o.value = x[0];
      sel.appendChild(o);
    });
  }
  function onKind(v) {
    state.kind = v;
    state.sub = "";
    fillSubs();
    onSub();
  }
  function onSub() {
    state.sub = $("sub").value || "";
    var info = subInfo();
    $("subWarn").hidden = !(info && info[3]);
    if (info && info[3]) $("subWarn").textContent = info[3];
    var where = $("where");
    if (state.kind === "channel") {
      $("whereBox").hidden = false;
      $("whereTitle").textContent = t("chWhere");
      where.placeholder = "@username";
      $("whereHint").textContent = t("chHint");
    } else if (info && info[2] === "place") {
      $("whereBox").hidden = false;
      $("whereTitle").textContent = t("placeWhere");
      where.placeholder = t("placeP");
      $("whereHint").textContent = t("placeHint");
    } else if (state.kind) {
      $("whereBox").hidden = false;
      $("whereTitle").textContent = t("linkWhere");
      where.placeholder = "https://…";
      $("whereHint").textContent = t("linkHint");
    } else $("whereBox").hidden = true;
    renumber();
  }
  function plans() {
    var box = $("plans");
    box.textContent = "";
    [24, 48, 72].forEach(function(h) {
      var b = el("button", "plan" + (state.hours === h ? " on" : ""));
      b.type = "button";
      b.appendChild(el("b", null, h + t("hours")));
      var usd = el("div", "price");
      usd.appendChild(svgDollar());
      usd.appendChild(el("span", null, "$" + PRICES[h]));
      b.appendChild(usd);
      var iqd = el("div", "price iqd");
      iqd.appendChild(svgDinar());
      iqd.appendChild(el("span", null, RATE ? money(PRICES[h] * RATE) + t("iqd") : t("atReview")));
      b.appendChild(iqd);
      b.addEventListener("click", function() {
        state.hours = h;
        plans();
      });
      box.appendChild(b);
    });
    $("rateLine").textContent = RATE ? fmt(t("rate"), { r: money(RATE), h: money(RATE * 100) }) : "";
  }
  function interests() {
    var box = $("interests");
    if (!INTERESTS.length) return;
    box.textContent = "";
    INTERESTS.forEach(function(x) {
      var b = el("button", state.interests[x.k] ? "on" : null, L === "ar" ? x.ar : x.en || x.ar);
      b.type = "button";
      b.addEventListener("click", function() {
        state.interests[x.k] = !state.interests[x.k];
        b.classList.toggle("on", !!state.interests[x.k]);
      });
      box.appendChild(b);
    });
  }
  function chosen() {
    return Object.keys(state.interests).filter(function(k) {
      return state.interests[k];
    });
  }
  function label(k) {
    var x = INTERESTS.filter(function(i) {
      return i.k === k;
    })[0];
    return x ? L === "ar" ? x.ar : x.en || x.ar : k;
  }
  function check() {
    var e = t("e");
    var where = $("where").value.trim();
    var info = subInfo();
    if (!state.kind) return e.kind;
    if (t("subs")[state.kind] && !state.sub) return e.sub;
    if (state.kind === "channel") {
      if (!/^@?[A-Za-z][A-Za-z0-9_]{4,14}$/.test(where)) return e.channel;
    } else if (info && info[2] === "place") {
      if (where.length < 8) return e.place;
      if (/^https?:/i.test(where) && !/^https:\/\/[^\s<>"']+$/.test(where)) return e.placeLink;
    } else if (!/^https:\/\/[^\s<>"']{4,}$/.test(where)) return e.link;
    if ($("title").value.trim().length < 3) return e.title;
    if ($("body").value.trim().length < 10) return e.body;
    if (!chosen().length) return e.interests;
    if (!state.hours) return e.hours;
    if (!state.pay) return e.pay;
    if (!$("agree").checked) return e.agree;
    var m1 = $("email").value.trim().toLowerCase(), m2 = $("email2").value.trim().toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(m1)) return e.email;
    if (m1 !== m2) return e.email_mismatch;
    return "";
  }
  function errText(d) {
    var e = t("e");
    var k = d && d.error;
    if (k === "code_wrong") return fmt(e.code_wrong, { n: d.left != null ? d.left : "" });
    if (k === "wait") return fmt(e.wait, { s: d.retry || 60 });
    if (k && /^bad_(where|title|text|interests|hours|pay|kind)$/.test(k)) return e[{ bad_where: "link", bad_title: "title", bad_text: "body", bad_interests: "interests", bad_hours: "hours", bad_pay: "pay", bad_kind: "kind" }[k]];
    return e[k] || e.other;
  }
  function showError(id, msg) {
    var n = $(id);
    n.hidden = !msg;
    n.textContent = msg || "";
    if (msg) n.scrollIntoView({ block: "center", behavior: "smooth" });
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
  function loadPhoto(file) {
    if (!file || file.size > 15 * 1024 * 1024 || !/^image\/(jpeg|png|webp)$/.test(file.type)) return showError("error", t("e").photo);
    var url = URL.createObjectURL(file);
    var img = new Image();
    img.onload = function() {
      var side = Math.min(img.naturalWidth, img.naturalHeight);
      if (side < 64) {
        URL.revokeObjectURL(url);
        return showError("error", t("e").photo);
      }
      var c = document.createElement("canvas");
      c.width = 512;
      c.height = 512;
      var x = c.getContext("2d");
      x.fillStyle = "#fff";
      x.fillRect(0, 0, 512, 512);
      x.drawImage(img, (img.naturalWidth - side) / 2, (img.naturalHeight - side) / 2, side, side, 0, 0, 512, 512);
      URL.revokeObjectURL(url);
      var q = 0.88, data = c.toDataURL("image/jpeg", q);
      while (data.length > 76e4 && q > 0.5) {
        q -= 0.08;
        data = c.toDataURL("image/jpeg", q);
      }
      state.photo = data.split(",")[1];
      $("photoImg").src = data;
      $("photoImg").hidden = false;
      $("photoDel").hidden = false;
      showError("error", "");
    };
    img.onerror = function() {
      URL.revokeObjectURL(url);
      showError("error", t("e").photo);
    };
    img.src = url;
  }
  function newCaptcha() {
    $("capAnswer").value = "";
    return fingerprint().then(function(fp) {
      return api("adreq/captcha", { fp });
    }).then(function(d) {
      if (!d._ok) return showError("error", errText(d));
      state.cap = d.id;
      $("capImg").src = d.svg;
      $("captcha").hidden = false;
      $("verify").hidden = true;
      $("capAnswer").focus();
    });
  }
  function startVerify() {
    var a = $("capAnswer").value.trim();
    if (!/^\d{1,9}$/.test(a)) return showError("error", t("e").captcha_wrong);
    $("capGo").disabled = true;
    var email = $("email").value.trim().toLowerCase();
    api("adreq/start", { email, email2: $("email2").value.trim().toLowerCase(), fp: state.fp, cap: state.cap, answer: a, lang: L }).then(function(d) {
      $("capGo").disabled = false;
      if (!d._ok) {
        showError("error", errText(d));
        if (d.error === "captcha_wrong" || d.error === "captcha_expired" || d.error === "slow_down") newCaptcha();
        else {
          $("captcha").hidden = true;
          $("verify").hidden = false;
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
    api("adreq/resend", { sid: state.sid, fp: state.fp }).then(function(d) {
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
    api("adreq/verify", { sid: state.sid, code, fp: state.fp }).then(function(d) {
      $("codeGo").disabled = false;
      if (!d._ok) {
        showError("codeError", errText(d));
        if (d.error === "too_many_tries" || d.error === "expired") setTimeout(goBack, 1800);
        return;
      }
      clearInterval(timer);
      $("codeStep").hidden = true;
      $("okStep").hidden = false;
      $("okStep").scrollIntoView({ block: "start" });
      setTimeout(submit, 900);
    });
  }
  function details() {
    return { sid: state.sid, fp: state.fp, kind: state.kind, sub: state.sub, where: $("where").value.trim(), title: $("title").value.trim(), body: $("body").value.trim(), interests: chosen(), hours: state.hours, pay: state.pay, photo: state.photo || void 0 };
  }
  var receipt = null;
  function submit() {
    var d = details();
    api("adreq/submit", d).then(function(r) {
      if (!r._ok) {
        $("okTitle").textContent = t("e").other;
        $("okText").textContent = errText(r);
        $("okStep").classList.add("bad");
        if (["expired", "not_verified", "bad_device"].indexOf(r.error) >= 0) setTimeout(goBack, 2500);
        else setTimeout(function() {
          $("okStep").hidden = true;
          $("okStep").classList.remove("bad");
          $("form").hidden = false;
          $("captcha").hidden = true;
          $("verify").hidden = false;
          showError("error", errText(r));
        }, 2500);
        return;
      }
      $("okTitle").textContent = t("okSent");
      $("okText").textContent = t("okSentText");
      $("okNo").textContent = r.no;
      $("okEmail").textContent = r.email;
      $("okMore").hidden = false;
      receipt = { no: r.no, date: new Date(), email: r.email };
      drawInvoice();
    });
  }
  function goBack() {
    clearInterval(timer);
    state.sid = "";
    $("codeStep").hidden = true;
    $("okStep").hidden = true;
    $("form").hidden = false;
    $("captcha").hidden = true;
    $("verify").hidden = false;
    $("form").scrollIntoView({ block: "start" });
  }
  function wrapText(ctx, text, x, y, maxW, lineH, maxLines) {
    var words = String(text).split(/\s+/), line = "", lines = 0;
    for (var i = 0; i < words.length; i++) {
      var test = line ? line + " " + words[i] : words[i];
      if (ctx.measureText(test).width > maxW && line) {
        ctx.fillText(line, x, y);
        y += lineH;
        line = words[i];
        if (++lines >= maxLines - 1) {
          line = words.slice(i).join(" ");
          while (ctx.measureText(line + "…").width > maxW && line.length) line = line.slice(0, -1);
          line += i < words.length - 1 ? "…" : "";
          break;
        }
      } else line = test;
    }
    if (line) {
      ctx.fillText(line, x, y);
      y += lineH;
    }
    return y;
  }
  function drawInvoice() {
    var c = $("invoice");
    c.height = 2600;
    var end = paintInvoice();
    c.height = Math.max(1100, Math.ceil(end + 150));
    paintInvoice();
  }
  function paintInvoice() {
    var c = $("invoice"), ctx = c.getContext("2d"), v = t("inv"), rtl = L === "ar";
    var W = c.width, H = c.height, S = rtl ? W - 80 : 80, F = "Tahoma, 'Noto Sans Arabic', Arial, sans-serif";
    var info = subInfo();
    ctx.fillStyle = "#FBFAF6";
    ctx.fillRect(0, 0, W, H);
    ctx.strokeStyle = "#1A1B1E";
    ctx.lineWidth = 3;
    ctx.strokeRect(30, 30, W - 60, H - 60);
    ctx.lineWidth = 1;
    ctx.strokeRect(42, 42, W - 84, H - 84);
    ctx.direction = rtl ? "rtl" : "ltr";
    ctx.textAlign = rtl ? "right" : "left";
    ctx.fillStyle = "#1A1B1E";
    ctx.font = "700 52px " + F;
    ctx.fillText(v.title, S, 140);
    ctx.font = "400 26px " + F;
    ctx.fillStyle = "#5F6368";
    ctx.fillText(v.sub, S, 186);
    ctx.direction = "ltr";
    ctx.textAlign = rtl ? "left" : "right";
    var E = rtl ? 80 : W - 80;
    ctx.font = "700 30px " + F;
    ctx.fillStyle = "#B7860B";
    ctx.fillText(receipt.no, E, 140);
    ctx.font = "400 24px " + F;
    ctx.fillStyle = "#5F6368";
    ctx.fillText(receipt.date.toISOString().slice(0, 10) + "  " + receipt.date.toTimeString().slice(0, 5), E, 184);
    ctx.fillStyle = "#1A1B1E";
    ctx.fillRect(80, 220, W - 160, 3);
    var y = 290;
    ctx.direction = rtl ? "rtl" : "ltr";
    function row(lab, value, big, max) {
      ctx.textAlign = rtl ? "right" : "left";
      ctx.font = "700 26px " + F;
      ctx.fillStyle = "#5F6368";
      ctx.fillText(lab, S, y);
      ctx.font = (big ? "700 30px " : "400 28px ") + F;
      ctx.fillStyle = "#1A1B1E";
      y = wrapText(ctx, value, rtl ? S - 250 : S + 250, y, W - 420, 40, max || 2) + 18;
    }
    row(v.kind, t("kinds")[state.kind] + (info ? " — " + info[1] : ""));
    row(state.kind === "channel" ? v.chan : v.where, $("where").value.trim());
    row(v.ad, $("title").value.trim(), true);
    row(v.body, $("body").value.trim(), false, 6);
    row(v.targets, chosen().map(label).join(t("sep")), false, 3);
    row(v.hours, state.hours + t("hours"));
    row(v.pay, state.pay === "card" ? t("payCard") : t("payUsdt"));
    row(v.mail, receipt.email);
    y += 10;
    ctx.fillStyle = "#1A1B1E";
    ctx.fillRect(80, y, W - 160, 2);
    y += 70;
    ctx.textAlign = rtl ? "right" : "left";
    ctx.font = "700 34px " + F;
    ctx.fillText(v.total, S, y);
    ctx.direction = "ltr";
    ctx.textAlign = rtl ? "left" : "right";
    ctx.font = "800 46px " + F;
    ctx.fillStyle = "#2E7D32";
    ctx.fillText("$" + PRICES[state.hours], E, y);
    if (RATE) {
      ctx.font = "600 28px " + F;
      ctx.fillStyle = "#5F6368";
      ctx.fillText(money(PRICES[state.hours] * RATE) + " IQD", E, y + 44);
    }
    y += 120;
    ctx.direction = rtl ? "rtl" : "ltr";
    ctx.textAlign = rtl ? "right" : "left";
    ctx.fillStyle = "#F1ECDD";
    ctx.fillRect(80, y - 44, W - 160, 150);
    ctx.fillStyle = "#1A1B1E";
    ctx.font = "400 25px " + F;
    var ny = wrapText(ctx, v.note, rtl ? S - 20 : S + 20, y, W - 200, 38, 3);
    ctx.textAlign = "center";
    ctx.font = "400 22px " + F;
    ctx.fillStyle = "#5F6368";
    ctx.fillText(v.foot + " · " + MAIL, W / 2, H - 80);
    return Math.max(ny, y + 110);
  }
  function share() {
    if (!receipt) return;
    $("invoice").toBlob(function(blob) {
      if (!blob) return;
      var file = new File([blob], "passkal-ads-" + receipt.no + ".png", { type: "image/png" });
      if (navigator.canShare && navigator.canShare({ files: [file] })) {
        navigator.share({ files: [file], title: "Passkal Ads " + receipt.no }).catch(function() {
        });
        return;
      }
      var a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = file.name;
      document.body.appendChild(a);
      a.click();
      setTimeout(function() {
        URL.revokeObjectURL(a.href);
        a.remove();
      }, 2e3);
    }, "image/png");
  }
  $("title").addEventListener("input", function() {
    $("titleN").textContent = $("title").value.length;
  });
  $("body").addEventListener("input", function() {
    $("bodyN").textContent = $("body").value.length;
  });
  $("sub").addEventListener("change", onSub);
  $("photo").addEventListener("change", function() {
    loadPhoto(this.files && this.files[0]);
    this.value = "";
  });
  $("photoDel").addEventListener("click", function() {
    state.photo = "";
    $("photoImg").hidden = true;
    $("photoImg").removeAttribute("src");
    $("photoDel").hidden = true;
  });
  $("lang").addEventListener("click", function() {
    L = L === "ar" ? "en" : "ar";
    try {
      localStorage.setItem("pk_lang", L);
    } catch (e) {
    }
    apply();
  });
  pickOne($("kind"), onKind);
  pickOne($("pay"), function(v) {
    state.pay = v;
  });
  $("form").addEventListener("submit", function(e) {
    e.preventDefault();
    var err = check();
    showError("error", err);
    if (err) return;
    newCaptcha();
  });
  $("capGo").addEventListener("click", startVerify);
  $("capAnswer").addEventListener("keydown", function(e) {
    if (e.key === "Enter") {
      e.preventDefault();
      startVerify();
    }
  });
  $("capNew").addEventListener("click", newCaptcha);
  $("code").addEventListener("input", function() {
    this.value = this.value.replace(/\D/g, "").slice(0, 6);
    if (this.value.length === 6) confirmCode();
  });
  $("codeGo").addEventListener("click", confirmCode);
  $("resend").addEventListener("click", resend);
  $("back").addEventListener("click", goBack);
  $("share").addEventListener("click", share);
  ["email", "email2"].forEach(function(id) {
    $(id).addEventListener("input", function() {
      if (!$("captcha").hidden) {
        $("captcha").hidden = true;
        $("verify").hidden = false;
      }
    });
  });
  $("email2").addEventListener("paste", function(e) {
    e.preventDefault();
  });
  apply();
  fingerprint();
  fetch(BASE + "ads").then(function(r) {
    return r.json();
  }).then(function(d) {
    RATE = Number(d.rate) || 0;
    if (d.prices) PRICES = { 24: d.prices["24"] || 10, 48: d.prices["48"] || 20, 72: d.prices["72"] || 35 };
    if (d.mail) MAIL = d.mail;
    INTERESTS = d.interests || [];
    plans();
    interests();
  }).catch(function() {
    $("interests").textContent = t("loadFail");
  });
})();
