(function() {
  "use strict";
  var API = "https://passkalapp.passkalapp.workers.dev";
  var T = { ar: { none: "التحميل المباشر غير متاح حالياً.", fail: "تعذّر الاتصال. حاول مرة أخرى.", ver: "الإصدار ", sha: "بصمة الملف (SHA-256): " }, en: { none: "Direct download isn't available right now.", fail: "Couldn't connect. Please try again.", ver: "Version ", sha: "File fingerprint (SHA-256): " } };
  var data = null, failed = false;
  function L() {
    return T[window.passkalLang === "en" ? "en" : "ar"];
  }
  function $(id) {
    return document.getElementById(id);
  }
  function show() {
    var st = $("status");
    st.removeAttribute("data-i18n");
    if (failed) {
      st.textContent = L().fail;
      return;
    }
    if (!data) {
      st.textContent = L().none;
      return;
    }
    st.textContent = "";
    var links = data.links || {};
    if (links.gp && /^https:\/\/play\.google\.com\//.test(links.gp)) {
      $("gp").href = links.gp;
      $("gp").classList.remove("hidden");
    }
    if (links.ag && /^https:\/\/appgallery\./.test(links.ag)) {
      $("ag").href = links.ag;
      $("ag").classList.remove("hidden");
    }
    if (data.site_on === false) {
      $("dl").classList.add("hidden");
      $("sha").textContent = "";
      return;
    }
    $("dl").classList.remove("hidden");
    $("ver").textContent = L().ver + data.name + " · " + (data.size / 1048576).toFixed(1) + " MB";
    if (data.notes) {
      $("notes").textContent = data.notes;
      $("info").classList.remove("hidden");
    }
    $("sha").textContent = L().sha + data.sha256;
    $("sha").dir = "ltr";
  }
  document.addEventListener("passkal-lang", show);
  fetch(API + "/v1/public/app", { credentials: "omit", cache: "no-store" }).then(function(r) {
    if (!r.ok) throw 0;
    return r.json();
  }).then(function(d) {
    data = d && !d.none ? d : null;
    show();
  }).catch(function() {
    failed = true;
    show();
  });
})();
