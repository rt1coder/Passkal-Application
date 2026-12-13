(function() {
  "use strict";
  var EN = { h1: "Channels that gather content — and search that gets you there fast", lead: "Passkal is a channels platform that gathers content and organises the way to it: follow the channels you care about, start your own, and search in Arabic and English. No phone number, no tracking.", android: "For Android phones", huawei: "For Huawei phones", ios: "For iPhone", soon: "Coming soon", later: "Later", iosNote: "The iPhone version comes after the Android ones, once Apple's policy requirements are complete.", whatTitle: "What Passkal does", f1t: "Public and private channels", f1: "A public channel has a link like passkalcom.web.app/c/name and anyone can find it in search; a private one is only for people who have its link.", f2t: "Search in Arabic and English", f2: "It understands different spellings and finds channels by their topic, not only their name.", f3t: "Formatted posts", f3: "Texts up to 4,000 characters, photos and videos, with bold, hidden text under moving noise, and safe links shown in full before they open.", f4t: "Sign in with a key", f4: "Your account is a 64-character key shown only once; we keep only its encrypted fingerprint, never the key. No phone number, no e-mail.", f5t: "Ads that don't follow you", f5: "One clear ad at the top of channels, and it collects nothing about you or your channels.", f6t: "Zero trust", f6: "The app trusts nothing on the phone: every decision and every limit is checked by the Passkal server.", privTitle: "Privacy first", p1: "We never ask for your phone number or e-mail.", p2: "We don't sell your data, and ads don't track you.", p3: "Private channels block screenshots and never show in search.", p4: "Deleting your account deletes your channels, their posts and photos for good.", privacy: "Privacy policy", terms: "Terms of use", verifyLink: "Channel verification", title: "Passkal — channels that gather and organise content", policyTitle: "Privacy policy", termsTitle: "Terms of use", seeTerms: "Terms of use", seePrivacy: "Privacy policy", back: "Home", loading: "Loading…", empty: "The privacy policy isn't available right now. Please try again later.", updated: "Last updated: ", dlTitle: "Download Passkal for Android", dlLead: "This is the only official source for direct download. Copies from anywhere else, or modified ones, don't work.", dlBtn: "Download APK", dlStore: "Get it on the store", dlNew: "What's new in this version", dlHow: "How to install", dlS1: 'Tap "Download APK" and wait for it to finish.', dlS2: "Open the file. If your phone asks to allow installs from this source, allow it.", dlS3: "Tap Install. If you have an older version, it updates and your accounts stay.", download: "Direct download", apkSub: "APK from the official website", dlNow: "Download", chOpen: "Open in the Passkal app", chGet: "Download the app", chGetSub: "Straight from the official website", chHint: `If the app didn't open: download it first, or tap ⋯ at the top and choose "Open in browser".`, chNone: "This channel doesn't exist or was deleted", mHome: "Home", mAds: "Advertise on Passkal", mOs: "Open source (GitHub)", mFb: "Send feedback", fbTitle: "Send us your feedback", fbLead: "Tell us what you think, suggest something, or describe a problem. One feedback can be sent every few days.", fbHint: "Write your feedback (600 characters at most)", fbSend: "Send", fbOk: "Thank you! Your feedback was sent.", fbWait: "You have already sent feedback today.", fbEmpty: "Write your feedback first.", fbFail: "Couldn't send it right now. Try again later.", pView: "View in channel", pNone: "This post doesn't exist or was deleted", pPriv: "This post is in a private channel", pPrivSub: "Open it in the Passkal app if you are subscribed to the channel.", bbTitle: "Bug Bounty program", bbLead: "Welcome, everyone! We respect security researchers and value their work protecting Passkal users.", bbRewardT: "Rewards", bbReward: "We are new to the market, so our rewards are modest: from $100 up to $500 for serious reports, depending on the impact and the quality of the report.", bbScopeT: "What we accept", bbScope: "Any report that proves a threat to the safety of Passkal users' data: reaching private data or channels without permission, bypassing checks, running commands on the server, leaking keys, or taking over accounts.", bbHowT: "How to report", bbHow1: "Describe the vulnerability and its impact clearly.", bbHow2: "Add the steps to reproduce it, with screenshots or a video if you can.", bbHow3: "Send the report to the address below; we will reply as soon as we can.", bbRulesT: "Important rules", bbRule1: "Don't disclose any vulnerability publicly before we fix it.", bbRule2: "Don't access, change or delete other users' data; use only your own accounts.", bbRule3: "Don't disrupt or flood the service, and don't use social engineering.", bbThanksT: "Thanks list", bbThanks: "We publish the names of researchers who find vulnerabilities in Passkal on our thanks list.", bbThanksBtn: "View the thanks list", thTitle: "Thanks list", thLead: "Thank you to these security researchers who found vulnerabilities and reported them responsibly, helping protect Passkal users.", thEmpty: "Nobody on the list yet. Be the first!", thHow: "How do I report a vulnerability?", thChannel: "Our thanks channel on Passkal: where we feature smart researchers", mBugs: "Bug Bounty", mThanks: "Thanks list" };
  var AR = { fbOk: "شكراً لك! أُرسلت ملاحظاتك.", fbWait: "لقد قدّمت ملاحظاتك اليوم.", fbEmpty: "اكتب ملاحظاتك أولاً.", fbFail: "تعذّر الإرسال الآن. حاول لاحقاً." };
  var nodes = document.querySelectorAll("[data-i18n]");
  for (var i = 0; i < nodes.length; i++) AR[nodes[i].getAttribute("data-i18n")] = nodes[i].textContent;
  var phs = document.querySelectorAll("[data-i18n-ph]");
  for (var j = 0; j < phs.length; j++) AR[phs[j].getAttribute("data-i18n-ph")] = phs[j].getAttribute("placeholder");
  AR.title = document.title;
  function saved() {
    try {
      return localStorage.getItem("passkal_lang");
    } catch (e) {
      return null;
    }
  }
  function remember(v) {
    try {
      localStorage.setItem("passkal_lang", v);
    } catch (e) {
    }
  }
  function apply(lang2) {
    var d = lang2 === "en" ? EN : AR;
    document.documentElement.lang = lang2;
    document.documentElement.dir = lang2 === "en" ? "ltr" : "rtl";
    for (var i2 = 0; i2 < nodes.length; i2++) {
      var k = nodes[i2].getAttribute("data-i18n");
      if (d[k] != null) nodes[i2].textContent = d[k];
    }
    for (var j2 = 0; j2 < phs.length; j2++) {
      var kp = phs[j2].getAttribute("data-i18n-ph");
      if (d[kp] != null) phs[j2].setAttribute("placeholder", d[kp]);
    }
    if (d.title && !document.body.hasAttribute("data-keep-title")) document.title = d.title;
    var b = document.getElementById("lang");
    if (b) b.textContent = lang2 === "en" ? "العربية" : "English";
    window.passkalLang = lang2;
    document.dispatchEvent(new CustomEvent("passkal-lang", { detail: lang2 }));
  }
  var lang = saved() || ((navigator.language || "ar").toLowerCase().indexOf("ar") === 0 ? "ar" : "ar");
  apply(lang);
  var btn = document.getElementById("lang");
  if (btn) btn.addEventListener("click", function() {
    lang = lang === "en" ? "ar" : "en";
    remember(lang);
    apply(lang);
  });
  var menu = document.getElementById("menu");
  var shade = document.getElementById("shade");
  var menuBtn = document.getElementById("menuBtn");
  function menuOpen(on) {
    if (!menu) return;
    menu.hidden = !on;
    shade.hidden = !on;
    menuBtn.setAttribute("aria-expanded", on ? "true" : "false");
  }
  if (menuBtn) {
    menuBtn.addEventListener("click", function() {
      menuOpen(menu.hidden);
    });
    shade.addEventListener("click", function() {
      menuOpen(false);
    });
    menu.addEventListener("click", function(e) {
      if (e.target.closest("a")) menuOpen(false);
    });
    document.addEventListener("keydown", function(e) {
      if (e.key === "Escape") menuOpen(false);
    });
  }
  var fbForm = document.getElementById("fbForm");
  if (fbForm) {
    var fbText = document.getElementById("fbText");
    var fbCount = document.getElementById("fbCount");
    var fbSend = document.getElementById("fbSend");
    var fbMsg = document.getElementById("fbMsg");
    var say = function(k, bad) {
      fbMsg.hidden = false;
      fbMsg.className = "fb-msg " + (bad ? "err" : "ok");
      fbMsg.textContent = window.passkalText(k);
    };
    fbText.addEventListener("input", function() {
      fbCount.textContent = fbText.value.length + " / 600";
    });
    var print = function() {
      var parts = [navigator.userAgent, navigator.language, (navigator.languages || []).join(","), screen.width + "x" + screen.height + "x" + screen.colorDepth, new Date().getTimezoneOffset(), navigator.hardwareConcurrency || 0, navigator.platform || ""];
      try {
        var c = document.createElement("canvas");
        c.width = 220;
        c.height = 40;
        var x = c.getContext("2d");
        x.textBaseline = "top";
        x.font = "16px Arial";
        x.fillStyle = "#f60";
        x.fillRect(0, 0, 110, 40);
        x.fillStyle = "#069";
        x.fillText("Passkal \u0628\u0627\u0633\u0643\u0627\u0644 1.0", 4, 10);
        parts.push(c.toDataURL());
      } catch (e) {
      }
      var data = new TextEncoder().encode(parts.join("|"));
      return crypto.subtle.digest("SHA-256", data).then(function(h) {
        return Array.prototype.map.call(new Uint8Array(h), function(b) {
          return ("0" + b.toString(16)).slice(-2);
        }).join("");
      });
    };
    fbForm.addEventListener("submit", function(e) {
      e.preventDefault();
      var t = fbText.value.trim();
      if (!t) return say("fbEmpty", true);
      fbSend.disabled = true;
      print().then(function(fp) {
        return fetch("https://passkalapp.passkalapp.workers.dev/v1/public/feedback", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ text: t, fp: fp, lang: window.passkalLang === "en" ? "en" : "ar" }), credentials: "omit", referrerPolicy: "no-referrer" });
      }).then(function(r) {
        return r.json().catch(function() {
          return {};
        }).then(function(d) {
          if (r.ok) {
            fbText.value = "";
            fbCount.textContent = "0 / 600";
            say("fbOk", false);
          } else say(d && d.error === "feedback_wait" ? "fbWait" : "fbFail", true);
        });
      }).catch(function() {
        say("fbFail", true);
      }).then(function() {
        fbSend.disabled = false;
      });
    });
  }
  window.passkalText = function(k) {
    return (window.passkalLang === "en" ? EN : AR)[k] || EN[k] || k;
  };
})();
