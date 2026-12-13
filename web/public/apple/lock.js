"use strict";
(function() {
  var h = PK.h, t = PK.t;
  var overlay = null, busy = false, hiddenAt = 0, aliveTimer = 0, on = false;
  function flag() {
    return PK.S.get("lk_" + PK.uid(), false);
  }
  function setFlag(v) {
    PK.S.set("lk_" + PK.uid(), !!v);
    on = !!v;
  }
  function pad(onDigit, onDel) {
    var p = h("div", { class: "pad" });
    [1, 2, 3, 4, 5, 6, 7, 8, 9].forEach(function(n) {
      p.appendChild(h("button", { text: String(n), onclick: function() {
        onDigit(String(n));
      } }));
    });
    p.appendChild(h("button", { class: "ghost", "aria-hidden": "true", disabled: true }));
    p.appendChild(h("button", { text: "0", onclick: function() {
      onDigit("0");
    } }));
    p.appendChild(h("button", { class: "ghost", "aria-label": t("del"), onclick: onDel }, PK.svg("M22 3H7c-.69 0-1.23.35-1.59.88L0 12l5.41 8.11c.36.53.9.89 1.59.89h15c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-3 12.59L17.59 17 14 13.41 10.41 17 9 15.59 12.59 12 9 8.41 10.41 7 14 10.59 17.59 7 19 8.41 15.41 12 19 15.59z")));
    return p;
  }
  function codeView(title, sub, done) {
    var code = "";
    var dots = h("div", { class: "dots" }, h("i"), h("i"), h("i"), h("i"));
    var head = h("h2", { style: "margin:0;font-size:22px", text: title });
    var info = h("p", { style: "margin:0;color:var(--text-2);min-height:22px;text-align:center;padding:0 24px", text: sub || "" });
    function paint() {
      Array.prototype.forEach.call(dots.children, function(d, i) {
        d.classList.toggle("on", i < code.length);
      });
    }
    var view = { el: h("div", { style: "display:flex;flex-direction:column;align-items:center;gap:8px" }, h("div", { class: "logo", style: "width:64px;height:64px;border-radius:20px;margin-bottom:6px" }, PK.svg("lock")), head, info, dots, pad(function(d) {
      if (busy || code.length >= 4) return;
      dots.classList.remove("err");
      code += d;
      paint();
      if (code.length === 4) {
        var c = code;
        setTimeout(function() {
          done(c, view);
        }, 120);
      }
    }, function() {
      if (busy) return;
      code = code.slice(0, -1);
      dots.classList.remove("err");
      paint();
    })), wrong: function(msg) {
      dots.classList.add("err");
      dots.classList.remove("shake");
      void dots.offsetWidth;
      dots.classList.add("shake");
      if (navigator.vibrate) navigator.vibrate(60);
      info.textContent = msg;
      info.style.color = "var(--danger)";
      setTimeout(function() {
        code = "";
        paint();
      }, 380);
    }, reset: function(title2, sub2) {
      code = "";
      paint();
      head.textContent = title2;
      info.textContent = sub2 || "";
      info.style.color = "";
      dots.classList.remove("err");
    } };
    view.el.style.color = "var(--text)";
    view.el.querySelector(".logo svg").setAttribute("style", "width:30px;height:30px;fill:#fff");
    return view;
  }
  function blockedText(until) {
    var d = new Date(until);
    return PK.f("lockBlocked", d.toLocaleTimeString(PK.lang === "ar" ? "ar-IQ" : "en-GB", { hour: "2-digit", minute: "2-digit" }));
  }
  function show() {
    if (overlay || !PK.uid()) return;
    setFlag(true);
    var v = codeView(t("lockEnter"), "", function(code, view) {
      busy = true;
      PK.raw("POST", "/v1/lock/unlock", { pin: code }).then(function(r) {
        busy = false;
        if (r.ok && r.data && r.data.access) {
          PK.tok.access = r.data.access;
          PK.tok.until = Date.now() + (r.data.ttl || 300) * 1e3;
          hide(true);
          return;
        }
        if (r.status === 401) {
          PK.refresh().then(function(ok) {
            if (!ok) {
              hide(false);
              PK.sessionEnded();
            } else view.reset(t("lockEnter"));
          });
          return;
        }
        if (r.error === "lock_blocked") return view.wrong(blockedText(r.data.until));
        if (r.error === "wrong_pin") return view.wrong(PK.f("lockWrong", r.data.left));
        view.wrong(PK.msg(r.error));
      });
    });
    overlay = h("div", { class: "lock" }, v.el);
    document.body.appendChild(overlay);
    if (!PK.tok.access) PK.refresh();
    PK.raw("POST", "/v1/lock/status", {}).then(function(r) {
      if (r.ok && r.data && r.data.blocked) v.wrong(blockedText(r.data.until));
    });
  }
  function hide(reveal) {
    if (PK.uid()) sessionStorage.setItem("pk_open_" + PK.uid(), "1");
    if (!overlay) return;
    var o = overlay;
    overlay = null;
    if (reveal) {
      var cover = h("div", { style: "position:fixed;inset:0;z-index:89;background:var(--surface);transition:opacity .35s;pointer-events:none" });
      for (var i = 0; i < 7; i++) cover.appendChild(h("div", { class: "row" }, h("div", { class: "av sk" }), h("div", { class: "mid" }, h("div", { class: "sk", style: "height:14px;width:45%" }), h("div", { class: "sk", style: "height:12px;width:78%;margin-top:10px" }))));
      cover.style.paddingTop = "calc(var(--top) + 60px)";
      document.body.appendChild(cover);
      setTimeout(function() {
        cover.style.opacity = "0";
      }, 420);
      setTimeout(function() {
        cover.remove();
      }, 820);
    }
    o.remove();
    keepAlive();
    if (window.PKApp) {
      var top = document.querySelector("#app .screen:last-child");
      if (top) top.dispatchEvent(new CustomEvent("pk-unlocked"));
    }
  }
  function keepAlive() {
    clearInterval(aliveTimer);
    if (!on) return;
    aliveTimer = setInterval(function() {
      if (document.hidden || overlay) return;
      PK.api("/v1/lock/alive", {}).then(function(r) {
        if (r.ok && r.data && r.data.access) {
          PK.tok.access = r.data.access;
          PK.tok.until = Date.now() + (r.data.ttl || 300) * 1e3;
        }
      });
    }, 11e4);
  }
  function check() {
    if (!PK.uid()) return;
    var me = window.PKApp && window.PKApp.me();
    if (!(me && me.lock) && !flag()) return;
    PK.raw("POST", "/v1/lock/status", {}).then(function(r) {
      if (r.status === 401) return PK.refresh().then(function(ok) {
        if (ok) check();
      });
      if (!r.ok || !r.data) return;
      setFlag(r.data.on);
      if (r.data.locked) show();
      else {
        hide(false);
        keepAlive();
      }
    });
  }
  function early() {
    if (PK.uid() && flag() && !sessionStorage.getItem("pk_open_" + PK.uid())) show();
  }
  function lockNow() {
    PK.api("/v1/lock/lock", {}).then(function(r) {
      if (r.ok && r.data && r.data.access) {
        PK.tok.access = r.data.access;
        PK.tok.until = Date.now() + (r.data.ttl || 600) * 1e3;
      }
      sessionStorage.removeItem("pk_open_" + PK.uid());
      show();
    });
  }
  function setup(isOn, done) {
    var step = isOn ? 0 : 1, old = "", first = "";
    var close = null;
    function finish(code, view) {
      busy = true;
      PK.api("/v1/lock/set", isOn ? { pin: code, old } : { pin: code }).then(function(r) {
        busy = false;
        if (r.ok) {
          setFlag(true);
          sessionStorage.setItem("pk_open_" + PK.uid(), "1");
          keepAlive();
          close();
          PK.note(t("lockSaved"));
          if (done) done();
          return;
        }
        if (r.error === "lock_blocked") {
          close();
          return PK.note(blockedText(r.data.until), true);
        }
        if (r.error === "wrong_pin") {
          step = 0;
          old = "";
          first = "";
          return view.wrong(PK.f("lockWrong", r.data.left));
        }
        view.wrong(PK.msg(r.error));
      });
    }
    var v = codeView(isOn ? t("lockCurrent") : t("lockNew"), isOn ? "" : t("lockWarn"), function(code, view) {
      if (step === 0) {
        old = code;
        step = 1;
        return view.reset(t("lockNew"), t("lockWarn"));
      }
      if (step === 1) {
        first = code;
        step = 2;
        return view.reset(t("lockRepeat"));
      }
      if (code !== first) {
        step = 1;
        first = "";
        return view.wrong(t("lockMismatch"));
      }
      finish(code, view);
    });
    var box = h("div", { class: "lock", style: "z-index:85" }, h("button", { class: "ib", style: "position:absolute;top:calc(var(--top) + 8px);left:calc(var(--left) + 8px)", "aria-label": t("cancel"), onclick: function() {
      close();
    } }, PK.svg("close")), v.el);
    close = function() {
      box.remove();
    };
    document.body.appendChild(box);
  }
  function visibility(hidden) {
    if (!on && !flag()) return;
    if (hidden) {
      hiddenAt = Date.now();
      return;
    }
    if (hiddenAt && Date.now() - hiddenAt > 29e4) {
      sessionStorage.removeItem("pk_open_" + PK.uid());
      check();
    }
    hiddenAt = 0;
  }
  function known(v, locked) {
    setFlag(v);
    if (locked) {
      sessionStorage.removeItem("pk_open_" + PK.uid());
      show();
    } else keepAlive();
  }
  window.PKLock = { show, check, early, lockNow, setup, visibility, known };
})();
