"use strict";
(function() {
  var h = PK.h, t = PK.t, svg = PK.svg, ib = PK.ib;
  var EMOJI = ["👍", "❤️", "🔥", "😂", "😮", "😢", "🎉", "👏", "🙏", "😍", "🤔", "😁", "🥰", "🤩", "😎", "🤯", "😱", "😡", "👎", "💯", "⚡", "🏆", "💔", "🤝", "✅", "👀", "🙌", "💪", "🤣", "😇", "🥳", "🤗", "😴", "💡", "🌹", "⭐", "🎁", "☕", "🍓", "🕊️", "🌚", "🤓"];
  function rxCode(i) {
    return "r" + String(i + 1).padStart(2, "0");
  }
  function rxEmoji(code) {
    var m = /^r(\d\d)$/.exec(code);
    return m ? EMOJI[Number(m[1]) - 1] || "•" : "✨";
  }
  function open(c, preview, nav) {
    nav.push(function(el, scr) {
      var posts = [], byId = {}, more = true, loading = false, mine = {}, rxMode = "all", rxList = [];
      var picking = false, picked = new Set(), seenTop = 0, viewQ = new Set(), viewT = 0, poll = 0, subscribed = !preview, roomInfo = null;
      var title = h("div", { style: "flex:1;min-width:0;display:flex;align-items:center;gap:10px;padding:0 4px", onclick: function() {
        if (!picking) nav.info(c, function() {
          drawHead();
        });
      } });
      var callBtn = h("button", { class: "ib hidden", "aria-label": t("room"), onclick: function() {
        if (window.PKRoom) window.PKRoom.open(c, roomInfo, function() {
          checkRoom();
        });
      } }, svg("call"));
      var callBadge = h("span", { class: "badge", style: "position:absolute;top:2px;right:0;min-width:18px;height:18px;font-size:10.5px;padding:0 4px" });
      callBtn.style.position = "relative";
      callBtn.appendChild(callBadge);
      var normal = h("div", { class: "bar glass" }, nav.backBtn(), title, callBtn, ib("more", "", menu));
      var selCount = h("h1", { text: "0" });
      var selDel = ib("del", t("del"), askDelete);
      var selBar = h("div", { class: "bar glass hidden" }, ib("close", t("cancel"), endPick), selCount, ib("copy", t("copy"), copyPicked), selDel);
      var chat = h("div", { class: "chat" });
      var uploads = h("div", { style: "display:flex;flex-direction:column;gap:6px" });
      var bottom = h("div");
      el.appendChild(normal);
      el.appendChild(selBar);
      el.appendChild(chat);
      el.appendChild(bottom);
      function drawHead() {
        PK.clear(title);
        var sub = c.removed ? t("removedCh") : c.subscribers ? PK.count(c.subscribers) + " " + t("subs") : "";
        var name = h("div", { class: "t", style: "font-weight:650;display:flex;align-items:center;gap:4px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis" }, h("span", { style: "overflow:hidden;text-overflow:ellipsis", text: c.title || "" }));
        if (c.official) name.appendChild(PK.gold());
        else if (c.verified) name.appendChild(svg("check", "check"));
        title.appendChild(PK.avatarFor(c.title, c.photo, "xs"));
        title.appendChild(h("div", { style: "min-width:0" }, name, h("div", { style: "font-size:12.5px;color:var(--text-2)", text: sub })));
      }
      drawHead();
      function drawBottom() {
        PK.clear(bottom);
        if (c.removed) return;
        if (c.owned) return bottom.appendChild(composer());
        if (!subscribed && !c.official) {
          bottom.appendChild(h("div", { class: "joinbar" }, h("button", { class: "btn wide", text: t("join"), onclick: function(e) {
            var b = e.currentTarget;
            b.disabled = true;
            PK.api("/v1/channels/join", { id: c.id, invite: c.invite || "" }).then(function(r) {
              b.disabled = false;
              if (!r.ok && r.error !== "already") return PK.note(PK.msg(r.error), true);
              subscribed = true;
              c.subscribers = (c.subscribers || 0) + 1;
              drawHead();
              drawBottom();
              nav.refresh();
            });
          } })));
        }
      }
      function menu() {
        var list = [{ label: t("info"), icon: "eye", fn: function() {
          nav.info(c, function() {
            drawHead();
          });
        } }];
        if (posts.length) list.push({ label: t("select"), icon: "check", fn: function() {
          startPick();
        } });
        PK.actions(c.title, list);
      }
      function skeleton() {
        var s = h("div", { style: "display:flex;flex-direction:column;gap:10px;padding-top:30px" });
        [62, 44, 78, 52, 70].forEach(function(w, i) {
          s.appendChild(h("div", { class: "sk", style: "height:" + (i % 2 ? 46 : 74) + "px;width:" + w + "%;border-radius:18px" }));
        });
        return s;
      }
      function load(older) {
        if (loading || older && !more) return;
        loading = true;
        if (!posts.length) {
          PK.clear(chat);
          chat.appendChild(skeleton());
        }
        var body = { channel: c.id };
        if (older && posts.length) body.before = posts[0].id;
        var keep = chat.scrollHeight - chat.scrollTop;
        PK.api("/v1/posts/list", body).then(function(r) {
          loading = false;
          if (!r.ok) {
            if (!posts.length) {
              PK.clear(chat);
              chat.appendChild(h("div", { class: "empty", text: r.error === "private" ? t("noRes") : /^removed_/.test(r.error || "") ? t("removedCh") : r.error === "channel_banned" || r.error === "banned_here" ? t("banned2") : PK.msg(r.error) }));
            }
            return;
          }
          rxMode = r.data.rx_mode || "all";
          rxList = r.data.rx_list || [];
          Object.keys(r.data.mine || {}).forEach(function(k) {
            mine[k] = r.data.mine[k];
          });
          more = !!r.data.more;
          var got = (r.data.posts || []).slice().reverse();
          if (older) posts = got.concat(posts);
          else merge(got);
          got.forEach(function(p) {
            byId[p.id] = p;
          });
          render();
          if (older) chat.scrollTop = chat.scrollHeight - keep;
          else if (!scr.data.scrolled) {
            chat.scrollTop = chat.scrollHeight;
            scr.data.scrolled = true;
          }
          markSeen();
        });
      }
      function merge(got) {
        if (!posts.length) {
          posts = got;
          return;
        }
        var ids = new Set(got.map(function(p) {
          return p.id;
        }));
        var low = got.length ? got[0].id : Infinity;
        posts = posts.filter(function(p) {
          return p.id < low || ids.has(p.id);
        }).map(function(p) {
          return ids.has(p.id) ? got.find(function(g) {
            return g.id === p.id;
          }) : p;
        });
        got.forEach(function(g) {
          if (!posts.some(function(p) {
            return p.id === g.id;
          })) posts.push(g);
        });
        posts.sort(function(a, b) {
          return a.id - b.id;
        });
      }
      function markSeen() {
        if (!posts.length) return;
        var top = posts[posts.length - 1].id;
        if (top > seenTop) {
          seenTop = top;
          nav.markSeen(c.id, top);
        }
      }
      function allowed(code) {
        return rxMode === "all" ? true : rxMode === "some" ? rxList.indexOf(code) >= 0 : false;
      }
      function render() {
        var atBottom = chat.scrollHeight - chat.scrollTop - chat.clientHeight < 80;
        PK.clear(chat);
        if (more) chat.appendChild(h("button", { class: "day", text: t("loadMore"), onclick: function() {
          load(true);
        } }));
        var lastDay = "";
        posts.forEach(function(p) {
          var d = PK.fmtDay(p.date);
          if (d !== lastDay) {
            chat.appendChild(h("div", { class: "day", text: d }));
            lastDay = d;
          }
          chat.appendChild(bubble(p));
          if (!viewQ.has(p.id) && !p._viewed) viewQ.add(p.id);
        });
        if (!posts.length) chat.appendChild(h("div", { class: "empty", text: c.owned ? t("message") + "…" : t("empty") }));
        chat.appendChild(uploads);
        drawUploads();
        if (atBottom) chat.scrollTop = chat.scrollHeight;
        clearTimeout(viewT);
        viewT = setTimeout(sendViews, 1500);
      }
      function sendViews() {
        var ids = Array.from(viewQ).slice(-50);
        viewQ.clear();
        if (!ids.length || !subscribed && !c.is_public) return;
        ids.forEach(function(id) {
          if (byId[id]) byId[id]._viewed = true;
        });
        PK.api("/v1/posts/view", { channel: c.id, ids });
      }
      function bubble(p) {
        var m = p.media;
        var b = h("div", { class: "msg" + (m ? " media" : "") + (picked.has(p.id) ? " picked" : "") });
        b.dataset.id = p.id;
        if (m && m.kind === "photo") {
          var img = h("img", { class: "ph", alt: "" });
          if (m.thumb) img.src = "data:image/jpeg;base64," + m.thumb;
          if (m.w && m.h) img.style.aspectRatio = (m.w / m.h).toFixed(3);
          PK.media(m.id).then(function(u) {
            if (u) img.src = u;
          });
          img.addEventListener("click", function(e) {
            if (picking) return;
            e.stopPropagation();
            if (img.src) window.PKMedia.openPhoto(img.src);
          });
          b.appendChild(img);
        } else if (m && m.kind === "voice") {
          b.classList.remove("media");
          b.appendChild(window.PKMedia.voiceBubble(m));
        } else if (m && m.kind === "video") {
          b.appendChild(window.PKMedia.videoFrame(m, function() {
            if (!picking) window.PKMedia.openVideo(m, p.text, c.owned, function() {
              deleteIds([p.id]);
            });
          }));
        } else if (m) {
          b.appendChild(h("div", { class: "item", style: "padding:6px 8px" }, svg("copy"), h("div", { class: "grow", text: m.name || "file" })));
        }
        if (p.text && !(m && m.kind === "video" && !p.text)) b.appendChild(h("div", { class: "txt", dir: "auto" }, PK.renderText(p.text, p.ents)));
        var rxKeys = Object.keys(p.rx || {}).filter(function(k) {
          return p.rx[k] > 0;
        });
        if (rxKeys.length) {
          var rx = h("div", { class: "rx" });
          rxKeys.sort(function(a, b2) {
            return p.rx[b2] - p.rx[a];
          }).forEach(function(k) {
            rx.appendChild(h("button", { class: mine[p.id] === k ? "mine" : "", onclick: function(e) {
              e.stopPropagation();
              if (!picking) react(p, k);
            } }, rxEmoji(k), h("span", { text: PK.count(p.rx[k]) })));
          });
          b.appendChild(rx);
        }
        var meta = h("div", { class: "meta" });
        if (p.views) meta.appendChild(h("span", { style: "display:flex;gap:3px;align-items:center" }, svg("eye"), PK.count(p.views)));
        if (p.edited) meta.appendChild(h("span", { text: t("edited") }));
        meta.appendChild(h("span", { text: PK.fmtTime(p.date) }));
        b.appendChild(meta);
        var lp = 0, moved = false;
        b.addEventListener("touchstart", function(e) {
          moved = false;
          lp = setTimeout(function() {
            lp = 0;
            if (!moved) {
              if (navigator.vibrate) navigator.vibrate(15);
              if (picking) togglePick(p.id);
              else longPress(p);
            }
          }, 450);
        }, { passive: true });
        b.addEventListener("touchmove", function() {
          moved = true;
          clearTimeout(lp);
        }, { passive: true });
        b.addEventListener("touchend", function() {
          clearTimeout(lp);
        });
        b.addEventListener("contextmenu", function(e) {
          e.preventDefault();
        });
        b.addEventListener("click", function() {
          if (picking) togglePick(p.id);
        });
        return b;
      }
      function longPress(p) {
        PK.sheet(function(sh, close) {
          var quick = EMOJI.map(function(e, i) {
            return rxCode(i);
          }).filter(allowed).slice(0, 8);
          if (quick.length && (subscribed || c.owned || c.official)) {
            var row = h("div", { style: "display:flex;gap:6px;justify-content:center;padding:4px 14px 12px;flex-wrap:wrap" });
            quick.forEach(function(k) {
              row.appendChild(h("button", { style: "font-size:30px;width:46px;height:46px;border-radius:50%;" + (mine[p.id] === k ? "background:var(--card-2)" : ""), text: rxEmoji(k), onclick: function() {
                close();
                react(p, k);
              } }));
            });
            sh.appendChild(row);
          }
          var card = h("div", { class: "card" });
          if (p.text) card.appendChild(h("div", { class: "item", onclick: function() {
            close();
            navigator.clipboard.writeText(p.text).then(function() {
              PK.note(t("copied"));
            });
          } }, svg("copy"), h("div", { class: "grow", text: t("copy") })));
          card.appendChild(h("div", { class: "item", onclick: function() {
            close();
            startPick(p.id);
          } }, svg("check"), h("div", { class: "grow", text: t("select") })));
          if (c.owned) card.appendChild(h("div", { class: "item red", onclick: function() {
            close();
            PK.confirm(t("delOne"), t("delBody"), t("del"), true).then(function(y) {
              if (y) deleteIds([p.id]);
            });
          } }, svg("del"), h("div", { class: "grow", text: t("del") })));
          sh.appendChild(card);
        });
      }
      function react(p, k) {
        var prev = mine[p.id] || "";
        var next = prev === k ? "" : k;
        p.rx = Object.assign({}, p.rx || {});
        if (prev) p.rx[prev] = Math.max(0, (p.rx[prev] || 1) - 1);
        if (next) p.rx[next] = (p.rx[next] || 0) + 1;
        mine[p.id] = next;
        render();
        PK.api("/v1/posts/react", { channel: c.id, id: p.id, e: next }).then(function(r) {
          if (r.ok && r.data) {
            p.rx = r.data.rx || {};
            mine[p.id] = r.data.mine || "";
            render();
          } else if (!r.ok) PK.note(PK.msg(r.error), true);
        });
      }
      function startPick(first) {
        picking = true;
        picked.clear();
        if (first) picked.add(first);
        normal.classList.add("hidden");
        selBar.classList.remove("hidden");
        selDel.classList.toggle("hidden", !c.owned);
        bottom.classList.add("hidden");
        paintPick();
      }
      function togglePick(id) {
        if (picked.has(id)) picked.delete(id);
        else picked.add(id);
        paintPick();
        if (!picked.size) endPick();
      }
      function paintPick() {
        selCount.textContent = String(picked.size);
        Array.prototype.forEach.call(chat.querySelectorAll(".msg"), function(n) {
          n.classList.toggle("picked", picked.has(Number(n.dataset.id)));
        });
      }
      function endPick() {
        picking = false;
        picked.clear();
        normal.classList.remove("hidden");
        selBar.classList.add("hidden");
        bottom.classList.remove("hidden");
        paintPick();
      }
      function copyPicked() {
        var txt = posts.filter(function(p) {
          return picked.has(p.id) && p.text;
        }).map(function(p) {
          return p.text;
        }).join("\n\n");
        if (txt) navigator.clipboard.writeText(txt).then(function() {
          PK.note(t("copied"));
        });
        endPick();
      }
      function askDelete() {
        var ids = Array.from(picked);
        if (!ids.length) return;
        PK.confirm(ids.length === 1 ? t("delOne") : PK.f("delMany", ids.length), t("delBody"), t("del"), true).then(function(y) {
          if (y) {
            deleteIds(ids);
            endPick();
          }
        });
      }
      function deleteIds(ids) {
        var old = posts;
        posts = posts.filter(function(p) {
          return ids.indexOf(p.id) < 0;
        });
        render();
        var call = ids.length === 1 ? PK.api("/v1/posts/delete", { channel: c.id, id: ids[0] }) : PK.api("/v1/posts/delete_many", { channel: c.id, ids });
        call.then(function(r) {
          if (!r.ok) {
            posts = old;
            render();
            return PK.note(PK.msg(r.error), true);
          }
          PK.note(t("deleted"));
          nav.refresh();
        });
      }
      function addPost(p) {
        if (!p) return;
        byId[p.id] = p;
        if (!posts.some(function(x) {
          return x.id === p.id;
        })) posts.push(p);
        posts.sort(function(a, b) {
          return a.id - b.id;
        });
        render();
        chat.scrollTop = chat.scrollHeight;
        markSeen();
        nav.refresh();
      }
      function drawUploads() {
        PK.clear(uploads);
        window.PKMedia.videoJobs().filter(function(j) {
          return j.channel === c.id;
        }).forEach(function(j) {
          var bar = h("i", { style: "width:" + Math.round((j.progress || 0) * 100) + "%" });
          var label = j.progress > 0 ? PK.mb(j.sent || 0) + " / " + PK.mb(j.file.size) : t("waiting");
          uploads.appendChild(h("div", { class: "msg media", style: "align-self:flex-end;min-width:240px;padding:10px 12px" }, h("div", { style: "display:flex;align-items:center;gap:10px" }, h("div", { class: "vid", style: "min-width:64px;width:64px;aspect-ratio:1;border-radius:12px" }, j.thumb ? h("img", { src: "data:image/jpeg;base64," + j.thumb, alt: "" }) : null, h("div", { class: "play", style: "width:30px;height:30px" }, svg("video"))), h("div", { style: "flex:1;min-width:0" }, h("div", { style: "font-weight:600;font-size:14px", text: (j.progress > 0 ? t("uploading") : t("waiting")) + " · " + PK.mmss(j.dur) }), h("div", { style: "font-size:12px;color:var(--text-2);direction:ltr;text-align:start", text: label }), h("div", { class: "progress", style: "margin-top:6px" }, bar)), ib("close", t("cancel"), function() {
            window.PKMedia.cancelVideo(j.key);
          }))));
        });
      }
      var offVideos = window.PKMedia.onVideos(drawUploads);
      function composer() {
        var wrap = h("div", { class: "composer" });
        var ta = h("textarea", { rows: 1, placeholder: t("message"), maxLength: 600, dir: "auto" });
        var sendIcon = svg("mic");
        var send = h("button", { class: "send", "aria-label": t("send") }, sendIcon);
        var attach = ib("plus", "", function() {
          PK.actions("", [{ label: t("photoBtn"), icon: "photo", fn: sendPhoto }, { label: t("video"), icon: "video", fn: function() {
            window.PKMedia.pickVideo(c.id, { onPosted: addPost, onFail: function(e) {
              PK.note(PK.msg(e), true);
            } });
          } }]);
        });
        var box = h("div", { class: "box" }, ta);
        function sync() {
          ta.style.height = "auto";
          ta.style.height = Math.min(140, ta.scrollHeight) + "px";
          var has = !!ta.value.trim();
          send.classList.toggle("on", has);
          sendIcon.firstChild.setAttribute("d", has ? PK.ICON.send : PK.ICON.mic);
          send.classList.toggle("rtlflip", has);
        }
        ta.addEventListener("input", sync);
        send.addEventListener("click", function() {
          var text = ta.value.trim();
          if (!text) return startVoice(wrap, function() {
            wrap.replaceWith(composer());
          });
          send.disabled = true;
          PK.api("/v1/posts/create", { channel: c.id, text }).then(function(r) {
            send.disabled = false;
            if (!r.ok) return PK.note(PK.msg(r.error), true);
            ta.value = "";
            sync();
            addPost(r.data.post);
          });
        });
        wrap.appendChild(attach);
        wrap.appendChild(box);
        wrap.appendChild(send);
        return wrap;
      }
      function sendPhoto() {
        window.PKMedia.pickPhoto(function(blob, info) {
          PK.note(t("uploading"));
          window.PKMedia.upload(blob, "photo").then(function(r) {
            if (!r.ok) return PK.note(PK.msg(r.error), true);
            PK.api("/v1/posts/create", { channel: c.id, text: "", media: { id: r.data.id, thumb: window.PKMedia.thumbOf(info.canvas) } }).then(function(x) {
              if (!x.ok) return PK.note(PK.msg(x.error), true);
              addPost(x.data.post);
            });
          });
        }, 1600);
      }
      function startVoice(wrap, restore) {
        if (window.PKRoom && window.PKRoom.onMic()) return PK.note(t("voiceRoom"), true);
        window.PKMedia.stopVoice();
        var rec = new window.PKMedia.Recorder();
        var wave = h("div", { class: "wave" });
        var time = h("span", { style: "font-variant-numeric:tabular-nums;direction:ltr", text: "0:00" });
        var pauseIcon = svg("pause");
        var pauseBtn = h("button", { class: "ib", "aria-label": t("pause") }, pauseIcon);
        var del = ib("del", t("del"), function() {
          rec.stop(true).then(restore);
        });
        var sendIcon = svg("send");
        var send = h("button", { class: "send on rtlflip", "aria-label": t("send") }, sendIcon);
        var panel = h("div", { class: "composer" }, del, h("div", { class: "rec" }, h("span", { class: "dot" }), time, wave), pauseBtn, send);
        wrap.replaceWith(panel);
        rec.listeners.push(function(lv, sec) {
          time.textContent = PK.mmss(sec);
          wave.appendChild(h("i", { style: "height:" + Math.max(3, Math.round(lv / 31 * 28)) + "px" }));
          while (wave.children.length > 70) wave.removeChild(wave.firstChild);
        });
        pauseBtn.addEventListener("click", function() {
          if (rec.paused) {
            rec.resume();
            pauseIcon.firstChild.setAttribute("d", PK.ICON.pause);
            panel.querySelector(".dot").style.animationPlayState = "running";
          } else {
            rec.pause();
            pauseIcon.firstChild.setAttribute("d", PK.ICON.mic);
            panel.querySelector(".dot").style.animationPlayState = "paused";
          }
        });
        function finish() {
          send.disabled = true;
          rec.stop(false).then(function(v) {
            panel.replaceWith(wrap);
            restore();
            if (!v || v.sec < 1) return PK.note(t("voiceShort"), true);
            PK.note(t("uploading"));
            window.PKMedia.upload(v.blob, "voice", { "X-Dur": String(Math.min(180, v.sec)), "X-Wave": v.wave }).then(function(r) {
              if (!r.ok) return PK.note(PK.msg(r.error), true);
              PK.api("/v1/posts/create", { channel: c.id, text: "", media: { id: r.data.id } }).then(function(x) {
                if (!x.ok) return PK.note(PK.msg(x.error), true);
                addPost(x.data.post);
              });
            });
          });
        }
        send.addEventListener("click", finish);
        rec.onLimit = function() {
          PK.note(t("voiceLimit"));
          finish();
        };
        rec.start().catch(function(e) {
          panel.replaceWith(wrap);
          restore();
          PK.note(e && e.name === "NotAllowedError" ? t("micDenied") : t("generic"), true);
        });
        scr.data.rec = rec;
      }
      function checkRoom() {
        if (c.official || c.removed) return;
        PK.api("/v1/rooms/status", { channel: c.id }).then(function(r) {
          if (!r.ok || !r.data || !r.data.enabled) {
            callBtn.classList.add("hidden");
            return;
          }
          roomInfo = r.data;
          callBtn.classList.toggle("hidden", !(r.data.live || r.data.host));
          callBadge.textContent = r.data.live ? PK.count(r.data.count || 0) : "";
          callBadge.classList.toggle("hidden", !r.data.live);
          callBtn.style.color = r.data.live ? "var(--ok)" : "";
        });
      }
      chat.addEventListener("scroll", function() {
        if (chat.scrollTop < 120 && more && !loading && posts.length) load(true);
      }, { passive: true });
      el.addEventListener("pk-unlocked", function() {
        load(false);
      });
      drawBottom();
      load(false);
      checkRoom();
      poll = setInterval(function() {
        if (!document.hidden && el.isConnected && !picking) {
          load(false);
        }
      }, 15e3);
      var roomPoll = setInterval(function() {
        if (!document.hidden && el.isConnected) checkRoom();
      }, 3e4);
      scr.onHide = function() {
        clearInterval(poll);
        clearInterval(roomPoll);
        clearTimeout(viewT);
        sendViews();
        offVideos();
        window.PKMedia.stopVoice();
        if (scr.data.rec) scr.data.rec.stop(true);
      };
      scr.onShow = function() {
        drawHead();
      };
    });
  }
  window.PKChannel = { open, EMOJI };
})();
