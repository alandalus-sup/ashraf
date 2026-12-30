/* Ashraf — قرآن · بخاري · سيرة · أذكار · أذان · رقية · إذاعة · قبلة */
'use strict';
const AR='٠١٢٣٤٥٦٧٨٩';
const ar=n=>String(n).replace(/[0-9]/g,d=>AR[+d]);
const pad3=n=>String(n).padStart(3,'0');
const $=(s,r=document)=>r.querySelector(s);
const $$=(s,r=document)=>Array.from(r.querySelectorAll(s));
const CDN='https://everyayah.com/data';
const ARCH='https://archive.org/download';
const BK_ID='Sahih_Al-Bukhari_MP3';
const SR_ID='alsiyrat_alnabawiat_liabn_hisham';
const ADHAN_ID='Nida2at_Al_Ma2adhin_up-by-muslem';
const RUQ_ID='roqya-shar2ya';
const BADR_ID='al-seerah-nabawiyyah-badr-almashari';
const ADH_ID='adkar-Morning-Evening';

const store={k:'ashraf.v1',d:{},
  load(){try{this.d=JSON.parse(localStorage.getItem(this.k))||{}}catch(e){this.d={}}},
  save(){try{localStorage.setItem(this.k,JSON.stringify(this.d))}catch(e){}},
  get(k,def){return this.d[k]===undefined?def:this.d[k]},
  set(k,v){this.d[k]=v;this.save()}};

let surahs=[],reciters=[],curReciter=null,bukhari=[],seerah=[],seerahBadr=[],adhan=[],ruqyah=[],tawashih=[],ibtihalat=[],newLessons=[],radio=[],adhkar=[],adhAudio=[],mutoon=[];
const surahCache=new Map();
const adhCounts=store.get('adhCounts',{});

function fmt(t){if(!isFinite(t)||t<0)return '0:00';t=Math.round(t);const h=Math.floor(t/3600),m=Math.floor((t%3600)/60),s=t%60;
  return ar(h?`${h}:${String(m).padStart(2,'0')}:${String(s).padStart(2,'0')}`:`${m}:${String(s).padStart(2,'0')}`);}
function fmtDur(t){if(!t)return '';const h=Math.floor(t/3600),m=Math.round((t%3600)/60);return ar(h?`${h}:${String(m).padStart(2,'0')}`:`${m} د`);}
function heroDur(t){const h=Math.floor(t/3600),m=Math.round((t%3600)/60);if(!h)return `${ar(m)} دقيقة`;return `${ar(h)} ساعة${m?' و'+ar(m)+' دقيقة':''}`;}
let toastTimer=null;
function toast(msg,ms){const el=$('#toast');el.textContent=msg;el.hidden=false;clearTimeout(toastTimer);toastTimer=setTimeout(()=>{el.hidden=true;},ms||3000);}

/* ---------- IndexedDB for offline audio ---------- */
const IDB=(()=>{let p=null;
  const open=()=>p||(p=new Promise((res,rej)=>{const r=indexedDB.open('ashraf-audio',1);
    r.onupgradeneeded=()=>{if(!r.result.objectStoreNames.contains('blobs'))r.result.createObjectStore('blobs')};
    r.onsuccess=()=>res(r.result);r.onerror=()=>rej(r.error)}));
  return{
    async get(k){try{const db=await open();return await new Promise((res,rej)=>{const q=db.transaction('blobs','readonly').objectStore('blobs').get(k);q.onsuccess=()=>res(q.result||null);q.onerror=()=>rej(q.error)})}catch(e){return null}},
    async put(k,v){try{const db=await open();return await new Promise((res,rej)=>{const q=db.transaction('blobs','readwrite').objectStore('blobs').put(v,k);q.oncomplete=()=>res(true);q.onerror=()=>rej(q.error)})}catch(e){return false}},
    async has(k){return !!(await this.get(k))},
    async keys(){try{const db=await open();return await new Promise((res,rej)=>{const q=db.transaction('blobs','readonly').objectStore('blobs').getAllKeys();q.onsuccess=()=>res(q.result||[]);q.onerror=()=>rej(q.error)})}catch(e){return []}},
    async del(k){try{const db=await open();return await new Promise((res,rej)=>{const q=db.transaction('blobs','readwrite').objectStore('blobs').delete(k);q.onsuccess=()=>res(true);q.onerror=()=>rej(q.error)})}catch(e){return false}}
  };})();
const blobUrls=new Map();
async function resolveSrc(url){
  if(blobUrls.has(url))return blobUrls.get(url);
  const nat=dlLoad()[url];
  if(nat){
    const src=(window.Capacitor&&Capacitor.convertFileSrc)?Capacitor.convertFileSrc(nat):nat;
    blobUrls.set(url,src);return src;
  }
  const b=await IDB.get(url);
  if(b){const u=URL.createObjectURL(b);blobUrls.set(url,u);return u;}
  return url;
}
function localSrcFor(url){
  try{const p=dlLoad()[url];if(p)return p.startsWith('file://')||p.startsWith('content:')?p:('file://'+p);}catch(e){}
  return null;
}
/* النسخة المحمّلة بصيغة يقدر مشغّل الويب يفتحها، متزامنة عشان التشغيل
   يفضل جوه دوسة المستخدم. المتحمّل يشتغل محلي الأول دايمًا، مش من النت. */
function webSrcFor(url){
  try{
    const p=dlLoad()[url];
    if(!p)return null;
    return (window.Capacitor&&Capacitor.convertFileSrc)?Capacitor.convertFileSrc(p):p;
  }catch(e){return null;}
}
function isLegacyAudioUrl(u){
  if(typeof u!=='string')return false;
  if(/everyayah\.com/i.test(u))return true;
  let f='';try{f=decodeURIComponent(u.split('/').pop()||'');}catch(e){f=u.split('/').pop()||'';}
  return /^\d{6}\.mp3$/i.test(f);
}
async function purgeLegacyDownloads(){
  /* المحمّلات القديمة (آية آية من everyayah) ملك محمد: ما تتمسحش أبدًا
     من نفسها، بتفضل في التنزيلات وتشتغل من ملفها المحلي. الحذف يدوي بس. */
  return 0;
}
async function deleteAudio(url){
  try{await IDB.del(url);}catch(e){}
  const map=dlLoad();const p=map[url];
  if(p&&FSP&&FSP.deleteFile){try{await FSP.deleteFile({path:p});}catch(e){}}
  delete map[url];dlSave();dlDiskInvalidate();
  const bu=blobUrls.get(url);if(bu){try{URL.revokeObjectURL(bu);}catch(e){}blobUrls.delete(url);}
  return true;
}
/* ملف محمّل تالف أو مساره بقى غلط: يتشال ويتنزّل تاني لوحده */
async function healDownload(url){
  try{
    const had=!!dlLoad()[url];
    if(!had)return;
    /* ما نمسحش النسخة القديمة ولا فهرسها قبل ما الجديدة تنزل فعلًا:
       لو مفيش نت، المسح بيضيّع التحميل نهائيًا. خدمة الخلفية بتعيد
       تنزيل الملف التالف/الناقص فوقه، والفهرس بيتحدّث بعد النجاح بس. */
    if(!navigator.onLine){toast('النسخة المحمّلة مش شغالة ومحتاجة نت عشان تنزل تاني — سبتها زي ما هي',5000);return;}
    toast('النسخة المحمّلة كانت تالفة — بعيد تحميلها');
    try{window.__healing=url;}catch(e){}
    try{await downloadFile(url);}catch(e){}
    try{const b=dlBtnFor(url);if(b&&dlLoad()[url])paintDlBtn(b,true);}catch(e){}
    /* كانت هي الحاجة اللي بتتشغّل: نكمّل من مكانها بعد ما نزلت تاني */
    try{if(P.items[P.i]&&P.items[P.i].url===url&&dlLoad()[url])load(true);}catch(e){}
  }catch(e){}
}
async function storageUsedMB(){try{const e=await navigator.storage.estimate();return (e.usage||0)/1048576;}catch(e){return 0;}}

/* ---------- native storage (no CORS, no IndexedDB quota) ---------- */
const FSP=(window.Capacitor&&window.Capacitor.Plugins&&window.Capacitor.Plugins.Filesystem)||null;
const DLP=(window.Capacitor&&window.Capacitor.Plugins&&window.Capacitor.Plugins.Downloader)||null;
async function dlWait(id,prog){
  /* لو DownloadManager وقف (pending/paused أو مفيش بايتات بتتحرك)
     ما نستناش ساعة عند ٠٪: نلغيه ونرمي خطأ عشان البديل يشتغل */
  let lastBytes=-1,lastMove=Date.now(),missing=0;
  for(let i=0;i<5400;i++){
    const st=await DLP.status({id:id});
    if(st&&st.failed)throw new Error('DownloadManager فشل (reason '+(st.reason||0)+')');
    if(st&&st.done)return st.total>0?st.total:(st.bytes||0);
    if(st&&st.missing){if(++missing>=5)throw new Error('DownloadManager: التنزيل اختفى');}
    else missing=0;
    const bytes=(st&&st.bytes)||0;
    if(bytes!==lastBytes){lastBytes=bytes;lastMove=Date.now();}
    if(prog)prog(bytes,(st&&st.total>0)?st.total:0);
    if(Date.now()-lastMove>20000){
      try{await DLP.cancel({id:id});}catch(e){}
      throw new Error('DownloadManager وقف عند '+bytes+' بايت (status '+((st&&st.status)||'?')+' reason '+((st&&st.reason)||0)+')');
    }
    await new Promise(r=>setTimeout(r,700));
  }
  try{await DLP.cancel({id:id});}catch(e){}
  throw new Error('DownloadManager: انتهت المدة');
}
const DL_DIR='ashraf-audio';
/* تحميلات شغالة دلوقتي: المفتاح هو رابط العنصر نفسه (أو مفتاح السورة المجمعة) عشان النسبة ما تتسربش لقارئ أو عنصر تاني */
const dlActive=new Map();
let dlMap=null;
function dlLoad(){if(dlMap)return dlMap;try{dlMap=JSON.parse(localStorage.getItem('ashraf.dlmap')||'{}');}catch(e){dlMap={};}return dlMap;}
function dlSave(){try{localStorage.setItem('ashraf.dlmap',JSON.stringify(dlLoad()));}catch(e){}}
function isFileUrl(u){
  return typeof u==='string' && /\.(mp3|m4a|aac|ogg|opus|wav)(\?|$)/i.test(u);
}
function urlOK(u){
  if(typeof u!=='string'||!/^https?:\/\//i.test(u))return false;
  if(/undefined|NaN|null/i.test(u))return false;
  const last=(u.split('?')[0].split('/').pop())||'';
  return /\.[a-z0-9]{2,4}$/i.test(last);
}
function urlHash(u){let h=5381;for(let i=0;i<u.length;i++){h=((h<<5)+h+u.charCodeAt(i))|0;}return (h>>>0).toString(36)+'_'+u.length;}
/* آيات قصيرة ممكن تبقى أقل من ٢٠KB بكتير: حد ٢٠KB كان بيعتبرها تالفة
   ويمسح فهرسها. التالف الحقيقي بيبان من فحص نوع الملف (audio) مش الحجم. */
const MIN_AUDIO_BYTES=1024;
let dlDisk=null,dlDiskAt=0,dlDiskP=null;
function dlDiskInvalidate(){dlDisk=null;dlDiskAt=0;dlDiskP=null;}
/* اللي على الجهاز فعلًا: اسم الملف وحجمه، مش فلاج في الذاكرة */
async function dlDiskMap(){
  if(!(DLP&&DLP.scan))return {files:{},dirs:[]};
  const now=Date.now();
  if(dlDisk&&now-dlDiskAt<4000)return dlDisk;
  if(dlDiskP)return dlDiskP;
  dlDiskP=(async()=>{
    const out={files:{},byPath:{},dirs:[]};
    try{
      const r=await DLP.scan({});
      out.dirs=(r&&r.dirs)||[];
      ((r&&r.files)||[]).forEach(f=>{
        if(!f||!f.name)return;
        const rec={size:f.size||0,path:f.path||'',audio:f.audio};
        if(f.path)out.byPath[f.path]=rec;
        const had=out.files[f.name];
        if(!had||(f.size||0)>had.size)out.files[f.name]=rec;
      });
    }catch(e){}
    dlDisk=out;dlDiskAt=Date.now();dlDiskP=null;
    return out;
  })();
  return dlDiskP;
}
/* مسار جوه مجلد صوت التطبيق؟ لو مسار تاني منقدرش نتأكد منه فنسيبه زي ما هو */
/* الملف اللي المسار المسجّل بيشاور عليه بالظبط */
function byPath(scan,p){
  try{
    const key=String(p||'').replace(/^file:\/\//,'');
    return (scan&&scan.byPath&&scan.byPath[key])||null;
  }catch(e){return null;}
}
function baseName(p){
  const raw=String(p||'').split('?')[0];
  const last=raw.split('/').pop()||'';
  try{return decodeURIComponent(last);}catch(e){return last;}
}
function inAudioDir(dirs,p){
  if(!p)return true;
  if(!dirs||!dirs.length)return true;
  const clean=String(p).replace(/^file:\/\//,'');
  return dirs.some(d=>d&&clean.indexOf(d)===0);
}
function candidateAudioUrls(){
  /* كل اللي ممكن يكون متحمّل على الجهاز، مش القارئ الحالي بس:
     ملف hash موجود على الجهاز وفهرسه ضاع/اتمسح يرجع لفهرسه من هنا. */
  const out=new Set();
  const add=u=>{if(u&&typeof u==='string')out.add(u);};
  try{(reciters||[]).forEach(r=>{
    if(r.files){r.files.forEach(f=>add(r.base+encodeURIComponent(f.f)));return;}
    (r.surahs||[]).forEach(n=>add(r.base+pad3(n)+'.mp3'));
  });}catch(e){}
  try{(bukhari||[]).forEach(x=>add(`${ARCH}/${BK_ID}/${encodeURIComponent(x.f)}`));}catch(e){}
  try{(seerah||[]).forEach(x=>add(`${ARCH}/${SR_ID}/${encodeURIComponent(x.f)}`));}catch(e){}
  try{(typeof SERIES!=='undefined'?SERIES:[]).forEach(sr=>(sr.items||[]).forEach(x=>add(`${ARCH}/${sr.host}/${encodeURIComponent(x.f)}`)));}catch(e){}
  try{(newLessons||[]).forEach(sr=>(sr.items||[]).forEach(x=>add(x.url)));}catch(e){}
  try{(tawashih||[]).forEach(x=>add(x.url));}catch(e){}
  try{(ibtihalat||[]).forEach(x=>add(x.url));}catch(e){}
  try{(mutoon||[]).forEach(x=>add(x.url));}catch(e){}
  try{(ruqyah||[]).forEach(x=>add(`${ARCH}/${RUQ_ID}/${encodeURIComponent(x.f)}`));}catch(e){}
  try{(adhan||[]).forEach(x=>add(`${ARCH}/${ADHAN_ID}/${encodeURIComponent(x.f)}`));}catch(e){}
  try{(adhAudio||[]).forEach(x=>add(`${ARCH}/${ADH_ID}/${encodeURIComponent(x.f)}`));}catch(e){}
  return [...out];
}
/* ملفات محفوظة في IndexedDB بس (مش ملف على الجهاز): المشغّل الأصلي مش بيعرف يفتحها */
let idbOnlyKeys=new Set();
/* ✓ معناها: الملف موجود على الجهاز فعلًا. السكان لو ما لقاش الملف
   (مسار اتغير/مجلد جديد/ملف صغير) ما يمسحش الفهرس أبدًا: بيصلّح المسار
   من اسم الملف أو الـhash لو لقاه، ولو ما لقاهوش يسيب المدخل زي ما هو
   عشان التحميل ما يضيعش من التنزيلات ولا يتنزّل من الأول على الفاضي.
   الحذف من الفهرس يدوي بس من صفحة التنزيلات. */
async function verifiedSet(){
  const set=new Set();
  const stored=dlLoad();
  const canScan=!!(DLP&&DLP.scan);
  const scan=canScan?await dlDiskMap():{files:{},dirs:[]};
  const map=scan.files||{};
  let changed=false;
  for(const u of Object.keys(stored)){
    if(!canScan){set.add(u);continue;}
    const f=byPath(scan,stored[u])||map[baseName(stored[u])]||map[urlHash(u)+'.mp3'];
    if(f&&f.size>=MIN_AUDIO_BYTES){
      set.add(u);
      if(f.path&&stored[u]!==f.path){stored[u]=f.path;changed=true;}
    }else if(!inAudioDir(scan.dirs,stored[u])){
      /* مسار بره مجلدات السكان: منقدرش نتحقق منه، نسيبه متحمّل زي ما هو */
      set.add(u);
    }
    /* مش موجود في السكان: المدخل يفضل محفوظ (مش ✓) لحد ما يتصلّح أو يتحذف يدويًا */
  }
  if(canScan){
    candidateAudioUrls().forEach(u=>{
      const f=map[urlHash(u)+'.mp3'];
      if(f&&f.size>=MIN_AUDIO_BYTES&&!set.has(u)){set.add(u);if(stored[u]!==f.path){stored[u]=f.path;changed=true;}}
    });
  }
  let keys=[];try{keys=await IDB.keys();}catch(e){}
  keys.forEach(k=>set.add(k));
  idbOnlyKeys=new Set(keys.filter(k=>!stored[k]));
  if(changed)dlSave();
  syncLocalIndex(stored,set);
  return set;
}
/* نفس الفهرس بيتبعت للأندرويد عشان العربية والخدمة يشغلوا الملف المحمّل */
let dlSyncAt=0,dlSyncLast='';
function syncLocalIndex(stored,set){
  if(!(DLP&&DLP.sync))return;
  /* من غير تأخير: أي تغيير في فهرس الملفات بيوصل للأندرويد فورًا */
  const out={};
  /* الفهرس كله يتبعت، مش المتحقق منه بس: الأندرويد بيتحقق من وجود
     الملف بنفسه قبل التشغيل، ومسح مدخل من هنا كان بيضيّع تحميلات شغالة */
  Object.keys(stored||{}).forEach(u=>{if(stored[u])out[u]=stored[u];});
  const json=JSON.stringify(out);
  if(json===dlSyncLast)return;
  dlSyncLast=json;
  try{DLP.sync({map:json});}catch(e){}
}
async function hasAudio(url){
  const stored=dlLoad();
  if(stored[url]){
    if(DLP&&DLP.scan){
      const scan=await dlDiskMap();
      const f=byPath(scan,stored[url])||(scan.files||{})[baseName(stored[url])]||(scan.files||{})[urlHash(url)+'.mp3'];
      if(f&&f.size>=MIN_AUDIO_BYTES){
        if(f.path&&stored[url]!==f.path){stored[url]=f.path;dlSave();}
        return true;
      }
      if(!inAudioDir(scan.dirs,stored[url]))return true;
      /* ما نمسحش المدخل: ممكن الملف في مكان السكان ما وصلوش.
         نرجّع false عشان التحميل يكمل/يتصلّح، والفهرس يفضل محفوظ. */
    }else return true;
  }else if(DLP&&DLP.scan){
    /* فهرسه ضاع بس ملفه على الجهاز: نرجّعه بدل ما ينزّل من الأول */
    const scan=await dlDiskMap();
    const f=(scan.files||{})[urlHash(url)+'.mp3'];
    if(f&&f.size>=MIN_AUDIO_BYTES){stored[url]=f.path;dlSave();return true;}
  }
  const inIdb=await IDB.has(url);
  if(inIdb&&!dlLoad()[url])idbOnlyKeys.add(url);
  return inIdb;
}
async function audioKeys(){
  const a=Object.keys(dlLoad());
  let b=[];try{b=await IDB.keys();}catch(e){}
  return Array.from(new Set(a.concat(b)));
}
let dlLast=null,dlStages=[];
function dlNote(stage,err,url,path){
  let m='';
  try{m=String((err&&(err.message||err.errorMessage||err.code))||err);}catch(e){m='?';}
  if(!dlStages.some(x=>x.stage===stage&&x.msg===m))dlStages.push({stage:stage,msg:m,path:path||''});
}
function dlFail(err){
  try{localStorage.setItem('ashraf.lasterr',JSON.stringify({url:dlLast||'',info:dlStages.map(x=>x.stage+': '+x.msg),at:Date.now()}));}catch(e){}
  const old=document.getElementById('dlFailBox');if(old)old.remove();
  const box=document.createElement('div');box.id='dlFailBox';box.setAttribute('dir','rtl');
  box.style.cssText='position:fixed;inset:auto 12px 84px 12px;z-index:9999;background:var(--surface,#fff);color:var(--ink,#1c2e26);border:1px solid var(--line,#e3eadc);border-radius:18px;padding:16px;font-size:14px;line-height:1.7;box-shadow:0 18px 48px rgba(0,0,0,.28);text-align:right';
  const h=document.createElement('div');h.textContent='ما قدرتش أنزّل الملف';h.style.cssText='font-weight:800;font-size:16px;margin-bottom:4px';
  const p=document.createElement('div');p.textContent='النت ضعيف أو السيرفر قطع الاتصال. جرّب تاني، ولو النت رجع هيكمل التحميل وتظهر النسبة في الدائرة.';
  p.style.cssText='color:var(--muted,#728577);font-size:13px';
  const row=document.createElement('div');row.style.cssText='display:flex;gap:8px;margin-top:12px';
  const retry=document.createElement('button');retry.type='button';retry.textContent='حاول تاني';
  retry.style.cssText='flex:1;background:var(--brand,#0e6b4f);color:#fff;border:0;border-radius:12px;padding:11px;font:inherit;font-weight:700';
  retry.addEventListener('click',async()=>{
    const u=dlLast;box.remove();if(!u)return;
    toast('بيحمّل…');
    try{await downloadFile(u);toast('اتحمّل — هيشتغل بدون نت');try{markBtns(document);markSurahs();markAdh();}catch(e){}}
    catch(e){dlFail(e);}
  });
  const close=document.createElement('button');close.type='button';close.textContent='إغلاق';
  close.style.cssText='background:var(--brand-soft,#e7f4ea);color:var(--brand,#0e6b4f);border:0;border-radius:12px;padding:11px 18px;font:inherit;font-weight:700';
  close.addEventListener('click',()=>box.remove());
  row.appendChild(retry);row.appendChild(close);
  box.appendChild(h);box.appendChild(p);box.appendChild(row);document.body.appendChild(box);
}
function u8ToB64(u8){let s='';const CH=0x8000;for(let i=0;i<u8.length;i+=CH){s+=String.fromCharCode.apply(null,u8.subarray(i,i+CH));}return btoa(s);}
async function dlNodeInfo(url){
  try{
    const r=await fetch(url,{method:'HEAD',redirect:'follow'});
    if(r&&r.ok){
      const n=Number(r.headers.get('content-length')||0);
      if(n>0)return {url:r.url||url,size:n};
    }
  }catch(e){}
  try{
    const r=await fetch(url,{headers:{Range:'bytes=0-0'},redirect:'follow'});
    const cr=r.headers.get('content-range')||'';
    const m=cr.match(/\/(\d+)/);
    if(r&&(r.status===206||r.ok)&&m)return {url:r.url||url,size:Number(m[1])};
  }catch(e){}
  return {url:url,size:0};
}
/* يتابع تحويل archive.org ثم ينزّل على أجزاء مع استكمال، بدل طلب واحد لملف كبير */
async function dlRangeStream(url,path,onProgress){
  try{await FSP.mkdir({path:DL_DIR,directory:'DATA',recursive:true});}catch(e){}
  try{await FSP.deleteFile({path:path,directory:'DATA'});}catch(e){}
  const info=await dlNodeInfo(url);
  if(!info.size)throw new Error('الحجم مش معروف من السيرفر');
  const total=info.size;
  const CH=1048576; /* أجزاء أصغر: النت الضعيف ما يضيّعش ٤ ميجا مرة واحدة */
  let got=0,first=true;
  const write=async u8=>{
    const b64=u8ToB64(u8);
    if(first){await FSP.writeFile({path:path,directory:'DATA',data:b64,recursive:true});first=false;}
    else{await FSP.appendFile({path:path,directory:'DATA',data:b64});}
  };
  while(got<total){
    const end=Math.min(got+CH,total)-1;
    let buf=null,lastErr=null;
    for(let a=0;a<6&&!buf;a++){
      try{
        const r=await fetch(info.url,{headers:{Range:'bytes='+got+'-'+end}});
        if(r.status!==206&&r.status!==200)throw new Error('HTTP '+r.status);
        const ab=await r.arrayBuffer();
        if(ab.byteLength!==(end-got+1))throw new Error('جزء ناقص '+ab.byteLength);
        buf=new Uint8Array(ab);
      }catch(e){
        lastErr=e;
        if(a<5)await new Promise(z=>setTimeout(z,900*(a+1)));
      }
    }
    if(!buf)throw lastErr||new Error('تعذّر تنزيل الجزء');
    await write(buf);
    got+=buf.length;
    if(onProgress)onProgress(got,total);
  }
  let size=0;try{const st=await FSP.stat({path:path,directory:'DATA'});size=st.size||0;}catch(e){}
  if(size!==total)throw new Error('حجم غير مطابق '+size+' من '+total);
  return size;
}
async function dlNativeStream(url,path,onProgress){
  try{await FSP.mkdir({path:DL_DIR,directory:'DATA',recursive:true});}catch(e){}
  try{await FSP.deleteFile({path:path,directory:'DATA'});}catch(e){}
  const r=await fetch(url);
  if(!r.ok)throw new Error('HTTP '+r.status);
  const total=Number(r.headers.get('content-length')||0);
  let got=0,first=true,buf=new Uint8Array(0);
  const write=async u8=>{
    const b64=u8ToB64(u8);
    if(first){await FSP.writeFile({path:path,directory:'DATA',data:b64,recursive:true});first=false;}
    else{await FSP.appendFile({path:path,directory:'DATA',data:b64});}
  };
  const rd=(r.body&&r.body.getReader)?r.body.getReader():null;
  if(!rd){const ab=await (await r.blob()).arrayBuffer();await write(new Uint8Array(ab));got=ab.byteLength;if(onProgress&&got)onProgress(got,got);}
  else{
    for(;;){
      const st=await rd.read();if(st.done)break;
      got+=st.value.length;
      if(onProgress&&total)onProgress(got,total);
      const m=new Uint8Array(buf.length+st.value.length);m.set(buf);m.set(st.value,buf.length);buf=m;
      if(buf.length>=3145728){await write(buf);buf=new Uint8Array(0);}
    }
    if(buf.length)await write(buf);
  }
  let size=0;try{const s2=await FSP.stat({path:path,directory:'DATA'});size=s2.size||0;}catch(e){}
  if(total&&size!==total)throw new Error('حجم غير مطابق '+size+' من '+total);
  if(!size)throw new Error('ملف فاضي');
  return size;
}
const dlPromises=new Map();
function downloadFile(url,onProgress,agg){
  /* نفس الرابط بيتحمّل مرة واحدة بس: دوسة تانية أو تحميل الكل
     ما يعملوش تنزيلين على نفس الملف يزاحموا بعض ويقفوا عند ٠٪ */
  const running=dlPromises.get(url);
  if(running)return running;
  const p=downloadFileInner(url,onProgress,agg).finally(()=>{dlPromises.delete(url);});
  dlPromises.set(url,p);
  return p;
}
async function downloadFileInner(url,onProgress,agg){
  dlLast=url;dlStages=[];
  const dlKey=(agg&&agg.key)||url;
  const paintAll=(fn)=>{dlBtnsFor(dlKey).forEach(fn);if(agg&&agg.btn&&agg.btn.isConnected&&agg.btn.dataset.url!==dlKey)fn(agg.btn);};
  let lastPaint=0,knownTotal=0;
  if(!dlActive.has(dlKey))dlActive.set(dlKey,agg&&agg.total?Math.min(99,agg.done/agg.total*100):0);
  paintAll(b=>paintDlProgress(b,dlActive.get(dlKey)||0));
  const prog=(g,t)=>{
    if(t>0)knownTotal=t;
    const total=t>0?t:knownTotal;
    const now=Date.now();
    if(total&&(now-lastPaint>120||g>=total)){
      lastPaint=now;
      const pct=agg&&agg.total?((agg.done+(g/total))/agg.total*100):(g/total*100);
      dlActive.set(dlKey,Math.max(dlActive.get(dlKey)||0,Math.min(99,pct)));
      paintAll(b=>paintDlProgress(b,dlActive.get(dlKey)));
    }
    if(onProgress&&total)onProgress(g,total);
  };
  const dlDone=()=>{if(agg){dlActive.set(dlKey,Math.min(99,(agg.done+1)/agg.total*100));paintAll(b=>paintDlProgress(b,dlActive.get(dlKey)));return;}dlActive.delete(dlKey);paintAll(b=>paintDlBtn(b,true));};
  const dlErr=()=>{if(agg)return;dlActive.delete(dlKey);paintAll(b=>paintDlError(b));};
  if(!urlOK(url)){dlErr();dlNote('رابط ناقص',new Error('اللينك نفسه مش كامل — اسم الملف مش موجود'),url,'');throw new Error('العنصر ده مش متوفر');}
  const path=DL_DIR+'/'+urlHash(url)+'.mp3';
  if(DLP&&DLP.enqueueBg){
    /* 0) خدمة الخلفية: يكمل حتى لو خرجت من التطبيق */
    try{
      try{const info=await Promise.race([dlNodeInfo(url),new Promise(r=>setTimeout(()=>r(null),4000))]);
        if(info&&info.size)knownTotal=info.size;}catch(e){}
      const size=await bgDownloadOne(url,prog);
      dlDone();return size;
    }catch(e){dlNote('background-service',e,url,path);}
  }
  if(DLP){
    /* 0b) Android DownloadManager fallback */
    try{
      /* الحجم من الأول: DownloadManager أحيانًا ما بيبعتش total،
         فالنسبة تفضل ٠٪ وهي بتتحمّل فعلًا */
      try{
        const info=await Promise.race([dlNodeInfo(url),new Promise(r=>setTimeout(()=>r(null),4000))]);
        if(info&&info.size)knownTotal=info.size;
      }catch(e){}
      let en=null,lastDmErr=null;
      for(let a=0;a<2&&!en;a++){
        try{en=await DLP.enqueue({url:url,name:urlHash(url),title:'تحميل'});}
        catch(e){lastDmErr=e;await new Promise(z=>setTimeout(z,1200));}
      }
      if(!en)throw lastDmErr||new Error('مش قادر أبدأ التنزيل');
      const size=await dlWait(en.id,prog);
      dlLoad()[url]=en.path;dlSave();dlDiskInvalidate();
      dlDone();
      return size;
    }catch(e){dlNote('DownloadManager',e,url,path);}
  }
  if(FSP){
    /* 1) fetch (browser UA, no CORS issue) then write chunks natively */
    try{
      const size=await dlRangeStream(url,path,prog);
      const uri=await FSP.getUri({path:path,directory:'DATA'});
      dlLoad()[url]=uri.uri;dlSave();dlDiskInvalidate();
      dlDone();
      return size;
    }catch(e){dlNote('fetch+writeFile',e,url,path);}
    /* 2) plugin downloadFile: its `path` is a DIRECTORY and it appends the URL filename */
    try{
      /* البلجن ما بيبعتش تقدم: نتابع حجم الملف على الجهاز عشان النسبة تتحرك */
      let polling=true;
      const poll=(async()=>{while(polling){await new Promise(r=>setTimeout(r,700));if(!polling)break;try{const s=await FSP.stat({path:path,directory:'DATA'});if(s&&s.size)prog(s.size,knownTotal);}catch(e){}}})();
      try{
        await FSP.downloadFile({url:url,path:path,directory:'DATA',recursive:true,headers:{'User-Agent':(navigator&&navigator.userAgent)||'Mozilla/5.0'}});
      }finally{polling=false;}
      let size=0;try{const s2=await FSP.stat({path:path,directory:'DATA'});size=s2.size||0;}catch(e){}
      if(size<MIN_AUDIO_BYTES)throw new Error('حجم صغير '+size);
      const uri=await FSP.getUri({path:path,directory:'DATA'});
      dlLoad()[url]=uri.uri;dlSave();dlDiskInvalidate();
      dlDone();
      return size;
    }catch(e){dlNote('downloadFile',e,url,path);}
  }
  try{const n=await downloadFileWeb(url,prog);dlDone();return n;}
  catch(e){dlNote('fetch+IndexedDB',e,url,path);dlErr();throw e;}
}
async function downloadFileWeb(url,onProgress){
  const r=await fetch(url);
  if(!r.ok)throw new Error('HTTP '+r.status);
  const total=Number(r.headers.get('content-length')||0);
  if(!r.body||!total){const b=await r.blob();await IDB.put(url,b);return b.size;}
  const reader=r.body.getReader();const chunks=[];let got=0;
  for(;;){const {done,value}=await reader.read();if(done)break;chunks.push(value);got+=value.length;if(onProgress)onProgress(got,total);}
  const blob=new Blob(chunks,{type:'audio/mpeg'});await IDB.put(url,blob);return blob.size;
}

/* ---------- تحميل في الخلفية ----------
   القائمة عند الأندرويد (خدمة أمامية بإشعار تقدم): دوس تحميل واخرج من
   التطبيق وهيكمل. قبل كده كان الاستطلاع والإلغاء بعد ٢٠ ثانية والبديل
   جوه الواجهة، فالخروج كان بيوقف التحميل. */
async function bgReconcile(){
  if(!(DLP&&DLP.bgStatus))return null;
  try{
    const st=await DLP.bgStatus({});
    let changed=false;
    (st.done||[]).forEach(d=>{if(d.url&&d.path&&dlLoad()[d.url]!==d.path){dlLoad()[d.url]=d.path;changed=true;}});
    if(changed){dlSave();dlDiskInvalidate();try{markBtns(document);markSurahs();}catch(e){}}
    return st;
  }catch(e){return null;}
}
async function bgDownloadOne(url,prog){
  await DLP.enqueueBg({items:[{url:url,name:urlHash(url),title:'تحميل'}]});
  for(let i=0;i<20000;i++){
    const st=await bgReconcile();
    if(st){
      const d=(st.done||[]).find(x=>x.url===url);
      if(d){const scan=await dlDiskMap();const f=(scan.byPath||{})[d.path];return (f&&f.size)||1;}
      if((st.failed||[]).includes(url))throw new Error('التحميل في الخلفية فشل');
      if(prog&&st.active===urlHash(url)&&st.total>0)prog(st.bytes||0,st.total);
      /* الخدمة خلصت والقائمة فاضية من غير ما يظهر: الملف على الجهاز؟ */
      if(!st.queued&&!st.active){const scan=await dlDiskMap();const f=(scan.files||{})[urlHash(url)+'.mp3'];
        if(f&&f.size>=MIN_AUDIO_BYTES){dlLoad()[url]=f.path;dlSave();return f.size;}
        throw new Error('التحميل في الخلفية ما كملش');}
    }
    await new Promise(r=>setTimeout(r,800));
  }
  throw new Error('التحميل طول قوي');
}
try{setTimeout(()=>{bgReconcile();},2500);
  document.addEventListener('visibilitychange',()=>{if(!document.hidden)bgReconcile();});}catch(e){}

/* تحميل الكل لأي سلسلة: تنزيل واحد يجيب كل الحلقات بالترتيب،
   يتخطى المتحمّل، ويكمل بعد الفشل، ودوسة تانية توقفه. */
let dlAllCancel=false;
async function downloadAllSeries(urls,label,btn){
  const list=[...new Set((urls||[]).filter(u=>u&&urlOK(u)))];
  if(!list.length){toast('مفيش عناصر للتحميل');return;}
  if(btn&&btn.dataset.busy){dlAllCancel=true;toast('هيوقف بعد العنصر الحالي…');return;}
  dlAllCancel=false;
  const orig=btn?btn.textContent:'';
  if(btn)btn.dataset.busy='1';
  if(DLP&&DLP.enqueueBg){
    /* كل السلسلة تتبعت مرة واحدة لخدمة الخلفية: اخرج من التطبيق
       وهي هتكمل بالترتيب مع إشعار تقدم، ودوسة تانية توقفها. */
    const todo=[];
    for(const u of list){if(!(await hasAudio(u)))todo.push(u);}
    const skipped0=list.length-todo.length;
    if(!todo.length){if(btn){delete btn.dataset.busy;btn.textContent=orig||'تحميل الكل';}
      toast('كل '+label+' متحمّل بالفعل');return;}
    await DLP.enqueueBg({items:todo.map(u=>({url:u,name:urlHash(u),title:label}))});
    toast('بيحمّل '+label+' في الخلفية — تقدر تخرج من التطبيق وهيكمل');
    const baseDone=new Set(((await bgReconcile())||{}).done?.map(d=>d.url)||[]);
    for(;;){
      if(dlAllCancel){try{await DLP.cancelBg({});}catch(e){}break;}
      const st=await bgReconcile();
      const doneNow=todo.filter(u=>dlLoad()[u]).length;
      const failedNow=st?todo.filter(u=>(st.failed||[]).includes(u)).length:0;
      const frac=(st&&st.total>0)?Math.min(1,(st.bytes||0)/st.total):0;
      const pctAll=Math.min(100,Math.floor((skipped0+doneNow+failedNow+frac)/list.length*100));
      if(btn)btn.textContent='بيحمّل في الخلفية '+ar(pctAll)+'٪ ('+ar(skipped0+doneNow+failedNow)+'/'+ar(list.length)+') — دوس للإيقاف';
      try{markBtns(document);}catch(e){}
      if(doneNow+failedNow>=todo.length||(st&&!st.queued&&!st.active))break;
      await new Promise(r=>setTimeout(r,1500));
    }
    if(btn){delete btn.dataset.busy;btn.textContent=orig||'تحميل الكل';}
    try{markBtns(document);markSurahs();}catch(e){}
    const doneF=todo.filter(u=>dlLoad()[u]).length;
    toast(dlAllCancel?('وقف — اتحمّل '+ar(skipped0+doneF)+' من '+ar(list.length))
      :('خلص تحميل '+label+': '+ar(skipped0+doneF)+'/'+ar(list.length)+(doneF<todo.length?' — الباقي فشل، دوس تاني يكملهم':'')+' — يشتغل بدون نت'));
    return;
  }
  let done=0,skipped=0,failed=0,bytes=0,curFrac=0;
  const paint=()=>{const pctAll=Math.min(100,Math.floor((done+skipped+failed+curFrac)/list.length*100));
    if(btn)btn.textContent='بيحمّل '+ar(pctAll)+'٪ ('+ar(done+skipped+failed)+'/'+ar(list.length)+') — دوس للإيقاف';};
  paint();toast('بيحمّل كل '+label+' ('+ar(list.length)+')…');
  for(const u of list){
    if(dlAllCancel)break;
    curFrac=0;
    try{
      if(await hasAudio(u)){skipped++;}
      else{bytes+=await downloadFile(u,(g,t)=>{curFrac=t>0?Math.min(1,g/t):0;paint();});done++;}
    }catch(e){failed++;}
    curFrac=0;
    paint();
    try{markBtns(document);}catch(e){}
  }
  if(btn){delete btn.dataset.busy;btn.textContent=orig||'تحميل الكل';}
  try{markBtns(document);markSurahs();}catch(e){}
  toast(dlAllCancel?('وقف — اتحمّل '+ar(done+skipped)+' من '+ar(list.length))
    :('خلص تحميل '+label+': '+ar(done+skipped)+'/'+ar(list.length)+(failed?' — فشل '+ar(failed)+'، دوس تاني يكملهم':'')+' ('+fmtMB(bytes)+') — يشتغل بدون نت'));
}
const fmtMB=b=>ar(((b||0)/1048576).toFixed(1))+' م.ب';

/* ---------- downloaded marks ---------- */
async function idbSet(){try{return new Set(await audioKeys());}catch(e){return new Set();}}
function paintDlBtn(b,done){
  if(!b)return;
  b.classList.remove('busy','err');
  delete b.dataset.pct;
  const host0=b.closest('li, .adh-card');
  const num0=host0&&host0.querySelector('.num');
  clearNumProgress(num0);
  if(num0)num0.classList.toggle('ok',!!done);
  b.classList.toggle('done',!!done);
  b.innerHTML=done?ICON_OK:ICON_DL;
  b.setAttribute('aria-label',done?'متحمّل على الجهاز':'تحميل');
  b.setAttribute('aria-pressed',done?'true':'false');
  const host=b.closest('li, .adh-card');
  const badge=host&&host.querySelector('.ok-badge');
  if(badge)badge.hidden=!done;
}
const ICON_PLAY='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 5v14l11-7z" fill="currentColor"/></svg>';
const ICON_DL='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4v10" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"/><path d="M8 10.5l4 4 4-4" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"/><path d="M5.5 19h13" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"/></svg>';
const ICON_OK='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.2 4.2L19 7" fill="none" stroke="currentColor" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round"/></svg>';
const ICON_ERR='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 6.5v7" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round"/><circle cx="12" cy="17.2" r="1.25" fill="currentColor"/></svg>';
function dlBtnsFor(url){
  try{
    const esc=(window.CSS&&CSS.escape)?CSS.escape(url):String(url).replace(/["\\]/g,'\\$&');
    return [...document.querySelectorAll('.act.dl[data-url="'+esc+'"], .dlbtn[data-url="'+esc+'"]')];
  }catch(e){return [];}
}
function dlBtnFor(url){return dlBtnsFor(url)[0]||null;}
function paintDlProgress(b,pct){
  if(!b)return;
  const p=Math.max(0,Math.min(99,Math.round(pct)));
  if(b.dataset.pct===String(p))return;
  b.dataset.pct=String(p);
  b.classList.remove('done','err');b.classList.add('busy');
  const C=2*Math.PI*15.5;
  b.innerHTML='<span class="dlring"><svg viewBox="0 0 36 36" aria-hidden="true"><circle class="dlring-bg" cx="18" cy="18" r="15.5"/><circle class="dlring-fg" cx="18" cy="18" r="15.5" stroke-dasharray="'+C.toFixed(1)+'" stroke-dashoffset="'+(C*(1-p/100)).toFixed(1)+'"/></svg><span class="dlp">'+ar(p)+'٪</span></span>';
  b.setAttribute('aria-label','جاري التحميل '+ar(p)+'%');
  const host=b.closest('li, .adh-card');
  const badge=host&&host.querySelector('.ok-badge');
  if(badge)badge.hidden=true;
  clearNumProgress(host&&host.querySelector('.num'));
}
/* نسبة التحميل تظهر جوه دايرة رقم السورة نفسها */
function paintNumProgress(host,p){
  const num=host&&host.querySelector('.num');
  if(!num)return;
  if(num.dataset.label===undefined)num.dataset.label=num.textContent;
  num.classList.add('prog');
  num.dataset.pct=String(p);
  num.style.setProperty('--p',p+'%');
  num.innerHTML='<span>'+ar(p)+'٪</span>';
}
function clearNumProgress(num){
  if(!num||!num.classList.contains('prog'))return;
  num.classList.remove('prog');
  num.dataset.pct='';
  num.style.removeProperty('--p');
  if(num.dataset.label!==undefined)num.textContent=num.dataset.label;
}
function paintDlError(b){
  if(!b)return;
  const hostE=b.closest('li, .adh-card');clearNumProgress(hostE&&hostE.querySelector('.num'));
  b.classList.remove('done','busy');b.classList.add('err');
  delete b.dataset.pct;
  b.innerHTML=ICON_ERR;
  b.setAttribute('aria-label','فشل التحميل — اضغط للمحاولة تاني');
}
function actPlayHTML(){return `<button class="act play" type="button" aria-label="تشغيل">${ICON_PLAY}</button>`;}
const ICON_ADD='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"/></svg>';
const ICON_SHARE='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 16V4" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/><path d="M8 8l4-4 4 4" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/><path d="M6 13v6a1.5 1.5 0 0 0 1.5 1.5h9A1.5 1.5 0 0 0 18 19v-6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>';
function actAddHTML(){return `<button class="act add" type="button" aria-label="أضف للقائمة">${ICON_ADD}</button>`;}
function actShareHTML(){return `<button class="act share" type="button" aria-label="شارك السورة">${ICON_SHARE}</button>`;}
function addToPlaylist(n){
  try{
    if(!curReciter||!surahs[n-1])return;
    if(playlist.some(x=>x.r===curReciter.id&&x.s===n)){toast('السورة دي في القائمة بالفعل');return;}
    playlist.push({r:curReciter.id,s:n});store.set('playlist',playlist);
    try{renderPlaylist();}catch(e){}
    toast('اتضافت للقائمة — سورة '+surahs[n-1].name);
  }catch(e){toast('مش قادر أضيف للقائمة');}
}
/* أي حلقة صوتية (درس، سيرة، بخاري) تنضاف للقائمة وتتشارك زي السورة بالظبط */
function addItemToPlaylist(item){
  try{
    const key=item.url||item.title;
    if(playlist.some(x=>x.u===key)){toast('الحلقة دي في القائمة بالفعل');return;}
    playlist.push({u:key,t:item.title,sb:item.sub||''});
    store.set('playlist',playlist);
    try{renderPlaylist();}catch(e){}
    toast('اتضافت للقائمة — '+(item.title||'حلقة'));
  }catch(e){toast('مش قادر أضيف للقائمة');}
}
async function shareItem(item){
  const text=(item.title||'حلقة')+(item.sub?' — '+item.sub:'')+' — تطبيق أشرف، صدقة جارية على أرواح المسلمين والمسلمات';
  const data={title:'تطبيق أشرف',text:text,url:item.url||APP_URL};
  if(navigator.share){try{await navigator.share(data);return;}catch(e){if(e&&e.name==='AbortError')return;}}
  try{await navigator.clipboard.writeText(text+' '+(item.url||APP_URL));toast('اتنسخ النص واللينك');}catch(e){toast('مش قادر أشارك');}
}
async function shareSurah(n){
  const meta=surahs[n-1];if(!meta||!curReciter)return;
  const text='سورة '+meta.name+' بصوت '+curReciter.name+' — تطبيق أشرف، صدقة جارية على أرواح المسلمين والمسلمات';
  const data={title:'تطبيق أشرف',text:text,url:APP_URL};
  if(navigator.share){try{await navigator.share(data);return;}catch(e){if(e&&e.name==='AbortError')return;}}
  try{await navigator.clipboard.writeText(text+' '+APP_URL);toast('اتنسخ النص واللينك');}catch(e){toast('مش قادر أشارك');}
}
function reciterBioText(r){
  const n=(r.surahs||[]).length;
  const style=r.style||'مرتل';
  const rewaya=(r.rewaya||'حفص عن عاصم').split(' - ')[0];
  return 'تلاوة '+(style==='مجود'?'مجوّدة':'مرتّلة')+' كاملة بصوت '+r.name+' برواية '+rewaya+'. '+
    ar(n)+' سورة متاحة للاستماع والتحميل بدون إنترنت، وكل سورة ملف واحد كامل من أولها لآخرها.';
}
function renderReciterHero(){
  if(!curReciter)return;
  const art=$('#recArt');
  if(art){
    const ph=reciterPhoto(curReciter);
    art.innerHTML=ph?('<img src="'+ph+'" alt="'+curReciter.name+'">'):('<span>'+curReciter.name.trim().slice(0,1)+'</span>');
  }
  const nm=$('#reciterName');if(nm)nm.textContent=curReciter.name;
  const mt=$('#recMeta');if(mt)mt.textContent=(curReciter.style||'مرتل')+(curReciter.rewaya?' · '+curReciter.rewaya:'');
  const bio=$('#recBio');if(bio)bio.textContent=reciterBioText(curReciter);
  const rw=$('#recRewaya');
  if(rw){
    const parts=String(curReciter.rewaya||'حفص عن عاصم - مرتل').split(' - ');
    rw.textContent=parts.length>1?(parts[0]+' ('+parts[1]+')'):parts[0];
  }
  const box=$('#recBioBox');if(box)box.classList.remove('open');
  const more=$('#recMore');if(more)more.textContent='عرض المزيد';
}
function actDlHTML(url){return `<button class="act dl" data-url="${url}" type="button" aria-label="تحميل">${ICON_DL}</button>`;}
async function markBtns(root){
  const set=await verifiedSet();
  $$('.act.dl[data-url], .dlbtn[data-url]',root||document).forEach(b=>{if(dlActive.has(b.dataset.url))paintDlProgress(b,dlActive.get(b.dataset.url));else paintDlBtn(b,set.has(b.dataset.url));});
}
async function downloadSurah(n,btn){
  if(curReciter.mode==='surah'){
    const u=reciterSurahURL(n);
    if(!u){toast('السورة دي مش منزّلة بصوت '+curReciter.name+' — جرّب قارئ تاني');return;}
    if(await hasAudio(u)){toast('متحمّل بالفعل');paintDlBtn(btn,true);return;}
    toast('بيحمّل…');
    try{
      const size=await downloadFile(u,(g,t)=>toast('بيحمّل… '+ar(Math.round(g/t*100))+'%'));
      paintDlBtn(btn,true);markSurahs();
      toast('اتحمّل ('+fmtMB(size)+') — هيشتغل بدون نت');
    }catch(e){dlFail(e);}
    return;
  }
  try{
    const s=await loadSurah(n);let bytes=0,done=0;
    const agg={done:0,total:s.ayahs.length,key:'surah:'+curReciter.id+':'+n,btn:btn};
    if(btn){dlActive.set(agg.key,0);paintDlProgress(btn,0);}
    toast('بيحمّل سورة '+surahs[n-1].name+'…');
    for(const a of s.ayahs){
      const u=`${CDN}/${curReciter.folder}/${pad3(n)}${pad3(a.n)}.mp3`;
      if(!(await hasAudio(u))){try{bytes+=await downloadFile(u,null,agg);}catch(e){}}
      done++;agg.done=done;
      dlActive.set(agg.key,Math.min(99,done/s.ayahs.length*100));
    if(btn)paintDlProgress(btn,dlActive.get(agg.key));
      toast('بيحمّل السورة… '+done+'/'+s.ayahs.length);
    }
    dlActive.delete(agg.key);
    if(btn)paintDlBtn(btn,true);
    markSurahs();
    toast('السورة اتحمّلت ('+fmtMB(bytes)+') — تشتغل بدون نت');
  }catch(e){dlFail(e);}
}
async function markSurahs(){
  const set=await verifiedSet();
  const keys=[...set];
  $$('#surahList li[data-n]').forEach(li=>{
    const n=Number(li.dataset.n);
    const meta=surahs[n-1];
    let ok=false;
    if(curReciter.mode==='surah'){
      const u=reciterSurahURL(n);
      ok=!!u&&set.has(u);
      const avail=reciterHasSurah(n);
      li.classList.toggle('unavail',!avail);
      const dbx=li.querySelector('.act.dl');
      if(dbx)dbx.disabled=!avail;
    }else{
      const pre=`${CDN}/${curReciter.folder}/${pad3(n)}`;
      if(meta){
        const have=keys.filter(k=>k.startsWith(pre)).length;
        ok=have>=meta.ayahs;
      }
    }
    const db=li.querySelector('.act.dl');
    if(db){const k=(curReciter.mode==='surah')?db.dataset.url:('surah:'+curReciter.id+':'+n);if(dlActive.has(k))paintDlProgress(db,dlActive.get(k));else paintDlBtn(db,ok);}
    const badge=li.querySelector('.ok-badge');
    if(badge)badge.hidden=!ok;
    li.classList.toggle('dl-ok',ok);
  });
}
async function markAdh(){
  const set=await verifiedSet();
  $$('#adhTypes .adh-card[data-i]').forEach(b=>{
    const x=adhQueue[Number(b.dataset.i)];
    if(!x)return;
    const ok=set.has(`${ARCH}/${ADH_ID}/${encodeURIComponent(x.f)}`);
    b.classList.toggle('dl-ok',ok);
    const db=b.querySelector('.act.dl');
    if(db){if(dlActive.has(db.dataset.url))paintDlProgress(db,dlActive.get(db.dataset.url));else paintDlBtn(db,ok);}
  });
}

/* ---------- player ---------- */
const audio=new Audio();
audio.preload='auto';
const P={items:[],i:0,repeat:0,played:1,pause:0,speed:1,section:null,timer:null,gapTimer:null,gapSeq:0};
function cancelDownloadsGap(){P.gapSeq++;if(P.gapTimer){clearTimeout(P.gapTimer);P.gapTimer=null;}}
const REPEAT_STEPS=[0,2,3,5,-1];
const REPEAT_LABEL=v=>v===0?'تكرار: لا':(v===-1?'تكرار: ∞':'تكرار: ×'+ar(v));

function setPlayIcon(playing){
  $('#pPlayIco').innerHTML=playing
    ?'<rect x="6.5" y="5" width="4" height="14" rx="1.2" fill="currentColor"/><rect x="13.5" y="5" width="4" height="14" rx="1.2" fill="currentColor"/>'
    :'<path d="M8 5v14l11-7z" fill="currentColor"/>';
  $('#pPlay').setAttribute('aria-label',playing?'إيقاف مؤقت':'تشغيل');
  if(window.MC&&MC.playing)MC.playing(playing);
  if('mediaSession' in navigator){try{navigator.mediaSession.playbackState=playing?'playing':'paused';}catch(e){}}
}
function updateRepeatUI(){const b=$('#pRepeat');b.textContent=REPEAT_LABEL(P.repeat);b.classList.toggle('on',P.repeat!==0);}

/* التالي في القائمة (يلف للأول) عشان يتحمّل مسبقًا ويدخل بدون فاصل */
function nextTrackInfo(){
  if(P.repeat!==0||P.section==='adhan'||P.section==='radio'||P.section==='lessons')return null; /* دروس طويلة: تحميل التالي مسبقًا يزاحم البث الحالي فيقف */
  if(!P.items||P.items.length<2)return null;
  const it=P.items[(P.i+1)%P.items.length];
  if(!it||it.live)return null;
  const loc=localSrcFor(it.url);
  return {url:loc||it.url,title:it.title||'',sub:it.sub||'',fallback:loc?it.url:''};
}
const preloadAudio=new Audio();
preloadAudio.preload='auto';
function preloadNextWeb(){
  try{
    const nx=nextTrackInfo();
    if(nx&&preloadAudio.src!==nx.url){preloadAudio.src=nx.url;preloadAudio.load();}
  }catch(e){}
}
function playQueue(items,start,opts){
  cancelDownloadsGap();
  opts=opts||{};
  if(!items||!items.length)return;
  P.items=items;P.i=Math.max(0,Math.min(start||0,items.length-1));
  if(opts.section)P.section=opts.section;
  if(opts.repeat!==undefined)P.repeat=opts.repeat;
  if(opts.pause!==undefined)P.pause=opts.pause;
  showMiniPlayer();
  updateRepeatUI();load(true);
}

function load(autoplay){
  try{loadInner(autoplay);}catch(e){
    setPlayIcon(false);
    toast(P.section==='radio'?'مش قادر أشغّل البث':'مش قادر أشغّل الصوت');
  }
}
function loadInner(autoplay){
  const it=P.items[P.i];if(!it)return;
  it._webTried=false;it._retried=false;
  clearTimeout(P.timer);P.played=1;
  const locSrc=it.live?null:localSrcFor(it.url);
  const idbOnly=!it.live&&!locSrc&&idbOnlyKeys.has(it.url);
  /* المتحمّل يبدأ من ملفه المحلي على طول، مش من النت: البدء من رابط النت
     كان بيطلع «اتأكد من النت» رغم إن الملف موجود على الجهاز. البدء
     متزامن عشان play() تفضل جوه دوسة المستخدم. واللي في IndexedDB
     بس ما يبدأش من النت أصلًا: webPlayUrl بيفتح النسخة المحلية الأول. */
  audio.src=locSrc?webSrcFor(it.url):(idbOnly?'':it.url);audio.playbackRate=P.speed;
  const kick=()=>{
    if(!autoplay)return;
    audio.play().then(()=>setPlayIcon(true)).catch(err=>{
      if(err&&err.name==='NotAllowedError'){setTimeout(()=>{audio.play().then(()=>setPlayIcon(true)).catch(()=>toast('دوس على التشغيل تاني'));},250);}
      else if(!it._retried&&P.section!=='radio'){it._retried=true;$('#pCur').textContent='بيحمّل للاستماع…';setTimeout(()=>{if(P.items[P.i]===it)webPlayUrl(it.url,true);},1500);}
      else{setPlayIcon(false);toast(P.section==='radio'?'مش قادر أشغّل البث — بحاول تاني جوه البرنامج':'مش قادر أشغّل الصوت — جرّب تاني');}
    });
  };
  $('#pTitle').textContent=it.title||'';
  $('#pSub').textContent=it.sub||'';
  const art=$('#pArt');
  if(it.img){art.innerHTML=`<img src="${it.img}" alt="">`;}
  else if(it.initial){art.innerHTML=`<span class="mono">${it.initial}</span>`;}
  else {art.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v10.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/><circle cx="12" cy="16" r="3.2" fill="currentColor"/><path d="M9.5 3h5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>';}
  const live=!!it.live;
  $('#pSeek').disabled=live;$('#pSeek').value=0;
  $('#pCur').textContent='0:00';
  $('#pDur').textContent=live?'مباشر':(it.dur?fmt(it.dur):'0:00');
  setPlayIcon(false);onTrack(it);
  const pOpen=$('#pOpen');
  if(pOpen){pOpen.hidden=true;} /* البث يشتغل جوه البرنامج، مفيش مشغل خارجي */
  const pDiag=$('#pDiag'),pDiagBox=$('#pDiagBox');
  /* زر التفاصيل متاح لكل حاجة: بيوري حالة المشغّل الحقيقية لو حصلت مشكلة */
  if(pDiag)pDiag.hidden=false;
  if(pDiagBox)pDiagBox.hidden=true;
  audio.volume=1;
  if(window.MC){
    try{
      if(it.live){MC.stop&&MC.stop();}
      else if(MC.track)MC.track(it.title||'',it.sub||'');
    }catch(e){}
  }
  if(P.section==='seerah-badr'&&P.items[P.i]&&P.items[P.i].n)store.set('lastSeerah',{series:(SERIES[curSeries]||{}).id,i:P.i,t:P.items[P.i].title});
  syncPlayerDl();
  if('mediaSession' in navigator){try{
    navigator.mediaSession.setActionHandler('previoustrack',()=>prev());
    navigator.mediaSession.setActionHandler('nexttrack',()=>next(false));
    navigator.mediaSession.setActionHandler('play',()=>togglePlay());
    navigator.mediaSession.setActionHandler('pause',()=>togglePlay());
  }catch(e){}}
  if('mediaSession' in navigator){try{navigator.mediaSession.metadata=new MediaMetadata({title:it.title||'',artist:it.sub||'',album:'Ashraf',artwork:[{src:new URL('assets/portrait.jpg',location.href).href,sizes:'512x512',type:'image/jpeg'}]});}catch(e){}}
  /* بث أرشيف (دروس/تفسير/بخاري/سيرة): المشغّل الأصلي بيفشل على الملفات
     العملاقة دي والاحتياطي بييجي بره دوسة المستخدم فيترفض، فالتراك ما
     بيشتغلش إلا بعد التحميل. البث يبدأ بمشغّل الويب جوه الدوسة نفسها،
     والنسخة المتحمّلة بس هي اللي تروح للمشغّل الأصلي في الخلفية. */
  const archiveStream=!locSrc&&/archive\.org\//i.test(it.url||'');
  const skipNative=noNativeOnce||P.section==='adhan'||idbOnlyKeys.has(it.url)||archiveStream;
  if(skipNative){stopNativeUi();try{if(window.NAudio&&NAudio.active)NAudio.stop();}catch(e){}}
  if(noNativeOnce)noNativeOnce=false;
  if(!skipNative&&window.NAudio&&(NAudio.canUse(it)||locSrc)){
    /* التشغيل بقى في خدمة أصلية عشان يكمل بعد الخروج من التطبيق */
    try{audio.pause();audio.removeAttribute('src');audio.load();}catch(e){}
    if(NAudio.start(locSrc||it.url,it.title||'',it.sub||'',function(){if(it.live&&!radioAltRetry())toast('مش قادر أشغّل البث — دوس تشغيل تاني',6000);},it.url,nextTrackInfo())){
      setPlayIcon(true);
      $('#pSeek').disabled=false;$('#pCur').textContent='بيجهّز…';$('#pDur').textContent=it.dur?fmt(it.dur):'';
      setRemaining(-1);
      startNativeUi();
      try{NAudio.watch(function(){ $('#pCur').textContent='0:00'; },function(){ $('#pCur').textContent='بيحمّل للاستماع…'; });}catch(e){}
      return;
    }
  }
  preloadNextWeb();
  if(idbOnly&&autoplay){$('#pCur').textContent='بيجهّز النسخة المحمّلة…';webPlayUrl(it.url,true);}
  else kick();
  /* نسخة IndexedDB: تتبدل وتشتغل حتى لو محاولة النت وقفت قبلها */
  if(!it.live&&!locSrc){
    resolveSrc(it.url).then(src=>{
      if(P.items[P.i]!==it)return;
      if(!src||src===it.url||src===audio.src)return;
      const t=audio.currentTime,was=!audio.paused;
      audio.src=src;
      try{audio.currentTime=t;}catch(e){}
      if(was||autoplay)audio.play().then(()=>setPlayIcon(true)).catch(()=>toast('دوس على زر التشغيل ▶'));
    }).catch(()=>{});
    /* فهرسه ضاع بس ملفه على الجهاز: نرجّع الفهرس ونشغّل محلي
       بدل ما نفضل على النت ونطلع خطأ «اتأكد من النت» */
    if(!it._dlRecovered){
      it._dlRecovered=true;
      hasAudio(it.url).then(ok=>{
        if(!ok||P.items[P.i]!==it||!(audio.paused||audio.error))return;
        if(localSrcFor(it.url))load(true);
        else if(idbOnlyKeys.has(it.url)&&!String(audio.src||'').startsWith('blob:'))webPlayUrl(it.url,true);
      }).catch(()=>{});
    }
  }
}
/* live stream watchdog: if nothing arrives in 9s try the alternate url, then offer external */
let liveTimer=null,liveTries=0;
function radioAltRetry(){
  const it=P.items[P.i];
  if(!it||!it.live||P.section!=='radio')return false;
  const alts=it.alts||[];
  if((it.alt||0)>=alts.length)return false;
  it.url=alts[it.alt];it.alt=(it.alt||0)+1;
  toast('بحاول مصدر تاني للبث جوه البرنامج…');
  load(true);watchLive();
  return true;
}
function watchLive(){
  clearInterval(liveTimer);liveTries=0;
  liveTimer=setInterval(async()=>{
    const it=P.items[P.i];
    if(!it||!it.live||P.section!=='radio'){clearInterval(liveTimer);return;}
    updateDiag();
    if(window.NAudio&&NAudio.active&&NAudio.pos){
      try{const st=await NAudio.pos();if(st&&(st.ms>300||st.playing)){liveTries=0;return;}}catch(e){}
    }else if(audio.readyState>=2&&audio.currentTime>0){liveTries=0;return;}
    liveTries++;
    if(liveTries>=12){
      clearInterval(liveTimer);
      if(!radioAltRetry())toast('البث مش بيوصل — اتأكد من النت ودوس تشغيل تاني',6000);
    }
  },1000);
}
function updateDiag(){
  const box=$('#pDiagBox');if(!box||box.hidden)return;
  if(window.NAudio&&NAudio.active&&NAudio.diag){
    NAudio.diag().then(d=>{
      if(!d)return;
      box.textContent='native: playing='+d.playing+' pos='+Math.round((d.posMs||0)/1000)+'s dur='+Math.round((d.durMs||0)/1000)+
        's err='+(d.error||'-')+' src='+String(d.src||'').slice(0,60);
    }).catch(()=>{});
    return;
  }
  const b=audio.buffered&&audio.buffered.length?audio.buffered.end(0):0;
  box.textContent='rs='+audio.readyState+' ns='+audio.networkState+' t='+audio.currentTime.toFixed(1)+
    ' buf='+b.toFixed(1)+' err='+(audio.error?audio.error.code:'-')+' vol='+audio.volume+
    ' paused='+audio.paused+' src='+(audio.currentSrc||audio.src).slice(0,70);
}
/* unlock the audio element on the first touch (WebView gesture rule) */
let audioUnlocked=false;
function unlockAudio(){
  if(audioUnlocked)return;
  /* لو المشغّل الأصلي هو اللي بيشغّل، المقطع الصامت ده بيدخل ياخد تركيز الصوت
     من اللاعب نفسه فيوقف التشغيل. بنستنى لما نحتاج المشغّل بتاع الويب فعلاً. */
  if(window.NAudio&&NAudio.active)return;
  audioUnlocked=true;
  document.removeEventListener('touchstart',unlockAudio);
  document.removeEventListener('click',unlockAudio);
  try{
    const a=new Audio();
    a.src='data:audio/wav;base64,UklGRiQAAABXQVZFZm10IBAAAAABAAEAESsAACJWAAACABAAZGF0YQAAAAA=';
    a.play().catch(()=>{});
  }catch(e){}
}
document.addEventListener('touchstart',unlockAudio,{passive:true});
document.addEventListener('click',unlockAudio);
/* ملفات الشعراوي القديمة MP3 وOGG الاتنين بتردد ٨٠٠٠Hz وأندرويد مش بيفكّهم،
   فاتبدّلت بمصدر MP3 أصلي ٤٤١٠٠/٤٨٠٠٠Hz. تبديل الامتداد يفضل بس للعناصر
   القديمة اللي ليها نسخة تانية فعلًا، عشان ما نطلبش .ogg مش موجودة. */
function altExtUrl(u){
  if(!/Khwater\.El-Sharawy|khaled_alridwany_20171116/.test(u||''))return null;
  if(/\.mp3(\?|$)/i.test(u||''))return u.replace(/\.mp3(\?|$)/i,'.ogg$1');
  if(/\.ogg(\?|$)/i.test(u||''))return u.replace(/\.ogg(\?|$)/i,'.mp3$1');
  return null;
}
/* نسخة IndexedDB بس (زي نونية القحطاني ٤٠ ميجا): تتنقل لملف حقيقي
   على الجهاز بعد ما تشتغل، عشان المشغّل الأصلي والخلفية والعربية
   يفتحوها من مسار محلي، والفهرس يرجع بدل ما تفضل ✓ من غير مسار. */
const idbMigrating=new Set();
async function migrateIdbToFile(url){
  if(!FSP||dlLoad()[url]||idbMigrating.has(url))return;
  idbMigrating.add(url);
  try{
    const blob=await IDB.get(url);
    if(!blob||blob.size<MIN_AUDIO_BYTES)return;
    const path=DL_DIR+'/'+urlHash(url)+'.mp3';
    try{await FSP.mkdir({path:DL_DIR,directory:'DATA',recursive:true});}catch(e){}
    const CH=1048576;let first=true;
    for(let off=0;off<blob.size;off+=CH){
      const buf=new Uint8Array(await blob.slice(off,Math.min(off+CH,blob.size)).arrayBuffer());
      const b64=u8ToB64(buf);
      if(first){await FSP.writeFile({path:path,directory:'DATA',data:b64,recursive:true});first=false;}
      else await FSP.appendFile({path:path,directory:'DATA',data:b64});
    }
    let size=0;try{const st=await FSP.stat({path:path,directory:'DATA'});size=st.size||0;}catch(e){}
    if(size!==blob.size)return;
    const uri=await FSP.getUri({path:path,directory:'DATA'});
    dlLoad()[url]=uri.uri;dlSave();dlDiskInvalidate();
    idbOnlyKeys.delete(url);
    try{syncLocalIndex(dlLoad(),null);}catch(e){}
    try{await IDB.del(url);}catch(e){}
    try{markBtns(document);}catch(e){}
  }catch(e){}finally{idbMigrating.delete(url);}
}
function webPlayUrl(url,allowAlt,_stage){
  /* المتحمّل الأول فعلًا: ملف محلي، بعده IndexedDB، وبعده بس النت.
     قبل كده مرحلة ٠ كانت بتبدأ من رابط النت لو مفيش ملف محلي،
     فاللي متحمّل في IndexedDB بس (✓ ظاهرة و«متحمّل بالفعل») يفشل
     بثه من أرشيف ويطلع «اتأكد من النت» وهو موجود على الجهاز. */
  const stage=_stage||0;
  const local=webSrcFor(url);
  if(stage===9){setPlayIcon(false);
    toast((local||idbOnlyKeys.has(url))?'النسخة المحمّلة مش شغالة — دوس تحميل تاني وانت على النت'
      :'مش قادر أشغّل الصوت دلوقتي — اتأكد من النت ودوس تشغيل تاني',5000);
    return Promise.resolve();}
  if(stage===0&&!local)return webPlayUrl(url,allowAlt,1);
  let src=url;
  if(stage===0)src=local;
  else if(stage===1){
    return resolveSrc(url).then(s=>{
      if(s&&s!==url&&s!==local)return webPlayUrl(url,allowAlt,3,s);
      return webPlayUrl(url,allowAlt,2);
    }).catch(()=>webPlayUrl(url,allowAlt,2));
  }
  else if(stage===3)src=arguments[3]||url;
  audio.src=src;audio.playbackRate=P.speed;
  return audio.play().then(()=>{
    setPlayIcon(true);
    if(stage===3&&String(src).startsWith('blob:'))migrateIdbToFile(url);
  }).catch(err=>{
    if(err&&err.name==='NotAllowedError'){setPlayIcon(false);toast('دوس على زر التشغيل ▶');return;}
    if(stage===0)return webPlayUrl(url,allowAlt,1);
    if(stage===3){
      /* نسخة IndexedDB ما فتحتش: النت آخر حل لو موجود، وغير كده
         الرسالة تقول إن المتحمّلة مش شغالة مش «اتأكد من النت» */
      if(navigator.onLine)return webPlayUrl(url,allowAlt,2);
      return webPlayUrl(url,false,9);
    }
    const alt=allowAlt?altExtUrl(url):null;
    if(alt&&src!==alt){
      audio.src=alt;
      return audio.play().then(()=>setPlayIcon(true)).catch(()=>webPlayUrl(url,false,9));
    }
    return webPlayUrl(url,false,9);
  });
}
function togglePlay(){
  if(!P.items.length)return;
  if(P.gapTimer){cancelDownloadsGap();setPlayIcon(false);return;}
  if(window.NAudio&&NAudio.active){
    const on=$('#pPlay').getAttribute('aria-label')==='إيقاف مؤقت';
    if(on){NAudio.pause();setPlayIcon(false);}else{NAudio.resume();setPlayIcon(true);}
    return;
  }
  if(audio.paused){
    const it=P.items[P.i];
    /* لو المشغّل الأصلي فشل ومسح المصدر، نرجّعه هنا جوه دوسة المستخدم
       نفسها (الويب فيو بيرفض التشغيل بره الدوسة) */
    const local=it?webSrcFor(it.url):null;
    if(it&&(!audio.src||audio.error||(local&&audio.src!==local)
      ||(idbOnlyKeys.has(it.url)&&!String(audio.src||'').startsWith('blob:'))))webPlayUrl(it.url,true);
    else audio.play().then(()=>setPlayIcon(true)).catch(()=>{
      if(it)webPlayUrl(it.url,true);else toast('مش قادر أشغّل الصوت دلوقتي');
    });
  }
  else{audio.pause();setPlayIcon(false);}
}
function next(auto){
  /* بدون فاصل: التالي يدخل في نفس الثانية (ألغى فاصل الثانية بتاع التنزيلات) */
  cancelDownloadsGap();
  if(P.i<P.items.length-1){P.i++;load(true);}
  else if(auto){
    if(P.section==='quran'&&surahQueue&&surahQueue.n<114){
      let n=surahQueue.n;
      while(n<114){n++;if(reciterHasSurah(n)){surahQueue.n=n;playSurah(n,1,true);return;}}
    }
    /* أي قائمة تشغيل تكمّل لوحدها: آخر عنصر يرجع للأول (الأذان والبث المباشر لأ) */
    if(P.items.length>1&&P.section!=='adhan'&&P.section!=='radio'){P.i=0;load(true);return;}
    setPlayIcon(false);
  }
  else if(P.items.length>1){P.i=0;load(true);}
}
function prev(){
  cancelDownloadsGap();
  if(window.NAudio&&NAudio.active){
    if(P.i>0){P.i--;load(true);}else if(P.items.length>1){P.i=P.items.length-1;load(true);}else{try{NAudio.seek(0);}catch(e){}}
    return;
  }
  if(audio.currentTime>3){audio.currentTime=0;return;}
  if(P.i>0){P.i--;load(true);}
  else if(P.items.length>1){P.i=P.items.length-1;load(true);}
}

audio.addEventListener('timeupdate',()=>{
  if(P.section==='radio')updateDiag();
  const d=audio.duration;
  if(isFinite(d)&&d>0){$('#pSeek').value=Math.round((audio.currentTime/d)*1000);$('#pDur').textContent=fmt(d);setRemaining(d-audio.currentTime);}
  $('#pCur').textContent=fmt(audio.currentTime);
});
/* الوقت المتبقي بصيغة د:ث */
function setRemaining(sec){
  const el=$('#pRem');if(!el)return;
  if(!isFinite(sec)||sec<0){el.textContent='—';return;}
  el.textContent=fmt(Math.max(0,Math.round(sec)));
}
/* المشغّل الأصلي هو اللي بيشغّل: نحدّث الساعة والشريط منه كل نص ثانية */
let nativeUiTimer=null,nativeDurMs=0;
function stopNativeUi(){if(nativeUiTimer){clearInterval(nativeUiTimer);nativeUiTimer=null;}}
function startNativeUi(){
  stopNativeUi();
  nativeUiTimer=setInterval(async()=>{
    if(!(window.NAudio&&NAudio.active)){stopNativeUi();return;}
    try{
      const st=await NAudio.pos();if(!st)return;
      const ms=Math.max(0,st.ms||0),dur=Math.max(0,st.dur||0);
      nativeDurMs=dur;
      $('#pCur').textContent=fmt(ms/1000);
      if(dur>0){
        $('#pDur').textContent=fmt(dur/1000);
        $('#pSeek').value=Math.round((ms/dur)*1000);
        setRemaining((dur-ms)/1000);
      }
    }catch(e){}
  },500);
}
audio.addEventListener('loadedmetadata',()=>{if(isFinite(audio.duration)&&!P.items[P.i]?.live)$('#pDur').textContent=fmt(audio.duration);});
audio.addEventListener('ended',()=>{
  if(P.section==='adhan'){
    if(resumeAfterAdhan())return;
  }
  if(P.repeat!==0){
    P.played++;
    const more=P.repeat===-1||P.played<=P.repeat;
    if(more){
      onTrack(P.items[P.i]);
      const wait=P.pause*1000;
      const go=()=>{audio.currentTime=0;audio.play().then(()=>setPlayIcon(true)).catch(()=>{});};
      if(wait)P.timer=setTimeout(go,wait);else go();
      return;
    }
  }
  next(true);
});
audio.addEventListener('error',()=>{
  /* لو الخدمة الأصلية هي اللي بتشغّل، الـ audio مش هو المشغّل — بلاش بلاغ غلط */
  if(window.NAudio&&NAudio.active)return;
  setPlayIcon(false);
  const code=audio.error?audio.error.code:0;
  if(P.section==='radio'){
    if(!navigator.onLine){toast('محتاج اتصال بالإنترنت — البث مش بيشتغل أوفلاين');return;}
    if(radioAltRetry())return;
    toast(code===4?'البث ده مش مدعوم على الجهاز':'مش قادر أشغّل البث (خطأ '+code+') — دوس تشغيل تاني',5000);
    return;
  }
  if(P.items.length)toast('الملف مش راضي يفتح — جرّب حاجة تانية');
});
let lastStall=0;
audio.addEventListener('stalled',()=>{
  if(P.section!=='radio')return;
  const now=Date.now();if(now-lastStall<25000)return;lastStall=now;
  toast('الشبكة ضعيفة — بحاول أرجع البث');
});

$('#pPlay').addEventListener('click',togglePlay);
$('#pNext').addEventListener('click',()=>next(false));
$('#pPrev').addEventListener('click',prev);
/* المشغل المصغر ظاهر دايمًا طول ما فيه تشغيل عشان محمد يعرف إيه شغال؛
   ✕/الرجوع بيصغّره بس وما يخفيهوش، والدوس على العنوان يكبّره.
   الإيقاف الحقيقي وإخفاؤه من زر ■ بس. */
function showMiniPlayer(){
  const pl=$('#player');pl.hidden=false;pl.classList.add('mini');
  document.body.classList.add('has-player');
  const c=$('#pClose');if(c){c.textContent='⌃';c.setAttribute('aria-label','تكبير المشغل');}
}
function expandPlayer(){
  const pl=$('#player');pl.hidden=false;pl.classList.remove('mini');
  document.body.classList.add('has-player');
  const c=$('#pClose');if(c){c.textContent='⌄';c.setAttribute('aria-label','تصغير المشغل');}
}
$('#pClose').addEventListener('click',()=>{
  if($('#player').classList.contains('mini'))expandPlayer();else showMiniPlayer();
});
const pInfoEl=document.querySelector('.p-info');
if(pInfoEl)pInfoEl.addEventListener('click',()=>{
  if($('#player').classList.contains('mini'))expandPlayer();else showMiniPlayer();
});
$('#pStop').addEventListener('click',()=>{
  cancelDownloadsGap();
  stopNativeUi();nativeDurMs=0;
  try{if(window.NAudio&&NAudio.active)NAudio.stop();}catch(e){}
  try{audio.pause();}catch(e){}
  try{audio.removeAttribute('src');audio.load();}catch(e){}
  setPlayIcon(false);
  $('#player').hidden=true;document.body.classList.remove('has-player');
  try{if(window.MC&&MC.stop)MC.stop();}catch(e){}
});
const pDiagBtn=$('#pDiag');
if(pDiagBtn)pDiagBtn.addEventListener('click',()=>{
  const box=$('#pDiagBox');if(!box)return;
  box.hidden=!box.hidden;updateDiag();
});
$('#pSeek').addEventListener('input',e=>{
  const v=Number(e.target.value)||0;
  if(window.NAudio&&NAudio.active&&NAudio.seek){
    const d=(nativeDurMs>0)?(nativeDurMs/1000):((isFinite(audio.duration)&&audio.duration>0)?audio.duration:(P.items[P.i]&&P.items[P.i].dur)||0);
    if(d>0)NAudio.seek((v/1000)*d*1000);
    return;
  }
  const d=audio.duration;if(isFinite(d)&&d>0)audio.currentTime=(v/1000)*d;
});
$('#pRepeat').addEventListener('click',()=>{const i=REPEAT_STEPS.indexOf(P.repeat);P.repeat=REPEAT_STEPS[(i+1)%REPEAT_STEPS.length];updateRepeatUI();});
$('#pSpeed').addEventListener('click',()=>{const s=[1,0.75,1.25,1.5];P.speed=s[(s.indexOf(P.speed)+1)%s.length];audio.playbackRate=P.speed;$('#pSpeed').textContent=(P.speed===1?'1':P.speed)+'×';});
if('mediaSession' in navigator){try{
  navigator.mediaSession.setActionHandler('play',()=>togglePlay());
  navigator.mediaSession.setActionHandler('pause',()=>togglePlay());
  navigator.mediaSession.setActionHandler('nexttrack',()=>next(false));
  navigator.mediaSession.setActionHandler('previoustrack',prev);
  navigator.mediaSession.setActionHandler('stop',()=>{const b=$('#pStop');if(b)b.click();});
}catch(e){}}

function onTrack(it){
  $$('.list li.playing').forEach(li=>li.classList.remove('playing'));
  if(it.domId){const li=document.getElementById(it.domId);if(li)li.classList.add('playing');}
  const ms=$('#msText');
  if(ms&&it.meta&&it.meta.surah&&Number(ms.dataset.surah)===it.meta.surah){
    $$('.ayah.playing',ms).forEach(a=>a.classList.remove('playing'));
    const sp=ms.querySelector(`.ayah[data-n="${it.meta.ayah}"]`);
    if(sp){sp.classList.add('playing');const r=sp.getBoundingClientRect();
      if(r.top<90||r.bottom>window.innerHeight-190)sp.scrollIntoView({block:'center',behavior:'smooth'});}
  }
}

/* ---------- download button ---------- */
async function syncPlayerDl(){
  const b=$('#pDl'),it=P.items[P.i];
  if(!b)return;
  if(!it||it.live){paintDlBtn(b,false);b.disabled=!!it&&!!it.live;return;}
  b.disabled=false;
  if(dlActive.has(it.url))paintDlProgress(b,dlActive.get(it.url));else paintDlBtn(b,await hasAudio(it.url));
}
$('#pDl').addEventListener('click',async()=>{
  const it=P.items[P.i];if(!it)return;
  if(it.live){toast('البث المباشر مش بيتحمّل');return;}
  if(await hasAudio(it.url)){toast('متحمّل بالفعل — بيشتغل أوفلاين');paintDlBtn($('#pDl'),true);return;}
  toast('بيحمّل…');
  try{
    paintDlProgress($('#pDl'),0);
    const size=await downloadFile(it.url,(g,t)=>{paintDlProgress($('#pDl'),t?g/t*100:0);toast('بيحمّل… '+ar(Math.round(g/t*100))+'%');});
    paintDlBtn($('#pDl'),true);
    markBtns(document);markSurahs();markAdh();
    toast('اتحمّل ('+fmtMB(size)+') — هيشتغل بدون نت');
  }catch(e){dlFail(e);}
});

/* ---------- data ---------- */
async function getJSON(url){const r=await fetch(url,{cache:'no-cache'});if(!r.ok)throw new Error('HTTP '+r.status);return r.json();}
async function loadSurah(n){if(surahCache.has(n))return surahCache.get(n);const d=await getJSON('data/s/'+n+'.json');surahCache.set(n,d);return d;}

/* ---------- quran list ---------- */
function renderSurahs(filter){
  try{renderReciterHero();}catch(e){}
  const q=(filter||'').trim();
  let items=surahs.filter(s=>!q||s.name.includes(q)||s.en.toLowerCase().includes(q.toLowerCase())||String(s.n)===q);
  if(curReciter&&curReciter.mode==='surah')items=items.filter(s=>reciterHasSurah(s.n));
  const note=$('#srCount');
  if(note)note.textContent=(curReciter&&curReciter.mode==='surah')?`${ar(items.length)} سورة متاحة بصوت ${curReciter.name}`:'';
  const list=$('#surahList');
  list.innerHTML=items.map(s=>`<li data-n="${s.n}" id="sr-${s.n}">
      <span class="num">${ar(s.n)}</span>
      <span class="row-main"><span class="row-title">سورة ${s.name}<span class="ok-badge" hidden>✓</span></span>
      <span class="row-sub">${s.type} · ${ar(s.ayahs)} ${s.ayahs<11?'آيات':'آية'} · صفحة ${ar(s.page)}</span></span>
      ${actAddHTML()}
      ${actShareHTML()}
      ${actPlayHTML()}
      ${actDlHTML(curReciter.mode==='surah'?(reciterSurahURL(s.n)||('surah:'+s.n)):('surah:'+s.n))}
    </li>`).join('')||'<li><span class="row-main"><span class="row-title">مفيش سورة بالاسم ده</span></span></li>';
  $$('#surahList li[data-n]').forEach(li=>{
    li.addEventListener('click',()=>playSurah(Number(li.dataset.n),1));
    const pb=li.querySelector('.act.play');if(pb)pb.addEventListener('click',ev=>{ev.stopPropagation();playSurah(Number(li.dataset.n),1);});
    const db=li.querySelector('.act.dl');if(db)db.addEventListener('click',async ev=>{ev.stopPropagation();await downloadSurah(Number(li.dataset.n),db);});
    const ab=li.querySelector('.act.add');if(ab)ab.addEventListener('click',ev=>{ev.stopPropagation();addToPlaylist(Number(li.dataset.n));});
    const shb=li.querySelector('.act.share');if(shb)shb.addEventListener('click',ev=>{ev.stopPropagation();shareSurah(Number(li.dataset.n));});
  });
  markSurahs();
}

/* مؤشر للاختبارات: حالة زر التحميل لسورة معيّنة كما هي على الشاشة */
/* تشخيص للاختبارات: إيه اللي السكان شايفه للملف ده */
window.dlScanFor=function(u,cb){
  dlDiskMap().then(function(scan){
    var p='';try{p=dlLoad()[u]||'';}catch(e){}
    var rec=byPath(scan,p)||(scan.files||{})[baseName(p)]||null;
    try{cb(JSON.stringify({p:p,dirs:scan.dirs,n:Object.keys(scan.files||{}).length,rec:rec}));}catch(e){cb('ERR '+e.message);}
  }).catch(function(e){cb('ERR '+((e&&e.message)||e));});
  return 'go';
};
window.dlMarkState=function(n){
  const li=document.getElementById('sr-'+n);
  const b=li&&li.querySelector('.act.dl');
  const g=li&&li.querySelector('.ok-badge');
  const num=li&&li.querySelector('.num');
  let u='';try{u=reciterSurahURL(n)||'';}catch(e){}
  return JSON.stringify({url:u,done:!!(b&&b.classList.contains('done')),
    busy:!!(b&&b.classList.contains('busy')),aria:(b&&b.getAttribute('aria-label'))||'',
    badge:!!(g&&!g.hidden),num:(num&&num.textContent)||'',mapped:!!(u&&dlLoad()[u])});
};
let surahQueue=null;
function reciterSurahURL(n){
  if(curReciter.mode!=='surah')return `${CDN}/${curReciter.folder}/${pad3(n)}${pad3(1)}.mp3`;
  if(curReciter.files){
    const f=curReciter.files.find(x=>x.n===n);
    return f?`${curReciter.base}${encodeURIComponent(f.f)}`:null;
  }
  return `${curReciter.base}${pad3(n)}.mp3`;
}
function reciterHasSurah(n){
  if(curReciter.mode!=='surah')return true;
  return Array.isArray(curReciter.surahs)&&curReciter.surahs.indexOf(n)>=0;
}
async function playSurah(n,ayah,keepQueue){
  if(curReciter.mode==='surah'){
    if(!reciterHasSurah(n)){toast('السورة دي مش منزّلة بصوت '+curReciter.name+' — جرّب قارئ تاني');return;}
    surahQueue=null;
    /* القائمة كل السور اللي بعدها (وبتلف للأول) عشان اللي بعدها تتحمّل
       مسبقًا وتدخل في نفس الثانية ما تخلص، بدون أي فاصل */
    const avail=[];
    for(let k=0;k<114;k++){const m=((n-1+k)%114)+1;if(reciterHasSurah(m))avail.push(m);}
    const items=avail.map(m=>({url:reciterSurahURL(m),title:'سورة '+surahs[m-1].name,
      sub:curReciter.name,meta:{surah:m,ayah:1},domId:'sr-'+m,
      initial:curReciter.name.trim().slice(0,1)}));
    playQueue(items,0,{section:'quran'});
    store.set('lastQuran',{surah:n,ayah:1});
    return;
  }
  if(!keepQueue)surahQueue={n:n};
  try{
    const s=await loadSurah(n);const meta=surahs[n-1];
    const items=s.ayahs.map(a=>({url:`${CDN}/${curReciter.folder}/${pad3(n)}${pad3(a.n)}.mp3`,
      title:'سورة '+meta.name,sub:`الآية ${ar(a.n)} · ${curReciter.name}`,meta:{surah:n,ayah:a.n},domId:'sr-'+n,initial:curReciter.name.trim().slice(0,1)}));
    playQueue(items,Math.max(0,(ayah||1)-1),{section:'quran'});
    store.set('lastQuran',{surah:n,ayah:ayah||1});
  }catch(e){toast('مش قادر أحمّل السورة — اتأكد من النت وجرّب تاني');}
}
function playReciterAll(){
  let start=1;
  if(curReciter.mode==='surah'){
    const av=Array.isArray(curReciter.surahs)?curReciter.surahs:[];
    if(!av.length){toast('مفيش سور متاحة بصوت '+curReciter.name);return;}
    start=av[0];
  }
  surahQueue={n:start};
  toast('بلاي ليست '+curReciter.name+' — كل السور');
  playSurah(start,1,true);
}
/* كام سورة متاحة بصوت القارئ ده */
function reciterCountText(r){
  const n=Array.isArray(r.surahs)?r.surahs.length:114;
  return n>=114?'١١٤ سورة':`${ar(n)} سورة متاحة`;
}
function renderReciters(filter){
  const q=(filter||'').trim();
  const items=reciters.filter(r=>!q||r.name.includes(q)||(r.style||'').includes(q)||(r.rewaya||'').includes(q));
  const row=r=>`<li data-id="${r.id}">
      ${reciterPhoto(r.name)?`<span class="p-art"><img src="${reciterPhoto(r.name)}" alt=""></span>`:`<span class="num">${r.name.trim().slice(0,1)}</span>`}
      <span class="row-main"><span class="row-title">${r.name}</span><span class="row-sub">${r.style} · ${reciterCountText(r)}</span></span>
      ${curReciter&&curReciter.id===r.id?'<span class="row-dur">مختار</span>':''}
    </li>`;
  let html='';
  [{era:'new',t:'القراء الجدد'},{era:'old',t:'القراء القدام'}].forEach(g=>{
    const arr=items.filter(r=>(r.era||'new')===g.era)
      .sort((a,b)=>a.name.localeCompare(b.name,'ar'));
    if(!arr.length)return;
    html+=`<li class="rg-head"><b>${g.t}</b><span>${ar(arr.length)}</span></li>`+arr.map(row).join('');
  });
  $('#reciterList').innerHTML=html||'<li class="rg-head"><b>مفيش قارئ بالاسم ده</b></li>';
  $$('#reciterList li').forEach(li=>li.addEventListener('click',()=>{
    if(!li.dataset.id)return;
    curReciter=reciters.find(r=>r.id===li.dataset.id);
    store.set('reciter',curReciter.id);
    try{upgradePageHeroes();}catch(e){}
  try{renderAudioLessons();}catch(e){}
  $('#reciterName').textContent=curReciter.name;
    $('#sheet').hidden=true;toast('القارئ: '+curReciter.name);
  }));
}

/* ---------- mushaf ---------- */
let msFont=26;
function applyFontSize(){const el=$('#msText');if(el)el.style.setProperty('--ms-size',msFont+'px');}
async function renderMushaf(n){
  const body=$('#msText'),head=$('#msHead');
  head.innerHTML='<span class="sname">…</span>';body.innerHTML='<div class="ms-empty">بيحمّل…</div>';
  body.dataset.surah=n;$('#msSelect').value=String(n);
  try{
    const s=await loadSurah(n);const meta=surahs[n-1];
    head.innerHTML=`<span class="sname">سورة ${meta.name}</span><span class="smeta">${meta.type} · ${ar(meta.ayahs)} آية · تبدأ صفحة ${ar(meta.page)}</span>`;
    const bas=(n!==1&&n!==9)?'<div class="ms-basmala">بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ</div>':'';
    body.innerHTML=bas+s.ayahs.map(a=>`<span class="ayah" data-n="${a.n}">${a.t}<span class="amark">${ar(a.n)}</span></span> `).join('');
    $$('.ayah',body).forEach(sp=>{
      sp.addEventListener('click',()=>playSurah(n,Number(sp.dataset.n)));
    });
    store.set('lastMushaf',n);applyFontSize();
  }catch(e){body.innerHTML='<div class="ms-empty">مش قادر أحمّل السورة — جرّب تاني</div>';}
}
$('#msDl').addEventListener('click',async()=>{
  const n=Number($('#msText').dataset.surah||$('#msSelect').value||1);
  if(curReciter.mode==='surah'){await downloadSurah(n,null);return;}
  try{
    const s=await loadSurah(n);let done=0,bytes=0;
    const agg={done:0,total:s.ayahs.length,key:'surah:'+curReciter.id+':'+n};
    toast('بيحمّل سورة '+surahs[n-1].name+'…');
    for(const a of s.ayahs){
      const u=`${CDN}/${curReciter.folder}/${pad3(n)}${pad3(a.n)}.mp3`;
      if(!(await hasAudio(u))){try{bytes+=await downloadFile(u,null,agg);}catch(e){}}
      done++;agg.done=done;toast('بيحمّل السورة… '+done+'/'+s.ayahs.length);
    }
    markSurahs();
    toast('السورة اتحمّلت ('+fmtMB(bytes)+') — تشتغل بدون نت');
  }catch(e){dlFail(e);}
});

/* ---------- library ---------- */
function renderLibrary(which,filter){
  const data=which==='bk'?bukhari:seerah;
  const q=(filter||'').trim();
  const items=data.filter(x=>!q||x.t.includes(q)||String(x.i)===q);
  const listEl=which==='bk'?$('#bkList'):$('#srList');
  listEl.innerHTML=items.map(x=>`<li data-i="${x.i}" id="${which}-${x.i}">
      <span class="num">${ar(x.i)}</span>
      <span class="row-main"><span class="row-title">${x.t}<span class="ok-badge" hidden>✓</span></span>
      <span class="row-sub">${which==='bk'?'كتاب':'حلقة'} ${ar(x.i)} · ${fmtDur(x.d)}</span></span>
      ${opts.minimal?'':actAddHTML()+actShareHTML()}${actPlayHTML()}
      ${actDlHTML(`${ARCH}/${which==='bk'?BK_ID:SR_ID}/${encodeURIComponent(x.f)}`)}
    </li>`).join('')||'<li><span class="row-main"><span class="row-title">مفيش نتيجة</span></span></li>';
  markBtns(listEl);
  $$('li[data-i]',listEl).forEach(li=>{
    const x=data.find(y=>y.i===Number(li.dataset.i))||{};
    const go=()=>playLibrary(which,data.findIndex(y=>y.i===Number(li.dataset.i)));
    li.addEventListener('click',go);
    const pb=li.querySelector('.act.play');if(pb)pb.addEventListener('click',ev=>{ev.stopPropagation();go();});
    const item={url:`${ARCH}/${which==='bk'?BK_ID:SR_ID}/${encodeURIComponent(x.f||'')}`,title:x.t||'',sub:(which==='bk'?'كتاب ':'حلقة ')+ar(x.i||0)};
    const ab=li.querySelector('.act.add');if(ab)ab.addEventListener('click',ev=>{ev.stopPropagation();addItemToPlaylist(item);});
    const shb=li.querySelector('.act.share');if(shb)shb.addEventListener('click',ev=>{ev.stopPropagation();shareItem(item);});
  });
  $$('.act.dl',listEl).forEach(b=>b.addEventListener('click',async ev=>{
    ev.stopPropagation();
    if(b.dataset.busy)return;
    const url=b.dataset.url||'';
    if(!urlOK(url)){toast('العنصر ده مش متوفر حاليًا');return;}
    if(await hasAudio(url)){toast('متحمّل بالفعل');paintDlBtn(b,true);return;}
    b.dataset.busy='1';
    toast('بيحمّل…');
    try{const size=await downloadFile(url,(g,t)=>toast('بيحمّل… '+ar(Math.round(g/t*100))+'%'));
      paintDlBtn(b,true);
      toast('اتحمّل ('+fmtMB(size)+') — هيشتغل بدون نت');}
    catch(e){dlFail(e);}
    finally{delete b.dataset.busy;}
  }));
}
let SERIES=[],curSeries=0;
function serItems(){
  const sr=SERIES[curSeries];if(!sr)return [];
  return sr.items.map((x,i)=>({url:`${ARCH}/${sr.host}/${encodeURIComponent(x.f)}`,title:x.t||('الحلقة '+ar(i+1)),sub:sr.title+' · '+sr.sheikh,dur:x.d,n:i+1}));
}
function badrItems(){return serItems();}
function renderBadr(){
  const listEl=$('#srBadrList');if(!listEl)return;
  const sel=$('#srSeries');
  if(sel&&SERIES.length){
    sel.innerHTML=SERIES.map((sr,i)=>`<option value="${i}"${i===curSeries?' selected':''}>${sr.sheikh} — ${sr.title} (${ar(sr.items.length)} حلقة)</option>`).join('');
    sel.onchange=()=>{curSeries=Number(sel.value)||0;renderBadr();};
  }
  const cur=SERIES[curSeries];
  if(!cur){listEl.innerHTML='<li><span class="row-main"><span class="row-title">مش قادر أحمّل الحلقات</span></span></li>';return;}
  const rows=cur.items.map((x,i)=>({i,n:i+1,d:x.d,t:x.t}));
  listEl.innerHTML=cur.items.map((x,idx)=>`<li data-i="${idx}" id="sb-${idx}">
      <span class="num">${ar(idx+1)}</span>
      <span class="row-main"><span class="row-title">${x.t||('الحلقة '+ar(idx+1))}<span class="ok-badge" hidden>✓</span></span>
      <span class="row-sub">${cur.sheikh}</span></span>
      <span class="row-dur">${fmtDur(x.d)}</span>
      ${actPlayHTML()}
      ${actDlHTML(`${ARCH}/${cur.host}/${encodeURIComponent(x.f)}`)}
    </li>`).join('');
  markBtns(listEl);
  $$('li[data-i]',listEl).forEach(li=>{
    const go=()=>playBadr(Number(li.dataset.i));
    li.addEventListener('click',go);
    const pb=li.querySelector('.act.play');if(pb)pb.addEventListener('click',ev=>{ev.stopPropagation();go();});
  });
  $$('.act.dl',listEl).forEach(b=>b.addEventListener('click',async ev=>{
    ev.stopPropagation();
    if(b.dataset.busy)return;
    const url=b.dataset.url||'';
    if(!urlOK(url)){toast('العنصر ده مش متوفر حاليًا');return;}
    b.dataset.busy='1';
    try{
      if(await hasAudio(url)){toast('متحمّل بالفعل');paintDlBtn(b,true);return;}
      toast('بيحمّل…');
      const size=await downloadFile(url,(g,t)=>toast('بيحمّل… '+ar(Math.round(g/t*100))+'%'));
      paintDlBtn(b,true);
      toast('اتحمّل ('+fmtMB(size)+') — هيشتغل بدون نت');
    }catch(e){dlFail(e);}
    finally{delete b.dataset.busy;}
  }));
  const meta=$('#srBadrMeta');
  if(meta)meta.textContent=`${cur.title} — ${cur.sheikh} · ${ar(cur.items.length)} حلقة · ${heroDur(cur.items.reduce((a,b)=>a+(b.d||0),0))} من الاستماع`;
  const rb=$('#srBadrResume');
  if(rb){
    const last=store.get('lastSeerah');
    if(last&&last.series===cur.id&&last.i>=0&&last.i<cur.items.length){
      rb.hidden=false;rb.textContent='كمّل من '+(cur.items[last.i].t||('الحلقة '+ar(last.i+1)));
      rb.onclick=()=>playBadr(last.i);
    }else rb.hidden=true;
  }
}
function playBadr(i){
  if(!SERIES.length)return;
  playQueue(serItems(),i,{section:'seerah-badr',repeat:0,pause:0});
}
function playLibrary(which,index){
  const data=which==='bk'?bukhari:seerah;
  if(index<0)index=0;
  const id=which==='bk'?BK_ID:SR_ID;
  const items=data.map(x=>({url:`${ARCH}/${id}/${encodeURIComponent(x.f)}`,title:x.t,
    sub:which==='bk'?`صحيح البخاري · كتاب ${ar(x.i)}`:`السيرة النبوية لابن هشام · حلقة ${ar(x.i)}`,
    dur:x.d,domId:`${which}-${x.i}`}));
  playQueue(items,index,{section:which,repeat:0,pause:0});
}

/* ---------- adhkar ---------- */
function renderAdhCats(filter){
  const q=(filter||'').trim();
  const items=adhkar.filter(c=>!q||c.title.includes(q)||c.items.some(i=>i.t.includes(q)));
  $('#adhCats').innerHTML=items.map(c=>`<li data-id="${c.id}">
      <span class="num">${ar(c.items.length)}</span>
      <span class="row-main"><span class="row-title">${c.title}</span>
      <span class="row-sub">${ar(c.items.length)} ذكر</span></span>
      <span class="row-play"><svg viewBox="0 0 24 24"><path d="M9 6l6 6-6 6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/></svg></span>
    </li>`).join('');
  $$('#adhCats li').forEach(li=>li.addEventListener('click',()=>openAdhCat(Number(li.dataset.id))));
}
function openAdhCat(id){
  const c=adhkar.find(x=>x.id===id);if(!c)return;
  $('#adhHome').hidden=true;$('#adhAudioPanel').classList.remove('active');$('#adhCat').hidden=false;
  $('#adhTitle').textContent=c.title;
  $('#adhList').innerHTML=c.items.map((it,k)=>{
    const key=id+'_'+k;const left=adhCounts[key]!==undefined?adhCounts[key]:it.r;
    return `<div class="dhikr" data-key="${key}">
      <p class="dhikr-text">${it.t}</p>
      <button class="counter ${left===0?'done':''}" data-key="${key}" data-max="${it.r}" type="button">
        ${left===0?'تم ✓':ar(left)+' / '+ar(it.r)}
      </button></div>`;
  }).join('');
  $$('.counter').forEach(b=>b.addEventListener('click',()=>{
    const key=b.dataset.key,max=Number(b.dataset.max);
    let left=adhCounts[key]!==undefined?adhCounts[key]:max;
    left=left>0?left-1:max;
    adhCounts[key]=left;store.set('adhCounts',adhCounts);
    b.textContent=left===0?'تم ✓':ar(left)+' / '+ar(max);
    b.classList.toggle('done',left===0);
    if(left===0&&navigator.vibrate)navigator.vibrate(30);
  }));
  window.scrollTo(0,0);
}
$('#adhBack').addEventListener('click',()=>{$('#adhCat').hidden=true;$('#adhHome').hidden=false;});
$('#adhReset').addEventListener('click',()=>{
  const c=adhkar.find(x=>x.title===$('#adhTitle').textContent);
  Object.keys(adhCounts).forEach(k=>{if(c&&k.startsWith(c.id+'_'))delete adhCounts[k];});
  store.set('adhCounts',adhCounts);
  if(c)openAdhCat(c.id);
  toast('اتصفّر العدّاد');
});

/* ---------- adhan / ruqyah / radio ---------- */
function renderSimpleList(el,items,opts){
  el.innerHTML=items.map((x,i)=>{
    const url=x.url?x.url:(opts.dlBase&&x.f?`${opts.dlBase}/${encodeURIComponent(x.f)}`:'');
    return `<li data-i="${i}">
      <span class="num">${ar(i+1)}</span>
      <span class="row-main"><span class="row-title">${x.name||x.t}<span class="ok-badge" hidden>✓</span></span>
      <span class="row-sub">${x.sub||(x.d?fmtDur(x.d):'')}</span></span>
      ${opts.minimal?'':actAddHTML()+actShareHTML()}${actPlayHTML()}
      ${isFileUrl(url)?actDlHTML(url):''}
    </li>`;
  }).join('');
  $$('li[data-i]',el).forEach(li=>{
    const i=Number(li.dataset.i);
    const x=items[i]||{};
    const go=()=>opts.play(i);
    li.addEventListener('click',go);
    const pb=li.querySelector('.act.play');if(pb)pb.addEventListener('click',ev=>{ev.stopPropagation();go();});
    const ab=li.querySelector('.act.add');if(ab)ab.addEventListener('click',ev=>{ev.stopPropagation();
      addItemToPlaylist({url:x.url||(opts.dlBase&&x.f?`${opts.dlBase}/${encodeURIComponent(x.f)}`:''),title:x.name||x.t,sub:x.sub||''});});
    const shb=li.querySelector('.act.share');if(shb)shb.addEventListener('click',ev=>{ev.stopPropagation();
      shareItem({url:x.url||(opts.dlBase&&x.f?`${opts.dlBase}/${encodeURIComponent(x.f)}`:''),title:x.name||x.t,sub:x.sub||''});});
  });
  $$('.act.dl',el).forEach(b=>b.addEventListener('click',async ev=>{
    ev.stopPropagation();
    const url=b.dataset.url;
    if(await hasAudio(url)){toast('متحمّل بالفعل');paintDlBtn(b,true);return;}
    toast('بيحمّل…');
    try{const size=await downloadFile(url,(g,t)=>toast('بيحمّل… '+ar(Math.round(g/t*100))+'%'));
      paintDlBtn(b,true);toast('اتحمّل ('+fmtMB(size)+') — هيشتغل بدون نت');}
    catch(e){dlFail(e);}
  }));
  markBtns(el);
}
let adhanSaved=null,noNativeOnce=false;
async function saveForAdhan(){
  try{
    if(!P.items.length||P.section==='adhan')return;
    let pos=0,playing=!audio.paused;
    if(window.NAudio&&NAudio.active&&NAudio.pos){
      try{const st=await NAudio.pos();pos=st&&st.ms>0?st.ms/1000:0;playing=!!(st&&st.playing);}catch(e){}
    }else{pos=audio.currentTime||0;}
    if(!pos&&!playing)return;
    adhanSaved={items:P.items.slice(),i:P.i,pos:pos,section:P.section,repeat:P.repeat,pause:P.pause,playing:playing};
    if(window.NAudio&&NAudio.active){NAudio.stop();NAudio.active=false;}
  }catch(e){}
}
function resumeAfterAdhan(){
  const s=adhanSaved;
  if(!s)return false;
  adhanSaved=null;
  try{
    P.items=s.items;P.i=s.i;P.section=s.section;P.repeat=s.repeat;P.pause=s.pause;
    updateRepeatUI();
    showMiniPlayer();
    noNativeOnce=true;
    load(false);
    const seek=()=>{try{audio.currentTime=s.pos;}catch(e){}};
    audio.addEventListener('loadedmetadata',seek,{once:true});
    seek();
    if(s.playing){audio.play().then(()=>setPlayIcon(true)).catch(()=>{});}
    else setPlayIcon(false);
    return true;
  }catch(e){return false;}
}
function faceDownStopAdhan(){
  try{
    if(P.section!=='adhan')return false;
    audio.pause();
    setPlayIcon(false);
    return resumeAfterAdhan();
  }catch(e){return false;}
}
/* قسم الأذان: كارت المؤذن المختار + قائمة المؤذنين بنفس لغة التصميم */
let adhanFilter='';
function adhanRowHTML(x,i){
  const url=`${ARCH}/${ADHAN_ID}/${encodeURIComponent(x.f)}`;
  return `<li data-ai="${i}" id="adh-${i}"><span class="num">${ar(i+1)}</span>`+
    '<span class="row-main"><span class="row-title">'+x.name+'<span class="ok-badge" hidden>✓</span></span>'+
    '<span class="row-sub">أذان كامل · '+(x.d?fmtDur(x.d):'')+'</span></span>'+
    actAddHTML()+actShareHTML()+actPlayHTML()+actDlHTML(url)+'</li>';
}
function renderAdhan(){
  const items=adhan||[];
  if(!items.length)return;
  const idx=Math.min(Math.max(Number(store.get('adhanIdx',0))||0,0),items.length-1);
  const cur=items[idx]||{};
  const sel=$('#adhanPick');
  if(sel&&sel.dataset.n!==String(items.length)){
    sel.innerHTML=items.map((x,i)=>`<option value="${i}">${x.name}</option>`).join('');
    sel.dataset.n=String(items.length);
  }
  if(sel)sel.value=String(idx);
  const art=$('#adhanArt');if(art)art.textContent=(cur.name||'؟').trim().slice(0,1);
  const nm=$('#adhanName');if(nm)nm.textContent=cur.name||'';
  const mt=$('#adhanMeta');if(mt)mt.textContent=ar(items.length)+' مؤذن · '+(cur.d?fmtDur(cur.d):'');
  const bio=$('#adhanBio');
  if(bio)bio.textContent='أذان كامل بصوت '+(cur.name||'')+' — تقدر تسمعه وتحمّله للاستماع بدون نت، '+
    'والاختيار ده هو اللي بيستخدمه التطبيق في الأذان التلقائي ووقت الصلاة.';
  const tag=$('#adhanTag');if(tag)tag.textContent='أذان كامل';
  const cnt=$('#adhanCount');if(cnt)cnt.textContent=ar(items.length)+' تسجيل';
  const list=$('#adhanRows');if(!list)return;
  const q=(adhanFilter||'').trim();
  const shown=items.map((x,i)=>({x,i})).filter(o=>!q||(o.x.name||'').includes(q));
  list.innerHTML=shown.map(o=>adhanRowHTML(o.x,o.i)).join('')||
    '<li><span class="row-main"><span class="row-title">مفيش مؤذن بالاسم ده</span></span></li>';
  try{markBtns(list);}catch(e){}
  $$('li[data-ai]',list).forEach(li=>{
    const i=Number(li.dataset.ai);
    const x=items[i]||{};
    const go=()=>playAdhan(i);
    li.addEventListener('click',go);
    const pb=li.querySelector('.act.play');if(pb)pb.addEventListener('click',ev=>{ev.stopPropagation();go();});
    const item={url:`${ARCH}/${ADHAN_ID}/${encodeURIComponent(x.f||'')}`,title:x.name||'',sub:'أذان كامل'};
    const ab=li.querySelector('.act.add');if(ab)ab.addEventListener('click',ev=>{ev.stopPropagation();addItemToPlaylist(item);});
    const shb=li.querySelector('.act.share');if(shb)shb.addEventListener('click',ev=>{ev.stopPropagation();shareItem(item);});
  });
  $$('.act.dl',list).forEach(b=>b.addEventListener('click',async ev=>{
    ev.stopPropagation();
    const url=b.dataset.url;
    if(await hasAudio(url)){toast('متحمّل بالفعل');paintDlBtn(b,true);return;}
    toast('بيحمّل…');
    try{const size=await downloadFile(url,(g,t)=>toast('بيحمّل… '+ar(Math.round(g/t*100))+'%'));
      paintDlBtn(b,true);toast('اتحمّل ('+fmtMB(size)+') — هيشتغل بدون نت');}
    catch(e){dlFail(e);}
  }));
}
async function playAdhan(i){
  await saveForAdhan();
  const items=adhan.map(x=>({url:`${ARCH}/${ADHAN_ID}/${encodeURIComponent(x.f)}`,title:x.name,sub:'أذان · '+fmtDur(x.d)+' دقيقة',dur:x.d}));
  playQueue(items,i,{section:'adhan',repeat:0,pause:0});
}
function playMutoon(i){
  const items=mutoon.map(x=>({url:x.url,title:x.t+' — '+x.r,sub:'متون علمية',dur:x.d}));
  playQueue(items,i,{section:'mutoon',repeat:0,pause:0});
}
function playRuqyah(i){
  const items=ruqyah.map(x=>({url:`${ARCH}/${RUQ_ID}/${encodeURIComponent(x.f)}`,title:x.t,sub:'الرقية الشرعية',dur:x.d}));
  playQueue(items,i,{section:'ruqyah',repeat:0,pause:0});
}
function playTawashih(i){
  const items=tawashih.map(x=>({url:x.url,title:x.t,sub:'التواشيح · '+x.sub,dur:x.d}));
  playQueue(items,i,{section:'tawashih',repeat:0,pause:0});
}
function playIbtihalat(i){
  const items=ibtihalat.map(x=>({url:x.url,title:x.t,sub:'الابتهالات · '+x.sub,dur:x.d}));
  playQueue(items,i,{section:'ibtihalat',repeat:0,pause:0});
}
function renderIbtihalat(filter){
  const el=$('#ibtihalatList');if(!el)return;
  const q=(filter||'').trim();
  const shown=ibtihalat.map((x,i)=>({x,i})).filter(o=>!q||o.x.t.includes(q)||o.x.sub.includes(q));
  if(!shown.length){el.innerHTML='<li><span class="row-main"><span class="row-title">مفيش ابتهال بالاسم ده</span></span></li>';return;}
  renderSimpleList(el,shown.map(o=>o.x),{play:j=>playIbtihalat(shown[j].i)});
}
function renderTawashih(filter){
  const el=$('#tawashihList');if(!el)return;
  const q=(filter||'').trim();
  const shown=tawashih.map((x,i)=>({x,i})).filter(o=>!q||o.x.t.includes(q)||o.x.sub.includes(q));
  if(!shown.length){el.innerHTML='<li><span class="row-main"><span class="row-title">مفيش توشيح بالاسم ده</span></span></li>';return;}
  renderSimpleList(el,shown.map(o=>o.x),{play:j=>playTawashih(shown[j].i)});
}
function playRadio(i){
  try{
    const x=radio[i];if(!x)return;
    if(!navigator.onLine){toast('محتاج اتصال بالإنترنت — البث المباشر مش بيشتغل أوفلاين');return;}
    playQueue([{url:x.url,title:x.name,sub:x.sub,live:true,alts:x.alts||[],alt:0}],0,{section:'radio',repeat:0,pause:0});
    toast('بث مباشر — محتاج إنترنت');
    watchLive();
  }catch(e){
    try{if(window.MC&&MC.stop)MC.stop();}catch(_){}
    setPlayIcon(false);
    toast('مش قادر أشغّل البث — جرّب تاني');
  }
}

/* ---------- qibla ---------- */
/* Accuracy notes (2026-12-18):
   - Bearing: great-circle initial bearing to the Kaaba (21.422487, 39.826206), true north.
   - Heading: device compasses report MAGNETIC north (Android deviceorientationabsolute /
     rotation vector and iOS webkitCompassHeading alike), so we ADD magnetic declination
     to get true heading: true = magnetic + declination (east positive).
     Jeddah declination ≈ +3.6°E (WMM2025/IGRF-14), so a magnetic reading of ~92–97°
     in Jeddah is a true qibla heading of ~96–101° depending on exact spot.
   - Declination: inverse-distance interpolation over WMM2025 anchor cities (≈±1°;
     near Jeddah/Riyadh/Cairo it is anchored on published local values). */
const Q={bearing:null,heading:null,aligned:false,audio:null,lastBuzz:0,samples:[],sx:null,sy:null,lastRaw:null,lastRawT:0,decl:0,acc:null,calibShown:false};
const KAABA={lat:21.422487,lng:39.826206};
function bearingTo(lat,lng){
  const p1=lat*Math.PI/180,p2=KAABA.lat*Math.PI/180,dl=(KAABA.lng-lng)*Math.PI/180;
  const y=Math.sin(dl)*Math.cos(p2);
  const x=Math.cos(p1)*Math.sin(p2)-Math.sin(p1)*Math.cos(p2)*Math.cos(dl);
  return (Math.atan2(y,x)*180/Math.PI+360)%360;
}
const DECL_ANCHORS=[ /* [lat,lng,declination°E] WMM2025 approximations */
  [21.54,39.17,3.6],[24.71,46.68,3.1],[30.04,31.24,4.7],[25.20,55.27,1.4],
  [41.01,28.98,5.8],[35.69,51.42,4.5],[24.86,67.00,0.8],[28.61,77.21,0.6],
  [51.51,-0.13,0.6],[48.86,2.35,0.9],[55.76,37.62,11.0],[64.15,-21.94,-12.0],
  [40.71,-74.00,-13.0],[41.88,-87.63,-4.0],[34.05,-118.24,11.5],[61.22,-149.90,15.0],
  [21.31,-157.86,9.5],[-23.55,-46.63,-22.0],[-34.60,-58.38,-8.0],[-33.92,18.42,-26.0],
  [-6.21,106.85,0.7],[39.90,116.40,-7.5],[35.68,139.69,-7.8],[-33.87,151.21,12.6],
  [1.35,103.82,0.2],[19.08,72.88,-0.5],[31.23,121.47,-5.5],[37.57,126.98,-8.5]
];
function declinationAt(lat,lng){
  let sw=0,sv=0;
  for(const a of DECL_ANCHORS){
    const dLa=a[0]-lat,dLo=(a[1]-lng)*Math.cos(lat*Math.PI/180);
    const d2=dLa*dLa+dLo*dLo;
    if(d2<0.01)return a[2];
    const w=1/(d2*d2); /* inverse quartic: local anchors dominate */
    sw+=w;sv+=w*a[2];
  }
  return sv/sw;
}
const angDiff=(a,b)=>((a-b+540)%360)-180;
function chime(){
  try{
    if(!Q.audio)return;
    const c=Q.audio,o=c.createOscillator(),g=c.createGain();
    o.type='sine';o.frequency.value=660;g.gain.value=0.0001;
    o.connect(g);g.connect(c.destination);
    const t=c.currentTime;
    g.gain.exponentialRampToValueAtTime(0.08,t+0.03);
    g.gain.exponentialRampToValueAtTime(0.0001,t+0.45);
    o.start(t);o.stop(t+0.5);
  }catch(e){}
}
function vibrateHit(){
  const now=Date.now();
  if(now-Q.lastBuzz<2500)return;
  Q.lastBuzz=now;
  if(navigator.vibrate){try{navigator.vibrate([45,70,45]);}catch(e){}}
  chime();
}
function qiblaCoordsText(){
  const el=$('#qCoords');if(!el)return;
  if(Q.lat==null){el.textContent='';return;}
  const la=Q.lat.toFixed(4),lo=Q.lng.toFixed(4);
  let txt='القبلة محسوبة من إحداثيات '+ar(la)+' ، '+ar(lo);
  if(Q.place)txt+=' ('+Q.place+')';
  if(Q.acc!=null&&isFinite(Q.acc))txt+=' · دقة الموقع ±'+ar(Math.round(Q.acc))+' م';
  if(Q.farKm&&Q.farKm>150){
    txt='الموقع اللي وصلني كان بعيد عن '+Q.cityName+' بحوالي '+ar(Math.round(Q.farKm))+' كم (غالبًا تحديد موقع غير دقيق)، فحسبت القبلة على '+Q.cityName+' ('+ar(Q.lat.toFixed(4))+' ، '+ar(Q.lng.toFixed(4))+'). لو أنت مش في '+Q.cityName+' اختار مدينتك من الرئيسية.';
  }
  el.textContent=txt;
}
function nearestCityName(lat,lng){
  try{
    const cs=(window.Home&&Home.cities)?Home.cities():[];
    let best=null,bd=1e9;
    cs.forEach(c=>{
      const R=6371,dLa=(c.la-lat)*Math.PI/180,dLo=(c.lo-lng)*Math.PI/180;
      const x=Math.sin(dLa/2)**2+Math.cos(lat*Math.PI/180)*Math.cos(c.la*Math.PI/180)*Math.sin(dLo/2)**2;
      const d=2*R*Math.asin(Math.min(1,Math.sqrt(x)));
      if(d<bd){bd=d;best={name:c.n,km:d};}
    });
    return best;
  }catch(e){return null;}
}
function setQiblaPoint(lat,lng,place,acc){
  Q.lat=lat;Q.lng=lng;Q.place=place||null;Q.acc=(acc==null?null:acc);
  Q.bearing=bearingTo(lat,lng);
  Q.decl=declinationAt(lat,lng);
  Q.sx=null;Q.sy=null; /* re-seed smoothing so declination change applies cleanly */
}
function updateQibla(){
  const b=Q.bearing,h=Q.heading;
  if(b===null)return;
  $('#qBearingDeg').textContent=ar(Math.round(b))+'°';
  qiblaCoordsText();
  if(h===null){
    $('#qHeadingDeg').textContent='—';$('#qDeltaDeg').textContent='—';
    return;
  }
  const d=angDiff(b,h);
  $('#qHeadingDeg').textContent=ar(Math.round(h))+'°';
  const rd=Math.round(d);
  $('#qDeltaDeg').textContent=(rd===0?'':(rd>0?'+':'−'))+ar(Math.abs(rd))+'°';
  $('#qNeedle').style.transform=`rotate(${d}deg)`;
  const aligned=Math.abs(d)<=2;
  $('#qCompass').classList.toggle('aligned',aligned);
  $('#qKaabaBig').hidden=!aligned;
  if(aligned){
    $('#qInfo').textContent='أنت في اتجاه القبلة ✓ — كده تقدر تبدأ.';
    if(!Q.aligned)vibrateHit(); /* once on entering ±2°, not repeated buzzing */
  }else{
    const dir=d>0?'يمين':'شمال';
    $('#qInfo').textContent=`لف ${dir} ${ar(Math.abs(Math.round(d)))}° لحد ما توصل للقبلة (سماحية ±٢°).`;
  }
  Q.aligned=aligned;
}
function screenAngle(){
  try{
    if(screen.orientation&&typeof screen.orientation.angle==='number')return screen.orientation.angle;
  }catch(e){}
  if(typeof window.orientation==='number')return window.orientation;
  return 0;
}
function rawMagneticHeading(e){
  /* iOS: webkitCompassHeading is magnetic-north referenced, clockwise from north. */
  if(typeof e.webkitCompassHeading==='number'&&isFinite(e.webkitCompassHeading))
    return (e.webkitCompassHeading+screenAngle()+360)%360;
  if(e.alpha===null||e.alpha===undefined||!isFinite(e.alpha))return null;
  const a=e.alpha*Math.PI/180,b=(e.beta||0)*Math.PI/180,g=(e.gamma||0)*Math.PI/180;
  let h;
  if(Math.abs(e.beta||0)>20||Math.abs(e.gamma||0)>20){
    /* Tilt-compensated heading (phone held up / tilted): project the device
       forward axis using alpha/beta/gamma instead of trusting alpha alone,
       which swings wildly when the phone is not flat. */
    const cX=Math.cos(b),sX=Math.sin(b),cY=Math.cos(g),sY=Math.sin(g),cZ=Math.cos(a),sZ=Math.sin(a);
    const Vx=-cZ*sY-sZ*sX*cY;
    const Vy=-sZ*sY+cZ*sX*cY;
    h=Math.atan2(Vx,Vy)*180/Math.PI;
    h=(h+360)%360;
    /* atan2 form gives heading of the raised device; when beta is near +90 it
       equals (360-alpha). Blend toward flat alpha heading as tilt decreases. */
    const flat=(360-e.alpha)%360;
    const tilt=Math.min(1,Math.max(Math.abs(e.beta||0),Math.abs(e.gamma||0))/60);
    h=(flat+angDiff(h,flat)*tilt+360)%360;
  }else{
    h=(360-e.alpha)%360; /* flat: alpha is counter-clockwise from magnetic north */
  }
  return (h+screenAngle()+360)%360;
}
function onOrient(e){
  const raw=rawMagneticHeading(e);
  if(raw===null)return;
  const now=Date.now();
  /* Reject wild jumps (sensor glitches / magnetic spikes): >45° in <150ms
     unless it persists — keep last good heading for that sample. */
  if(Q.lastRaw!==null&&now-Q.lastRawT<150&&Math.abs(angDiff(raw,Q.lastRaw))>45){
    Q.jumpCount=(Q.jumpCount||0)+1;
    if(Q.jumpCount<4)return;
  }else Q.jumpCount=0;
  Q.lastRaw=raw;Q.lastRawT=now;
  const trueH=(raw+(Q.decl||0)+360)%360; /* magnetic -> true north */
  /* Circular (vector) smoothing: exponential average on unit circle stops
     jitter at the 0/360 wrap without noticeable lag (alpha 0.25/sample). */
  const r=trueH*Math.PI/180,x=Math.cos(r),y=Math.sin(r);
  if(Q.sx===null){Q.sx=x;Q.sy=y;}
  else{const k=0.25;Q.sx+=(x-Q.sx)*k;Q.sy+=(y-Q.sy)*k;}
  Q.heading=(Math.atan2(Q.sy,Q.sx)*180/Math.PI+360)%360;
  Q.samples.push(Q.heading);if(Q.samples.length>12)Q.samples.shift();
  /* Instability check: wide spread over recent samples -> calibration hint. */
  const calib=$('#qCalib');
  if(calib&&Q.samples.length>=12){
    let mn=0;const ref=Q.samples[0];
    Q.samples.forEach(v=>{mn=Math.max(mn,Math.abs(angDiff(v,ref)));});
    calib.hidden=mn<25;
  }
  updateQibla();
}
function bestGpsFix(done,fail){
  /* Short high-accuracy watch: keep the best-accuracy fix seen in ~6s,
     finish early once accuracy is good (<=15m). Falls back to GeoGet. */
  if(!navigator.geolocation||!navigator.geolocation.watchPosition){
    const geoGet=window.GeoGet||function(ok,no){if(!navigator.geolocation){no&&no();return;}navigator.geolocation.getCurrentPosition(ok,no,{enableHighAccuracy:true,timeout:12000});};
    geoGet(done,fail);return;
  }
  let best=null,finished=false;
  const finish=()=>{if(finished)return;finished=true;try{navigator.geolocation.clearWatch(wid);}catch(e){}
    if(best)done(best);else fail&&fail();};
  const wid=navigator.geolocation.watchPosition(pos=>{
    if(!best||(pos.coords.accuracy||1e9)<(best.coords.accuracy||1e9))best=pos;
    if(best&&best.coords.accuracy<=15)finish();
  },err=>{if(!best)finish();},{enableHighAccuracy:true,timeout:10000,maximumAge:0});
  setTimeout(finish,6000);
}
$('#qStart').addEventListener('click',async()=>{
  $('#qInfo').textContent='بيحدد موقعك…';
  try{if(!Q.audio)Q.audio=new (window.AudioContext||window.webkitAudioContext)();}catch(e){}
  bestGpsFix(async pos=>{
    let lat=pos.coords.latitude,lng=pos.coords.longitude;
    const acc=(typeof pos.coords.accuracy==='number')?pos.coords.accuracy:null;
    const nc=nearestCityName(lat,lng);
    let place=nc?nc.name.split(' — ')[0]:null;
    Q.farKm=0;
    try{
      const c=(window.Home&&Home.city)?Home.city():null;
      Q.cityName=c?c.n.split(' — ')[0]:'مدينتك';
      if(c){
        const R=6371,dLa=(c.la-lat)*Math.PI/180,dLo=(c.lo-lng)*Math.PI/180;
        const x=Math.sin(dLa/2)**2+Math.cos(lat*Math.PI/180)*Math.cos(c.la*Math.PI/180)*Math.sin(dLo/2)**2;
        Q.farKm=2*R*Math.asin(Math.min(1,Math.sqrt(x)));
        /* a GPS fix hundreds of km away from the chosen city is almost always a bad
           fix (network/wifi location): fall back to the city so the qibla stays right */
        if(Q.farKm>150){
          Q.gpsLat=lat;Q.gpsLng=lng;
          lat=c.la;lng=c.lo;place=c.n.split(' — ')[0];
        }
      }
    }catch(e){}
    setQiblaPoint(lat,lng,place,Q.farKm>150?null:acc);
    updateQibla();
    try{
      if(typeof DeviceOrientationEvent!=='undefined'&&DeviceOrientationEvent.requestPermission){
        const p=await DeviceOrientationEvent.requestPermission();
        if(p!=='granted')toast('من غير إذن البوصلة مش هتتحرك — الزاوية ظاهرة برضه');
      }
    }catch(e){}
    if('ondeviceorientationabsolute' in window)window.addEventListener('deviceorientationabsolute',onOrient,true);
    window.addEventListener('deviceorientation',onOrient,true);
    setTimeout(()=>{
      if(Q.heading===null){
        $('#qInfo').textContent='البوصلة مش بتقرأ على الجهاز ده — اتجاه القبلة من الشمال '+ar(Math.round(Q.bearing))+'°';
        const calib=$('#qCalib');if(calib)calib.hidden=false;
      }
    },3500);
  },err=>{$('#qInfo').textContent='مش قادر أحدد موقعك — اتأكد من إذن الموقع، أو استخدم «احسب على المدينة المختارة»';});
});
$('#qCity').addEventListener('click',()=>{
  try{
    const c=(window.Home&&Home.city)?Home.city():null;
    if(!c){toast('اختار المدينة من الرئيسية الأول');return;}
    Q.farKm=0;Q.cityName=c.n.split(' — ')[0];
    setQiblaPoint(c.la,c.lo,Q.cityName,null);
    updateQibla();
    if(Q.heading===null)toast('القبلة من الشمال '+ar(Math.round(Q.bearing))+'° — البوصلة مش بتقرأ');
    else toast('القبلة محسوبة على '+Q.place);
  }catch(e){toast('مش قادر أحسب — جرّب تاني');}
});

/* ---------- views ---------- */
let curView='home',navStack=[],lastExitTap=0;
const viewScroll={};
function showView(name,fromBack){
  const prev=curView;
  if(prev&&prev!==name){try{viewScroll[prev]=window.scrollY||0;}catch(e){}}
  $$('.view').forEach(v=>{
    const on=v.id==='v-'+name;
    v.classList.toggle('active',on);
    if(on){
      v.classList.remove('nav-fwd','nav-back');
      void v.offsetWidth;
      v.classList.add(fromBack?'nav-back':'nav-fwd');
    }
  });
  $$('.tab').forEach(t=>t.classList.toggle('active',t.dataset.view===name));
  try{window.scrollTo(0,(prev&&prev!==name&&viewScroll[name])?viewScroll[name]:0);}catch(e){}
  store.set('view',name);
  curView=name;
  if(name==='downloads'){try{if(window.renderDownloads)window.renderDownloads();}catch(e){}}
  if(!fromBack&&prev&&prev!==name){
    navStack.push(prev);
    if(navStack.length>24)navStack.shift();
  }
}
/* زر الرجوع في أندرويد: يرجع خطوة جوه التطبيق، وميخرجش غير من الرئيسية بضغطتين */
function navBack(){
  const pl=$('#player');
  if(pl&&!pl.hidden&&!pl.classList.contains('mini')){showMiniPlayer();return;}
  if(curView==='quran'){
    const act=$('#qSeg .seg-btn.active');
    if(act&&act.dataset.p!=='list'){showQuranPanel('list');return;}
  }
  if(navStack.length){const prev=navStack.pop();showView(prev,true);return;}
  if(curView!=='home'){showView('home',true);return;}
  const now=Date.now();
  if(now-lastExitTap<2000){
    lastExitTap=0;
    const A=window.Capacitor&&window.Capacitor.Plugins&&window.Capacitor.Plugins.App;
    try{if(A&&A.exitApp)A.exitApp();}catch(e){}
    return;
  }
  lastExitTap=now;
  toast('اضغط مرة تانية للخروج',2000);
}
function showQuranPanel(p){
  $$('.qpanel').forEach(x=>x.classList.toggle('active',x.id==='p-'+p));
  $$('#qSeg .seg-btn').forEach(b=>b.classList.toggle('active',b.dataset.p===p));
  if(p==='mushaf'&&!$('#msText').dataset.surah)renderMushaf(Number($('#msSelect').value||store.get('lastMushaf',1)));
  window.scrollTo(0,0);
}

/* ---------- init ---------- */
async function init(){
  store.load();
  document.documentElement.dataset.theme=store.get('theme','light');
  msFont=store.get('msFont',26);
  const on=()=>{$('#offbar').hidden=navigator.onLine;};
  window.addEventListener('online',on);window.addEventListener('offline',on);on();

  try{
    const [s,r]=await Promise.all([getJSON('data/surahs.json'),getJSON('data/reciters.json')]);
    surahs=s;reciters=r;
  }catch(e){toast('مش قادر أحمّل بيانات البرنامج');return;}

  const rid=store.get('reciter','alafasy');
  curReciter=reciters.find(x=>x.id===rid)||reciters[0];
  $('#reciterName').textContent=curReciter.name;
  renderSurahs('');fillPlaylistSelects();renderPlaylist();
  $('#msSelect').innerHTML=surahs.map(s=>`<option value="${s.n}">${ar(s.n)}. ${s.name}</option>`).join('');

  const lq=store.get('lastQuran');
  if(lq&&surahs[lq.surah-1]){
    $('#resumeBtn').hidden=false;
    $('#resumeSub').textContent=`سورة ${surahs[lq.surah-1].name}`;
    $('#resumeBtn').addEventListener('click',()=>playSurah(lq.surah,lq.ayah));
  }

  try{
    const [bk,sr]=await Promise.all([getJSON('data/bukhari.json'),getJSON('data/seerah.json')]);
    bukhari=bk.items;seerah=sr.items;
    $('#bkMeta').textContent=`${ar(bukhari.length)} كتاب · ${heroDur(bukhari.reduce((a,b)=>a+(b.d||0),0))} من التلاوة`;
    $('#srMeta').textContent=`${ar(seerah.length)} حلقة · ${heroDur(seerah.reduce((a,b)=>a+(b.d||0),0))} من الاستماع`;
    renderLibrary('bk','');renderLibrary('sr','');
  }catch(e){$('#bkMeta').textContent='مش قادر أحمّل الفهرس';}

  try{
    const d=await getJSON('data/adhkar.json');adhkar=d.cats;renderAdhCats('');
  }catch(e){$('#adhCats').innerHTML='<li><span class="row-main"><span class="row-title">مش قادر أحمّل الأذكار</span></span></li>';}

  try{adhAudio=(await getJSON('data/adhkar-audio.json')).items;renderAdhAudio();}catch(e){}
  try{
    const sj=await getJSON('data/seerah-series.json');
    SERIES=sj.series||[];
    const lastS=store.get('lastSeerah');
    if(lastS&&lastS.series){const k=SERIES.findIndex(x=>x.id===lastS.series);if(k>=0)curSeries=k;}
    renderBadr();
  }catch(e){}
  try{adhan=(await getJSON('data/adhan.json')).items;renderAdhan();}catch(e){}
  try{mutoon=(await getJSON('data/mutoon.json')).items;renderSimpleList($('#mutoonList'),mutoon,{play:playMutoon});}catch(e){}
  try{ruqyah=(await getJSON('data/ruqyah.json')).items;renderSimpleList($('#ruqyahList'),ruqyah,{play:playRuqyah,dlBase:`${ARCH}/${RUQ_ID}`});}catch(e){}
  try{radio=(await getJSON('data/radio.json')).items;renderSimpleList($('#radioList'),radio,{play:playRadio,minimal:true});}catch(e){}
  try{tawashih=(await getJSON('data/tawashih.json')).items;renderTawashih('');}catch(e){}
  try{ibtihalat=(await getJSON('data/ibtihalat.json')).items;renderIbtihalat('');}catch(e){}
  try{newLessons=(await getJSON('data/lessons-new.json')).series||[];}catch(e){}
  try{renderAudioLessons();}catch(e){}
  /* استرجاع فهرس المحمّلات بعد ما كل الكتالوجات اتحملت: ملف على الجهاز
     وفهرسه ضاع يرجع قبل أي تشغيل، فالمتحمّل يشتغل محلي مش من النت */
  try{await bgReconcile();await verifiedSet();markSurahs();}catch(e){}

  try{
    const purged=await purgeLegacyDownloads();
    if(purged)toast('اتمسح '+ar(purged)+' ملف قديم (آية آية)');
  }catch(e){}

  renderAudioLibrary();
  bindAudioLibrary();

  showView('home');
  if(window.NAudio&&NAudio.ready){
    try{NAudio.askPermission();NAudio.watchFaceDown(faceDownStopAdhan);}catch(e){}
    try{NAudio.onEnded(()=>{
      if(P.repeat!==0){
        P.played++;
        const more=P.repeat===-1||P.played<=P.repeat;
        if(more){
          onTrack(P.items[P.i]);
          const played=P.played,wait=P.pause*1000;
          const go=()=>{load(true);P.played=played;};
          if(wait)P.timer=setTimeout(go,wait);else go();
          return;
        }
      }
      next(true);
    });}catch(e){}
    try{NAudio.onAdvanced(()=>{
      /* الخدمة الأصلية عدّت للتالي المحمّل مسبقًا بدون فاصل: نحدّث الواجهة بس */
      if(!P.items.length)return;
      P.i=(P.i+1)%P.items.length;
      const it=P.items[P.i];
      $('#pTitle').textContent=it.title||'';
      $('#pSub').textContent=it.sub||'';
      const art=$('#pArt');
      if(it.img){art.innerHTML=`<img src="${it.img}" alt="">`;}
      else if(it.initial){art.innerHTML=`<span class="mono">${it.initial}</span>`;}
      $('#pCur').textContent='0:00';
      $('#pDur').textContent=it.dur?fmt(it.dur):'';
      setPlayIcon(true);onTrack(it);syncPlayerDl();
      if(it.meta&&it.meta.surah)store.set('lastQuran',{surah:it.meta.surah,ayah:it.meta.ayah||1});
      if(P.section==='seerah-badr'&&it.n)store.set('lastSeerah',{series:(SERIES[curSeries]||{}).id,i:P.i,t:it.title});
      if('mediaSession' in navigator){try{navigator.mediaSession.metadata=new MediaMetadata({title:it.title||'',artist:it.sub||'',album:'Ashraf',artwork:[{src:new URL('assets/portrait.jpg',location.href).href,sizes:'512x512',type:'image/jpeg'}]});}catch(e){}}
      try{NAudio.setNext(nextTrackInfo());}catch(e){}
    });}catch(e){}
    try{NAudio.onNext(()=>next(true));}catch(e){}
    try{NAudio.onPrev(()=>prev());}catch(e){}
    try{NAudio.onLocalBad(url=>{ if(!url)return; healDownload(url); });}catch(e){}
    try{NAudio.onError(msg=>{
      /* المشغّل الأصلي فشل: جرّب البث بمشغّل الويب قبل ما نستسلم — التراك يشتغل أونلاين من غير تحميل */
      const it=P.items[P.i];
      if(it&&/^https?:/i.test(it.url||'')&&!it._webTried){
        it._webTried=true;
        try{NAudio.stop();}catch(e){}
        stopNativeUi();
        $('#pCur').textContent='بيحمّل للاستماع…';
        webPlayUrl(it.url,true);
        return;
      }
      setPlayIcon(false);
      try{$('#pCur').textContent='—';}catch(e){}
      toast(it&&localSrcFor(it.url)?'النسخة المحمّلة مش شغالة — دوس تحميل تاني وانت على النت'
        :'مش قادر أشغّل الملف ده — اتأكد من النت ودوس تشغيل تاني',5000);
    });}catch(e){}
  }

  if('serviceWorker' in navigator){navigator.serviceWorker.register('sw.js').catch(()=>{});}
}


/* ---------- صفحة المكتبة الصوتية ---------- */
function libRow(kind,idx,title,sub){
  return `<li data-lib="${kind}" data-i="${idx}"><span class="num">${(title||'؟').trim().slice(0,1)}</span><span class="row-main"><span class="row-title">${title}</span><span class="row-sub">${sub}</span></span><span class="row-dur">‹</span></li>`;
}
function libSection(title,rows){return rows.length?`<div class="lib-sec">${title}</div><ul class="list lib-list">${rows.join('')}</ul>`:'';}
/* ---------- دروس صوتية: كل الصوتيات اللي في التطبيق في قائمة واحدة ---------- */
function lessonGroups(){
  const groups=[];
  if(typeof SERIES!=='undefined'&&SERIES.length){
    SERIES.forEach((sr,si)=>{
      groups.push({title:'السيرة النبوية · '+sr.sheikh,sub:sr.title,
        items:(sr.items||[]).map((x,i)=>({url:`${ARCH}/${sr.host}/${encodeURIComponent(x.f)}`,
          title:x.t||('الحلقة '+ar(i+1)),sub:sr.sheikh,dur:x.d}))});
    });
  }
  if(seerah.length){
    groups.push({title:'السيرة النبوية لابن هشام',sub:ar(seerah.length)+' حلقة',
      items:seerah.map(x=>({url:`${ARCH}/${SR_ID}/${encodeURIComponent(x.f)}`,title:x.t,sub:'ابن هشام · حلقة '+ar(x.i),dur:x.d}))});
  }
  if(bukhari.length){
    groups.push({title:'صحيح البخاري مسموع',sub:ar(bukhari.length)+' كتاب',
      items:bukhari.map(x=>({url:`${ARCH}/${BK_ID}/${encodeURIComponent(x.f)}`,title:x.t,sub:'كتاب '+ar(x.i),dur:x.d}))});
  }
  if(mutoon.length){
    groups.push({title:'المتون العلمية',sub:ar(mutoon.length)+' متن',
      items:mutoon.map(x=>({url:x.url,title:x.t+' — '+x.r,sub:'متن صوتي',dur:x.d}))});
  }
  (newLessons||[]).forEach(sr=>{groups.push({id:sr.id,title:sr.cat+' · '+sr.title,sub:sr.sub,items:(sr.items||[]).map(x=>({url:x.url,title:x.t,sub:x.sub,dur:x.d}))});});
  if(tawashih.length)groups.push({id:'tawashih',title:'التواشيح',sub:ar(tawashih.length)+' توشيح بأصوات المبتهلين',items:tawashih.map(x=>({url:x.url,title:x.t,sub:'التواشيح · '+x.sub,dur:x.d}))});
  if(ibtihalat.length)groups.push({id:'ibtihalat',title:'الابتهالات',sub:ar(ibtihalat.length)+' ابتهال بأصوات كبار المبتهلين',items:ibtihalat.map(x=>({url:x.url,title:x.t,sub:'الابتهالات · '+x.sub,dur:x.d}))});
  return groups;
}
let lsnQueue=[];
let lsnSeries=0,lsnFilter='';
function lsnSeriesBio(g){
  const n=(g.items||[]).length;
  const secs=(g.items||[]).reduce((a,b)=>a+(b.dur||0),0);
  const hrs=Math.round(secs/3600);
  const dur=hrs>=1?heroDur(secs):(Math.round(secs/60)+' دقيقة');
  return 'سلسلة صوتية في '+g.title.replace(/^السيرة النبوية · /,'السيرة النبوية ')+' — '+ar(n)+' حلقة، إجمالي '+dur+
    '. التشغيل متتابع ويكمّل من حيث وقفت، وكل حلقة تتحمّل على الجهاز للاستماع بدون نت.';
}
function renderAudioLessons(){
  const groups=lessonGroups();
  lsnQueue=[];
  groups.forEach(g=>{(g.items||[]).forEach(it=>lsnQueue.push(it));});
  const meta=$('#lsnMeta');
  if(meta)meta.textContent=lsnQueue.length
    ?(ar(lsnQueue.length)+' درس صوتي في '+ar(groups.length)+' سلسلة — تشغيل وتحميل للاستماع بدون نت.')
    :'مفيش دروس صوتية متاحة دلوقتي.';
  if(!groups.length)return;
  if(lsnSeries>=groups.length)lsnSeries=0;
  const sel=$('#lsnSeriesSel');
  if(sel&&sel.dataset.n!==String(groups.length)){
    sel.innerHTML=groups.map((g,i)=>`<option value="${i}">${g.title}</option>`).join('');
    sel.dataset.n=String(groups.length);
  }
  if(sel)sel.value=String(lsnSeries);
  const g=groups[lsnSeries];
  const items=g.items||[];
  const dur=items.reduce((a,b)=>a+(b.dur||0),0);
  const art=$('#lsnArt');if(art)art.textContent=(g.title||'؟').replace(/^السيرة النبوية · /,'').trim().slice(0,1);
  const nm=$('#lsnName');if(nm)nm.textContent=g.title.replace(/^السيرة النبوية · /,'السيرة النبوية — ');
  const sm=$('#lsnSeriesMeta');if(sm)sm.textContent=ar(items.length)+' حلقة · '+(dur?heroDur(dur):'');
  const bio=$('#lsnBio');if(bio)bio.textContent=lsnSeriesBio(g);
  const tag=$('#lsnSeriesTag');if(tag)tag.textContent=g.sub||'سلسلة صوتية';
  const cnt=$('#lsnCount');if(cnt)cnt.textContent=ar(items.length)+' حلقة';
  const list=$('#lsnList');
  const q=(lsnFilter||'').trim();
  const shown=items.map((it,i)=>({it,i})).filter(x=>!q||(x.it.title||'').includes(q));
  list.innerHTML=shown.map(x=>{
    const it=x.it, idx=lsnQueue.indexOf(it);
    return `<li data-li="${idx}" id="lsn-${idx}"><span class="num">${ar(x.i+1)}</span>`+
      '<span class="row-main"><span class="row-title">'+it.title+'<span class="ok-badge" hidden>✓</span></span>'+
      '<span class="row-sub">'+(it.dur?fmtDur(it.dur):'حلقة صوتية')+'</span></span>'+
      actAddHTML()+actShareHTML()+actPlayHTML()+actDlHTML(it.url)+'</li>';
  }).join('')||'<li><span class="row-main"><span class="row-title">مفيش حلقة بالاسم ده</span></span></li>';
  try{markBtns(list);}catch(e){}
  $$('li[data-li]',list).forEach(li=>{
    const idx=Number(li.dataset.li);
    const go=()=>playLessons(idx);
    const it=lsnQueue[idx]||{};
    li.addEventListener('click',go);
    const pb=li.querySelector('.act.play');if(pb)pb.addEventListener('click',ev=>{ev.stopPropagation();go();});
    const ab=li.querySelector('.act.add');if(ab)ab.addEventListener('click',ev=>{ev.stopPropagation();addItemToPlaylist(it);});
    const shb=li.querySelector('.act.share');if(shb)shb.addEventListener('click',ev=>{ev.stopPropagation();shareItem(it);});
  });
  $$('.act.dl',list).forEach(b=>b.addEventListener('click',async ev=>{
    ev.stopPropagation();
    if(b.dataset.busy)return;
    const url=b.dataset.url;
    if(await hasAudio(url)){paintDlBtn(b,true);return;}
    toast('بيحمّل…');
    try{
      await downloadFile(url,(gg,t)=>paintDlProgress(b,t?gg/t*100:0));
      paintDlBtn(b,true);markBtns(list);
      toast('اتحمّل — هيشتغل بدون نت');
    }catch(e){paintDlError(b);dlFail(e);}
  }));
}
function playLessons(i){
  if(!lsnQueue.length)return;
  const at=Math.max(0,i||0);
  const items=lsnQueue.map((it,k)=>Object.assign({},it,{domId:'lsn-'+k}));
  playQueue(items,at,{section:'lessons',repeat:0,pause:0});
}

/* لغة تصميم واحدة لكل الصفحات: نبذة + عرض المزيد + زر رجوع مدور */
function upgradePageHeroes(){
  document.querySelectorAll('.lib-hero, .pg-head').forEach(box=>{
    if(box.dataset.upgraded)return;
    box.dataset.upgraded='1';
    const p=box.querySelector('p');
    if(p&&!p.closest('.pg-bio')){
      const bio=document.createElement('div');
      bio.className='pg-bio';
      p.parentNode.insertBefore(bio,p);
      bio.appendChild(p);
      if((p.textContent||'').trim().length>80){
        const b=document.createElement('button');
        b.type='button';b.className='pg-more';b.textContent='عرض المزيد';
        bio.appendChild(b);
      }
    }
    const view=box.closest('.view');
    if(view&&!view.querySelector('.pg-back')){
      const b=document.createElement('button');
      b.type='button';b.className='pg-back';b.setAttribute('aria-label','رجوع');
      b.textContent='›';
      b.addEventListener('click',()=>{try{showView('home');}catch(e){}});
      box.appendChild(b);
    }
  });
}
document.addEventListener('click',e=>{
  const b=e.target.closest('.pg-more');
  if(!b)return;
  const bio=b.closest('.pg-bio');
  if(!bio)return;
  const open=bio.classList.toggle('open');
  b.textContent=open?'عرض أقل':'عرض المزيد';
});
function renderAudioLibrary(){
  const body=$('#libBody');if(!body)return;
  const out=[];
  if(reciters.length){
    out.push(libSection('القراء',reciters.map((r,i)=>libRow('reciter',i,r.name,(Array.isArray(r.surahs)&&r.surahs.length<114?ar(r.surahs.length)+' سورة متاحة':'القرآن الكريم كامل')+(r.style?' · '+r.style:'')))));
  }
  if(typeof SERIES!=='undefined'&&SERIES.length){
    out.push(libSection('السيرة النبوية',SERIES.map((sr,i)=>libRow('seerah',i,sr.title,sr.sheikh+' — '+ar(sr.items.length)+' حلقة'))));
  }
  const simple=[];
  if(bukhari.length)simple.push(libRow('bukhari',0,'صحيح البخاري',ar(bukhari.length)+' كتاب مسموع'));
  if(seerah.length)simple.push(libRow('hisham',0,'السيرة النبوية لابن هشام',ar(seerah.length)+' حلقة'));
  if(ruqyah.length)simple.push(libRow('ruqyah',0,'الرقية الشرعية',ar(ruqyah.length)+' مقطع بأصوات القراء'));
  simple.push(libRow('lessons',0,'دروس عقائدية','الدروس والتواشيح والابتهالات والفقه والعقيدة والتوحيد'));
  if(mutoon.length)simple.push(libRow('mutoon',0,'المتون العلمية',ar(mutoon.length)+' متن'));
  if(adhan.length)simple.push(libRow('adhan',0,'الأذان',ar(adhan.length)+' صوت مؤذن'));
  if(adhAudio.length)simple.push(libRow('adhkar',0,'الأذكار الصوتية',ar(adhAudio.length)+' مقطع'));
  if(radio.length)simple.push(libRow('radio',0,'إذاعة القرآن',ar(radio.length)+' محطة بث مباشر — يحتاج نت'));
  if(simple.length)out.push(libSection('أقسام تانية',simple));
  body.innerHTML=out.join('');
}
function bindAudioLibrary(){
  const body=$('#libBody');if(!body||body.dataset.bound)return;
  body.dataset.bound='1';
  body.addEventListener('click',e=>{
    const li=e.target.closest('li[data-lib]');if(!li)return;
    const k=li.dataset.lib,i=Number(li.dataset.i)||0;
    if(k==='reciter'){const r=reciters[i];if(r){curReciter=r;store.set('reciter',r.id);$('#reciterName').textContent=r.name;renderSurahs('');showView('quran');}}
    else if(k==='seerah'){curSeries=i;renderBadr();showView('seerah');}
    else if(k==='hisham'){showView('seerah');const b=$$('#srSeg .seg-btn').find(x=>x.dataset.s==='hisham');if(b)b.click();}
    else showView(k);
  });
}

/* ---------- events ---------- */
$$('.tab').forEach(t=>t.addEventListener('click',()=>showView(t.dataset.view)));
(function initBackButton(){
  const A=window.Capacitor&&window.Capacitor.Plugins&&window.Capacitor.Plugins.App;
  if(!A||!A.addListener)return;
  try{A.addListener('backButton',()=>{try{navBack();}catch(e){}});}catch(e){}
})();
$$('#qSeg .seg-btn').forEach(b=>b.addEventListener('click',()=>showQuranPanel(b.dataset.p)));
$$('[data-go]').forEach(b=>b.addEventListener('click',()=>{if(b.dataset.lsn){const g=lessonGroups();const k=g.findIndex(x=>x.id===b.dataset.lsn);if(k>=0){lsnSeries=k;const sel=$('#lsnSeriesSel');if(sel)sel.dataset.n='';renderAudioLessons();}}showView(b.dataset.go);}));
const tawQ=$('#tawSearch');if(tawQ)tawQ.addEventListener('input',()=>renderTawashih(tawQ.value));
const tawAll=$('#tawPlayAll');if(tawAll)tawAll.addEventListener('click',()=>playTawashih(0));
const ibQ=$('#ibSearch');if(ibQ)ibQ.addEventListener('input',()=>renderIbtihalat(ibQ.value));
const ibAll=$('#ibPlayAll');if(ibAll)ibAll.addEventListener('click',()=>playIbtihalat(0));
/* مؤقت النوم: يوقف التشغيل بعد مدة مختارة */
let sleepMin=0,sleepTO=null;
const sleepBtn=$('#pSleep');
if(sleepBtn)sleepBtn.addEventListener('click',()=>{
  const opts=[0,15,30,45,60,90];
  sleepMin=opts[(opts.indexOf(sleepMin)+1)%opts.length];
  clearTimeout(sleepTO);sleepTO=null;
  sleepBtn.textContent=sleepMin?('نوم: '+ar(sleepMin)+' د'):'مؤقت النوم';
  sleepBtn.classList.toggle('on',!!sleepMin);
  if(sleepMin){toast('هيوقف التشغيل بعد '+ar(sleepMin)+' دقيقة');sleepTO=setTimeout(()=>{try{$('#pStop').click();}catch(e){}sleepMin=0;sleepBtn.textContent='مؤقت النوم';sleepBtn.classList.remove('on');toast('وقف مؤقت النوم التشغيل');},sleepMin*60000);}
  else toast('اتلغى مؤقت النوم');
});
$$('#srSeg .seg-btn').forEach(b=>b.addEventListener('click',()=>{
  $$('#srSeg .seg-btn').forEach(x=>x.classList.toggle('active',x===b));
  $$('#v-seerah .qpanel').forEach(p=>p.classList.toggle('active',p.id==='sr-p-'+b.dataset.s));
  window.scrollTo(0,0);
}));
const sbAll=$('#srBadrPlayAll');if(sbAll)sbAll.addEventListener('click',()=>playBadr(0));
const pAll=$('#playAllSurahs');if(pAll)pAll.addEventListener('click',playReciterAll);
$$('#lsnSeg .seg-btn').forEach(b=>b.addEventListener('click',()=>{
  $$('#lsnSeg .seg-btn').forEach(x=>x.classList.toggle('active',x===b));
  const audio=b.dataset.lp==='audio';
  const ap=$('#lsn-p-audio'),tp=$('#lsn-p-text');
  if(ap)ap.classList.toggle('active',audio);
  if(tp)tp.classList.toggle('active',!audio);
}));
const recMoreBtn=$('#recMore');if(recMoreBtn)recMoreBtn.addEventListener('click',()=>{
  const box=$('#recBioBox');if(!box)return;
  const open=box.classList.toggle('open');
  recMoreBtn.textContent=open?'عرض أقل':'عرض المزيد';
});
function setTheme(t){document.documentElement.dataset.theme=t;store.set('theme',t);}
window.setTheme=setTheme;
const themeBtn=$('#themeBtn');
if(themeBtn)themeBtn.addEventListener('click',()=>setTheme(document.documentElement.dataset.theme==='dark'?'light':'dark'));
$('#surahSearch').addEventListener('input',e=>renderSurahs(e.target.value));
$('#bkSearch').addEventListener('input',e=>renderLibrary('bk',e.target.value));
$('#srSearch').addEventListener('input',e=>renderLibrary('sr',e.target.value));
$('#adhSearch').addEventListener('input',e=>renderAdhCats(e.target.value));
$('#reciterSearch').addEventListener('input',e=>renderReciters(e.target.value));
$('#reciterChip').addEventListener('click',()=>{$('#sheet').hidden=false;renderReciters('');$('#reciterSearch').value='';});
$('#sheetClose').addEventListener('click',()=>{$('#sheet').hidden=true;});
$('#sheet').addEventListener('click',e=>{if(e.target.id==='sheet')$('#sheet').hidden=true;});
$('#msSelect').addEventListener('change',e=>renderMushaf(Number(e.target.value)));
$('#msPrev').addEventListener('click',()=>renderMushaf(Math.max(1,Number($('#msSelect').value)-1)));
$('#msNext').addEventListener('click',()=>renderMushaf(Math.min(114,Number($('#msSelect').value)+1)));
$('#fsPlus').addEventListener('click',()=>{msFont=Math.min(44,msFont+2);store.set('msFont',msFont);applyFontSize();});
$('#fsMinus').addEventListener('click',()=>{msFont=Math.max(18,msFont-2);store.set('msFont',msFont);applyFontSize();});
$('#bkPlayAll').addEventListener('click',()=>playLibrary('bk',0));
$('#srPlayAll').addEventListener('click',()=>playLibrary('sr',0));

/* الدروس الصوتية: نفس شكل صفحة القارئ */
const lsnSel=$('#lsnSeriesSel');
if(lsnSel)lsnSel.addEventListener('change',()=>{lsnSeries=Number(lsnSel.value)||0;lsnFilter='';const q=$('#lsnQ');if(q)q.value='';renderAudioLessons();window.scrollTo(0,0);});
const lsnQ=$('#lsnQ');
if(lsnQ)lsnQ.addEventListener('input',()=>{lsnFilter=lsnQ.value||'';renderAudioLessons();});
const lsnMore=$('#lsnMore');
if(lsnMore)lsnMore.addEventListener('click',()=>{const box=$('#lsnBioBox');const open=box.classList.toggle('open');lsnMore.textContent=open?'عرض أقل':'عرض المزيد';});
const lsnPlaylist=$('#lsnPlaylist');
if(lsnPlaylist)lsnPlaylist.addEventListener('click',()=>showView('playlist'));
const lsnPlayAll=$('#lsnPlayAll');
if(lsnPlayAll)lsnPlayAll.addEventListener('click',()=>{if(lsnQueue.length)playLessons(0);});

/* الأذان: اختيار المؤذن بيتحفظ ونفسه اللي في الإعدادات */
const adhanPickEl=$('#adhanPick');
if(adhanPickEl)adhanPickEl.addEventListener('change',()=>{
  store.set('adhanIdx',Number(adhanPickEl.value)||0);
  renderAdhan();
  const s2=$('#adhanSel');if(s2)s2.value=String(store.get('adhanIdx',0));
  toast('المؤذن: '+((adhan[Number(adhanPickEl.value)]||{}).name||''));
});
const adhanQ=$('#adhanQ');
if(adhanQ)adhanQ.addEventListener('input',()=>{adhanFilter=adhanQ.value||'';renderAdhan();});
const adhanMore=$('#adhanMore');
if(adhanMore)adhanMore.addEventListener('click',()=>{
  const box=$('#adhanBioBox');const open=box.classList.toggle('open');
  adhanMore.textContent=open?'عرض أقل':'عرض المزيد';
});

const lsnDlAll=$('#lsnDownloadAll');
if(lsnDlAll)lsnDlAll.addEventListener('click',()=>{const g=lessonGroups()[lsnSeries];if(g)downloadAllSeries((g.items||[]).map(x=>x.url),g.title,lsnDlAll);});
const recDlAll=$('#recDownloadAll');
if(recDlAll)recDlAll.addEventListener('click',async()=>{
  if(!curReciter)return;
  if(curReciter.mode==='surah'){
    const ns=(curReciter.surahs&&curReciter.surahs.length?curReciter.surahs:surahs.map((_,i)=>i+1));
    downloadAllSeries(ns.map(n=>reciterSurahURL(n)),'سور '+curReciter.name,recDlAll);
  }else{
    /* قارئ بالآيات: كل سورة عن طريق downloadSurah بالترتيب */
    if(recDlAll.dataset.busy){dlAllCancel=true;return;}
    recDlAll.dataset.busy='1';dlAllCancel=false;const orig=recDlAll.textContent;
    for(let n=1;n<=114&&!dlAllCancel;n++){recDlAll.textContent='بيحمّل سورة '+ar(n)+'/١١٤ — دوس للإيقاف';await downloadSurah(n,null);}
    delete recDlAll.dataset.busy;recDlAll.textContent=orig;toast(dlAllCancel?'وقف التحميل':'خلص تحميل المصحف كامل — يشتغل بدون نت');
  }
});
const bkDlAll=$('#bkDownloadAll');if(bkDlAll)bkDlAll.addEventListener('click',()=>downloadAllSeries(bukhari.map(x=>`${ARCH}/${BK_ID}/${encodeURIComponent(x.f)}`),'صحيح البخاري',bkDlAll));
const srDlAll=$('#srDownloadAll');if(srDlAll)srDlAll.addEventListener('click',()=>downloadAllSeries(seerah.map(x=>`${ARCH}/${SR_ID}/${encodeURIComponent(x.f)}`),'السيرة لابن هشام',srDlAll));
const sbDlAll=$('#srBadrDownloadAll');if(sbDlAll)sbDlAll.addEventListener('click',()=>{const sr=SERIES[curSeries];if(sr)downloadAllSeries(serItems().map(x=>x.url),sr.title,sbDlAll);});
const tawDlAll=$('#tawDownloadAll');if(tawDlAll)tawDlAll.addEventListener('click',()=>downloadAllSeries(tawashih.map(x=>x.url),'التواشيح',tawDlAll));
const ibDlAll=$('#ibDownloadAll');if(ibDlAll)ibDlAll.addEventListener('click',()=>downloadAllSeries(ibtihalat.map(x=>x.url),'الابتهالات',ibDlAll));
const adhanPlayAll=$('#adhanPlayAll');
if(adhanPlayAll)adhanPlayAll.addEventListener('click',()=>{if((adhan||[]).length)playAdhan(Math.min(Math.max(Number(store.get('adhanIdx',0))||0,0),adhan.length-1));});
const adhanPl=$('#adhanPlaylist');
if(adhanPl)adhanPl.addEventListener('click',()=>showView('playlist'));

init();

/* ---------- عدّاد رمضان: ١ رمضان ١٤٤٨ = الإثنين ٨ فبراير ٢٠٢٧ (تقويم أم القرى) ---------- */
const RAMADAN_START=new Date(2027,1,8,0,0,0);
function tickRamadan(){
  const el=$('#ramTimer');if(!el)return;
  try{
    const now=new Date();
    const ms=RAMADAN_START-now;
    if(ms<=0){
      const day=Math.floor((now-RAMADAN_START)/86400000)+1;
      el.innerHTML=day<=30?('<b>رمضان كريم</b> · اليوم '+ar(day)):'<b>رمضان كريم</b>';
      return;
    }
    const d=Math.floor(ms/86400000);
    const h=Math.floor((ms%86400000)/3600000);
    const m=Math.floor((ms%3600000)/60000);
    el.innerHTML='<b>'+ar(d)+'</b> يوم · <b>'+ar(h)+'</b> ساعة · <b>'+ar(m)+'</b> دقيقة';
  }catch(e){}
}
tickRamadan();
setInterval(tickRamadan,20000);

/* ---------- playlist ---------- */
let playlist=store.get('playlist',[]);
function fillPlaylistSelects(){
  $('#plReciter').innerHTML=reciters.map(r=>`<option value="${r.id}">${r.name} — ${r.style}</option>`).join('');
  $('#plReciter').value=curReciter?curReciter.id:'alafasy';
  $('#plSurah').innerHTML=surahs.map(s=>`<option value="${s.n}">${ar(s.n)}. ${s.name}</option>`).join('');
}
function renderPlaylist(){
  const el=$('#plList');
  if(!playlist.length){el.innerHTML='<li class="pl-empty">القائمة فاضية — اختار سورة أو حلقة واضغط «أضف»</li>';return;}
  el.innerHTML=playlist.map((x,i)=>{
    const gen=!!x.u;
    const r=reciters.find(y=>y.id===x.r)||reciters[0];
    const meta=surahs[x.s-1];
    const title=gen?(x.t||'حلقة'):('سورة '+meta.name);
    const sub=gen?(x.sb||'صوت'):(r.name+' · '+ar(meta.ayahs)+' آية');
    return `<li data-i="${i}">
      <span class="num">${ar(i+1)}</span>
      <span class="row-main"><span class="row-title">${title}</span>
      <span class="row-sub">${sub}</span></span>
      <button class="dlbtn del" data-del="${i}" type="button" aria-label="حذف">✕</button></li>`;
  }).join('');
  $$('#plList .del').forEach(b=>b.addEventListener('click',ev=>{
    ev.stopPropagation();
    playlist.splice(Number(b.dataset.del),1);store.set('playlist',playlist);renderPlaylist();
  }));
}
function buildPlaylistQueue(){
  const items=[];
  playlist.forEach(e=>{
    if(e.u){items.push({url:e.u,title:e.t||'حلقة',sub:e.sb||''});return;}
    const r=reciters.find(y=>y.id===e.r)||reciters[0];
    const meta=surahs[e.s-1];
    for(let a=1;a<=meta.ayahs;a++){
      items.push({url:`${CDN}/${r.folder}/${pad3(e.s)}${pad3(a)}.mp3`,
        title:'سورة '+meta.name,sub:`الآية ${ar(a)} · ${r.name}`,meta:{surah:e.s,ayah:a},initial:r.name.trim().slice(0,1)});
    }
  });
  return items;
}
function playPlaylist(){
  if(!playlist.length){toast('ضيف سور أو حلقات للقائمة الأول');return;}
  const items=buildPlaylistQueue();
  playQueue(items,0,{section:'playlist',repeat:0,pause:0});
  toast('شغّال من القائمة — '+ar(items.length)+' آية');
}
$('#openPlaylist').addEventListener('click',()=>{fillPlaylistSelects();renderPlaylist();showView('playlist');});
$('#plAdd').addEventListener('click',()=>{
  playlist.push({r:$('#plReciter').value,s:Number($('#plSurah').value)});
  store.set('playlist',playlist);renderPlaylist();
  toast('اتضافت: سورة '+surahs[Number($('#plSurah').value)-1].name);
});
$('#plPlay').addEventListener('click',playPlaylist);
$('#plClear').addEventListener('click',()=>{playlist=[];store.set('playlist',playlist);renderPlaylist();toast('اتفضّت القائمة');});
$$('[data-view]').forEach(b=>{if(b.classList.contains('backlink'))b.addEventListener('click',()=>showView(b.dataset.view));});

/* ---------- share ---------- */
const APP_URL='https://alandalus-sup.github.io/ashraf/';
async function shareApp(){
  const data={title:'Ashraf',text:'Ashraf — قرآن وصحيح البخاري والسيرة والأذكار. صدقة جارية على أرواح المسلمين والمسلمات.',url:APP_URL};
  if(navigator.share){
    try{await navigator.share(data);return;}
    catch(e){if(e&&e.name==='AbortError')return;}
  }
  try{await navigator.clipboard.writeText(APP_URL);toast('تم النسخ');}
  catch(e){
    const ta=document.createElement('textarea');ta.value=APP_URL;ta.style.position='fixed';ta.style.opacity='0';
    document.body.appendChild(ta);ta.select();
    try{document.execCommand('copy');toast('تم النسخ');}catch(_){toast('انسخ اللينك: '+APP_URL);}
    ta.remove();
  }
}
$$('.ded-share').forEach(b=>b.addEventListener('click',shareApp));
$('#shareApp').addEventListener('click',shareApp);

/* ---------- reciter photos (see CREDITS.md) ---------- */
const RECITER_PHOTOS={
 'مشاري العفاسي':'assets/reciters/mishary.jpg',
 'ماهر المعيقلي':'assets/reciters/maher.jpg',
 'محمد جبريل':'assets/reciters/jebril.jpg',
 'ناصر القطامي':'assets/reciters/qatami.jpg',
 'فارس عباد':'assets/reciters/fares.jpg',
 'ياسر الفيلكاوي':'assets/reciters/yasser.jpg',
 'سمير البشيري':'assets/reciters/samir.jpg'
};
const RECITER_PHOTO_IDS={
  'alafasy':'assets/reciters/mishary.jpg',
  'maher':'assets/reciters/maher.jpg',
  'jibreel':'assets/reciters/jebril.jpg',
  'qatami':'assets/reciters/qatami.jpg',
  'abbad':'assets/reciters/fares.jpg'
};
function reciterPhoto(r){
  if(!r)return '';
  if(typeof r==='object')return RECITER_PHOTO_IDS[r.id]||reciterPhotoByName(r.name);
  return reciterPhotoByName(r);
}
function reciterPhotoByName(name){
  if(!name)return '';
  const key=Object.keys(RECITER_PHOTOS).find(k=>name.includes(k)||k.includes(name.trim()));
  return key?RECITER_PHOTOS[key]:'';
}
/* ---------- adhkar audio ---------- */
const ADH_TYPES=[['أذكار الصباح','الصباح'],['أذكار المساء','المساء'],['أذكار الصباح و المساء','الصباح والمساء'],['أذكار النوم','النوم'],['أذكار الإستيقاظ من النوم','الاستيقاظ']];
let adhReciter='',adhQueue=[];
function adhCount(r){return adhAudio.filter(x=>x.r===r).length;}
function renderAdhAudio(){
  const sel=$('#adhReciter'),grid=$('#adhTypes'),note=$('#adhAudioNote'),all=$('#adhPlayAll');
  if(!adhAudio.length){
    sel.innerHTML='';sel.disabled=true;all.hidden=true;
    grid.innerHTML='<p class="pl-empty">مفيش صوتيات متاحة دلوقتي</p>';return;
  }
  sel.disabled=false;all.hidden=false;
  const reciters=[...new Set(adhAudio.map(x=>x.r))].sort((a,b)=>adhCount(b)-adhCount(a)||a.localeCompare(b,'ar'));
  if(!reciters.includes(adhReciter))adhReciter=reciters[0];
  sel.innerHTML=reciters.map(r=>`<option value="${r}"${r===adhReciter?' selected':''}>${r} — ${ar(adhCount(r))} تسجيلات</option>`).join('');
  sel.onchange=()=>{adhReciter=sel.value;renderAdhAudio();};
  const av=$('#adhAv');const ph=reciterPhoto(adhReciter);
  av.innerHTML=ph?`<img src="${ph}" alt="${adhReciter}">`:`<span class="mono">${adhReciter.trim().slice(0,1)}</span>`;
  const map={};adhAudio.filter(x=>x.r===adhReciter).forEach(x=>{(map[x.t]=map[x.t]||[]).push(x);});
  adhQueue=[];
  grid.innerHTML=ADH_TYPES.map(([key,label])=>{
    const items=map[key];
    if(!items)return `<div class="adh-card off"><span class="adh-t">${label}</span><span class="adh-s">غير متاح</span></div>`;
    return items.map((x,k)=>{
      const i=adhQueue.push(x)-1;
      const part=items.length>1?` · جزء ${ar(k+1)}`:'';
      const aurl=`${ARCH}/${ADH_ID}/${encodeURIComponent(x.f)}`;
      return `<div class="adh-card" role="button" tabindex="0" data-i="${i}">
        <span class="adh-t">${label}</span>
        <span class="adh-s">${fmtDur(x.d)}${part}</span>
        <span class="ok-badge" hidden>✓</span>
        <span class="adh-acts">
          <button class="act play" type="button" aria-label="تشغيل">${ICON_PLAY}</button>
          <button class="act dl" data-url="${aurl}" type="button" aria-label="تحميل">${ICON_DL}</button>
        </span>
      </div>`;
    }).join('');
  }).join('');
  $$('#adhTypes .adh-card[data-i]').forEach(b=>{
    const go=()=>playAdhAudio(Number(b.dataset.i));
    b.addEventListener('click',go);
    b.addEventListener('keydown',ev=>{if(ev.key==='Enter'||ev.key===' '){ev.preventDefault();go();}});
    const pb=b.querySelector('.act.play');if(pb)pb.addEventListener('click',ev=>{ev.stopPropagation();go();});
  });
  $$('#adhTypes .act.dl').forEach(b=>b.addEventListener('click',async ev=>{
    ev.stopPropagation();
    const url=b.dataset.url;
    if(await hasAudio(url)){toast('متحمّل بالفعل');paintDlBtn(b,true);return;}
    toast('بيحمّل…');
    try{const size=await downloadFile(url,(g,t)=>toast('بيحمّل… '+ar(Math.round(g/t*100))+'%'));
      paintDlBtn(b,true);markAdh();toast('اتحمّل ('+fmtMB(size)+') — هيشتغل بدون نت');}
    catch(e){dlFail(e);}
  }));
  markAdh();
  all.onclick=()=>playAdhAudio(0);
  note.textContent=`${ar(adhAudio.length)} تسجيلًا لـ${ar(reciters.length)} قارئًا، كلها متاحة من القائمة.`;
}
function playAdhAudio(i){
  if(!adhQueue.length)return;
  const items=adhQueue.map(x=>({url:`${ARCH}/adkar-Morning-Evening/${encodeURIComponent(x.f)}`,
    title:x.t,sub:'أذكار صوتية · '+x.r,dur:x.d,img:reciterPhoto(x.r)||undefined,initial:x.r.trim().slice(0,1)}));
  playQueue(items,i,{section:'adhkar-audio',repeat:0,pause:0});
}
$$('#adhSeg .seg-btn').forEach(b=>b.addEventListener('click',()=>{
  const ap=b.dataset.ap;
  $$('#adhSeg .seg-btn').forEach(x=>x.classList.toggle('active',x===b));
  $('#adhAudioPanel').classList.toggle('active',ap==='audio');
  $('#adhHome').hidden=ap==='audio';
  if(ap==='audio'&&!$('#adhTypes').children.length)renderAdhAudio();
}));
