/* Native background audio bridge (experimental).
   When the Android plugin is present and the notification permission is granted,
   audio is played by a foreground service so it keeps playing after the app is
   backgrounded or the task is removed. Otherwise everything falls back to the
   normal web player. */
(function () {
  var CAP = window.Capacitor && window.Capacitor.Plugins;
  var AP = CAP && CAP.AudioPlayer;
  var LN = CAP && CAP.LocalNotifications;
  var NA = { ready: !!AP, granted: false, active: false };

  NA.canUse = function (it) {
    return !!(AP && NA.granted && it && /^https?:/i.test(it.url || ''));
  };

  NA.askPermission = async function () {
    if (!AP) return false;
    try {
      if (!LN) { NA.granted = true; return true; }
      var st = await LN.checkPermissions();
      if (st.display !== 'granted') st = await LN.requestPermissions();
      NA.granted = st.display === 'granted';
    } catch (e) {
      NA.granted = false;
    }
    return NA.granted;
  };

  NA.start = function (url, title, sub, onFail, fallback, next) {
    try {
      if (!AP) return false;
      NA.active = true;
      AP.start({ url: url, title: title || '', sub: sub || '', fallback: fallback || '',
        nextUrl: (next && next.url) || '', nextTitle: (next && next.title) || '',
        nextSub: (next && next.sub) || '', nextFallback: (next && next.fallback) || ''
      }).catch(function () {
        NA.active = false;
        if (onFail) { try { onFail(); } catch (e) {} }
      });
      return true;
    } catch (e) {
      NA.active = false;
      return false;
    }
  };

  NA.watch = function (onPlaying, onBuffering) {
    NA.stopWatch();
    var ticks = 0;
    NA._w = setInterval(async function () {
      try {
        var st = await AP.position();
        ticks++;
        if (st && st.playing) {
          NA.stopWatch();
          if (onPlaying) onPlaying(st.ms || 0);
        } else if (ticks >= 3 && onBuffering) {
          onBuffering();
        }
      } catch (e) {
        NA.stopWatch();
      }
    }, 2000);
  };
  NA.stopWatch = function () {
    if (NA._w) { clearInterval(NA._w); NA._w = null; }
  };

  NA.pos = async function () {
    try {
      if (!AP) return null;
      return await AP.position();
    } catch (e) {
      return null;
    }
  };

  NA.setNext = function (next) {
    try {
      if (!AP || !AP.setNext) return;
      AP.setNext({ nextUrl: (next && next.url) || '', nextTitle: (next && next.title) || '',
        nextSub: (next && next.sub) || '', nextFallback: (next && next.fallback) || '' });
    } catch (e) {}
  };
  NA.onAdvanced = function (cb) {
    try { if (AP && AP.addListener) AP.addListener('advanced', function () { if (cb) cb(); }); } catch (e) {}
  };
  NA.onEnded = function (cb) {
    try { if (AP && AP.addListener) AP.addListener('ended', function () { if (cb) cb(); }); } catch (e) {}
  };
  NA.onNext = function (cb) {
    try { if (AP && AP.addListener) AP.addListener('next', function () { if (cb) cb(); }); } catch (e) {}
  };
  NA.onError = function (cb) {
    try { if (AP && AP.addListener) AP.addListener('error', function (e) { if (cb) cb(e && e.message); }); } catch (e) {}
  };

  NA.diag = async function () {
    try {
      if (!AP || !AP.diag) return null;
      return await AP.diag();
    } catch (e) {
      return null;
    }
  };

  NA.onLocalBad = function (cb) {
    try { if (AP && AP.addListener) AP.addListener('localBad', function (e) { if (cb) cb(e && e.url); }); } catch (e) {}
  };

  NA.onPrev = function (cb) {
    try { if (AP && AP.addListener) AP.addListener('prev', function () { if (cb) cb(); }); } catch (e) {}
  };

  NA.seek = async function (ms) {
    try {
      if (!AP || !AP.seek) return null;
      return await AP.seek({ ms: Math.max(0, Math.round(ms || 0)) });
    } catch (e) {
      return null;
    }
  };

  NA.watchFaceDown = function (cb) {
    try {
      if (!AP || !AP.watchFaceDown) return false;
      AP.addListener('faceDown', function () { if (cb) cb(); });
      AP.watchFaceDown();
      return true;
    } catch (e) {
      return false;
    }
  };

  NA.pause = function () {
    try { if (AP) AP.pause(); } catch (e) {}
  };
  NA.resume = function () {
    try { if (AP) AP.resume(); } catch (e) {}
  };
  NA.stop = function () {
    NA.stopWatch();
    try { if (AP) AP.stop(); } catch (e) {}
    NA.active = false;
  };

  window.NAudio = NA;
})();
