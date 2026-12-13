(function() {
  "use strict";
  var API = "https://passkalapp.passkalapp.workers.dev";
  var list = document.getElementById("list");
  function el(tag, cls, txt) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (txt != null) e.textContent = txt;
    return e;
  }
  fetch(API + "/v1/public/thanks", { credentials: "omit" }).then(function(r) {
    if (!r.ok) throw 0;
    return r.json();
  }).then(function(d) {
    var items = d.items || [];
    if (!items.length) return document.getElementById("empty").classList.remove("hidden");
    items.forEach(function(x) {
      var card = el("div", "th-card");
      var pic = el("div", "th-pic", (String(x.name || "?").match(/[\p{L}\p{N}]/u) || ["?"])[0].toUpperCase());
      card.appendChild(pic);
      var name = el("b", "th-name", x.name);
      name.dir = "auto";
      card.appendChild(name);
      if (x.note) {
        var n = el("p", "th-note", x.note);
        n.dir = "auto";
        card.appendChild(n);
      }
      if (x.link && /^https:\/\//.test(x.link)) {
        var a = el("a", "th-link ltr", x.link.replace(/^https:\/\//, ""));
        a.href = x.link;
        a.rel = "nofollow noopener noreferrer";
        a.target = "_blank";
        card.appendChild(a);
      }
      list.appendChild(card);
      if (x.photo) fetch(API + "/v1/public/thanksphoto?id=" + encodeURIComponent(x.id), { credentials: "omit" }).then(function(r) {
        if (!r.ok) throw 0;
        return r.blob();
      }).then(function(b) {
        if (!/^image\//.test(b.type || "image/jpeg") || b.size > 3e6) return;
        var img = new Image();
        img.alt = "";
        img.src = URL.createObjectURL(b);
        pic.textContent = "";
        pic.appendChild(img);
      }).catch(function() {
      });
    });
  }).catch(function() {
    document.getElementById("empty").classList.remove("hidden");
  });
})();
