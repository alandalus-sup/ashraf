/* Ashraf — قرآن · صحيح البخاري · السيرة النبوية */
'use strict';

const AR = '٠١٢٣٤٥٦٧٨٩';
const ar = n => String(n).replace(/[0-9]/g, d => AR[+d]);
const pad3 = n => String(n).padStart(3, '0');
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));

const CDN = 'https://everyayah.com/data';
const ARCH = 'https://archive.org/download';
const BK_ID = 'Sahih_Al-Bukhari_MP3';
const SR_ID = 'alsiyrat_alnabawiat_liabn_hisham';

/* ---------------- storage ---------------- */
const store = {
  k: 'ashraf.v1', d: {},
  load() { try { this.d = JSON.parse(localStorage.getItem(this.k)) || {}; } catch (e) { this.d = {}; } },
  save() { try { localStorage.setItem(this.k, JSON.stringify(this.d)); } catch (e) {} },
  get(k, def) { return this.d[k] === undefined ? def : this.d[k]; },
  set(k, v) { this.d[k] = v; this.save(); }
};

/* ---------------- state ---------------- */
let surahs = [];
let reciters = [];
let curReciter = null;
let bukhari = [];
let seerah = [];
const surahCache = new Map();

/* ---------------- helpers ---------------- */
function fmt(t) {
  if (!isFinite(t) || t < 0) return '0:00';
  t = Math.round(t);
  const h = Math.floor(t / 3600), m = Math.floor((t % 3600) / 60), s = t % 60;
  return h ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
}
function fmtDur(t) {
  if (!t) return '';
  const h = Math.floor(t / 3600), m = Math.round((t % 3600) / 60);
  return h ? `${h}:${String(m).padStart(2, '0')}` : `${m} د`;
}
function heroDur(t) {
  const h = Math.floor(t / 3600), m = Math.round((t % 3600) / 60);
  if (!h) return `${ar(m)} دقيقة`;
  return `${ar(h)} ساعة${m ? ' و' + ar(m) + ' دقيقة' : ''}`;
}
let toastTimer = null;
function toast(msg) {
  const el = $('#toast');
  el.textContent = msg; el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.hidden = true; }, 3200);
}

/* ---------------- player ---------------- */
const audio = new Audio();
audio.preload = 'metadata';

const P = { items: [], i: 0, repeat: 0, played: 1, pause: 0, speed: 1, section: null, timer: null };
const REPEAT_STEPS = [0, 2, 3, 5, -1];
const REPEAT_LABEL = v => v === 0 ? 'تكرار: لا' : (v === -1 ? 'تكرار: ∞' : 'تكرار: ×' + ar(v));

function setPlayIcon(playing) {
  const ico = $('#pPlayIco');
  ico.innerHTML = playing
    ? '<rect x="6.5" y="5" width="4" height="14" rx="1.2" fill="currentColor"/><rect x="13.5" y="5" width="4" height="14" rx="1.2" fill="currentColor"/>'
    : '<path d="M8 5v14l11-7z" fill="currentColor"/>';
  $('#pPlay').setAttribute('aria-label', playing ? 'إيقاف مؤقت' : 'تشغيل');
}

function updateRepeatUI() {
  const b = $('#pRepeat');
  b.textContent = REPEAT_LABEL(P.repeat);
  b.classList.toggle('on', P.repeat !== 0);
}

function playQueue(items, start, opts) {
  opts = opts || {};
  if (!items || !items.length) return;
  P.items = items;
  P.i = Math.max(0, Math.min(start || 0, items.length - 1));
  if (opts.section) P.section = opts.section;
  if (opts.repeat !== undefined) P.repeat = opts.repeat;
  if (opts.pause !== undefined) P.pause = opts.pause;
  $('#player').hidden = false;
  document.body.classList.add('has-player');
  updateRepeatUI();
  load(true);
}

function load(autoplay) {
  const it = P.items[P.i];
  if (!it) return;
  clearTimeout(P.timer);
  P.played = 1;
  audio.src = it.url;
  audio.playbackRate = P.speed;
  $('#pTitle').textContent = it.title || '';
  $('#pSub').textContent = it.sub || '';
  $('#pSeek').value = 0;
  $('#pCur').textContent = '0:00';
  $('#pDur').textContent = it.dur ? fmt(it.dur) : '0:00';
  setPlayIcon(false);
  onTrack(it);
  if ('mediaSession' in navigator) {
    try {
      navigator.mediaSession.metadata = new MediaMetadata({ title: it.title || '', artist: it.sub || '', album: 'Ashraf' });
    } catch (e) {}
  }
  if (autoplay) {
    audio.play().then(() => setPlayIcon(true)).catch(() => {
      setPlayIcon(false);
      toast('مش قادر أشغّل الصوت دلوقتي — جرّب تاني');
    });
  }
}

function togglePlay() {
  if (!P.items.length) return;
  if (audio.paused) {
    audio.play().then(() => setPlayIcon(true)).catch(() => toast('مش قادر أشغّل الصوت دلوقتي'));
  } else {
    audio.pause();
    setPlayIcon(false);
  }
}

function next(auto) {
  if (P.i < P.items.length - 1) {
    P.i++; load(true);
  } else if (auto) {
    setPlayIcon(false);
    if (P.section === 'hifz') toast('خلصت نطاق الحفظ — بارك الله فيك');
  }
}
function prev() {
  if (audio.currentTime > 3) { audio.currentTime = 0; return; }
  if (P.i > 0) { P.i--; load(true); }
}

audio.addEventListener('timeupdate', () => {
  const d = audio.duration;
  if (isFinite(d) && d > 0) {
    $('#pSeek').value = Math.round((audio.currentTime / d) * 1000);
    $('#pDur').textContent = fmt(d);
  }
  $('#pCur').textContent = fmt(audio.currentTime);
});
audio.addEventListener('loadedmetadata', () => {
  if (isFinite(audio.duration)) $('#pDur').textContent = fmt(audio.duration);
});
audio.addEventListener('ended', () => {
  if (P.repeat !== 0) {
    P.played++;
    const more = P.repeat === -1 || P.played <= P.repeat;
    if (more) {
      onTrack(P.items[P.i]);
      const wait = P.pause * 1000;
      if (wait) {
        P.timer = setTimeout(() => { audio.currentTime = 0; audio.play().then(() => setPlayIcon(true)).catch(() => {}); }, wait);
      } else {
        audio.currentTime = 0;
        audio.play().then(() => setPlayIcon(true)).catch(() => {});
      }
      return;
    }
  }
  next(true);
});
audio.addEventListener('error', () => {
  setPlayIcon(false);
  if (P.items.length) toast('الملف مش راضي يفتح — جرّب آية تانية أو قارئ تاني');
});

$('#pPlay').addEventListener('click', togglePlay);
$('#pNext').addEventListener('click', () => next(false));
$('#pPrev').addEventListener('click', prev);
$('#pClose').addEventListener('click', () => {
  audio.pause(); setPlayIcon(false);
  $('#player').hidden = true;
  document.body.classList.remove('has-player');
});
$('#pSeek').addEventListener('input', e => {
  const d = audio.duration;
  if (isFinite(d) && d > 0) audio.currentTime = (e.target.value / 1000) * d;
});
$('#pRepeat').addEventListener('click', () => {
  const idx = REPEAT_STEPS.indexOf(P.repeat);
  P.repeat = REPEAT_STEPS[(idx + 1) % REPEAT_STEPS.length];
  updateRepeatUI();
  if (P.section === 'hifz' && P.items[P.i]) onTrack(P.items[P.i]);
});
$('#pSpeed').addEventListener('click', () => {
  const steps = [1, 0.75, 1.25, 1.5];
  P.speed = steps[(steps.indexOf(P.speed) + 1) % steps.length];
  audio.playbackRate = P.speed;
  $('#pSpeed').textContent = (P.speed === 1 ? '1' : P.speed) + '×';
});
if ('mediaSession' in navigator) {
  try {
    navigator.mediaSession.setActionHandler('play', () => togglePlay());
    navigator.mediaSession.setActionHandler('pause', () => togglePlay());
    navigator.mediaSession.setActionHandler('nexttrack', () => next(false));
    navigator.mediaSession.setActionHandler('previoustrack', prev);
  } catch (e) {}
}

/* ---------------- track change hooks ---------------- */
function onTrack(it) {
  // highlight in current list
  $$('.list li.playing').forEach(li => li.classList.remove('playing'));
  if (it.domId) {
    const li = document.getElementById(it.domId);
    if (li) li.classList.add('playing');
  }
  // mushaf highlight
  const ms = $('#msText');
  if (ms && it.meta && it.meta.surah && Number(ms.dataset.surah) === it.meta.surah) {
    $$('.ayah.playing', ms).forEach(a => a.classList.remove('playing'));
    const span = ms.querySelector(`.ayah[data-n="${it.meta.ayah}"]`);
    if (span) {
      span.classList.add('playing');
      const r = span.getBoundingClientRect();
      if (r.top < 90 || r.bottom > window.innerHeight - 180) span.scrollIntoView({ block: 'center', behavior: 'smooth' });
    }
  }
  if (P.section === 'hifz') renderHifzCurrent(it);
}

/* ---------------- data loading ---------------- */
async function getJSON(url) {
  const r = await fetch(url, { cache: 'no-cache' });
  if (!r.ok) throw new Error('HTTP ' + r.status);
  return r.json();
}
async function loadSurah(n) {
  if (surahCache.has(n)) return surahCache.get(n);
  const d = await getJSON(`data/s/${n}.json`);
  surahCache.set(n, d);
  return d;
}

/* ---------------- quran view ---------------- */
function renderSurahs(filter) {
  const q = (filter || '').trim();
  const list = $('#surahList');
  const items = surahs.filter(s => !q || s.name.includes(q) || s.en.toLowerCase().includes(q.toLowerCase()) || String(s.n) === q);
  list.innerHTML = items.map(s => `
    <li data-n="${s.n}" id="sr-${s.n}">
      <span class="num">${ar(s.n)}</span>
      <span class="row-main">
        <span class="row-title">سورة ${s.name}</span>
        <span class="row-sub">${s.type} · ${ar(s.ayahs)} ${s.ayahs < 11 ? 'آيات' : 'آية'} · صفحة ${ar(s.page)}</span>
      </span>
      <span class="row-play"><svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z" fill="currentColor"/></svg></span>
    </li>`).join('');
  if (!items.length) list.innerHTML = '<li><span class="row-main"><span class="row-title">مفيش سورة بالاسم ده</span></span></li>';
  $$('#surahList li[data-n]').forEach(li => {
    li.addEventListener('click', () => playSurah(Number(li.dataset.n), 1));
  });
}

async function playSurah(n, ayah) {
  try {
    const s = await loadSurah(n);
    const meta = surahs[n - 1];
    const items = s.ayahs.map(a => ({
      url: `${CDN}/${curReciter.folder}/${pad3(n)}${pad3(a.n)}.mp3`,
      title: `سورة ${meta.name}`,
      sub: `الآية ${ar(a.n)} · ${curReciter.name} (${curReciter.style})`,
      meta: { surah: n, ayah: a.n },
      domId: `sr-${n}`
    }));
    playQueue(items, Math.max(0, (ayah || 1) - 1), { section: 'quran' });
    store.set('lastQuran', { surah: n, ayah: ayah || 1, reciter: curReciter.id });
  } catch (e) {
    toast('مش قادر أحمّل السورة — اتأكد من النت وجرّب تاني');
  }
}

function renderReciters(filter) {
  const q = (filter || '').trim();
  const list = $('#reciterList');
  const items = reciters.filter(r => !q || r.name.includes(q) || r.style.includes(q));
  list.innerHTML = items.map(r => `
    <li data-id="${r.id}">
      <span class="num">${r.name.trim().split(' ')[0].slice(0, 1)}</span>
      <span class="row-main">
        <span class="row-title">${r.name}</span>
        <span class="row-sub">${r.style}</span>
      </span>
      ${curReciter && curReciter.id === r.id ? '<span class="row-dur">مختار</span>' : ''}
    </li>`).join('');
  $$('#reciterList li').forEach(li => li.addEventListener('click', () => {
    curReciter = reciters.find(r => r.id === li.dataset.id);
    store.set('reciter', curReciter.id);
    $('#reciterName').textContent = curReciter.name;
    closeSheet();
    toast('القارئ: ' + curReciter.name);
  }));
}

function openSheet() { $('#sheet').hidden = false; renderReciters(''); $('#reciterSearch').value = ''; }
function closeSheet() { $('#sheet').hidden = true; }

/* ---------------- mushaf ---------------- */
async function renderMushaf(n) {
  const body = $('#msText'), head = $('#msHead');
  head.innerHTML = '<span class="sname">…</span>';
  body.innerHTML = '<div class="ms-empty">بيحمّل…</div>';
  body.dataset.surah = n;
  $('#msSelect').value = String(n);
  try {
    const s = await loadSurah(n);
    const meta = surahs[n - 1];
    head.innerHTML = `<span class="sname">سورة ${meta.name}</span><span class="smeta">${meta.type} · ${ar(meta.ayahs)} آية · تبدأ صفحة ${ar(meta.page)}</span>`;
    const basmala = (n !== 1 && n !== 9) ? '<div class="ms-basmala">بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ</div>' : '';
    body.innerHTML = basmala + s.ayahs.map(a =>
      `<span class="ayah" data-n="${a.n}">${a.t}<span class="amark">${ar(a.n)}</span></span> `
    ).join('');
    $$('.ayah', body).forEach(sp => {
      sp.addEventListener('click', () => playSurah(n, Number(sp.dataset.n)));
      sp.addEventListener('contextmenu', e => { e.preventDefault(); startHifz(n, Number(sp.dataset.n), Number(sp.dataset.n)); });
    });
    store.set('lastMushaf', n);
    applyFontSize();
  } catch (e) {
    body.innerHTML = '<div class="ms-empty">مش قادر أحمّل السورة — جرّب تاني</div>';
  }
}

let msFont = 26;
function applyFontSize() {
  const el = $('#msText');
  if (el) el.style.setProperty('--ms-size', msFont + 'px');
  $('.ms-text').style.fontSize = msFont + 'px';
}

/* ---------------- library (bukhari / seerah) ---------------- */
function renderLibrary(which, filter) {
  const data = which === 'bk' ? bukhari : seerah;
  const q = (filter || '').trim();
  const listEl = which === 'bk' ? $('#bkList') : $('#srList');
  const items = data.filter(x => !q || x.t.includes(q) || String(x.i) === q);
  listEl.innerHTML = items.map(x => `
    <li data-i="${x.i}" id="${which}-${x.i}">
      <span class="num">${ar(x.i)}</span>
      <span class="row-main">
        <span class="row-title">${x.t}</span>
        <span class="row-sub">${which === 'bk' ? 'كتاب' : 'حلقة'} ${ar(x.i)}</span>
      </span>
      <span class="row-dur">${fmtDur(x.d)}</span>
    </li>`).join('') || '<li><span class="row-main"><span class="row-title">مفيش نتيجة</span></span></li>';
  $$('li[data-i]', listEl).forEach(li => li.addEventListener('click', () => {
    playLibrary(which, data.findIndex(x => x.i === Number(li.dataset.i)));
  }));
}

function playLibrary(which, index) {
  const data = which === 'bk' ? bukhari : seerah;
  if (index < 0) index = 0;
  const id = which === 'bk' ? BK_ID : SR_ID;
  const items = data.map((x, k) => ({
    url: `${ARCH}/${id}/${encodeURIComponent(x.f)}`,
    title: x.t,
    sub: which === 'bk' ? `صحيح البخاري · كتاب ${ar(x.i)}` : `السيرة النبوية لابن هشام · حلقة ${ar(x.i)}`,
    dur: x.d,
    domId: `${which}-${x.i}`
  }));
  playQueue(items, index, { section: which, repeat: 0, pause: 0 });
  store.set('lastLib', { which: which, index: index });
}

/* ---------------- hifz ---------------- */
let hz = { surah: 1, from: 1, to: 7, repeat: 3, pause: 2, total: 0 };

function fillHifzSelects() {
  const ss = $('#hzSurah');
  ss.innerHTML = surahs.map(s => `<option value="${s.n}">${s.n}. ${s.name}</option>`).join('');
  ss.value = String(hz.surah);
  fillAyahSelects();
}
function fillAyahSelects() {
  const meta = surahs[hz.surah - 1];
  const from = $('#hzFrom'), to = $('#hzTo');
  const opts = Array.from({ length: meta.ayahs }, (_, k) => `<option value="${k + 1}">${ar(k + 1)}</option>`).join('');
  from.innerHTML = opts; to.innerHTML = opts;
  hz.from = 1; hz.to = Math.min(meta.ayahs, 5);
  from.value = String(hz.from); to.value = String(hz.to);
}

async function startHifz(surah, from, to) {
  hz.surah = surah;
  hz.from = from; hz.to = to;
  hz.repeat = Number($('#hzRepeat').value);
  hz.pause = Number($('#hzPause').value);
  $('#hzSurah').value = String(surah);
  fillAyahSelects();
  $('#hzFrom').value = String(from);
  $('#hzTo').value = String(to);
  try {
    const s = await loadSurah(surah);
    const meta = surahs[surah - 1];
    const range = s.ayahs.filter(a => a.n >= from && a.n <= to);
    hz.total = range.length;
    const items = range.map(a => ({
      url: `${CDN}/${curReciter.folder}/${pad3(surah)}${pad3(a.n)}.mp3`,
      title: `سورة ${meta.name} — الآية ${ar(a.n)}`,
      sub: `${curReciter.name} (${curReciter.style})`,
      meta: { surah: surah, ayah: a.n }
    }));
    $('#hzStage').hidden = false;
    playQueue(items, 0, { section: 'hifz', repeat: hz.repeat, pause: hz.pause });
    $('#hzStage').scrollIntoView({ behavior: 'smooth', block: 'start' });
  } catch (e) {
    toast('مش قادر أحمّل السورة — جرّب تاني');
  }
}

async function renderHifzCurrent(it) {
  if (!it || !it.meta) return;
  const { surah, ayah } = it.meta;
  const s = await loadSurah(surah);
  const a = s.ayahs.find(x => x.n === ayah);
  const meta = surahs[surah - 1];
  $('#hzAyah').textContent = a ? a.t : '';
  const posInRange = P.i + 1;
  const rep = P.repeat === -1 ? `التكرار ${ar(P.played)} بلا حد`
    : (P.repeat === 0 ? 'بدون تكرار' : `التكرار ${ar(Math.min(P.played, P.repeat))} من ${ar(P.repeat)}`);
  $('#hzBadge').textContent = `سورة ${meta.name} · الآية ${ar(ayah)} (${ar(posInRange)} من ${ar(P.items.length)}) · ${rep}`;
  $('#hzFill').style.width = Math.round((posInRange / P.items.length) * 100) + '%';
}

/* ---------------- views ---------------- */
function showView(name) {
  $$('.view').forEach(v => v.classList.toggle('active', v.id === 'v-' + name));
  $$('.tab').forEach(t => t.classList.toggle('active', t.dataset.view === name));
  window.scrollTo(0, 0);
  store.set('view', name);
  if (name === 'mushaf' && !$('#msText').dataset.surah) renderMushaf(Number($('#msSelect').value || 1));
}

/* ---------------- init ---------------- */
async function init() {
  store.load();
  // theme
  const theme = store.get('theme', 'light');
  document.documentElement.dataset.theme = theme;
  // font size
  msFont = store.get('msFont', 26);

  try {
    const [s, r] = await Promise.all([getJSON('data/surahs.json'), getJSON('data/reciters.json')]);
    surahs = s; reciters = r;
  } catch (e) {
    toast('مش قادر أحمّل بيانات البرنامج — اتأكد من النت');
    return;
  }
  // reciter
  const rid = store.get('reciter', 'alafasy');
  curReciter = reciters.find(x => x.id === rid) || reciters[0];
  $('#reciterName').textContent = curReciter.name;

  renderSurahs('');
  fillHifzSelects();

  // mushaf select
  $('#msSelect').innerHTML = surahs.map(s => `<option value="${s.n}">${s.n}. ${s.name}</option>`).join('');

  // resume
  const lq = store.get('lastQuran');
  if (lq && surahs[lq.surah - 1]) {
    $('#resumeBtn').hidden = false;
    $('#resumeSub').textContent = `سورة ${surahs[lq.surah - 1].name} — الآية ${ar(lq.ayah)}`;
    $('#resumeBtn').addEventListener('click', () => playSurah(lq.surah, lq.ayah));
  }

  // libraries
  try {
    const [bk, sr] = await Promise.all([getJSON('data/bukhari.json'), getJSON('data/seerah.json')]);
    bukhari = bk.items; seerah = sr.items;
    $('#bkMeta').textContent = `${ar(bukhari.length)} كتاب · ${heroDur(bukhari.reduce((a, b) => a + (b.d || 0), 0))} من التلاوة`;
    $('#srMeta').textContent = `${ar(seerah.length)} حلقة · ${heroDur(seerah.reduce((a, b) => a + (b.d || 0), 0))} من الاستماع`;
    renderLibrary('bk', '');
    renderLibrary('sr', '');
  } catch (e) {
    $('#bkMeta').textContent = 'مش قادر أحمّل الفهرس';
  }

  // restore last view
  const v = store.get('view', 'quran');
  showView(['quran', 'mushaf', 'bukhari', 'seerah', 'hifz'].includes(v) ? v : 'quran');
}

/* ---------------- events ---------------- */
$$('.tab').forEach(t => t.addEventListener('click', () => showView(t.dataset.view)));
$('#themeBtn').addEventListener('click', () => {
  const t = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
  document.documentElement.dataset.theme = t;
  store.set('theme', t);
});
$('#surahSearch').addEventListener('input', e => renderSurahs(e.target.value));
$('#bkSearch').addEventListener('input', e => renderLibrary('bk', e.target.value));
$('#srSearch').addEventListener('input', e => renderLibrary('sr', e.target.value));
$('#reciterSearch').addEventListener('input', e => renderReciters(e.target.value));
$('#reciterChip').addEventListener('click', openSheet);
$('#sheetClose').addEventListener('click', closeSheet);
$('#sheet').addEventListener('click', e => { if (e.target.id === 'sheet') closeSheet(); });
$('#openMushaf').addEventListener('click', () => { showView('mushaf'); renderMushaf(Number($('#msSelect').value || store.get('lastMushaf', 1))); });
$('#msSelect').addEventListener('change', e => renderMushaf(Number(e.target.value)));
$('#msPrev').addEventListener('click', () => { const n = Math.max(1, Number($('#msSelect').value) - 1); renderMushaf(n); });
$('#msNext').addEventListener('click', () => { const n = Math.min(114, Number($('#msSelect').value) + 1); renderMushaf(n); });
$('#fsPlus').addEventListener('click', () => { msFont = Math.min(44, msFont + 2); store.set('msFont', msFont); applyFontSize(); });
$('#fsMinus').addEventListener('click', () => { msFont = Math.max(18, msFont - 2); store.set('msFont', msFont); applyFontSize(); });
$('#bkPlayAll').addEventListener('click', () => playLibrary('bk', 0));
$('#srPlayAll').addEventListener('click', () => playLibrary('sr', 0));
$('#hzSurah').addEventListener('change', e => { hz.surah = Number(e.target.value); fillAyahSelects(); });
$('#hzFrom').addEventListener('change', e => {
  hz.from = Number(e.target.value);
  if (hz.to < hz.from) { hz.to = hz.from; $('#hzTo').value = String(hz.to); }
});
$('#hzTo').addEventListener('change', e => {
  hz.to = Number(e.target.value);
  if (hz.to < hz.from) { hz.from = hz.to; $('#hzFrom').value = String(hz.from); }
});
$('#hzStart').addEventListener('click', () => startHifz(Number($('#hzSurah').value), Number($('#hzFrom').value), Number($('#hzTo').value)));
$('#hzPrev').addEventListener('click', () => { if (P.i > 0) { P.i--; load(true); } });
$('#hzNext').addEventListener('click', () => { if (P.i < P.items.length - 1) { P.i++; load(true); } });

init();
