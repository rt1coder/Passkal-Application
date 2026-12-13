(function() {
  "use strict";
  var DATA = null;
  var content = document.getElementById("content");
  var T = { ar: { find: "ابحث عن ملف…", missing: "الملف غير موجود.", loading: "جارٍ التحميل…", copy: "نسخ", copied: "✓ نُسخ", fail: "تعذّر التحميل.", files: " ملف", lines: " سطر", lns: " سطر", fls: " ملف", code: "الكود", readme: "اقرأني", security: "الأمان والبنية التحتية", about: "عن المشروع", aboutText: "منصة قنوات وغرف صوتية بلا رقم هاتف وبلا تتبّع. الخادم يتحقق من كل شيء، والتطبيق لا يُصدَّق في أي قرار.", langs: "اللغات", nav: ["مفتوح المصدر", "Passkal Ads", "الخصوصية", "الشروط"], home: "الرئيسية", title: "Passkal — مفتوح المصدر", r: { intro: "منصة قنوات وغرف صوتية: تابع القنوات التي تهمّك، وأنشئ قناتك، وتحدّث في الغرف الصوتية. بلا رقم هاتف، بلا بريد إلكتروني، وبلا تتبّع.", why: "لماذا نشرنا الكود؟", whyText: "حتى لا تحتاج أن تصدّقنا: يمكنك أن ترى بنفسك كيف يعمل كل شيء. أهم ما نريدك أن تتأكد منه: نحن لا نستطيع معرفة مفتاح حسابك، ولا نجمع معلومات عنك للإعلانات، والخادم هو من يتحقق من كل صلاحية وليس التطبيق.", what: "محتويات المستودع", android: " — تطبيق أندرويد مكتوب بلغة Kotlin.", server: " — الخادم: Cloudflare Worker واحد مقسّم إلى ملفات حسب الموضوع.", web: " — نسخة الويب (PWA) وملفات الموقع.", not: "ما الذي لم يُنشر؟", n1: "الأسرار والمفاتيح: هي متغيرات بيئة مشفّرة في Cloudflare وليست داخل الكود أصلاً.", n2: "لوحة الإدارة، وقائمة الكلمات المحظورة (حتى لا يُتحايل عليها)، وملفات الاختبار والتوقيع.", n3: "التعليقات الشارحة حُذفت من الملفات المنشورة؛ الكود نفسه كما هو.", lic: "الترخيص", licText: "الكود منشور للاطلاع والتدقيق. سيُعلن الترخيص قريباً." }, s: { title: "الأمان والبنية التحتية", key: "مفتاح حسابك: لا نعرفه", k1: "يُصنع المفتاح على الخادم من 32 بايت عشوائية، ويُعرض لك مرة واحدة فقط.", k2: "لا يُحفظ المفتاح نفسه أبداً؛ يُحفظ فقط ناتج HMAC-SHA256 له مع قيمة سرية (pepper) لا تخرج من Cloudflare. من هذا الناتج لا يمكن استرجاع مفتاحك.", codeAt: "الكود: ", zero: "ثقة صفرية بالتطبيق", z1: "كل قرار يتخذه الخادم: من يملك القناة، صلاحيات المشرفين، التعليقات، الحدود، الحظر.", z2: "صلاحيات المشرفين: ", z2b: " · التعليقات: ", z3: "كل طلب يحمل بصمة الجهاز وتوقيع التطبيق ومعرّفاً لا يتكرر، ويرفض الخادم الطلب المكرر.", ads: "الإعلانات لا تعرف عنك شيئاً", a1: "يُختار الإعلان حسب اهتمام القناة فقط (يختاره صاحب القناة)، ولا يُستخدم أي شيء عن القارئ، ولا يُعدّ من شاهد الإعلان.", a2: "طلبات الإعلان من الموقع: مسألة جمع مرسومة بخطوط، وكود من 6 أرقام على البريد صالح 3 دقائق، وحظر 24 ساعة بعد كثرة المحاولات، وحظر دائم لإثبات الدفع المزيّف: ", files: "الملفات", f1: "نوع الملف يُقرأ من أول بايتاته على الخادم وعلى الهاتف، لا من اسمه: لا يمكن تمرير تطبيق باسم فيديو أو صورة (ثغرة EvilVideo في تيليجرام 2024).", f2: "تُحذف علامات الاتجاه المخفية من أسماء الملفات (خدعة RLO) والرموز غير المرئية.", f3: "التحذير قبل الفتح لكل نوع ليس من قائمة قصيرة للمستندات والوسائط الآمنة، بدل قائمة بالأنواع الخطرة (ثغرة ‎.pyzw في تيليجرام ديسكتوب 2024). ملفات التطبيقات (APK) لها تحذير خاص.", f4: "الملفات تُحفظ في مساحة التطبيق الخاصة وتُفتح للقراءة فقط، وتُنزَّل دائماً كبايتات عادية لا تُشغَّل في المتصفح: ", links: "الروابط والصور", l1: "معاينة الرابط تتم من الخادم، فلا يرى الموقع عنوانك: ", l2: "الصور تُفحص على الهاتف وعلى الخادم (نوعها الحقيقي من أول بايتات، والحجم والأبعاد).", infra: "البنية التحتية", svc: "الخدمة", use: "الاستخدام", rows: [["Cloudflare Workers", "الخادم وواجهة البرمجة (API)"], ["Cloudflare Durable Objects", "الغرف الصوتية"], ["Cloudflare R2", "الصور والملفات والفيديو"], ["Cloudflare KV", "حدود الاستخدام والحماية من الإغراق"], ["Cloudflare Realtime", "نقل الصوت في الغرف"], ["Firebase Firestore", "قاعدة البيانات (يصل إليها الخادم فقط)"], ["Firebase Hosting", "الموقع ونسخة الويب"], ["Gmail API", "رسائل طلبات الإعلانات (كود التحقق والردود)"], ["FCM · Huawei Push · Web Push", "الإشعارات"]] } }, en: { find: "Find a file…", missing: "File not found.", loading: "Loading…", copy: "Copy", copied: "✓ Copied", fail: "Couldn't load.", files: " files", lines: " lines", lns: " lines", fls: " files", code: "Code", readme: "README", security: "Security & infrastructure", about: "About", aboutText: "Channels and voice rooms with no phone number and no tracking. The server checks everything; the app is never trusted with a decision.", langs: "Languages", nav: ["Open source", "Passkal Ads", "Privacy", "Terms"], home: "Home", title: "Passkal — Open source", r: { intro: "Channels and voice rooms: follow the channels you care about, make your own, and talk in voice rooms. No phone number, no e-mail, no tracking.", why: "Why is the code public?", whyText: "So you don't have to take our word for it: you can see how everything works. Most of all: we can't know your account key, we collect nothing about you for ads, and the server — not the app — checks every permission.", what: "What's in the repository", android: " — the Android app, written in Kotlin.", server: " — the server: one Cloudflare Worker split into files by topic.", web: " — the web version (PWA) and the site files.", not: "What isn't published?", n1: "Secrets and keys: they are encrypted environment variables in Cloudflare, never in the code.", n2: "The admin dashboard, the blocked-words list (so it can't be worked around), tests and signing files.", n3: "Explanatory comments were removed from the published files; the code itself is unchanged.", lic: "License", licText: "The code is published for reading and auditing. The license will be announced soon." }, s: { title: "Security & infrastructure", key: "Your account key: we don't know it", k1: "The key is made on the server from 32 random bytes and shown to you only once.", k2: "The key itself is never stored; only its HMAC-SHA256 with a secret value (pepper) that never leaves Cloudflare. Your key can't be recovered from it.", codeAt: "Code: ", zero: "Zero trust in the app", z1: "The server makes every decision: who owns a channel, admin rights, comments, limits, bans.", z2: "Admin rights: ", z2b: " · Comments: ", z3: "Every request carries the device fingerprint, the app signature and a one-time id; the server refuses repeats.", ads: "Ads know nothing about you", a1: "An ad is picked only by the channel's interest (set by the channel owner); nothing about the reader is used, and views aren't counted.", a2: "Ad requests from the site: a sum drawn as lines, a 6-digit e-mailed code valid for 3 minutes, a 24-hour block after too many tries, and a permanent ban for fake payment proofs: ", files: "Files", f1: "A file's type is read from its first bytes on the server and on the phone, not from its name: an app can't pass as a video or a picture (Telegram's EvilVideo, 2024).", f2: "Hidden direction marks (the RLO trick) and invisible characters are removed from file names.", f3: "A warning before opening every type that isn't on a short list of safe documents and media, instead of a list of dangerous types (Telegram Desktop's .pyzw, 2024). App files (APK) get their own warning.", f4: "Files are kept in the app's private storage, opened read-only, and always downloaded as plain bytes that never run in a browser: ", links: "Links and pictures", l1: "Link previews are made by the server, so the site never sees your address: ", l2: "Pictures are checked on the phone and on the server (their real type from the first bytes, size and dimensions).", infra: "Infrastructure", svc: "Service", use: "Used for", rows: [["Cloudflare Workers", "The server and the API"], ["Cloudflare Durable Objects", "Voice rooms"], ["Cloudflare R2", "Pictures, files and videos"], ["Cloudflare KV", "Usage limits and flood protection"], ["Cloudflare Realtime", "Audio in rooms"], ["Firebase Firestore", "The database (only the server reaches it)"], ["Firebase Hosting", "The site and the web version"], ["Gmail API", "Ad request e-mails (codes and replies)"], ["FCM · Huawei Push · Web Push", "Notifications"]] } } };
  var L = "ar";
  try {
    L = new URLSearchParams(location.search).get("lang") === "en" ? "en" : localStorage.getItem("pk_lang") === "en" ? "en" : "ar";
  } catch (e) {
  }
  var t = function(k) {
    return T[L][k];
  };
  var LANGS = { kotlin: ["Kotlin", "#A97BFF"], js: ["JavaScript", "#f1e05a"], css: ["CSS", "#563d7c"], html: ["HTML", "#e34c26"], xml: ["XML", "#0060ac"], gradle: ["Gradle", "#02303a"], json: ["JSON", "#292929"], text: ["Text", "#8d96a0"] };
  var ICON_DIR = "M1.75 1A1.75 1.75 0 0 0 0 2.75v10.5C0 14.22.78 15 1.75 15h12.5A1.75 1.75 0 0 0 16 13.25v-8.5A1.75 1.75 0 0 0 14.25 3H7.5a.25.25 0 0 1-.2-.1l-.9-1.2C6.07 1.26 5.55 1 5 1H1.75Z";
  var ICON_FILE = "M2 1.75C2 .784 2.784 0 3.75 0h6.586c.464 0 .909.184 1.237.513l2.914 2.914c.329.328.513.773.513 1.237v9.586A1.75 1.75 0 0 1 13.25 16h-9.5A1.75 1.75 0 0 1 2 14.25Zm1.75-.25a.25.25 0 0 0-.25.25v12.5c0 .138.112.25.25.25h9.5a.25.25 0 0 0 .25-.25V6h-2.75A1.75 1.75 0 0 1 9 4.25V1.5Zm6.75.062V4.25c0 .138.112.25.25.25h2.688l-.011-.013-2.914-2.914-.013-.011Z";
  function h(tag, attrs) {
    var el = document.createElement(tag);
    if (attrs) Object.keys(attrs).forEach(function(k) {
      var v = attrs[k];
      if (v == null) return;
      if (k === "class") el.className = v;
      else if (k === "text") el.textContent = v;
      else if (k.slice(0, 2) === "on") el.addEventListener(k.slice(2), v);
      else el.setAttribute(k, v);
    });
    for (var i = 2; i < arguments.length; i++) {
      var c = arguments[i];
      if (c == null) continue;
      if (Array.isArray(c)) c.forEach(function(x) {
        if (x != null) el.appendChild(typeof x === "string" ? document.createTextNode(x) : x);
      });
      else el.appendChild(typeof c === "string" ? document.createTextNode(c) : c);
    }
    return el;
  }
  function svg(d) {
    var s = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    s.setAttribute("viewBox", "0 0 16 16");
    var p = document.createElementNS("http://www.w3.org/2000/svg", "path");
    p.setAttribute("d", d);
    s.appendChild(p);
    return s;
  }
  function size(b) {
    return b > 1024 * 1024 ? (b / 1048576).toFixed(1) + " MB" : b > 1024 ? (b / 1024).toFixed(1) + " KB" : b + " B";
  }
  function fmt(n) {
    return String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  }
  function children(path) {
    var pre = path ? path + "/" : "";
    var dirs = {}, files = [];
    DATA.files.forEach(function(f) {
      if (f.p.indexOf(pre) !== 0) return;
      var rest = f.p.slice(pre.length);
      var i = rest.indexOf("/");
      if (i >= 0) {
        var d = rest.slice(0, i);
        dirs[d] = dirs[d] || { n: 0, l: 0 };
        dirs[d].n++;
        dirs[d].l += f.n;
      } else files.push(f);
    });
    return { dirs, files };
  }
  function crumbs(path) {
    var box = h("div", { class: "gh-crumbs" }, h("a", { href: "#/" }, "passkal"));
    var acc = "";
    path.split("/").filter(Boolean).forEach(function(part, i, all) {
      acc += (acc ? "/" : "") + part;
      box.appendChild(h("span", null, "/"));
      box.appendChild(i === all.length - 1 ? h("b", null, part) : h("a", { href: "#/tree/" + acc }, part));
    });
    return box;
  }
  function tree(path) {
    var kids = children(path);
    var names = Object.keys(kids.dirs).sort();
    var filter = h("input", { class: "gh-filter", placeholder: t("find"), dir: "ltr" });
    var rows = h("div", { class: "gh-rows" });
    function draw() {
      var q = filter.value.trim().toLowerCase();
      rows.textContent = "";
      if (q) {
        DATA.files.filter(function(f) {
          return f.p.toLowerCase().indexOf(q) >= 0;
        }).slice(0, 200).forEach(function(f) {
          rows.appendChild(h("a", { class: "gh-row fil", href: "#/blob/" + f.p }, svg(ICON_FILE), h("span", { class: "nm" }, f.p), h("span", { class: "mt" }, fmt(f.n) + t("lns"))));
        });
        return;
      }
      if (path) {
        var up = path.split("/").slice(0, -1).join("/");
        rows.appendChild(h("a", { class: "gh-row dir", href: up ? "#/tree/" + up : "#/" }, svg(ICON_DIR), h("span", { class: "nm" }, "..")));
      }
      names.forEach(function(d) {
        var full = (path ? path + "/" : "") + d;
        rows.appendChild(h("a", { class: "gh-row dir", href: "#/tree/" + full }, svg(ICON_DIR), h("span", { class: "nm" }, d), h("span", { class: "mt" }, kids.dirs[d].n + t("fls") + " · " + fmt(kids.dirs[d].l) + t("lns"))));
      });
      kids.files.sort(function(a, b) {
        return a.p < b.p ? -1 : 1;
      }).forEach(function(f) {
        rows.appendChild(h("a", { class: "gh-row fil", href: "#/blob/" + f.p }, svg(ICON_FILE), h("span", { class: "nm" }, f.p.split("/").pop()), h("span", { class: "mt" }, fmt(f.n) + t("lns") + " · " + size(f.b))));
      });
    }
    filter.addEventListener("input", draw);
    draw();
    var box = h("div", { class: "gh-box" }, h("div", { class: "gh-boxhead" }, crumbs(path), filter), rows);
    content.textContent = "";
    content.appendChild(box);
    if (!path) content.appendChild(readmeBox());
  }
  var KW = { kotlin: "abstract|as|break|by|catch|class|companion|const|continue|data|do|else|enum|false|final|finally|for|fun|if|import|in|init|inner|interface|internal|is|lateinit|null|object|open|operator|out|override|package|private|protected|public|return|sealed|super|this|throw|true|try|typealias|val|var|vararg|when|where|while", js: "async|await|break|case|catch|class|const|continue|default|delete|do|else|export|extends|false|finally|for|function|if|import|in|instanceof|let|new|null|of|return|static|super|switch|this|throw|true|try|typeof|undefined|var|void|while|yield", gradle: "android|apply|plugins|id|dependencies|implementation|true|false" };
  function paint(line, lang, td) {
    var kw = KW[lang] || (lang === "css" || lang === "html" || lang === "xml" || lang === "json" ? null : KW.kotlin);
    var re = new RegExp("(\"(?:[^\"\\\\]|\\\\.)*\"?|'(?:[^'\\\\]|\\\\.)*'?|`(?:[^`\\\\]|\\\\.)*`?)|(\\b\\d+(?:\\.\\d+)?[fFLu]?\\b|0x[0-9a-fA-F]+)" + (kw ? "|\\b(" + kw + ")\\b" : "") + "|\\b([A-Z][A-Za-z0-9_]*)\\b|\\b([a-z_][A-Za-z0-9_]*)(?=\\()", "g");
    var last = 0, m;
    while (m = re.exec(line)) {
      if (m.index > last) td.appendChild(document.createTextNode(line.slice(last, m.index)));
      var cls = m[1] ? "s" : m[2] ? "c" : kw && m[3] ? "k" : m[kw ? 4 : 3] ? "t" : "f";
      td.appendChild(h("span", { class: cls }, m[0]));
      last = re.lastIndex;
      if (m[0].length === 0) re.lastIndex++;
    }
    if (last < line.length) td.appendChild(document.createTextNode(line.slice(last)));
  }
  function blob(path, hl) {
    var f = DATA.files.filter(function(x) {
      return x.p === path;
    })[0];
    content.textContent = "";
    if (!f) {
      content.appendChild(h("div", { class: "gh-loading" }, t("missing")));
      return;
    }
    var codeBox = h("div", { class: "gh-code" }, h("div", { class: "gh-loading" }, t("loading")));
    var copy = h("button", { class: "gh-btn" }, t("copy"));
    var box = h("div", { class: "gh-box" }, h("div", { class: "gh-boxhead" }, crumbs(path)), h("div", { class: "gh-boxhead" }, h("span", { class: "gh-meta" }, fmt(f.n) + t("lns") + " · " + size(f.b) + " · " + (LANGS[f.l] || LANGS.text)[0]), h("span", { style: null }), copy, h("a", { class: "gh-btn", href: "/opensource/f/" + f.f, target: "_blank", rel: "noopener" }, "Raw")), codeBox);
    content.appendChild(box);
    fetch("/opensource/f/" + f.f).then(function(r) {
      return r.text();
    }).then(function(text) {
      copy.addEventListener("click", function() {
        if (navigator.clipboard) navigator.clipboard.writeText(text).then(function() {
          copy.textContent = t2("copied");
          setTimeout(function() {
            copy.textContent = t2("copy");
          }, 1500);
        });
      });
      var table = h("table");
      var lines = text.replace(/\n$/, "").split("\n");
      var frag = document.createDocumentFragment();
      lines.forEach(function(ln, i) {
        var td = h("td");
        paint(ln, f.l, td);
        var tr = h("tr", { id: "L" + (i + 1), class: hl === i + 1 ? "hl" : null }, h("td", { class: "n" }, String(i + 1)), td);
        frag.appendChild(tr);
      });
      table.appendChild(frag);
      codeBox.textContent = "";
      codeBox.appendChild(table);
      if (hl) {
        var t2 = document.getElementById("L" + hl);
        if (t2) t2.scrollIntoView({ block: "center" });
      }
    }).catch(function() {
      codeBox.textContent = t("fail");
    });
  }
  function link(text, path) {
    return h("a", { href: "#/blob/" + path }, h("code", null, text));
  }
  function readmeBody() {
    var r = t("r");
    return h("div", { class: "gh-md" }, h("h1", null, "Passkal"), h("p", null, r.intro), h("h2", null, r.why), h("p", null, r.whyText), h("h2", null, r.what), h("ul", null, h("li", null, h("a", { href: "#/tree/android" }, h("code", null, "android/")), r.android), h("li", null, h("a", { href: "#/tree/server/worker/src" }, h("code", null, "server/worker/src/")), r.server), h("li", null, h("a", { href: "#/tree/web" }, h("code", null, "web/")), r.web)), h("h2", null, r.not), h("ul", null, h("li", null, r.n1), h("li", null, r.n2), h("li", null, r.n3)), h("h2", null, r.lic), h("p", null, r.licText));
  }
  function readmeBox() {
    return h("div", { class: "gh-box", style: null }, h("div", { class: "gh-readme-head" }, svg(ICON_FILE), "README.md"), readmeBody());
  }
  function security() {
    var s = t("s");
    content.textContent = "";
    content.appendChild(h("div", { class: "gh-box" }, h("div", { class: "gh-readme-head" }, svg(ICON_FILE), "SECURITY.md"), h("div", { class: "gh-md" }, h("h1", null, s.title), h("h2", null, s.key), h("ul", null, h("li", null, s.k1), h("li", null, s.k2), h("li", null, s.codeAt, link("createAccount · keyLogin", "server/worker/src/p2_accounts.js"), ".")), h("h2", null, s.zero), h("ul", null, h("li", null, s.z1), h("li", null, s.z2, link("p17_admins.js", "server/worker/src/p17_admins.js"), s.z2b, link("p16_discuss.js", "server/worker/src/p16_discuss.js"), "."), h("li", null, s.z3)), h("h2", null, s.ads), h("ul", null, h("li", null, s.a1), h("li", null, s.codeAt, link("p19_interests.js", "server/worker/src/p19_interests.js"), "."), h("li", null, s.a2, link("p21_adreq.js", "server/worker/src/p21_adreq.js"), ".")), h("h2", null, s.files), h("ul", null, h("li", null, s.f1), h("li", null, s.f2), h("li", null, s.f3), h("li", null, s.f4, link("p20_files.js", "server/worker/src/p20_files.js"), " · ", link("v34_Files.kt", "android/app/src/main/java/com/Passkalchannel/v34_Files.kt"), ".")), h("h2", null, s.links), h("ul", null, h("li", null, s.l1, link("p15_links.js", "server/worker/src/p15_links.js"), "."), h("li", null, s.l2)), h("h2", null, s.infra), h("table", null, h("thead", null, h("tr", null, h("th", null, s.svc), h("th", null, s.use))), h("tbody", null, s.rows.map(function(r) {
      return h("tr", null, h("td", null, h("code", null, r[0])), h("td", null, r[1]));
    }))))));
  }
  function chrome() {
    document.documentElement.lang = L;
    document.documentElement.dir = L === "ar" ? "rtl" : "ltr";
    document.title = t("title");
    var tabs = document.querySelectorAll("#tabs a");
    tabs[0].textContent = t("code");
    tabs[1].textContent = t("readme");
    tabs[2].textContent = t("security");
    var nav = document.querySelectorAll(".gh-nav a");
    t("nav").forEach(function(x, i) {
      if (nav[i]) nav[i].textContent = x;
    });
    document.getElementById("aboutH").textContent = t("about");
    document.getElementById("aboutP").textContent = t("aboutText");
    document.getElementById("langsH").textContent = t("langs");
    document.getElementById("homeA").textContent = t("home");
    document.getElementById("lang").textContent = L === "ar" ? "English" : "العربية";
  }
  function sidebar() {
    var stats = document.getElementById("stats");
    stats.textContent = "";
    stats.appendChild(h("li", null, h("b", null, fmt(DATA.files.length)), t("files")));
    stats.appendChild(h("li", null, h("b", null, fmt(DATA.lines)), t("lines")));
    var by = {}, total = 0;
    DATA.files.forEach(function(f) {
      by[f.l] = (by[f.l] || 0) + f.b;
      total += f.b;
    });
    var bar = document.getElementById("langbar"), list = document.getElementById("langs");
    bar.textContent = "";
    list.textContent = "";
    Object.keys(by).sort(function(a, b) {
      return by[b] - by[a];
    }).forEach(function(l) {
      var info = LANGS[l] || LANGS.text, pct = by[l] * 100 / total;
      var seg = h("span");
      seg.style.width = pct + "%";
      seg.style.background = info[1];
      bar.appendChild(seg);
      var dot = h("i");
      dot.style.background = info[1];
      list.appendChild(h("li", null, dot, h("b", null, info[0]), " " + pct.toFixed(1) + "%"));
    });
  }
  function route() {
    var hash = decodeURIComponent(location.hash.slice(1) || "/");
    var tab = hash.indexOf("/readme") === 0 ? "readme" : hash.indexOf("/security") === 0 ? "security" : "code";
    Array.prototype.forEach.call(document.querySelectorAll("#tabs a"), function(a) {
      a.className = a.getAttribute("data-tab") === tab ? "on" : "";
    });
    if (!DATA) return;
    window.scrollTo(0, 0);
    if (tab === "readme") {
      content.textContent = "";
      content.appendChild(readmeBox());
      return;
    }
    if (tab === "security") return security();
    if (hash.indexOf("/blob/") === 0) {
      var rest = hash.slice(6), hl = 0, at = rest.indexOf("?l=");
      if (at >= 0) {
        hl = Number(rest.slice(at + 3)) || 0;
        rest = rest.slice(0, at);
      }
      return blob(rest, hl);
    }
    if (hash.indexOf("/tree/") === 0) return tree(hash.slice(6).replace(/\/$/, ""));
    tree("");
  }
  window.addEventListener("hashchange", route);
  document.getElementById("lang").addEventListener("click", function() {
    L = L === "ar" ? "en" : "ar";
    try {
      localStorage.setItem("pk_lang", L);
    } catch (e) {
    }
    chrome();
    if (DATA) {
      sidebar();
      route();
    }
  });
  chrome();
  fetch("/opensource/tree.json").then(function(r) {
    return r.json();
  }).then(function(d) {
    DATA = d;
    sidebar();
    route();
  }).catch(function() {
    content.textContent = t("fail");
  });
})();
