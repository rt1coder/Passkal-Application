"use strict";
(function() {
  var h = PK.h, t = PK.t;
  var VOICE_MAX = 180, BARS = 48, PART = 8 * 1024 * 1024, VIDEO_MAX = 300 * 1024 * 1024, VIDEO_SEC = 1200;
  function pickFile(accept, cb) {
    var i = h("input", { type: "file", accept, style: "position:fixed;left:-999px;top:0;opacity:0" });
    i.addEventListener("change", function() {
      var f = i.files && i.files[0];
      i.remove();
      if (f) cb(f);
    });
    document.body.appendChild(i);
    i.click();
  }
  function toJpeg(file, side, q) {
    var load = window.createImageBitmap ? createImageBitmap(file, { imageOrientation: "from-image" }).catch(function() {
      return createImageBitmap(file);
    }) : Promise.reject();
    return load.catch(function() {
      return new Promise(function(res, rej) {
        var im = new Image();
        im.onload = function() {
          res(im);
        };
        im.onerror = rej;
        im.src = URL.createObjectURL(file);
      });
    }).then(function(img) {
      var w = img.width, hh = img.height, k = Math.min(1, side / Math.max(w, hh));
      var c = document.createElement("canvas");
      c.width = Math.max(1, Math.round(w * k));
      c.height = Math.max(1, Math.round(hh * k));
      c.getContext("2d").drawImage(img, 0, 0, c.width, c.height);
      return new Promise(function(res) {
        c.toBlob(function(b) {
          res({ blob: b, w: c.width, h: c.height, canvas: c });
        }, "image/jpeg", q || 0.86);
      });
    });
  }
  function thumbOf(canvas) {
    var k = 40 / Math.max(canvas.width, canvas.height);
    var c = document.createElement("canvas");
    c.width = Math.max(1, Math.round(canvas.width * k));
    c.height = Math.max(1, Math.round(canvas.height * k));
    c.getContext("2d").drawImage(canvas, 0, 0, c.width, c.height);
    var s = c.toDataURL("image/jpeg", 0.5).split(",")[1] || "";
    return s.length <= 4e3 ? s : "";
  }
  function pickPhoto(cb, side) {
    pickFile("image/*", function(f) {
      toJpeg(f, side || 1600).then(function(r) {
        cb(r.blob, r);
      }, function() {
        PK.note(t("generic"), true);
      });
    });
  }
  function upload(blob, kind, extra) {
    var hd = { "X-Kind": kind, "X-Name": encodeURIComponent(kind === "voice" ? "voice.m4a" : kind + ".jpg") };
    if (extra) Object.keys(extra).forEach(function(k) {
      hd[k] = extra[k];
    });
    return PK.api("/v1/media/upload", blob, { headers: hd });
  }
  function packWave(levels) {
    if (!levels.length) return "";
    var out = new Uint8Array(BARS);
    for (var i = 0; i < BARS; i++) {
      var a = Math.floor(i * levels.length / BARS), b = Math.max(a + 1, Math.floor((i + 1) * levels.length / BARS)), peak = 0;
      for (var k = a; k < Math.min(b, levels.length); k++) peak = Math.max(peak, levels[k]);
      out[i] = Math.max(0, Math.min(31, peak));
    }
    var s = "";
    out.forEach(function(x) {
      s += String.fromCharCode(x);
    });
    return btoa(s);
  }
  function unpackWave(s) {
    if (!s) return Array.from({ length: BARS }, function(_, i) {
      return 6 + i * 7 % 11;
    });
    try {
      return Array.from(atob(s), function(c) {
        return c.charCodeAt(0) & 31;
      });
    } catch (e) {
      return Array.from({ length: BARS }, function() {
        return 8;
      });
    }
  }
  function Recorder() {
    this.levels = [];
    this.chunks = [];
    this.sec = 0;
    this.paused = false;
    this.listeners = [];
  }
  Recorder.prototype.start = function() {
    var self = this;
    if (!window.MediaRecorder) return Promise.reject("unsupported");
    return navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, channelCount: 1 } }).then(function(stream) {
      self.stream = stream;
      var type = MediaRecorder.isTypeSupported("audio/mp4;codecs=mp4a.40.2") ? "audio/mp4;codecs=mp4a.40.2" : MediaRecorder.isTypeSupported("audio/mp4") ? "audio/mp4" : "";
      if (!type) {
        self.stop(true);
        throw "unsupported";
      }
      self.mime = type;
      self.rec = new MediaRecorder(stream, { mimeType: type, audioBitsPerSecond: 48e3 });
      self.rec.ondataavailable = function(e) {
        if (e.data && e.data.size) self.chunks.push(e.data);
      };
      self.rec.start(1e3);
      var Ctx = window.AudioContext || window.webkitAudioContext;
      self.ctx = new Ctx();
      var src = self.ctx.createMediaStreamSource(stream);
      self.an = self.ctx.createAnalyser();
      self.an.fftSize = 512;
      src.connect(self.an);
      var buf = new Uint8Array(self.an.fftSize);
      self.t0 = performance.now();
      self.acc = 0;
      self.timer = setInterval(function() {
        if (self.paused) return;
        self.an.getByteTimeDomainData(buf);
        var peak = 0;
        for (var i = 0; i < buf.length; i++) peak = Math.max(peak, Math.abs(buf[i] - 128));
        var db = 20 * Math.log10(Math.max(1, peak) / 128);
        var lv = Math.max(1, Math.min(31, Math.round((db + 50) / 50 * 31)));
        self.levels.push(lv);
        self.acc += 100;
        self.sec = self.acc / 1e3;
        self.listeners.forEach(function(fn) {
          fn(lv, self.sec);
        });
        if (self.sec >= VOICE_MAX) {
          if (self.onLimit) self.onLimit();
        }
      }, 100);
    });
  };
  Recorder.prototype.pause = function() {
    if (this.rec && this.rec.state === "recording") {
      this.rec.pause();
      this.paused = true;
    }
  };
  Recorder.prototype.resume = function() {
    if (this.rec && this.rec.state === "paused") {
      this.rec.resume();
      this.paused = false;
    }
  };
  Recorder.prototype.stop = function(drop) {
    var self = this;
    clearInterval(this.timer);
    return new Promise(function(res) {
      var finish = function() {
        if (self.stream) self.stream.getTracks().forEach(function(tr) {
          tr.stop();
        });
        if (self.ctx) self.ctx.close().catch(function() {
        });
        if (drop) return res(null);
        var blob = new Blob(self.chunks, { type: "audio/mp4" });
        res({ blob, sec: Math.round(self.sec), wave: packWave(self.levels) });
      };
      if (self.rec && self.rec.state !== "inactive") {
        self.rec.onstop = finish;
        self.rec.stop();
      } else finish();
    });
  };
  var player = { audio: null, id: "", speed: 1, ui: null };
  function playerStop() {
    if (player.audio) {
      player.audio.pause();
      player.audio.src = "";
    }
    if (player.ui) player.ui.idle();
    player.audio = null;
    player.id = "";
    player.ui = null;
  }
  function mediaUrl(id) {
    var k = "vu_" + id, c = PK.S.get(k, null);
    if (c && c.exp * 1e3 > Date.now() + 6e4) return Promise.resolve(c.url);
    return PK.api("/v1/media/url", { id }).then(function(r) {
      if (!r.ok || !r.data) return null;
      PK.S.set(k, { url: r.data.url, exp: r.data.exp });
      return r.data.url;
    });
  }
  function voiceBubble(m) {
    var levels = unpackWave(m.wave), dur = Number(m.dur || 0);
    var bars = h("div", { class: "bars" });
    levels.forEach(function(l) {
      bars.appendChild(h("i", { style: "height:" + Math.max(3, Math.round(l / 31 * 30)) + "px" }));
    });
    var icon = PK.svg("play");
    var btn = h("button", { class: "pb", "aria-label": "play" }, icon);
    var time = h("span", { text: PK.mmss(dur) });
    var speed = h("button", { class: "chip", text: "1x" });
    var meta = h("div", { class: "vm" }, time, speed);
    var el = h("div", { class: "voice" }, btn, h("div", { style: "flex:1;min-width:0" }, bars, meta));
    var ui = { idle: function() {
      icon.firstChild.setAttribute("d", PK.ICON.play);
      paint(0);
      time.textContent = PK.mmss(dur);
    }, tick: function(cur, total) {
      paint(total ? cur / total : 0);
      time.textContent = PK.mmss(cur);
    }, playing: function(p) {
      icon.firstChild.setAttribute("d", p ? PK.ICON.pause : PK.ICON.play);
    } };
    function paint(f) {
      var n = Math.round(f * levels.length);
      Array.prototype.forEach.call(bars.children, function(b, i) {
        b.classList.toggle("on", i < n);
      });
    }
    btn.addEventListener("click", function(e) {
      e.stopPropagation();
      if (player.id === m.id && player.audio) {
        if (player.audio.paused) player.audio.play();
        else player.audio.pause();
        return;
      }
      playerStop();
      icon.firstChild.setAttribute("d", PK.ICON.pause);
      btn.style.opacity = ".6";
      mediaUrl(m.id).then(function(url) {
        btn.style.opacity = "";
        if (!url) {
          ui.idle();
          return PK.note(t("generic"), true);
        }
        var a = new Audio();
        a.preload = "auto";
        a.src = url;
        a.playbackRate = player.speed;
        player.audio = a;
        player.id = m.id;
        player.ui = ui;
        a.ontimeupdate = function() {
          ui.tick(a.currentTime, a.duration || dur);
        };
        a.onplay = function() {
          ui.playing(true);
        };
        a.onpause = function() {
          ui.playing(false);
        };
        a.onended = function() {
          playerStop();
        };
        a.onerror = function() {
          playerStop();
          PK.note(t("generic"), true);
        };
        a.play().catch(function() {
          playerStop();
        });
      });
    });
    speed.addEventListener("click", function(e) {
      e.stopPropagation();
      player.speed = player.speed === 1 ? 1.5 : player.speed === 1.5 ? 2 : 1;
      speed.textContent = player.speed + "x";
      if (player.audio) player.audio.playbackRate = player.speed;
    });
    function seekAt(x) {
      if (player.id !== m.id || !player.audio) return;
      var r = bars.getBoundingClientRect();
      var f = Math.max(0, Math.min(1, (x - r.left) / r.width));
      var total = player.audio.duration || dur;
      player.audio.currentTime = f * total;
      ui.tick(player.audio.currentTime, total);
    }
    bars.addEventListener("touchstart", function(e) {
      e.stopPropagation();
      seekAt(e.touches[0].clientX);
    }, { passive: true });
    bars.addEventListener("touchmove", function(e) {
      e.stopPropagation();
      seekAt(e.touches[0].clientX);
    }, { passive: true });
    bars.addEventListener("click", function(e) {
      e.stopPropagation();
      seekAt(e.clientX);
    });
    speed.textContent = player.speed + "x";
    return el;
  }
  function videoMeta(file) {
    return new Promise(function(res) {
      var v = document.createElement("video");
      v.preload = "metadata";
      v.muted = true;
      v.playsInline = true;
      var url = URL.createObjectURL(file);
      var done = false;
      function out(x) {
        if (done) return;
        done = true;
        res(x);
      }
      v.onloadedmetadata = function() {
        var info = { dur: v.duration, w: v.videoWidth, h: v.videoHeight, thumb: "" };
        v.currentTime = Math.min(1, (v.duration || 1) / 3);
        v.onseeked = function() {
          try {
            var k = 320 / Math.max(v.videoWidth || 1, v.videoHeight || 1);
            var c = document.createElement("canvas");
            c.width = Math.max(1, Math.round(v.videoWidth * k));
            c.height = Math.max(1, Math.round(v.videoHeight * k));
            c.getContext("2d").drawImage(v, 0, 0, c.width, c.height);
            info.thumb = thumbOf(c);
          } catch (e) {
          }
          URL.revokeObjectURL(url);
          out(info);
        };
        setTimeout(function() {
          URL.revokeObjectURL(url);
          out(info);
        }, 4e3);
      };
      v.onerror = function() {
        URL.revokeObjectURL(url);
        out(null);
      };
      v.src = url;
    });
  }
  var queue = [], running = null, listeners = [];
  function emit() {
    listeners.forEach(function(fn) {
      fn();
    });
  }
  function addVideo(job) {
    queue.push(job);
    queue.sort(function(a, b) {
      return a.dur - b.dur;
    });
    emit();
    pump();
  }
  function pump() {
    if (running || !queue.length) return;
    running = queue.shift();
    emit();
    runJob(running).then(function(ok) {
      var j = running;
      running = null;
      if (!ok && j.tries < 4 && !j.cancel) {
        j.tries++;
        setTimeout(function() {
          addVideo(j);
        }, 4e3 * j.tries);
      } else if (!ok && j.onFail) j.onFail(j.err || "generic");
      emit();
      pump();
    });
  }
  function runJob(j) {
    var f = j.file;
    var start = j.id ? Promise.resolve({ ok: true, data: { id: j.id, parts: Math.ceil(f.size / PART) } }) : PK.api("/v1/video/start", { size: f.size, dur: Math.max(1, Math.round(j.dur)), w: j.w || 0, h: j.h || 0 });
    return start.then(function(r) {
      if (!r.ok) {
        j.err = r.error;
        if (r.error === "video_busy") {
          j.tries = Math.max(0, j.tries - 1);
          return false;
        }
        if (r.error === "storage_full" || r.error === "too_big" || r.error === "video_too_long" || r.error === "video_day_limit") j.cancel = true;
        return false;
      }
      j.id = r.data.id;
      j.parts = j.parts || [];
      var total = r.data.parts;
      function next(n) {
        if (j.cancel) return Promise.resolve(false);
        if (n > total) return PK.api("/v1/video/finish", { id: j.id, parts: j.parts }).then(function(x) {
          if (!x.ok) {
            j.err = x.error;
            return false;
          }
          j.progress = 1;
          emit();
          return PK.api("/v1/posts/create", { channel: j.channel, text: j.caption || "", media: { id: j.id, thumb: j.thumb || "" } }).then(function(p) {
            if (!p.ok) {
              j.err = p.error;
              j.cancel = true;
              return false;
            }
            if (j.onPosted) j.onPosted(p.data.post);
            return true;
          });
        });
        if (j.parts.some(function(p) {
          return p.n === n;
        })) return next(n + 1);
        var blob = f.slice((n - 1) * PART, Math.min(f.size, n * PART));
        return sendPart(j, n, blob, total).then(function(x) {
          if (!x) return false;
          j.parts.push({ n, etag: x.etag });
          return next(n + 1);
        });
      }
      return next(1);
    });
  }
  function sendPart(j, n, blob, total) {
    return new Promise(function(res) {
      var go = function(attempt) {
        var pre = !PK.tok.access || Date.now() > PK.tok.until - 3e4 ? PK.refresh() : Promise.resolve(true);
        pre.then(function() {
          var x = new XMLHttpRequest();
          x.open("POST", PK.API + "/v1/video/part");
          x.setRequestHeader("Authorization", "Bearer " + PK.tok.access);
          x.setRequestHeader("X-Device", PK.device());
          x.setRequestHeader("X-Request-Id", PK.uuid());
          x.setRequestHeader("X-Id", j.id);
          x.setRequestHeader("X-Part", String(n));
          x.upload.onprogress = function(e) {
            j.progress = ((n - 1) * PART + e.loaded) / j.file.size;
            j.sent = (n - 1) * PART + e.loaded;
            emit();
          };
          x.onload = function() {
            var d = null;
            try {
              d = JSON.parse(x.responseText);
            } catch (e) {
            }
            if (x.status === 200 && d && d.etag) return res(d);
            if (x.status === 401 && attempt < 2) {
              PK.tok.access = null;
              return go(attempt + 1);
            }
            j.err = d && d.error || "generic";
            if (x.status >= 500 && attempt < 3) return setTimeout(function() {
              go(attempt + 1);
            }, 2e3 * (attempt + 1));
            res(null);
          };
          x.onerror = function() {
            if (attempt < 6) return setTimeout(function() {
              go(attempt + 1);
            }, Math.min(3e4, 2e3 * Math.pow(2, attempt)));
            j.err = "network";
            res(null);
          };
          x.send(blob);
        });
      };
      go(0);
    });
  }
  function pickVideo(channel, hooks) {
    pickFile("video/mp4,video/quicktime,video/*", function(f) {
      if (f.size > VIDEO_MAX) return PK.note(t("videoBig"), true);
      PK.note(t("waiting"));
      videoMeta(f).then(function(m) {
        if (!m || !isFinite(m.dur)) return PK.note(t("generic"), true);
        if (m.dur > VIDEO_SEC) return PK.note(t("videoLong"), true);
        captionSheet(m, function(caption) {
          addVideo({ file: f, dur: m.dur, w: m.w, h: m.h, thumb: m.thumb, channel, caption, tries: 0, progress: 0, sent: 0, key: PK.uuid(), onPosted: hooks.onPosted, onFail: hooks.onFail });
        });
      });
    });
  }
  function captionSheet(m, done) {
    PK.sheet(function(sh, close) {
      sh.appendChild(h("h3", { text: t("video") + " · " + PK.mmss(m.dur) }));
      var cap = h("textarea", { class: "field", maxLength: 600, placeholder: t("message"), style: "min-height:70px" });
      sh.appendChild(h("div", { style: "padding:0 20px;display:flex;flex-direction:column;gap:12px" }, cap, h("button", { class: "btn wide", text: t("send"), onclick: function() {
        close();
        done(cap.value.trim());
      } })));
    });
  }
  function videoJobs() {
    return (running ? [running] : []).concat(queue);
  }
  function cancelVideo(key) {
    queue = queue.filter(function(j) {
      return j.key !== key;
    });
    if (running && running.key === key) {
      running.cancel = true;
      if (running.id) PK.api("/v1/video/abort", { id: running.id });
    }
    emit();
  }
  function videoFrame(m, onOpen) {
    var tag = h("span", { class: "tag", text: PK.mmss(m.dur || 0) });
    var v = h("div", { class: "vid", onclick: function(e) {
      e.stopPropagation();
      onOpen();
    } });
    if (m.w && m.h) v.style.aspectRatio = Math.max(0.56, Math.min(1.9, m.w / m.h)).toFixed(3);
    if (m.thumb) v.appendChild(h("img", { src: "data:image/jpeg;base64," + m.thumb, alt: "" }));
    v.appendChild(h("div", { class: "play" }, PK.svg("play")));
    v.appendChild(tag);
    return v;
  }
  function openVideo(m, caption, canDelete, onDelete) {
    playerStop();
    var video = h("video", { playsinline: true, "webkit-playsinline": true, preload: "auto", autoplay: true });
    video.playsInline = true;
    var buffered = h("i", { style: "position:absolute;left:0;top:0;bottom:0;background:rgba(255,255,255,.55);width:0" });
    var played = h("i", { style: "position:absolute;left:0;top:0;bottom:0;background:var(--primary);width:0" });
    var knob = h("b", { style: "position:absolute;top:50%;width:14px;height:14px;margin:-7px 0 0 -7px;border-radius:50%;background:#fff;left:0" });
    var line = h("div", { style: "position:relative;height:4px;background:rgba(255,255,255,.25);border-radius:2px;direction:ltr" }, buffered, played, knob);
    var seek = h("div", { style: "padding:14px 0;touch-action:none" }, line);
    var cur = h("span", { text: "0:00" }), tot = h("span", { text: PK.mmss(m.dur || 0) });
    var playIcon = PK.svg("pause");
    var playBtn = h("button", { class: "ib", style: "color:#fff;width:56px;height:56px" }, playIcon);
    var back10 = h("button", { class: "ib", style: "color:#fff;font-weight:700", text: "-10" });
    var fwd10 = h("button", { class: "ib", style: "color:#fff;font-weight:700", text: "+10" });
    var ctr = h("div", { style: "position:absolute;left:0;right:0;bottom:0;padding:0 18px calc(var(--bottom) + 14px);background:linear-gradient(transparent,rgba(0,0,0,.7));color:#fff" }, seek, h("div", { style: "display:flex;justify-content:space-between;font-size:12.5px;direction:ltr" }, cur, tot), h("div", { style: "display:flex;justify-content:center;gap:26px;align-items:center;direction:ltr" }, back10, playBtn, fwd10), caption ? h("div", { style: "margin-top:8px;max-height:30vh;overflow:auto;white-space:pre-wrap", dir: "auto", text: caption }) : null);
    var top = h("div", { class: "top" }, h("button", { class: "ib", onclick: function() {
      close();
    } }, PK.svg("close")), h("div", { style: "flex:1" }), h("button", { class: "ib", onclick: function() {
      save();
    } }, PK.svg("M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z")), h("button", { class: "ib", onclick: function() {
      var list = [{ label: t("copyLink"), icon: "share", fn: save }];
      if (canDelete) list.push({ label: t("del"), icon: "del", red: true, fn: function() {
        close();
        onDelete();
      } });
      PK.actions("", list);
    } }, PK.svg("more")));
    var box = h("div", { class: "player" }, video, top, ctr);
    var hideT = 0;
    function showCtl() {
      top.style.opacity = ctr.style.opacity = "1";
      clearTimeout(hideT);
      hideT = setTimeout(function() {
        if (!video.paused) top.style.opacity = ctr.style.opacity = "0";
      }, 3200);
    }
    top.style.transition = ctr.style.transition = "opacity .25s";
    video.addEventListener("click", showCtl);
    function paint() {
      var d = video.duration || m.dur || 1;
      var f = video.currentTime / d;
      played.style.width = knob.style.left = f * 100 + "%";
      cur.textContent = PK.mmss(video.currentTime);
      tot.textContent = PK.mmss(d);
      var b = 0;
      for (var i = 0; i < video.buffered.length; i++) if (video.buffered.start(i) <= video.currentTime + 0.5) b = Math.max(b, video.buffered.end(i));
      buffered.style.width = b / d * 100 + "%";
    }
    video.addEventListener("timeupdate", paint);
    video.addEventListener("progress", paint);
    video.addEventListener("play", function() {
      playIcon.firstChild.setAttribute("d", PK.ICON.pause);
      showCtl();
    });
    video.addEventListener("pause", function() {
      playIcon.firstChild.setAttribute("d", PK.ICON.play);
      showCtl();
    });
    playBtn.addEventListener("click", function() {
      if (video.paused) video.play();
      else video.pause();
    });
    back10.addEventListener("click", function() {
      video.currentTime = Math.max(0, video.currentTime - 10);
      showCtl();
    });
    fwd10.addEventListener("click", function() {
      video.currentTime = Math.min(video.duration || 0, video.currentTime + 10);
      showCtl();
    });
    function seekTo(x) {
      var r = line.getBoundingClientRect();
      var f = Math.max(0, Math.min(1, (x - r.left) / r.width));
      video.currentTime = f * (video.duration || m.dur || 0);
      paint();
      showCtl();
    }
    seek.addEventListener("touchstart", function(e) {
      seekTo(e.touches[0].clientX);
    }, { passive: true });
    seek.addEventListener("touchmove", function(e) {
      seekTo(e.touches[0].clientX);
    }, { passive: true });
    seek.addEventListener("click", function(e) {
      seekTo(e.clientX);
    });
    var url = "";
    function save() {
      if (!url) return;
      fetch(url).then(function(r) {
        return r.blob();
      }).then(function(b) {
        var file = new File([b], "passkal-video.mp4", { type: "video/mp4" });
        if (navigator.canShare && navigator.canShare({ files: [file] })) return navigator.share({ files: [file] }).catch(function() {
        });
        var a = h("a", { href: URL.createObjectURL(b), download: "passkal-video.mp4" });
        document.body.appendChild(a);
        a.click();
        a.remove();
      }).catch(function() {
        PK.note(t("net"), true);
      });
    }
    function close() {
      video.pause();
      video.removeAttribute("src");
      video.load();
      box.remove();
      clearTimeout(hideT);
    }
    document.body.appendChild(box);
    mediaUrl(m.id).then(function(u) {
      if (!u) {
        close();
        return PK.note(t("generic"), true);
      }
      url = u;
      video.src = u;
      video.play().catch(function() {
        playIcon.firstChild.setAttribute("d", PK.ICON.play);
      });
    });
    showCtl();
  }
  function openPhoto(src) {
    var img = h("img", { src, style: "max-width:100%;max-height:100%;object-fit:contain;margin:auto;touch-action:pinch-zoom" });
    var box = h("div", { class: "player", style: "display:grid;place-items:center", onclick: function() {
      box.remove();
    } }, img);
    document.body.appendChild(box);
  }
  window.PKMedia = { pickPhoto, upload, thumbOf, toJpeg, Recorder, voiceBubble, stopVoice: playerStop, pickVideo, videoJobs, cancelVideo, onVideos: function(fn) {
    listeners.push(fn);
    return function() {
      listeners = listeners.filter(function(x) {
        return x !== fn;
      });
    };
  }, videoFrame, openVideo, openPhoto, unpackWave, VOICE_MAX };
})();
