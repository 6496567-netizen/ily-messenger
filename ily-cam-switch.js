(function () {
  'use strict';
  if (window.__ILY_CAM_SWITCH__) { return; }
  window.__ILY_CAM_SWITCH__ = true;

  var NL = String.fromCharCode(10);
  var VERSION = '1.0.0';
  var streams = [];
  var pcs = [];
  var busy = false;
  var btn = null;
  var toastEl = null;
  var toastTimer = 0;
  var devCache = null;
  var devCacheAt = 0;
  var facingNow = '';

  function has(s, n) { return String(s).indexOf(n) >= 0; }
  function lower(v) { return String(v == null ? '' : v).toLowerCase(); }
  function noop() {}

  /* ---------- реестр локальных потоков и соединений ---------- */
  function isScreenTrack(t) {
    try {
      var s = t.getSettings ? t.getSettings() : {};
      if (s.displaySurface || s.logicalSurface) { return true; }
      return has(lower(t.label), 'screen') || has(lower(t.label), 'window') || has(lower(t.label), 'tab') || has(lower(t.label), 'экран');
    } catch (e) { return false; }
  }
  function guessFacing(label) {
    var l = lower(label);
    if (has(l, 'front') || has(l, 'user') || has(l, 'face') || has(l, 'фронт') || has(l, 'передн')) { return 'user'; }
    if (has(l, 'back') || has(l, 'rear') || has(l, 'environment') || has(l, 'основн') || has(l, 'задн')) { return 'environment'; }
    return '';
  }
  function readFacing(t) {
    try { var s = t.getSettings(); if (s.facingMode) { return s.facingMode; } } catch (e) {}
    return guessFacing(t.label);
  }
  function registerStream(stream, constraints) {
    if (!stream || stream.__ilyCamReg) { return null; }
    stream.__ilyCamReg = true;
    var vt = stream.getVideoTracks()[0] || null;
    var rec = {
      stream: stream,
      video: vt,
      audio: stream.getAudioTracks(),
      constraints: constraints || {},
      screen: vt ? isScreenTrack(vt) : false,
      facing: vt ? readFacing(vt) : ''
    };
    streams.push(rec);
    if (vt) { vt.addEventListener('ended', function () { prune(); }); }
    return rec;
  }
  function liveRec() {
    for (var i = streams.length - 1; i >= 0; i--) {
      var r = streams[i];
      if (r.video && r.video.readyState === 'live' && !r.screen) { return r; }
    }
    return null;
  }
  function prune() {
    streams = streams.filter(function (r) {
      return r.stream.getTracks().some(function (t) { return t.readyState === 'live'; });
    });
    pcs = pcs.filter(function (p) { return p.connectionState !== 'closed'; });
  }
  function stopStream(s) {
    if (!s) { return; }
    s.getTracks().forEach(function (t) { try { t.stop(); } catch (e) {} });
  }
  function videoInputs() {
    if (devCache && (Date.now() - devCacheAt) < 4000) { return Promise.resolve(devCache); }
    if (!navigator.mediaDevices || !navigator.mediaDevices.enumerateDevices) { return Promise.resolve([]); }
    return navigator.mediaDevices.enumerateDevices().then(function (list) {
      devCache = list.filter(function (d) { return d.kind === 'videoinput'; });
      devCacheAt = Date.now();
      return devCache;
    }).catch(function () { return []; });
  }
  function collectVideoSenders(pc) {
    var out = [];
    try {
      pc.getSenders().forEach(function (s) {
        if (s.track && s.track.kind === 'video' && out.indexOf(s) < 0) { out.push(s); }
      });
      pc.getTransceivers().forEach(function (t) {
        if (!t.sender || out.indexOf(t.sender) >= 0) { return; }
        var rv = t.receiver && t.receiver.track;
        if ((rv && rv.kind === 'video') || (t.sender.track && t.sender.track.kind === 'video')) { out.push(t.sender); }
      });
    } catch (e) {}
    return out;
  }
  function isLocalPreview(v, rec, oldTrack) {
    var so = v.srcObject;
    if (!so || typeof so.getVideoTracks !== 'function') { return false; }
    if (so.__ilyCamReg) { return true; }
    var vt = so.getVideoTracks()[0];
    return !!oldTrack && vt === oldTrack;
  }
  function applyPreviews(rec, oldTrack) {
    var vids = document.querySelectorAll('video');
    for (var i = 0; i < vids.length; i++) {
      var v = vids[i];
      if (!isLocalPreview(v, rec, oldTrack)) { continue; }
      v.__ilyCamLocal = true;
      if (v.srcObject !== rec.stream) {
        v.srcObject = rec.stream;
        try { var p = v.play(); if (p && p.catch) { p.catch(noop); } } catch (e) {}
      }
      v.style.transform = (rec.facing === 'environment') ? 'none' : 'scaleX(-1)';
      if (!v.__ilyCamDbl) {
        v.__ilyCamDbl = true;
        v.addEventListener('dblclick', function () { switchCamera(); });
      }
    }
  }
  function repairPreviews() {
    var rec = liveRec();
    if (!rec) { return; }
    var vids = document.querySelectorAll('video');
    for (var i = 0; i < vids.length; i++) {
      var v = vids[i];
      var so = v.srcObject;
      if (!so || !so.__ilyCamReg || typeof so.getVideoTracks !== 'function') { continue; }
      var vt = so.getVideoTracks()[0];
      if (!vt || vt.readyState === 'ended') {
        v.srcObject = rec.stream;
        try { var p = v.play(); if (p && p.catch) { p.catch(noop); } } catch (e) {}
      }
      if (v.__ilyCamLocal) { v.style.transform = (rec.facing === 'environment') ? 'none' : 'scaleX(-1)'; }
    }
  }

  /* ---------- интерфейс в палитре клуба ---------- */
  function injectCss() {
    if (document.getElementById('ily-cam-switch-css')) { return; }
    var css = [
      '.ilycs-btn{position:relative;display:inline-flex;align-items:center;justify-content:center;width:52px;height:52px;flex:0 0 auto;border-radius:50%;border:1.5px solid rgba(212,175,55,.85);background:radial-gradient(120% 120% at 30% 20%, #241b3a 0%, #171226 55%, #0b0716 100%);color:#D4AF37;cursor:pointer;box-shadow:0 6px 18px rgba(0,0,0,.5);transition:transform .16s ease, box-shadow .25s ease;-webkit-tap-highlight-color:transparent;padding:0;}',
      '.ilycs-btn:active{transform:scale(.9);box-shadow:0 2px 10px rgba(0,0,0,.5),0 0 0 6px rgba(212,175,55,.18);}',
      '.ilycs-btn:focus-visible{outline:2px solid #4CC3FF;outline-offset:2px;}',
      '.ilycs-btn svg{width:24px;height:24px;display:block;transition:transform .35s cubic-bezier(.2,.8,.2,1), opacity .2s ease;}',
      '.ilycs-btn.ilycs-flip svg{transform:rotate(180deg);}',
      '.ilycs-btn.is-switching svg{opacity:0;}',
      '.ilycs-ring{position:absolute;inset:6px;border-radius:50%;border:2px solid rgba(212,175,55,.25);border-top-color:#D4AF37;opacity:0;pointer-events:none;}',
      '.ilycs-btn.is-switching .ilycs-ring{opacity:1;animation:ilycs-rot .8s linear infinite;}',
      '.ilycs-float{position:fixed;right:16px;bottom:calc(110px + env(safe-area-inset-bottom,0px));z-index:2147483000;margin:0;}',
      '.ilycs-toast{position:fixed;left:50%;top:calc(14px + env(safe-area-inset-top,0px));transform:translateX(-50%) translateY(-10px);background:rgba(11,7,22,.92);border:1px solid rgba(212,175,55,.5);color:#F5E9C8;padding:9px 16px;border-radius:999px;font:600 13px/1.2 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;letter-spacing:.02em;z-index:2147483001;opacity:0;pointer-events:none;transition:opacity .22s ease, transform .22s ease;box-shadow:0 8px 24px rgba(0,0,0,.5);backdrop-filter:blur(6px);max-width:86vw;text-align:center;}',
      '.ilycs-toast.show{opacity:1;transform:translateX(-50%) translateY(0);}',
      '.ilycs-toast.err{border-color:rgba(255,77,109,.65);color:#FFD7DE;}',
      '.ilycs-toast.ok{border-color:rgba(53,208,127,.6);color:#D9F7E7;}',
      '@keyframes ilycs-rot{to{transform:rotate(360deg);}}'
    ].join(NL);
    var st = document.createElement('style');
    st.id = 'ily-cam-switch-css';
    st.textContent = css;
    (document.head || document.documentElement).appendChild(st);
  }
  function toast(msg, kind) {
    if (!toastEl) {
      toastEl = document.createElement('div');
      toastEl.className = 'ilycs-toast';
      toastEl.setAttribute('role', 'status');
      toastEl.setAttribute('aria-live', 'polite');
      document.body.appendChild(toastEl);
    }
    toastEl.textContent = msg;
    toastEl.className = 'ilycs-toast show' + (kind ? ' ' + kind : '');
    if (toastTimer) { clearTimeout(toastTimer); }
    toastTimer = setTimeout(function () { toastEl.className = 'ilycs-toast'; }, 2100);
  }
  function parseRgb(s) {
    if (!has(s, 'rgb')) { return null; }
    var inner = s.substring(s.indexOf('(') + 1, s.indexOf(')'));
    var parts = inner.split(',');
    return {
      r: parseFloat(parts[0]) || 0,
      g: parseFloat(parts[1]) || 0,
      b: parseFloat(parts[2]) || 0,
      a: parts.length > 3 ? (parseFloat(parts[3]) || 0) : 1
    };
  }
  function findHangup() {
    var nodes = document.querySelectorAll('button,[role="button"]');
    var best = null;
    var bestScore = 0;
    for (var i = 0; i < nodes.length; i++) {
      var b = nodes[i];
      if (b === btn || (btn && (b.contains(btn) || btn.contains(b)))) { continue; }
      var r = b.getBoundingClientRect();
      if (r.width < 30 || r.width > 120 || r.height < 30 || r.height > 120) { continue; }
      if (r.top < window.innerHeight * 0.5) { continue; }
      var cs = getComputedStyle(b);
      if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) < 0.2) { continue; }
      var hints = lower(b.id + ' ' + b.className + ' ' + (b.getAttribute('aria-label') || '') + ' ' + (b.title || ''));
      var score = 0;
      var c = parseRgb(cs.backgroundColor);
      if (c && c.a > 0.5 && c.r > 120 && c.r > c.g * 1.5 && c.r > c.b * 1.3) { score += 3; }
      if (has(hints, 'hang') || has(hints, 'end') || has(hints, 'decline') || has(hints, 'bye') || has(hints, 'drop') || has(hints, 'finish') || has(hints, 'заверш') || has(hints, 'трубк') || has(hints, 'полож')) { score += 2; }
      if (r.bottom > window.innerHeight - 150) { score += 1; }
      if (score >= 3 && score > bestScore) { bestScore = score; best = b; }
    }
    return best;
  }
  function makeBtn() {
    btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'ilycs-btn';
    btn.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'
      + '<path d="M4 8.5h3l1.6-2.3h6.8L17 8.5h3v10H4z"/>'
      + '<path d="M10.1 12.1a2.5 2.5 0 0 1 4.2-.7"/>'
      + '<path d="M14.5 10.2v1.5h-1.5"/>'
      + '<path d="M13.9 13.9a2.5 2.5 0 0 1-4.2.7"/>'
      + '<path d="M9.5 15.8v-1.5h1.5"/>'
      + '</svg><i class="ilycs-ring"></i>';
    btn.addEventListener('click', function () { switchCamera(); });
    placeBtn();
  }
  function placeBtn() {
    var hang = findHangup();
    if (hang && hang.parentNode) {
      hang.parentNode.insertBefore(btn, hang.nextSibling);
      btn.classList.remove('ilycs-float');
      btn.style.width = hang.offsetWidth + 'px';
      btn.style.height = hang.offsetHeight + 'px';
      btn.style.marginLeft = '10px';
    } else {
      btn.classList.add('ilycs-float');
      btn.style.width = '';
      btn.style.height = '';
      btn.style.marginLeft = '';
      document.body.appendChild(btn);
    }
  }
  function syncBtn() {
    var rec = liveRec();
    if (!rec) {
      if (btn) { btn.remove(); btn = null; }
      return;
    }
    if (!btn) { makeBtn(); }
    if (!document.contains(btn)) { placeBtn(); }
    else if (btn.classList.contains('ilycs-float') && findHangup()) { placeBtn(); }
    var name = (rec.facing === 'environment') ? 'задняя' : 'фронтальная';
    btn.title = 'Переключить камеру (сейчас: ' + name + ')';
    btn.setAttribute('aria-label', btn.title);
    btn.classList.toggle('ilycs-flip', rec.facing === 'environment');
  }
  function setSwitching(on) {
    if (btn) { btn.classList.toggle('is-switching', !!on); btn.disabled = !!on; }
  }
  function errText(e) {
    var n = e && e.name ? e.name : '';
    if (n === 'NotAllowedError' || n === 'SecurityError') { return 'доступ к камере запрещён'; }
    if (n === 'NotFoundError' || n === 'OverconstrainedError') { return 'камера не найдена'; }
    if (n === 'NotReadableError' || n === 'AbortError') { return 'камера занята другим приложением'; }
    return (e && e.message) ? e.message : 'неизвестная ошибка';
  }

  /* ---------- переключение камеры без разрыва звонка ---------- */
  async function switchCamera() {
    if (busy) { return; }
    var rec = liveRec();
    if (!rec) { toast('Сейчас нет активного видео', 'err'); return; }
    busy = true;
    setSwitching(true);
    var old = rec.video;
    var st = {};
    try { st = old.getSettings(); } catch (e) {}
    var cur = st.facingMode || rec.facing || 'user';
    var devs = await videoInputs();
    var constraints;
    var target = '';
    if (!st.facingMode && devs.length > 1) {
      var idx = 0;
      for (var i = 0; i < devs.length; i++) { if (devs[i].deviceId === st.deviceId) { idx = i; } }
      var nxt = devs[(idx + 1) % devs.length];
      constraints = { audio: false, video: { deviceId: { exact: nxt.deviceId }, width: { ideal: 1280 }, height: { ideal: 720 } } };
    } else {
      target = (cur === 'user') ? 'environment' : 'user';
      constraints = { audio: false, video: { facingMode: { ideal: target }, width: { ideal: 1280 }, height: { ideal: 720 }, frameRate: { ideal: 30 } } };
    }
    var ns = null;
    try { ns = await navigator.mediaDevices.getUserMedia(constraints); }
    catch (e) { busy = false; setSwitching(false); toast('Камера недоступна: ' + errText(e), 'err'); return; }
    var nt = ns.getVideoTracks()[0];
    if (!nt) { stopStream(ns); busy = false; setSwitching(false); toast('Не удалось получить видео', 'err'); return; }
    var got = readFacing(nt) || target || cur;
    if (target && got === cur) { stopStream(ns); busy = false; setSwitching(false); toast('Вторая камера не найдена', 'err'); return; }
    var replaced = 0;
    var list = pcs.slice();
    for (var p = 0; p < list.length; p++) {
      var pc = list[p];
      if (pc.connectionState === 'closed') { continue; }
      var ss = collectVideoSenders(pc);
      for (var s = 0; s < ss.length; s++) {
        try { await ss[s].replaceTrack(nt); replaced++; } catch (e) {}
      }
    }
    var audio = rec.audio.filter(function (t) { return t.readyState === 'live'; });
    var merged = new MediaStream([nt].concat(audio));
    merged.__ilyCamReg = true;
    rec.stream = merged;
    rec.video = nt;
    rec.facing = got;
    rec.audio = audio;
    streams = streams.filter(function (r) { return r.stream !== ns; });
    applyPreviews(rec, old);
    facingNow = got;
    setTimeout(function () { try { old.stop(); } catch (e) {} }, 1200);
    setSwitching(false);
    busy = false;
    syncBtn();
    toast(got === 'environment' ? 'Задняя камера включена' : 'Фронтальная камера включена', 'ok');
    try {
      document.dispatchEvent(new CustomEvent('ily-cam-switch', { detail: { facing: got, senders: replaced } }));
    } catch (e) {}
  }

  /* ---------- перехват WebRTC API ---------- */
  var md = navigator.mediaDevices;
  if (md && md.getUserMedia && !md.__ilyCamGum) {
    var origGum = md.getUserMedia.bind(md);
    md.getUserMedia = function (c) {
      return origGum(c).then(function (s) {
        try { registerStream(s, c); } catch (e) {}
        return s;
      });
    };
    md.__ilyCamGum = true;
  }
  var OrigPC = window.RTCPeerConnection;
  if (OrigPC && !OrigPC.__ilyCamPc) {
    var Wrapped = function (a, b) {
      var pc = new OrigPC(a, b);
      pcs.push(pc);
      try { pc.addEventListener('connectionstatechange', function () { prune(); }); } catch (e) {}
      return pc;
    };
    Wrapped.prototype = OrigPC.prototype;
    try { Object.setPrototypeOf(Wrapped, OrigPC); } catch (e) {}
    Wrapped.__ilyCamPc = true;
    window.RTCPeerConnection = Wrapped;
    if (window.webkitRTCPeerConnection) { window.webkitRTCPeerConnection = Wrapped; }
    var oAdd = OrigPC.prototype.addTrack;
    if (oAdd) {
      OrigPC.prototype.addTrack = function () {
        if (pcs.indexOf(this) < 0) { pcs.push(this); }
        return oAdd.apply(this, arguments);
      };
    }
    var oTrans = OrigPC.prototype.addTransceiver;
    if (oTrans) {
      OrigPC.prototype.addTransceiver = function () {
        if (pcs.indexOf(this) < 0) { pcs.push(this); }
        return oTrans.apply(this, arguments);
      };
    }
  }
  var SenderProto = window.RTCRtpSender && window.RTCRtpSender.prototype;
  if (SenderProto && SenderProto.replaceTrack && !SenderProto.__ilyCamRt) {
    var oRep = SenderProto.replaceTrack;
    SenderProto.replaceTrack = function (t) {
      if (t && t.kind === 'video' && t.readyState === 'ended') {
        var r = liveRec();
        if (r) { t = r.video; }
      }
      return oRep.call(this, t);
    };
    SenderProto.__ilyCamRt = true;
  }

  /* ---------- жизненный цикл ---------- */
  injectCss();
  setInterval(function () {
    prune();
    syncBtn();
    repairPreviews();
  }, 600);
  syncBtn();

  window.ILYCamSwitch = {
    version: VERSION,
    switchCamera: switchCamera,
    facing: function () { var r = liveRec(); return r ? r.facing : facingNow; },
    available: function () { return !!liveRec(); }
  };
})();
