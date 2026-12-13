"use strict";
(function() {
  var h = PK.h, t = PK.t, svg = PK.svg, ib = PK.ib;
  var EMO = ["❤️", "😂", "👏", "🔥", "😮", "😢", "👍", "🎉", "😍", "🙏", "💯", "🤣"];
  var cur = null;
  function YtView(isHost, send) {
    var self = this;
    this.v = "";
    this.playing = false;
    this.at = 0;
    this.base = 0;
    this.time = 0;
    this.frame = null;
    this.box = h("div", { class: "ytfloat hidden" });
    this.stage = h("div", { class: "ytstage" });
    this.shield = h("div", { class: "ytshield" }, h("button", { class: "pill", text: t("ytTap") }));
    this.title = h("div", { class: "yttitle", dir: "auto" });
    this.vol = h("input", { type: "range", min: 0, max: 100, value: 100, class: "ytvol" });
    this.tab = h("button", { class: "yttab hidden", "aria-label": "YouTube" }, svg("yt"));
    var tools = h("div", { class: "yttools" }, svg("M3 9v6h4l5 5V4L7 9H3zm13.5 3A4.5 4.5 0 0 0 14 7.97v8.05c1.48-.73 2.5-2.25 2.5-4.02z"), this.vol, ib("close", t("ytHide"), function() {
      self.minimize(true);
    }));
    if (isHost) {
      this.ctl = h("div", { class: "ytctl" }, ib("pause", t("pause"), function() {
        if (!self.v) return;
        var at = self.now();
        send({ t: "yt", act: self.playing ? "pause" : "resume", at });
      }), ib("M11 18V6l-8.5 6 8.5 6zm.5-6l8.5 6V6l-8.5 6z", "-10", function() {
        if (self.v) send({ t: "yt", act: "seek", at: Math.max(0, self.now() - 10) });
      }), ib("M4 18l8.5-6L4 6v12zm9-12v12l8.5-6L13 6z", "+10", function() {
        if (self.v) send({ t: "yt", act: "seek", at: self.now() + 10 });
      }), h("div", { style: "flex:1" }), h("button", { class: "pill red", style: "height:36px", text: t("ytStop"), onclick: function() {
        send({ t: "yt", act: "stop" });
      } }));
    }
    this.box.appendChild(h("div", { class: "ytcard" }, this.stage, this.shield, this.title, this.ctl || null, tools));
    this.tab.addEventListener("click", function() {
      self.minimize(false);
    });
    this.shield.querySelector("button").addEventListener("click", function() {
      self.shield.classList.add("open");
      self.cmd("unMute");
      self.cmd(self.playing ? "playVideo" : "pauseVideo");
      setTimeout(function() {
        self.shield.classList.remove("open");
        self.shield.firstChild.classList.add("hidden");
      }, 3500);
    });
    this.vol.addEventListener("input", function() {
      self.cmd("setVolume", [Number(self.vol.value)]);
    });
    this.onMsg = function(e) {
      if (!self.frame || e.source !== self.frame.contentWindow) return;
      var d;
      try {
        d = typeof e.data === "string" ? JSON.parse(e.data) : e.data;
      } catch (x) {
        return;
      }
      if (d && d.event === "onReady") {
        self.cmd("setVolume", [Number(self.vol.value)]);
        self.sync();
      }
      if (d && d.info && typeof d.info.currentTime === "number") {
        self.time = d.info.currentTime;
        self.timeAt = Date.now();
      }
    };
    window.addEventListener("message", this.onMsg);
    this.loop = setInterval(function() {
      self.sync();
    }, 5e3);
  }
  YtView.prototype.now = function() {
    if (!this.playing) return this.at;
    return this.at + (Date.now() - this.base) / 1e3;
  };
  YtView.prototype.cmd = function(func, args) {
    if (!this.frame || !this.frame.contentWindow) return;
    this.frame.contentWindow.postMessage(JSON.stringify({ event: "command", func, args: args || [] }), "https://www.youtube-nocookie.com");
  };
  YtView.prototype.sync = function() {
    if (!this.v || !this.frame) return;
    var want = this.now();
    var have = this.timeAt ? this.time + (this.playing ? (Date.now() - this.timeAt) / 1e3 : 0) : -99;
    if (Math.abs(have - want) > 3) this.cmd("seekTo", [want, true]);
    this.cmd(this.playing ? "playVideo" : "pauseVideo");
  };
  YtView.prototype.set = function(y) {
    if (!y || !y.on) {
      this.v = "";
      this.box.classList.add("hidden");
      this.tab.classList.add("hidden");
      if (this.frame) {
        this.frame.remove();
        this.frame = null;
      }
      return;
    }
    var skew = y.now ? Date.now() - y.now : 0;
    this.playing = !!y.playing;
    this.at = Number(y.at) || 0;
    this.base = Date.now() - Math.max(0, Math.min(5e3, skew));
    this.title.textContent = y.title || "YouTube";
    if (this.ctl) this.ctl.firstChild.firstChild.firstChild.setAttribute("d", this.playing ? PK.ICON.pause : PK.ICON.play);
    if (y.v !== this.v) {
      this.v = y.v;
      if (this.frame) this.frame.remove();
      var src = "https://www.youtube-nocookie.com/embed/" + encodeURIComponent(y.v) + "?enablejsapi=1&playsinline=1&controls=0&disablekb=1&rel=0&modestbranding=1&fs=0&iv_load_policy=3&autoplay=1&start=" + Math.floor(this.now()) + "&origin=" + encodeURIComponent(location.origin);
      this.frame = h("iframe", { src, allow: "autoplay; encrypted-media", referrerpolicy: "strict-origin-when-cross-origin", title: "YouTube" });
      var self = this;
      this.frame.addEventListener("load", function() {
        self.frame.contentWindow.postMessage(JSON.stringify({ event: "listening", id: 1, channel: "widget" }), "https://www.youtube-nocookie.com");
        setTimeout(function() {
          self.sync();
        }, 800);
      });
      this.stage.appendChild(this.frame);
      this.shield.firstChild.classList.remove("hidden");
      if (!this.mini) this.box.classList.remove("hidden");
      else this.tab.classList.remove("hidden");
    }
    this.sync();
  };
  YtView.prototype.minimize = function(on) {
    this.mini = on;
    this.box.classList.toggle("off", on);
    this.box.classList.remove("hidden");
    this.tab.classList.toggle("hidden", !on || !this.v);
  };
  YtView.prototype.destroy = function() {
    clearInterval(this.loop);
    window.removeEventListener("message", this.onMsg);
    if (this.frame) this.frame.remove();
    this.box.remove();
    this.tab.remove();
  };
  function ytId(s) {
    s = String(s || "").trim();
    var m = /(?:youtu\.be\/|v=|\/embed\/|\/shorts\/|\/live\/)([A-Za-z0-9_-]{11})/.exec(s);
    if (m) return m[1];
    return /^[A-Za-z0-9_-]{11}$/.test(s) ? s : "";
  }
  function Room(c, info) {
    this.c = c;
    this.info = info || {};
    this.me = PK.uid();
    this.seats = [];
    this.hands = [];
    this.people = [];
    this.count = 0;
    this.owner = "";
    this.mids = {};
    this.pulled = {};
    this.chain = Promise.resolve();
    this.micOn = false;
    this.handUp = false;
    this.tries = 0;
    this.closed = false;
    this.analysers = {};
  }
  Room.prototype.isHost = function() {
    return this.owner === this.me;
  };
  Room.prototype.mySeat = function() {
    var me = this.me;
    return this.seats.find(function(s) {
      return s.uid === me;
    }) || null;
  };
  Room.prototype.ui = function() {
    var self = this;
    this.audioCtx = new (window.AudioContext || window.webkitAudioContext)();
    this.audioCtx.resume();
    this.titleEl = h("h1", { text: this.c.title });
    this.countEl = h("div", { style: "font-size:12.5px;color:var(--text-2)" });
    this.grid = h("div", { class: "seats" });
    this.handsEl = h("div");
    this.fx = h("div", { class: "fxlayer" });
    this.ytBtn = ib("yt", "YouTube", function() {
      self.ytPrompt();
    }, "hidden");
    this.ytBtn.style.color = "#FF4E45";
    var head = h("div", { class: "bar" }, ib("M7.41 8.59 12 13.17l4.59-4.58L18 10l-6 6-6-6z", t("ytHide"), function() {
      self.minimize();
    }), h("div", { style: "flex:1;min-width:0;padding:0 6px" }, this.titleEl, this.countEl), this.ytBtn, ib("person", t("listeners"), function() {
      self.listeners();
    }));
    this.titleEl.style.margin = "0";
    this.yt = new YtView(false, function(m) {
      self.send(m);
    });
    this.bar = h("div", { class: "roombar" });
    this.el = h("div", { class: "room" }, head, h("div", { class: "scroll", style: "position:relative" }, this.grid, this.handsEl), this.bar, this.fx);
    document.body.appendChild(this.el);
    document.body.appendChild(this.yt.box);
    document.body.appendChild(this.yt.tab);
    requestAnimationFrame(function() {
      requestAnimationFrame(function() {
        self.el.classList.add("on");
      });
    });
    this.mini = h("button", { class: "roommini hidden", onclick: function() {
      self.restore();
    } }, h("span", { class: "dot", style: "background:var(--ok)" }), h("span", { class: "grow", text: this.c.title }), svg("call"));
    document.body.appendChild(this.mini);
    this.grid.appendChild(h("div", { style: "grid-column:1/-1;text-align:center;color:var(--text-2);padding:40px 0", text: t("connecting") }));
    this.talkLoop = setInterval(function() {
      self.talking();
    }, 160);
  };
  Room.prototype.minimize = function() {
    this.el.classList.remove("on");
    this.mini.classList.remove("hidden");
  };
  Room.prototype.restore = function() {
    this.el.classList.add("on");
    this.mini.classList.add("hidden");
    if (this.audioCtx) this.audioCtx.resume();
  };
  Room.prototype.ticket = function(pass) {
    var self = this;
    var path = this.info.live ? "/v1/rooms/join" : "/v1/rooms/create";
    var body = { channel: this.c.id };
    if (!this.info.live && this.info.title) body.title = this.info.title;
    if (pass) body.pass = pass;
    return PK.api(path, body).then(function(r) {
      if (r.ok) return r.data.ticket;
      if (r.error === "wrong_pass" && !pass) return self.askPass();
      if (r.error === "wrong_pass") {
        PK.note(PK.f("roomPassWrong", r.data.left), true);
        return self.askPass();
      }
      if (r.error === "pass_blocked") {
        PK.note(t("roomPassBlocked"), true);
        return null;
      }
      if (r.error === "room_full") {
        PK.note(t("roomFull"), true);
        return null;
      }
      if (r.error === "room_kicked") {
        PK.note(t("roomKicked"), true);
        return null;
      }
      if (r.error === "no_room") {
        PK.note(t("roomEnded"), true);
        return null;
      }
      PK.note(PK.msg(r.error), true);
      return null;
    });
  };
  Room.prototype.askPass = function() {
    var self = this;
    return new Promise(function(res) {
      var done = false;
      PK.sheet(function(sh, close) {
        sh.appendChild(h("h3", { text: t("roomPass") }));
        var i = h("input", { class: "field", inputmode: "numeric", maxLength: 8, autocomplete: "off", style: "direction:ltr;letter-spacing:4px;text-align:center" });
        sh.appendChild(h("div", { style: "padding:0 20px;display:flex;flex-direction:column;gap:12px" }, i, h("button", { class: "btn wide", text: t("enter"), onclick: function() {
          var v = i.value.replace(/[^1-9]/g, "");
          if (v.length < 4) return;
          done = true;
          close();
          self.ticket(v).then(res);
        } })));
        setTimeout(function() {
          i.focus();
        }, 300);
        return function() {
          if (!done) res(null);
        };
      });
    });
  };
  Room.prototype.connect = function() {
    var self = this;
    return this.ticket().then(function(tk) {
      if (!tk) {
        self.close(false);
        return;
      }
      self.info.live = true;
      var pre = !PK.tok.access || Date.now() > PK.tok.until - 3e4 ? PK.refresh() : Promise.resolve(true);
      return pre.then(function() {
        var u = PK.API.replace(/^http/, "ws") + "/v1/rooms/ws?ch=" + encodeURIComponent(self.c.id) + "&t=" + encodeURIComponent(tk) + "&dev=" + encodeURIComponent(PK.device()) + "&tok=" + encodeURIComponent(PK.tok.access || "");
        var ws = new WebSocket(u);
        self.ws = ws;
        ws.onopen = function() {
          self.tries = 0;
        };
        ws.onmessage = function(e) {
          if (e.data === "pong") return;
          var m;
          try {
            m = JSON.parse(e.data);
          } catch (x) {
            return;
          }
          self.onMsg(m);
        };
        ws.onclose = function(e) {
          if (self.ws !== ws || self.closed) return;
          if (e.code === 4e3 || e.code === 4002 || e.code === 4003) return self.close(false);
          self.resetRtc();
          if (self.tries++ < 6) setTimeout(function() {
            if (!self.closed) self.connect();
          }, Math.min(15e3, 1e3 * Math.pow(2, self.tries)));
          else {
            PK.note(t("net"), true);
            self.close(false);
          }
        };
        clearInterval(self.pingT);
        self.pingT = setInterval(function() {
          if (self.ws && self.ws.readyState === 1) self.ws.send("ping");
        }, 25e3);
      });
    });
  };
  Room.prototype.send = function(m) {
    if (this.ws && this.ws.readyState === 1) this.ws.send(JSON.stringify(m));
  };
  Room.prototype.onMsg = function(m) {
    var self = this;
    switch (m.t) {
      case "snap":
        this.owner = m.owner;
        this.seats = m.seats || [];
        this.hands = m.hands || [];
        this.people = m.people || [];
        this.count = m.count || 0;
        if (m.title) this.titleEl.textContent = m.title;
        if (this.isHost() && !this.ytHost) {
          this.ytHost = true;
          this.yt.destroy();
          this.yt = new YtView(true, function(x) {
            self.send(x);
          });
          document.body.appendChild(this.yt.box);
          document.body.appendChild(this.yt.tab);
          this.ytBtn.classList.remove("hidden");
        }
        this.yt.set(m.yt);
        this.render();
        this.pullLive();
        return;
      case "state":
        this.seats = m.seats || this.seats;
        this.hands = m.hands || [];
        this.count = m.count || this.count;
        this.render();
        this.pullLive();
        return;
      case "people":
        this.count = m.count || this.count;
        (m.del || []).forEach(function(u) {
          self.people = self.people.filter(function(p) {
            return p.uid !== u;
          });
        });
        (m.add || []).forEach(function(p) {
          if (!self.people.some(function(x) {
            return x.uid === p.uid;
          })) self.people.push(p);
        });
        this.renderCount();
        return;
      case "track":
        if (m.uid !== this.me) this.pull([m.uid]);
        return;
      case "pull_offer":
        (m.tracks || []).forEach(function(tr) {
          self.mids[tr.mid] = tr.uid;
          self.pulled[tr.uid] = tr.mid;
        });
        this.queue(function() {
          var pc = self.peer();
          return pc.setRemoteDescription({ type: "offer", sdp: m.sdp }).then(function() {
            return pc.createAnswer();
          }).then(function(a) {
            return pc.setLocalDescription(a);
          }).then(function() {
            self.send({ t: "answer", sdp: pc.localDescription.sdp });
          });
        });
        return;
      case "pull_ok":
        (m.tracks || []).forEach(function(tr) {
          self.mids[tr.mid] = tr.uid;
          self.pulled[tr.uid] = tr.mid;
        });
        return;
      case "pub_ok":
        if (this.pubWait) {
          this.pubWait(m.sdp);
          this.pubWait = null;
        }
        return;
      case "err":
        if (m.op === "pub" && this.pubFail) {
          this.pubFail(m.e);
          this.pubFail = null;
          this.pubWait = null;
        }
        if (m.e === "seats_full") PK.note(t("seatsFull"), true);
        else if (m.e === "muted_by_host") PK.note(t("roomMutedByHost"), true);
        return;
      case "you_speak":
        this.handUp = false;
        PK.note(t("roomYouSpeak"));
        return;
      case "you_down":
      case "you_muted":
        this.stopMic();
        if (m.t === "you_muted") PK.note(t("roomMutedByHost"));
        return;
      case "you_unmuted":
        PK.note(t("roomUnmuted"));
        return;
      case "kicked":
        PK.note(t("roomKicked"), true);
        this.close(false);
        return;
      case "ended":
        PK.note(t("roomEnded"));
        this.close(false);
        return;
      case "check":
        this.send({ t: "alive" });
        return;
      case "react":
        this.float(m.e, m.to);
        return;
      case "say":
        PK.note((m.name || "") + ": " + t("roomP" + m.i));
        return;
      case "note":
        if (m.k === "seat_locked" || m.k === "seat_open") PK.note(t(m.k === "seat_locked" ? "roomSeatLocked" : "roomSeatOpen") + " " + m.n);
        return;
      case "yt":
        this.yt.set(m);
        return;
    }
  };
  Room.prototype.queue = function(fn) {
    var self = this;
    this.chain = this.chain.then(fn).catch(function(e) {
      if (window.PKLog) window.PKLog.caught("room", e);
    });
    return this.chain;
  };
  Room.prototype.peer = function() {
    var self = this;
    if (this.pc) return this.pc;
    var pc = new RTCPeerConnection({ iceServers: [{ urls: "stun:stun.cloudflare.com:3478" }], bundlePolicy: "max-bundle" });
    pc.ontrack = function(e) {
      var mid = e.transceiver && e.transceiver.mid;
      var uid = self.mids[mid] || "m" + mid;
      var stream = new MediaStream([e.track]);
      var a = h("audio", { autoplay: true, playsinline: true });
      a.srcObject = stream;
      a.muted = true;
      self.el.appendChild(a);
      try {
        var src = self.audioCtx.createMediaStreamSource(stream);
        var an = self.audioCtx.createAnalyser();
        an.fftSize = 256;
        src.connect(an);
        an.connect(self.audioCtx.destination);
        self.analysers[mid] = an;
      } catch (x) {
        a.muted = false;
        a.play().catch(function() {
        });
      }
      e.track.onended = function() {
        a.remove();
        delete self.analysers[mid];
      };
    };
    pc.onconnectionstatechange = function() {
      if (pc.connectionState === "failed" && !self.closed) {
        self.resetRtc();
        self.pullLive();
        if (self.micOn) self.startMic();
      }
    };
    this.pc = pc;
    return pc;
  };
  Room.prototype.resetRtc = function() {
    if (this.pc) {
      try {
        this.pc.close();
      } catch (e) {
      }
    }
    this.pc = null;
    this.mids = {};
    this.pulled = {};
    this.analysers = {};
    this.sender = null;
    this.chain = Promise.resolve();
    Array.prototype.forEach.call(this.el.querySelectorAll("audio"), function(a) {
      a.remove();
    });
  };
  Room.prototype.pullLive = function() {
    var me = this.me, pulled = this.pulled;
    var want = this.seats.filter(function(s) {
      return s.uid && s.live && s.uid !== me && !pulled[s.uid];
    }).map(function(s) {
      return s.uid;
    });
    if (want.length) this.pull(want);
  };
  Room.prototype.pull = function(uids) {
    var self = this;
    uids.forEach(function(u) {
      self.pulled[u] = self.pulled[u] || "pending";
    });
    this.peer();
    this.send({ t: "pull", uids });
    clearTimeout(this.pullT);
    this.pullT = setTimeout(function() {
      Object.keys(self.pulled).forEach(function(u) {
        if (self.pulled[u] === "pending") delete self.pulled[u];
      });
    }, 8e3);
  };
  Room.prototype.startMic = function() {
    var self = this;
    if (window.PKMedia) window.PKMedia.stopVoice();
    return navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true, channelCount: 1 } }).then(function(stream) {
      self.local = stream;
      var track = stream.getAudioTracks()[0];
      try {
        var src = self.audioCtx.createMediaStreamSource(stream);
        self.myAn = self.audioCtx.createAnalyser();
        self.myAn.fftSize = 256;
        src.connect(self.myAn);
      } catch (e) {
      }
      return self.queue(function() {
        var pc = self.peer();
        var tr = pc.addTransceiver(track, { direction: "sendonly" });
        self.sender = tr.sender;
        return pc.createOffer().then(function(o) {
          return pc.setLocalDescription(o);
        }).then(function() {
          return new Promise(function(res, rej) {
            self.pubWait = res;
            self.pubFail = rej;
            self.send({ t: "pub", sdp: pc.localDescription.sdp, mid: tr.mid });
            setTimeout(function() {
              if (self.pubWait === res) {
                self.pubWait = null;
                rej("timeout");
              }
            }, 12e3);
          });
        }).then(function(sdp) {
          return pc.setRemoteDescription({ type: "answer", sdp });
        }).then(function() {
          self.micOn = true;
          self.send({ t: "mic", on: true });
          self.render();
        });
      });
    }).catch(function(e) {
      self.stopMic();
      PK.note(e && e.name === "NotAllowedError" ? t("micDenied") : t("generic"), true);
    });
  };
  Room.prototype.stopMic = function() {
    var had = !!this.local;
    if (this.local) this.local.getTracks().forEach(function(tr) {
      tr.stop();
    });
    this.local = null;
    this.myAn = null;
    this.micOn = false;
    if (this.sender && this.pc) {
      try {
        this.pc.removeTrack(this.sender);
      } catch (e) {
      }
    }
    this.sender = null;
    if (had) this.send({ t: "unpub" });
    this.render();
  };
  Room.prototype.toggleMic = function() {
    if (!this.local) return this.startMic();
    var tr = this.local.getAudioTracks()[0];
    this.micOn = !this.micOn;
    tr.enabled = this.micOn;
    this.send({ t: "mic", on: this.micOn });
    this.render();
  };
  Room.prototype.level = function(an) {
    if (!an) return 0;
    var b = new Uint8Array(an.fftSize);
    an.getByteTimeDomainData(b);
    var p = 0;
    for (var i = 0; i < b.length; i++) p = Math.max(p, Math.abs(b[i] - 128));
    return p;
  };
  Room.prototype.talking = function() {
    var self = this;
    if (!this.grid) return;
    Array.prototype.forEach.call(this.grid.querySelectorAll(".ring[data-uid]"), function(r) {
      var uid = r.dataset.uid, lv = 0;
      if (uid === self.me) lv = self.micOn ? self.level(self.myAn) : 0;
      else {
        var mid = self.pulled[uid];
        lv = self.level(self.analysers[mid]);
      }
      r.classList.toggle("talk", lv > 14);
    });
  };
  Room.prototype.renderCount = function() {
    this.countEl.textContent = PK.count(this.count) + " " + t("listeners");
  };
  Room.prototype.render = function() {
    var self = this;
    if (!this.grid) return;
    this.renderCount();
    PK.clear(this.grid);
    this.seats.forEach(function(s, i) {
      var ring = h("div", { class: "ring" });
      if (s.uid) {
        ring.dataset.uid = s.uid;
        var av = PK.avatarFor(s.name || "?", s.photo, "");
        av.style.width = av.style.height = "100%";
        ring.appendChild(av);
        if (!s.mic || s.fm) ring.appendChild(h("span", { class: "seatmute" }, svg("M19 11h-1.7c0 .74-.16 1.43-.43 2.05l1.23 1.23c.56-.98.9-2.09.9-3.28zm-4.02.17c0-.06.02-.11.02-.17V5c0-1.66-1.34-3-3-3S9 3.34 9 5v.18l5.98 5.99zM4.27 3 3 4.27l6.01 6.01V11c0 1.66 1.33 3 2.99 3 .22 0 .44-.03.65-.08l1.66 1.66c-.71.33-1.5.52-2.31.52-2.76 0-5.3-2.1-5.3-5.1H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c.91-.13 1.77-.45 2.54-.9L19.73 21 21 19.73 4.27 3z")));
      } else ring.appendChild(svg(s.lock ? "lock" : "plus"));
      var label = s.uid ? s.uid === self.me ? t("you") : s.name || "" : String(i + 1);
      self.grid.appendChild(h("div", { class: "seat", onclick: function() {
        self.seatTap(s, i);
      } }, ring, h("div", { class: "name", text: (i === 0 && s.uid ? "★ " : "") + label })));
    });
    PK.clear(this.handsEl);
    if (this.isHost() && this.hands.length) {
      this.handsEl.appendChild(h("div", { class: "sec", text: "✋ " + this.hands.length }));
      var card = h("div", { class: "card" });
      this.hands.slice(0, 30).forEach(function(p) {
        card.appendChild(h("div", { class: "item" }, PK.avatarFor(p.name || "?", p.photo, "xs"), h("div", { class: "grow", text: p.name || "" }), h("button", { class: "btn", style: "height:34px;padding:0 14px;font-size:14px", text: t("roomApprove"), onclick: function() {
          self.send({ t: "approve", uid: p.uid });
        } })));
      });
      this.handsEl.appendChild(card);
    }
    this.renderBar();
  };
  Room.prototype.renderBar = function() {
    var self = this;
    PK.clear(this.bar);
    var seat = this.mySeat();
    this.bar.appendChild(h("button", { class: "pill red", onclick: function() {
      self.leaveAsk();
    } }, svg(this.isHost() ? "close" : "logout"), this.isHost() ? t("endRoom") : t("leaveRoom")));
    if (seat) {
      var big = h("button", { class: "big" + (this.micOn ? "" : " off"), "aria-label": "mic", onclick: function() {
        self.toggleMic();
      } }, svg("mic"));
      if (seat.fm) big.disabled = true;
      this.bar.appendChild(big);
    } else {
      this.bar.appendChild(h("button", { class: "big" + (this.handUp ? "" : " off"), "aria-label": t("hand"), onclick: function() {
        self.handUp = !self.handUp;
        self.send({ t: "hand", up: self.handUp });
        PK.note(self.handUp ? t("hand") : t("handDown"));
        self.renderBar();
      } }, svg("hand")));
    }
    this.bar.appendChild(h("button", { class: "pill", "aria-label": t("reaction"), onclick: function() {
      self.reactSheet();
    } }, "😊"));
  };
  Room.prototype.seatTap = function(s, i) {
    var self = this;
    var list = [];
    if (s.uid === this.me && i > 0) list.push({ label: t("roomGoDown"), icon: "logout", fn: function() {
      self.stopMic();
      self.send({ t: "down" });
    } });
    if (this.isHost() && i > 0) {
      if (s.uid && s.uid !== this.me) {
        list.push({ label: s.fm ? t("roomUnmute") : t("roomMute"), icon: "mic", fn: function() {
          self.send({ t: "fmute", uid: s.uid, on: !s.fm });
        } });
        list.push({ label: t("roomDown"), icon: "logout", fn: function() {
          self.send({ t: "down", uid: s.uid });
        } });
        list.push({ label: t("roomKick1"), icon: "del", red: true, fn: function() {
          self.send({ t: "kick", uid: s.uid, h: 1 });
        } });
        list.push({ label: t("roomKick24"), icon: "del", red: true, fn: function() {
          self.send({ t: "kick", uid: s.uid, h: 24 });
        } });
      }
      if (!s.uid || s.lock) list.push({ label: s.lock ? t("roomSeatOpen") : t("roomSeatLocked"), icon: "lock", fn: function() {
        self.send({ t: "lock", n: i, on: !s.lock });
      } });
    }
    if (s.uid && s.uid !== this.me) list.push({ label: "❤️", icon: "eye", fn: function() {
      self.send({ t: "react", to: s.uid, e: "❤️" });
    } });
    if (list.length) PK.actions(s.uid ? s.name : String(i + 1), list);
  };
  Room.prototype.reactSheet = function() {
    var self = this;
    PK.sheet(function(sh, close) {
      var row = h("div", { style: "display:grid;grid-template-columns:repeat(6,1fr);gap:6px;padding:4px 14px 12px" });
      EMO.forEach(function(e) {
        row.appendChild(h("button", { style: "font-size:30px;height:50px", text: e, onclick: function() {
          close();
          self.send({ t: "react", to: "", e });
        } }));
      });
      sh.appendChild(row);
      var card = h("div", { class: "card" });
      [0, 1, 2, 3, 4, 5].forEach(function(i) {
        card.appendChild(h("div", { class: "item", onclick: function() {
          close();
          self.send({ t: "say", i });
        } }, h("div", { class: "grow", text: t("roomP" + i) })));
      });
      sh.appendChild(card);
    });
  };
  Room.prototype.float = function(e, to) {
    var x = 50, y = 60;
    if (to) {
      var r = this.grid.querySelector('.ring[data-uid="' + (window.CSS && CSS.escape ? CSS.escape(to) : to) + '"]');
      if (r) {
        var b = r.getBoundingClientRect();
        x = (b.left + b.width / 2) / window.innerWidth * 100;
        y = (b.top + b.height / 2) / window.innerHeight * 100;
      }
    } else x = 20 + Math.random() * 60;
    var f = h("div", { class: "fx", style: "left:" + x + "%;top:" + y + "%", text: /^x\d{3}$/.test(e) ? "✨" : e });
    this.fx.appendChild(f);
    setTimeout(function() {
      f.remove();
    }, 2200);
  };
  Room.prototype.listeners = function() {
    var self = this;
    PK.sheet(function(sh) {
      sh.appendChild(h("h3", { text: t("listeners") + " · " + PK.count(self.count) }));
      var card = h("div", { class: "card" });
      self.people.slice(0, 100).forEach(function(p) {
        card.appendChild(h("div", { class: "item" }, PK.avatarFor(p.name || "?", p.photo, "xs"), h("div", { class: "grow", text: p.name || "" })));
      });
      if (!self.people.length) card.appendChild(h("div", { class: "item" }, h("div", { class: "grow", style: "color:var(--text-2)", text: t("noRes") })));
      sh.appendChild(card);
    });
  };
  Room.prototype.ytPrompt = function() {
    var self = this;
    PK.sheet(function(sh, close) {
      sh.appendChild(h("h3", { text: "YouTube" }));
      var i = h("input", { class: "field", placeholder: t("ytPaste"), autocapitalize: "off", autocorrect: "off", style: "direction:ltr" });
      var ttl = h("input", { class: "field", placeholder: t("ytTitle"), maxLength: 80 });
      var openYt = h("a", { class: "btn tonal wide", href: "https://m.youtube.com/", target: "_blank", rel: "noopener noreferrer" }, svg("yt"), "youtube.com");
      sh.appendChild(h("div", { style: "padding:0 20px;display:flex;flex-direction:column;gap:12px" }, openYt, i, ttl, h("button", { class: "btn wide", text: t("ytPlay"), onclick: function() {
        var v = ytId(i.value);
        if (!v) return PK.note(t("ytBad"), true);
        close();
        self.send({ t: "yt", act: "play", v, at: 0, title: ttl.value.trim() });
      } })));
      if (navigator.clipboard && navigator.clipboard.readText) navigator.clipboard.readText().then(function(x) {
        if (ytId(x) && !i.value) i.value = x;
      }).catch(function() {
      });
    });
  };
  Room.prototype.leaveAsk = function() {
    var self = this;
    if (this.isHost()) {
      PK.confirm(t("endRoom"), t("roomEndBody"), t("endRoom"), true).then(function(y) {
        if (!y) return;
        self.send({ t: "end" });
        PK.api("/v1/rooms/end", { channel: self.c.id });
        self.close(true);
      });
    } else this.close(true);
  };
  Room.prototype.close = function(bye) {
    if (this.closed) return;
    this.closed = true;
    if (bye) this.send({ t: "leave" });
    this.stopMic();
    clearInterval(this.pingT);
    clearInterval(this.talkLoop);
    try {
      if (this.ws) this.ws.close(1e3);
    } catch (e) {
    }
    this.resetRtc();
    if (this.audioCtx) this.audioCtx.close().catch(function() {
    });
    this.yt.destroy();
    var el = this.el, mini = this.mini;
    el.classList.remove("on");
    mini.remove();
    setTimeout(function() {
      el.remove();
    }, 360);
    if (cur === this) cur = null;
    if (this.onClose) this.onClose();
  };
  function startSheet(c, info, go) {
    PK.sheet(function(sh, close) {
      sh.appendChild(h("h3", { text: t("startRoom") }));
      var title = h("input", { class: "field", placeholder: t("roomTitle"), maxLength: 60 });
      sh.appendChild(h("div", { style: "padding:0 20px;display:flex;flex-direction:column;gap:12px" }, title, h("button", { class: "btn wide", text: t("startRoom"), onclick: function() {
        close();
        info.title = title.value.trim();
        go();
      } })));
    });
  }
  function open(c, info, onClose) {
    if (cur && cur.c.id === c.id) return cur.restore();
    if (cur) cur.close(true);
    info = Object.assign({}, info || {});
    var launch = function() {
      var r = new Room(c, info);
      r.onClose = onClose;
      cur = r;
      r.ui();
      r.connect();
    };
    if (!info.live) {
      if (!info.host) return PK.note(t("roomEnded"));
      return startSheet(c, info, launch);
    }
    launch();
  }
  window.PKRoom = { open, onMic: function() {
    return !!(cur && cur.local);
  }, current: function() {
    return cur;
  }, ytId };
  window.addEventListener("pagehide", function() {
    if (cur) cur.close(true);
  });
})();
