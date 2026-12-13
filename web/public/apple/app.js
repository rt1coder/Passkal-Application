"use strict";
(function() {
  var h = PK.h, t = PK.t, svg = PK.svg, ib = PK.ib;
  var app = document.getElementById("app");
  var stack = [];
  var channels = PK.S.get("chs_" + PK.uid(), []);
  var me = PK.S.get("me_" + PK.uid(), null);
  function push(build, opts) {
    var el = h("div", { class: "screen enter" });
    var scr = { el, onShow: null, onHide: null, data: opts || {} };
    build(el, scr);
    app.appendChild(el);
    var prev = stack[stack.length - 1];
    stack.push(scr);
    requestAnimationFrame(function() {
      requestAnimationFrame(function() {
        el.classList.remove("enter");
        if (prev) prev.el.classList.add("leave");
      });
    });
    swipeBack(el);
    return scr;
  }
  function pop() {
    if (stack.length < 2) return;
    var s = stack.pop();
    var prev = stack[stack.length - 1];
    s.el.classList.add("gone");
    prev.el.classList.remove("leave");
    if (s.onHide) s.onHide();
    if (prev.onShow) prev.onShow();
    setTimeout(function() {
      s.el.remove();
    }, 340);
  }
  function root(build) {
    stack.forEach(function(s) {
      if (s.onHide) s.onHide();
      s.el.remove();
    });
    stack = [];
    var el = h("div", { class: "screen" });
    var scr = { el, onShow: null, onHide: null, data: {} };
    build(el, scr);
    app.appendChild(el);
    stack.push(scr);
    return scr;
  }
  function swipeBack(el) {
    var x0 = -1, dx = 0, rtl = PK.lang === "ar";
    el.addEventListener("touchstart", function(e) {
      var x = e.touches[0].clientX;
      var edge = rtl ? window.innerWidth - x < 24 : x < 24;
      x0 = edge && stack.length > 1 && stack[stack.length - 1].el === el ? x : -1;
    }, { passive: true });
    el.addEventListener("touchmove", function(e) {
      if (x0 < 0) return;
      dx = (e.touches[0].clientX - x0) * (rtl ? -1 : 1);
      if (dx > 0) {
        el.style.transition = "none";
        el.style.transform = "translateX(" + (rtl ? -dx : dx) + "px)";
      }
    }, { passive: true });
    el.addEventListener("touchend", function() {
      if (x0 < 0) return;
      el.style.transition = "";
      el.style.transform = "";
      if (dx > window.innerWidth * 0.3) pop();
      x0 = -1;
      dx = 0;
    });
  }
  function bar(title, left, right, glass) {
    var b = h("div", { class: "bar" + (glass ? " glass" : "") });
    if (left) PK.add(b, left);
    var tt = h("h1", { text: title || "" });
    b.appendChild(tt);
    if (right) PK.add(b, right);
    b.title = tt;
    return b;
  }
  function backBtn() {
    return ib("back", t("back"), pop, "rtlflip");
  }
  function skeletonRows(n) {
    var c = h("div");
    for (var i = 0; i < n; i++) c.appendChild(h("div", { class: "row" }, h("div", { class: "av sk" }), h("div", { class: "mid" }, h("div", { class: "sk", style: "height:14px;width:45%" }), h("div", { class: "sk", style: "height:12px;width:80%;margin-top:10px" }))));
    return c;
  }
  function renderText(text, ents) {
    var frag = document.createDocumentFragment();
    if (!ents || !ents.length) {
      frag.appendChild(document.createTextNode(text));
      return frag;
    }
    var marks = ents.filter(function(e) {
      return e && e.t !== "e";
    }).slice().sort(function(a, b) {
      return a.o - b.o;
    });
    var pos = 0;
    marks.forEach(function(e) {
      if (e.o < pos) return;
      if (e.o > pos) frag.appendChild(document.createTextNode(text.slice(pos, e.o)));
      var part = text.slice(e.o, e.o + e.n);
      var el;
      if (e.t === "b") el = h("b", { text: part });
      else if (e.t === "s") {
        el = h("span", { class: "sp", text: part });
        el.addEventListener("click", function(ev) {
          ev.stopPropagation();
          el.classList.toggle("open");
        });
      } else if (e.t === "l" && /^https:\/\//.test(e.u || "")) el = h("a", { href: e.u, target: "_blank", rel: "noopener noreferrer", text: part });
      else el = document.createTextNode(part);
      frag.appendChild(el);
      pos = e.o + e.n;
    });
    if (pos < text.length) frag.appendChild(document.createTextNode(text.slice(pos)));
    return frag;
  }
  PK.renderText = renderText;
  function maskText(text, ents) {
    var s = String(text || "");
    (ents || []).forEach(function(e) {
      if (e.t === "s") s = s.slice(0, e.o) + "•".repeat(e.n) + s.slice(e.o + e.n);
    });
    return s;
  }
  function saveChannels() {
    PK.S.set("chs_" + PK.uid(), channels.slice(0, 300));
  }
  function loadChannels(done) {
    PK.api("/v1/channels/mine", {}).then(function(r) {
      if (r.ok && r.data) {
        var old = {};
        channels.forEach(function(c) {
          old[c.id] = c;
        });
        channels = r.data.channels.map(function(c) {
          c.seenPid = old[c.id] ? old[c.id].seenPid || 0 : c.last_pid;
          c.muted = old[c.id] ? !!old[c.id].muted : false;
          return c;
        });
        saveChannels();
      }
      if (done) done(r.ok);
    });
  }
  function channelRow(c, onClick) {
    var unread = Math.max(0, (c.last_pid || 0) - (c.seenPid || 0));
    var title = h("div", { class: "t" }, h("span", { style: "overflow:hidden;text-overflow:ellipsis", text: c.removed ? t("removedCh") : c.title }));
    if (c.official) title.appendChild(PK.gold());
    else if (c.verified) title.appendChild(svg("check", "check"));
    var side = h("div", { class: "side" }, c.last_at ? PK.fmtTime(c.last_at) : "");
    if (unread > 0 && !c.muted) side.appendChild(h("span", { class: "badge", text: unread > 99 ? "99+" : String(unread) }));
    return h("div", { class: "row", onclick: onClick }, PK.avatarFor(c.title, c.photo), h("div", { class: "mid" }, title, h("div", { class: "s", text: c.last_text || (c.username ? "@" + c.username : "") })), side);
  }
  function home() {
    root(function(el, scr) {
      var list = h("div", { class: "scroll" });
      var searchBox = h("div", { class: "search hidden" });
      var input = h("input", { type: "search", placeholder: t("searchHint"), maxLength: 60, autocapitalize: "off", autocorrect: "off", enterkeyhint: "search" });
      searchBox.appendChild(input);
      var lockBtn = ib("lock", t("lockRow"), function() {
        if (window.PKLock) window.PKLock.lockNow();
      });
      function syncLock() {
        lockBtn.classList.toggle("hidden", !(me && me.lock || PK.S.get("lk_" + PK.uid(), false)));
      }
      syncLock();
      var b = bar(t("app"), null, [ib("search", t("search"), function() {
        searchBox.classList.toggle("hidden");
        if (!searchBox.classList.contains("hidden")) input.focus();
        else {
          input.value = "";
          draw();
        }
      }), lockBtn, ib("gear", t("settings"), settings)], true);
      el.appendChild(b);
      el.appendChild(searchBox);
      el.appendChild(list);
      el.appendChild(h("button", { class: "fab", "aria-label": t("newCh"), onclick: newChannel }, svg("edit")));
      var found = [], foundFor = "", timer = 0, cache = PK.S.get("srch", {});
      function draw() {
        PK.clear(list);
        var q = input.value.trim().toLowerCase();
        var mine = channels.filter(function(c) {
          return !q || (c.title || "").toLowerCase().indexOf(q.replace(/^@/, "")) >= 0 || (c.username || "").toLowerCase().indexOf(q.replace(/^@/, "")) >= 0;
        });
        if (!channels.length && !q && !scr.data.loaded) {
          list.appendChild(skeletonRows(8));
          return;
        }
        mine.forEach(function(c) {
          list.appendChild(channelRow(c, function() {
            openChannel(c);
          }));
        });
        if (q.replace("@", "").length >= 2) {
          var extra = foundFor === q ? found.filter(function(g) {
            return !mine.some(function(m) {
              return m.id === g.id;
            });
          }) : null;
          list.appendChild(h("div", { class: "sec", text: t("global") }));
          if (extra === null) list.appendChild(skeletonRows(3));
          else if (!extra.length && !mine.length) list.appendChild(h("div", { class: "empty", text: t("noRes") }));
          else extra.forEach(function(c) {
            list.appendChild(channelRow(c, function() {
              openChannel(c, true);
            }));
          });
        } else if (!mine.length && scr.data.loaded) list.appendChild(h("div", { class: "empty", text: t("empty") }));
      }
      function ask(now) {
        clearTimeout(timer);
        var q = input.value.trim().toLowerCase();
        if (q.replace("@", "").length < 2) {
          draw();
          return;
        }
        var hit = cache[q];
        if (hit && Date.now() - hit.at < 6e5) {
          found = hit.l;
          foundFor = q;
          draw();
          return;
        }
        draw();
        timer = setTimeout(function() {
          PK.api("/v1/search", { q: q.replace(/^(?:https?:\/\/)?passkalcom\.web\.app\/c\/@?/i, "") }).then(function(r) {
            if (input.value.trim().toLowerCase() !== q) return;
            found = r.ok && r.data ? r.data.channels : [];
            foundFor = q;
            cache[q] = { at: Date.now(), l: found };
            var keys = Object.keys(cache);
            if (keys.length > 40) delete cache[keys[0]];
            PK.S.set("srch", cache);
            draw();
          });
        }, now ? 0 : 900);
      }
      input.addEventListener("input", function() {
        ask(false);
      });
      input.addEventListener("keydown", function(e) {
        if (e.key === "Enter") {
          e.preventDefault();
          input.blur();
          ask(true);
        }
      });
      scr.onShow = function() {
        syncLock();
        draw();
        loadChannels(function() {
          scr.data.loaded = true;
          draw();
        });
      };
      draw();
      loadChannels(function() {
        scr.data.loaded = true;
        draw();
      });
      var loop = setInterval(function() {
        if (stack[stack.length - 1] === scr && !document.hidden) loadChannels(function() {
          draw();
        });
      }, 2e4);
      scr.onHide = function() {
      };
      scr.stop = function() {
        clearInterval(loop);
      };
    });
    if (!PK.standalone && !PK.S.get("install_seen", false)) setTimeout(installHint, 1500);
  }
  function installHint() {
    var home2 = stack[0];
    if (!home2 || home2.el.querySelector(".install")) return;
    var b = h("div", { class: "install inline" }, svg("share"), h("div", { class: "grow", text: t("install") }), h("button", { class: "btn ghost", text: t("later"), onclick: function() {
      b.remove();
      PK.S.set("install_seen", true);
    } }));
    var list = home2.el.querySelector(".scroll");
    home2.el.insertBefore(b, list);
  }
  function openChannel(c, preview) {
    if (window.PKChannel) window.PKChannel.open(c, !!preview, { push, pop, bar, backBtn, info: channelInfo, refresh: function() {
      loadChannels();
    }, markSeen: function(id, pid) {
      channels.forEach(function(x) {
        if (x.id === id) x.seenPid = Math.max(x.seenPid || 0, pid);
      });
      saveChannels();
    } });
  }
  function channelInfo(c, onChange) {
    push(function(el, scr) {
      el.appendChild(bar(t("info"), backBtn(), c.owned ? ib("edit", t("edit"), function() {
        editChannel(c, onChange);
      }) : null));
      var s = h("div", { class: "scroll" });
      var top = h("div", { class: "center", style: "flex:none;padding-top:20px" }, PK.avatarFor(c.title, c.photo, "xl"), h("h2", { text: c.title }), h("p", { text: c.subscribers ? PK.count(c.subscribers) + " " + t("subs") : "" }));
      s.appendChild(top);
      if (c.about) s.appendChild(h("div", { class: "card" }, h("div", { class: "item" }, h("div", { class: "grow", style: "white-space:pre-wrap", text: c.about }))));
      var link = c.username ? "https://passkalcom.web.app/c/" + c.username : c.invite || "";
      if (link) s.appendChild(h("div", { class: "card" }, h("div", { class: "item", onclick: function() {
        navigator.clipboard.writeText(link).then(function() {
          PK.note(t("copied"));
        });
      } }, svg("share"), h("div", { class: "grow" }, h("div", { text: t("link") }), h("div", { class: "v", style: "direction:ltr;text-align:start", text: link.replace("https://", "") })), svg("copy"))));
      var acts = h("div", { class: "card" });
      acts.appendChild(h("div", { class: "item", onclick: function() {
        c.muted = !c.muted;
        channels.forEach(function(x) {
          if (x.id === c.id) x.muted = c.muted;
        });
        saveChannels();
        PK.api("/v1/push/mute", { channel: c.id, muted: c.muted });
        PK.note(c.muted ? t("mute") : t("unmute"));
        pop();
      } }, svg("bell"), h("div", { class: "grow", text: c.muted ? t("unmute") : t("mute") })));
      if (c.owned) acts.appendChild(h("div", { class: "item", onclick: function() {
        members(c);
      } }, svg("person"), h("div", { class: "grow", text: t("members") })));
      if (!c.owned && !c.official) acts.appendChild(h("div", { class: "item red", onclick: function() {
        PK.confirm(t("leave"), "", t("leave"), true).then(function(y) {
          if (!y) return;
          PK.api("/v1/channels/leave", { id: c.id }).then(function(r) {
            if (!r.ok) return PK.note(PK.msg(r.error), true);
            channels = channels.filter(function(x) {
              return x.id !== c.id;
            });
            saveChannels();
            pop();
            pop();
          });
        });
      } }, svg("logout"), h("div", { class: "grow", text: t("leave") })));
      s.appendChild(acts);
      el.appendChild(s);
    });
  }
  function members(c) {
    push(function(el) {
      var tab = 0, next = 0, busy = false;
      el.appendChild(bar(t("members"), backBtn()));
      var tabs = h("div", { class: "tabs" });
      var list = h("div", { class: "scroll" });
      el.appendChild(tabs);
      el.appendChild(list);
      function drawTabs() {
        PK.clear(tabs);
        [t("members"), t("banned")].forEach(function(l, i) {
          tabs.appendChild(h("button", { class: i === tab ? "on" : "", text: l, onclick: function() {
            tab = i;
            load(true);
          } }));
        });
      }
      function load(reset) {
        if (busy) return;
        busy = true;
        if (reset) {
          next = 0;
          PK.clear(list);
          list.appendChild(skeletonRows(6));
        }
        drawTabs();
        var body = { channel: c.id };
        if (next) body.after = next;
        PK.api(tab === 0 ? "/v1/channels/members" : "/v1/channels/bans", body).then(function(r) {
          busy = false;
          if (reset) PK.clear(list);
          if (!r.ok) return list.appendChild(h("div", { class: "empty", text: PK.msg(r.error) }));
          next = r.data.next || 0;
          (r.data[tab === 0 ? "members" : "bans"] || []).forEach(function(m) {
            var row = h("div", { class: "row", style: "min-height:60px" }, PK.avatarFor(m.name || "?", m.photo, "sm"), h("div", { class: "mid" }, h("div", { class: "t", text: m.name || "—" })));
            if (m.uid && m.uid !== PK.uid()) row.appendChild(ib("more", "", function() {
              PK.actions(m.name, [tab === 0 ? { label: t("del"), icon: "del", red: true, fn: function() {
                PK.api("/v1/channels/ban", { channel: c.id, uid: m.uid }).then(function(x) {
                  if (x.ok) {
                    row.remove();
                    PK.note(t("deleted"));
                  } else PK.note(PK.msg(x.error), true);
                });
              } } : { label: t("unmute"), icon: "check", fn: function() {
                PK.api("/v1/channels/unban", { channel: c.id, uid: m.uid }).then(function(x) {
                  if (x.ok) row.remove();
                });
              } }]);
            }));
            list.appendChild(row);
          });
          if (!list.childNodes.length) list.appendChild(h("div", { class: "empty", text: t("noRes") }));
        });
      }
      list.addEventListener("scroll", function() {
        if (next && list.scrollTop + list.clientHeight > list.scrollHeight - 200) load(false);
      });
      load(true);
    });
  }
  function randomId() {
    var b = crypto.getRandomValues(new Uint32Array(2));
    return 1e12 + b[0] % 8e6 * 1e6 + b[1] % 1e6;
  }
  function channelForm(c, done) {
    push(function(el) {
      var isNew = !c;
      el.appendChild(bar(isNew ? t("newCh") : t("edit"), backBtn()));
      var s = h("div", { class: "scroll", style: "padding:16px calc(var(--right) + 16px) 16px calc(var(--left) + 16px);display:flex;flex-direction:column;gap:12px" });
      var photoId = c ? c.photo || "" : "";
      var av = PK.avatarFor(c ? c.title : "?", photoId, "xl");
      av.style.alignSelf = "center";
      av.addEventListener("click", function() {
        window.PKMedia.pickPhoto(function(blob) {
          window.PKMedia.upload(blob, "avatar").then(function(r) {
            if (!r.ok) return PK.note(PK.msg(r.error), true);
            photoId = r.data.id;
            av.textContent = "";
            av.style.backgroundImage = "url(" + URL.createObjectURL(blob) + ")";
          });
        }, 640);
      });
      s.appendChild(av);
      var title = h("input", { class: "field", placeholder: t("chTitle"), maxLength: 64, value: c ? c.title : "" });
      var about = h("textarea", { class: "field", placeholder: t("chAbout"), maxLength: 255, value: c ? c.about : "" });
      var pub = c ? c.is_public : true;
      var user = h("input", { class: "field", placeholder: t("chUser"), maxLength: 15, autocapitalize: "off", autocorrect: "off", style: "direction:ltr", value: c ? c.username : "" });
      var kind = h("div", { class: "tabs", style: "padding:0" });
      function drawKind() {
        PK.clear(kind);
        [[true, t("publicCh")], [false, t("privateCh")]].forEach(function(k) {
          kind.appendChild(h("button", { class: pub === k[0] ? "on" : "", text: k[1], onclick: function() {
            pub = k[0];
            drawKind();
            user.classList.toggle("hidden", !pub);
          } }));
        });
      }
      drawKind();
      user.classList.toggle("hidden", !pub);
      s.appendChild(title);
      s.appendChild(about);
      s.appendChild(kind);
      s.appendChild(user);
      var go = h("button", { class: "btn wide", text: isNew ? t("createCh") : t("saveName"), onclick: function() {
        go.disabled = true;
        var body = { title: title.value.trim(), about: about.value.trim(), is_public: pub, username: pub ? user.value.trim() : "", photo: photoId };
        if (!pub) body.invite = c && c.invite ? c.invite : "https://passkalcom.web.app/+" + PK.b64u(crypto.getRandomValues(new Uint8Array(12))).replace(/[-_]/g, "x").slice(0, 16);
        var path = isNew ? "/v1/channels/create" : "/v1/channels/update";
        body.id = isNew ? randomId() : c.id;
        PK.api(path, body).then(function(r) {
          go.disabled = false;
          if (!r.ok) return PK.note(PK.msg(r.error), true);
          var ch = r.data.channel || Object.assign({}, c, body);
          loadChannels();
          pop();
          if (done) done(ch);
        });
      } });
      s.appendChild(go);
      el.appendChild(s);
    });
  }
  function newChannel() {
    channelForm(null, function(ch) {
      channels.unshift(ch);
      saveChannels();
      openChannel(ch);
    });
  }
  function editChannel(c, onChange) {
    channelForm(c, function(ch) {
      Object.assign(c, ch);
      if (onChange) onChange(c);
    });
  }
  function settings() {
    push(function(el, scr) {
      el.appendChild(bar(t("settings"), backBtn()));
      var s = h("div", { class: "scroll" });
      el.appendChild(s);
      function draw() {
        PK.clear(s);
        var m = me || { name: "", photo: "", pid: "" };
        var av = PK.avatarFor(m.name, m.photo, "xl");
        av.addEventListener("click", function() {
          window.PKMedia.pickPhoto(function(blob) {
            window.PKMedia.upload(blob, "avatar").then(function(r) {
              if (!r.ok) return PK.note(PK.msg(r.error), true);
              PK.api("/v1/me/update", { name: m.name, photo: r.data.id }).then(function(x) {
                if (x.ok) {
                  me.photo = r.data.id;
                  PK.S.set("me_" + PK.uid(), me);
                  draw();
                }
              });
            });
          }, 640);
        });
        var pid = String(m.pid || "");
        s.appendChild(h("div", { class: "center", style: "flex:none;padding-top:16px;gap:8px" }, av, h("h2", { text: m.name }), pid ? h("button", { class: "pid", onclick: function() {
          navigator.clipboard.writeText(pid).then(function() {
            PK.note("✓ " + t("copied"));
          });
        } }, pid.replace(/(\d{4})(?=\d)/g, "$1 "), svg("copy")) : null));
        var c1 = h("div", { class: "card" });
        c1.appendChild(h("div", { class: "item", onclick: editName }, svg("person"), h("div", { class: "grow", text: t("name") }), h("span", { class: "v", text: m.name })));
        if (m.lock || m.f2k) c1.appendChild(h("div", { class: "item", onclick: function() {
          if (window.PKLock) window.PKLock.setup(m.lock, function() {
            me.lock = true;
            PK.S.set("me_" + PK.uid(), me);
            draw();
          });
        } }, svg("lock"), h("div", { class: "grow" }, h("div", { text: t("lockRow") }), h("div", { class: "v", text: m.lock ? t("lockOn") : t("lockOff") }))));
        var pushOn = PK.S.get("push_on_" + PK.uid(), false);
        c1.appendChild(h("div", { class: "item", onclick: function() {
          window.PKPush.toggle().then(draw);
        } }, svg("bell"), h("div", { class: "grow", text: t("notif") }), h("span", { class: "v", text: pushOn ? t("notifOn") : t("notifOff") })));
        s.appendChild(h("div", { class: "sec", text: t("profile") }));
        s.appendChild(c1);
        s.appendChild(h("div", { class: "sec", text: t("theme") }));
        var c2 = h("div", { class: "card" });
        var th = h("div", { class: "tabs", style: "padding:12px" });
        [["dark", t("dark")], ["light", t("light")], ["system", t("system")]].forEach(function(k) {
          th.appendChild(h("button", { class: PK.S.get("theme", "dark") === k[0] ? "on" : "", text: k[1], onclick: function() {
            PK.S.set("theme", k[0]);
            PK.theme();
            draw();
          } }));
        });
        c2.appendChild(th);
        var sw = h("div", { class: "swatches" });
        [["", "#8FB3E0"], ["teal", "#4FD1C5"], ["violet", "#B69CFF"], ["amber", "#FFB077"], ["mint", "#79DBA4"], ["rose", "#FF8FB8"]].forEach(function(k) {
          sw.appendChild(h("button", { class: PK.S.get("accent", "") === k[0] ? "on" : "", style: "background:" + k[1], onclick: function() {
            PK.S.set("accent", k[0]);
            PK.theme();
            draw();
          } }));
        });
        c2.appendChild(sw);
        s.appendChild(c2);
        var c3 = h("div", { class: "card" });
        c3.appendChild(h("div", { class: "item", onclick: function() {
          PK.lang = PK.lang === "ar" ? "en" : "ar";
          localStorage.setItem("pk_lang", PK.lang);
          PK.applyLang();
          start();
        } }, svg("globe"), h("div", { class: "grow", text: t("language") }), h("span", { class: "v", text: PK.lang === "ar" ? "العربية" : "English" })));
        c3.appendChild(h("a", { class: "item", href: "/privacy/", target: "_blank", style: "color:inherit" }, svg("eye"), h("div", { class: "grow", text: t("privacy") })));
        c3.appendChild(h("a", { class: "item", href: "/terms/", target: "_blank", style: "color:inherit" }, svg("edit"), h("div", { class: "grow", text: t("terms") })));
        s.appendChild(c3);
        var c4 = h("div", { class: "card" });
        c4.appendChild(h("div", { class: "item", onclick: logout }, svg("logout"), h("div", { class: "grow", text: t("logout") })));
        c4.appendChild(h("div", { class: "item red", onclick: deleteAccount }, svg("del"), h("div", { class: "grow", text: t("delAcc") })));
        s.appendChild(c4);
        s.appendChild(h("p", { style: "text-align:center;color:var(--muted);font-size:12px", text: "Passkal Web · iPhone" }));
      }
      function editName() {
        PK.sheet(function(sh, close) {
          sh.appendChild(h("h3", { text: t("name") }));
          var i = h("input", { class: "field", maxLength: 64, value: me ? me.name : "" });
          var wrap = h("div", { style: "padding:0 20px;display:flex;flex-direction:column;gap:12px" }, i, h("button", { class: "btn wide", text: t("saveName"), onclick: function() {
            PK.api("/v1/me/update", { name: i.value.trim(), photo: me ? me.photo : "" }).then(function(r) {
              if (!r.ok) return PK.note(PK.msg(r.error), true);
              me.name = r.data.name;
              PK.S.set("me_" + PK.uid(), me);
              close();
              draw();
            });
          } }));
          sh.appendChild(wrap);
          setTimeout(function() {
            i.focus();
          }, 300);
        });
      }
      draw();
      loadMe(draw);
    });
  }
  function loadMe(done) {
    PK.api("/v1/me/get", {}).then(function(r) {
      if (r.ok && r.data) {
        me = r.data;
        PK.S.set("me_" + PK.uid(), me);
        if (me.lock && window.PKLock) window.PKLock.known(true);
      }
      if (done) done();
    });
  }
  function logout() {
    PK.confirm(t("logout"), "", t("logout"), true).then(function(y) {
      if (!y) return;
      PK.api("/v1/auth/logout", {}).then(function() {
        var u = PK.uid();
        PK.S.set("rt_" + u, null);
        var list = PK.S.get("accounts", []).filter(function(a) {
          return a.uid !== u;
        });
        PK.S.set("accounts", list);
        PK.S.set("uid", list[0] ? list[0].uid : "");
        PK.tok.access = null;
        start();
      });
    });
  }
  function deleteAccount() {
    PK.confirm(t("delAcc"), t("delAccBody"), t("del"), true).then(function(y) {
      if (!y) return;
      PK.api("/v1/me/delete", { reason: "personal" }).then(function(r) {
        if (!r.ok) return PK.note(PK.msg(r.error), true);
        PK.sessionEnded();
      });
    });
  }
  function saveSession(d) {
    PK.tok.access = d.access;
    PK.tok.until = Date.now() + (d.ttl || 600) * 1e3;
    PK.S.set("uid", d.uid);
    var list = PK.S.get("accounts", []).filter(function(a) {
      return a.uid !== d.uid;
    });
    list.unshift({ uid: d.uid });
    PK.S.set("accounts", list.slice(0, 2));
    return PK.seal(d.refresh).then(function(s) {
      PK.S.set("rt_" + d.uid, s);
    });
  }
  function welcome() {
    root(function(el) {
      var c = h("div", { class: "center" }, h("div", { class: "logo" }, h("img", { src: "/assets/mark-light.svg", alt: "" })), h("h2", { text: "Passkal" }), h("p", { text: t("welcome") }), h("div", { style: "height:24px" }), h("button", { class: "btn wide", text: t("create"), onclick: createAccount }), h("button", { class: "btn tonal wide", text: t("signin"), onclick: signIn }), h("button", { class: "btn ghost", text: PK.lang === "ar" ? "English" : "العربية", onclick: function() {
        PK.lang = PK.lang === "ar" ? "en" : "ar";
        localStorage.setItem("pk_lang", PK.lang);
        PK.applyLang();
        welcome();
      } }));
      el.appendChild(c);
    });
  }
  function createAccount() {
    push(function(el) {
      el.appendChild(bar(t("create"), backBtn()));
      var first = h("input", { class: "field", placeholder: t("first"), maxLength: 32, autocomplete: "given-name" });
      var last = h("input", { class: "field", placeholder: t("last"), maxLength: 32, autocomplete: "family-name" });
      var go = h("button", { class: "btn wide", text: t("next"), onclick: function() {
        if (!first.value.trim()) return PK.note(t("badName"), true);
        go.disabled = true;
        var dev = PK.device();
        PK.raw("POST", "/v1/accounts", { first_name: first.value.trim(), last_name: last.value.trim(), device: { hash: dev, name: "iPhone" } }, { auth: false }).then(function(r) {
          go.disabled = false;
          if (!r.ok) return PK.note(PK.msg(r.error), true);
          saveSession(r.data).then(function() {
            showKey(r.data.key);
          });
        });
      } });
      el.appendChild(h("div", { class: "scroll", style: "padding:20px calc(var(--right) + 18px);display:flex;flex-direction:column;gap:12px" }, first, last, go));
      setTimeout(function() {
        first.focus();
      }, 350);
    });
  }
  function showKey(key) {
    root(function(el) {
      var k = h("div", { class: "key", text: key });
      el.appendChild(h("div", { class: "center" }, h("div", { class: "logo" }, svg("lock")), h("h2", { text: t("keyTitle") }), h("p", { class: "warn", text: t("keyBody") }), k, h("button", { class: "btn tonal wide", onclick: function() {
        navigator.clipboard.writeText(key).then(function() {
          PK.note(t("copied"));
        });
      } }, svg("copy"), t("copy")), h("button", { class: "btn wide", text: t("saved"), onclick: function() {
        k.textContent = "";
        key = "";
        start();
      } })));
    });
  }
  function signIn() {
    push(function(el) {
      el.appendChild(bar(t("signin"), backBtn()));
      var key = h("textarea", { class: "field", placeholder: t("keyField"), autocapitalize: "off", autocorrect: "off", spellcheck: false, style: "direction:ltr;font-family:ui-monospace,Menlo,monospace" });
      var go = h("button", { class: "btn wide", text: t("enter"), onclick: function() {
        var v = key.value.trim().toLowerCase().replace(/[^0-9a-f]/g, "");
        if (v.length !== 64) return PK.note(PK.msg("bad_key"), true);
        go.disabled = true;
        var dev = PK.device();
        PK.raw("POST", "/v1/auth/key", { key: v, device: { hash: dev, name: "iPhone" } }, { auth: false }).then(function(r) {
          go.disabled = false;
          if (!r.ok) return PK.note(PK.msg(r.error), true);
          key.value = "";
          saveSession(r.data).then(function() {
            if (r.data.locked && window.PKLock) window.PKLock.known(true, true);
            start();
          });
        });
      } });
      el.appendChild(h("div", { class: "scroll", style: "padding:20px calc(var(--right) + 18px);display:flex;flex-direction:column;gap:12px" }, key, go));
    });
  }
  function maintenance(note) {
    root(function(el) {
      el.appendChild(h("div", { class: "center" }, h("div", { class: "logo" }, h("img", { src: "/assets/mark-light.svg", alt: "" })), h("h2", { text: t("maintTitle") }), h("p", { text: note || t("maintBody") }), h("button", { class: "btn tonal", text: t("retry"), onclick: start })));
    });
  }
  function start() {
    PK.applyLang();
    PK.theme();
    channels = PK.S.get("chs_" + PK.uid(), []);
    me = PK.S.get("me_" + PK.uid(), null);
    PK.raw("GET", "/v1/public/pwa", null, { auth: false }).then(function(r) {
      if (r.ok && r.data && r.data.on === false) return maintenance(r.data.note);
      if (r.status === 503) return maintenance(r.data && r.data.note);
      if (r.ok && r.data && r.data.vapid) PK.vapid = r.data.vapid;
      if (!PK.uid()) return welcome();
      if (window.PKLock) window.PKLock.early();
      home();
      var want = Number(new URLSearchParams(location.search).get("c") || 0);
      if (want) {
        history.replaceState(null, "", "/apple");
        setTimeout(function() {
          openId(want);
        }, 300);
      }
      loadMe(function() {
        if (window.PKLock) window.PKLock.check();
        if (window.PKPush) window.PKPush.sync();
      });
    });
  }
  function openId(id) {
    var c = channels.find(function(x) {
      return x.id === id;
    });
    if (c) openChannel(c);
  }
  window.PKApp = { openId, start, restart: start, maintenance, push, pop, bar, backBtn, me: function() {
    return me;
  } };
  document.addEventListener("visibilitychange", function() {
    if (window.PKLock) window.PKLock.visibility(document.hidden);
  });
  PK.restoreDevice().then(start);
})();
