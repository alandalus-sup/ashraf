/* Home: prayer times (local computation), city picker, adhan, downloads */
(function(){
  var CITIES=[
    {n:'الرياض — السعودية',la:24.7136,lo:46.6753,tz:'Asia/Riyadh',m:'umm'},
    {n:'مكة المكرمة — السعودية',la:21.3891,lo:39.8579,tz:'Asia/Riyadh',m:'umm'},
    {n:'المدينة المنورة — السعودية',la:24.4672,lo:39.6111,tz:'Asia/Riyadh',m:'umm'},
    {n:'جدة — السعودية',la:21.4858,lo:39.1925,tz:'Asia/Riyadh',m:'umm'},
    {n:'الدمام — السعودية',la:26.4207,lo:50.0888,tz:'Asia/Riyadh',m:'umm'},
    {n:'أبها — السعودية',la:18.2164,lo:42.5053,tz:'Asia/Riyadh',m:'umm'},
    {n:'تبوك — السعودية',la:28.3835,lo:36.5662,tz:'Asia/Riyadh',m:'umm'},
    {n:'بريدة — السعودية',la:26.3260,lo:43.9750,tz:'Asia/Riyadh',m:'umm'},
    {n:'حائل — السعودية',la:27.5219,lo:41.6907,tz:'Asia/Riyadh',m:'umm'},
    {n:'الطائف — السعودية',la:21.2854,lo:40.4183,tz:'Asia/Riyadh',m:'umm'},
    {n:'خميس مشيط — السعودية',la:18.3000,lo:42.7333,tz:'Asia/Riyadh',m:'umm'},
    {n:'ينبع — السعودية',la:24.0895,lo:38.0618,tz:'Asia/Riyadh',m:'umm'},
    {n:'القاهرة — مصر',la:30.0444,lo:31.2357,tz:'Africa/Cairo',m:'egy'},
    {n:'الإسكندرية — مصر',la:31.2001,lo:29.9187,tz:'Africa/Cairo',m:'egy'},
    {n:'دبي — الإمارات',la:25.2048,lo:55.2708,tz:'Asia/Dubai',m:'mwl'},
    {n:'أبوظبي — الإمارات',la:24.4539,lo:54.3773,tz:'Asia/Dubai',m:'mwl'},
    {n:'الدوحة — قطر',la:25.2854,lo:51.5310,tz:'Asia/Qatar',m:'mwl'},
    {n:'الكويت — الكويت',la:29.3759,lo:47.9774,tz:'Asia/Kuwait',m:'mwl'},
    {n:'المنامة — البحرين',la:26.2285,lo:50.5860,tz:'Asia/Bahrain',m:'mwl'},
    {n:'مسقط — عمان',la:23.5880,lo:58.3829,tz:'Asia/Muscat',m:'mwl'},
    {n:'عمّان — الأردن',la:31.9539,lo:35.9106,tz:'Asia/Amman',m:'mwl'},
    {n:'بيروت — لبنان',la:33.8938,lo:35.5018,tz:'Asia/Beirut',m:'mwl'},
    {n:'بغداد — العراق',la:33.3152,lo:44.3661,tz:'Asia/Baghdad',m:'mwl'},
    {n:'الخرطوم — السودان',la:15.5007,lo:32.5599,tz:'Africa/Khartoum',m:'mwl'},
    {n:'تونس — تونس',la:36.8065,lo:10.1815,tz:'Africa/Tunis',m:'mwl'},
    {n:'الجزائر — الجزائر',la:36.7538,lo:3.0588,tz:'Africa/Algiers',m:'mwl'},
    {n:'الرباط — المغرب',la:34.0209,lo:-6.8416,tz:'Africa/Casablanca',m:'mwl'},
    {n:'إستانبول — تركيا',la:41.0082,lo:28.9784,tz:'Europe/Istanbul',m:'mwl'},
    {n:'لندن — بريطانيا',la:51.5074,lo:-0.1278,tz:'Europe/London',m:'mwl'},
    {n:'باريس — فرنسا',la:48.8566,lo:2.3522,tz:'Europe/Paris',m:'mwl'},
    {n:'برلين — ألمانيا',la:52.5200,lo:13.4050,tz:'Europe/Berlin',m:'mwl'},
    {n:'نيويورك — أمريكا',la:40.7128,lo:-74.0060,tz:'America/New_York',m:'mwl'},
    {n:'تورونتو — كندا',la:43.6532,lo:-79.3832,tz:'America/Toronto',m:'mwl'},
    {n:'كوالالمبور — ماليزيا',la:3.1390,lo:101.6869,tz:'Asia/Kuala_Lumpur',m:'mwl'},
    {n:'جاكرتا — إندونيسيا',la:-6.2088,lo:106.8456,tz:'Asia/Jakarta',m:'mwl'},
    {n:'كراتشي — باكستان',la:24.8607,lo:67.0011,tz:'Asia/Karachi',m:'mwl'},
    {n:'سيدني — أستراليا',la:-33.8688,lo:151.2093,tz:'Australia/Sydney',m:'mwl'}
  ];
  var METHODS={umm:{fajrAngle:18.5,ishaMinutes:90},egy:{fajrAngle:19.5,ishaAngle:17.5},mwl:{fajrAngle:18,ishaAngle:17}};
  var KEYS=['fajr','sunrise','dhuhr','asr','maghrib','isha'];
  var NAMES={fajr:'الفجر',sunrise:'الشروق',dhuhr:'الظهر',asr:'العصر',maghrib:'المغرب',isha:'العشاء'};
  var PRAYER_KEYS=['fajr','dhuhr','asr','maghrib','isha'];
  var city=CITIES[0],today=null,tomorrow=null,timer=null,nextKey='',nextAt=null;

  function arDigits(str){return String(str).replace(/[0-9]/g,function(d){return '٠١٢٣٤٥٦٧٨٩'[d];});}
  function cityParts(d){ // {y,m,d} in city tz
    var f=new Intl.DateTimeFormat('en-CA',{timeZone:city.tz,year:'numeric',month:'2-digit',day:'2-digit'});
    var p=f.formatToParts(d),o={};
    p.forEach(function(x){o[x.type]=x.value;});
    return {y:+o.year,m:+o.month,d:+o.day};
  }
  function build(parts){
    var t=Prayer.times(parts.y,parts.m-1,parts.d,city.la,city.lo,METHODS[city.m]||METHODS.mwl);
    return Prayer.toInstants(parts.y,parts.m-1,parts.d,t);
  }
  function fmtTime(inst){
    return new Intl.DateTimeFormat('ar-EG',{hour:'numeric',minute:'2-digit',timeZone:city.tz}).format(inst);
  }
  function recompute(){
    var now=new Date();
    var cp=cityParts(now);
    today=build(cp);
    var nxt=new Date(Date.UTC(cp.y,cp.m-1,cp.d)+86400000);
    tomorrow=build(cityParts(nxt));
    render();
  }
  function findNext(now){
    for(var i=0;i<PRAYER_KEYS.length;i++){
      var k=PRAYER_KEYS[i];
      if(today[k]>now){return {key:k,at:today[k],tomorrow:false};}
    }
    return {key:'fajr',at:tomorrow.fajr,tomorrow:true};
  }
  function pad(n){return (n<10?'0':'')+n;}
  function render(){
    var grid=document.getElementById('prayGrid');
    var now=new Date();
    var nx=findNext(now);
    nextKey=nx.key;nextAt=nx.at;
    grid.innerHTML=KEYS.map(function(k){
      return '<div class="pg-item'+(k===nx.key?' next':'')+'"><span class="pg-n">'+NAMES[k]+'</span><span class="pg-t">'+fmtTime(today[k])+'</span></div>';
    }).join('');
    document.getElementById('pnName').textContent=NAMES[nx.key];
    document.getElementById('pnAt').textContent=fmtTime(nx.at)+(nx.tomorrow?' — بكرة':'');
    tick();
  }
  function tick(){
    if(!nextAt)return;
    var ms=nextAt-new Date();
    if(ms<0){
      var due=nextKey;
      if(typeof window.onPrayerDue==='function'){try{window.onPrayerDue(due);}catch(e){}}
      recompute();return;
    }
    var s=Math.floor(ms/1000),h=Math.floor(s/3600),m=Math.floor((s%3600)/60),ss=s%60;
    document.getElementById('pnCount').textContent=arDigits(pad(h)+':'+pad(m)+':'+pad(ss));
  }
  function saveCity(){
    try{store.set('city',{n:city.n,la:city.la,lo:city.lo,tz:city.tz,m:city.m});}catch(e){}
  }
  function initSelect(){
    var sel=document.getElementById('citySel');
    var saved=null;try{saved=store.get('city',null);}catch(e){}
    if(saved&&saved.la!=null){
      var i=CITIES.findIndex(function(c){return c.n===saved.n;});
      if(i>=0){city=CITIES[i];}else{city=saved;CITIES.unshift(saved);}
    }
    sel.innerHTML=CITIES.map(function(c,i){return '<option value="'+i+'"'+(c.n===city.n?' selected':'')+'>'+c.n+'</option>';}).join('');
    sel.onchange=function(){
      city=CITIES[+sel.value]||CITIES[0];
      saveCity();recompute();
    };
  }
  function km(a1,o1,a2,o2){
    var R=6371,dLa=(a2-a1)*Math.PI/180,dLo=(o2-o1)*Math.PI/180;
    var x=Math.sin(dLa/2)*Math.sin(dLa/2)+Math.cos(a1*Math.PI/180)*Math.cos(a2*Math.PI/180)*Math.sin(dLo/2)*Math.sin(dLo/2);
    return 2*R*Math.asin(Math.min(1,Math.sqrt(x)));
  }
  function setSelect(){
    var sel=document.getElementById('citySel');
    if(!sel)return;
    sel.innerHTML=CITIES.map(function(c,i){return '<option value="'+i+'"'+(c.n===city.n?' selected':'')+'>'+c.n+'</option>';}).join('');
  }
  function locate(btn){
    var label=btn?btn.textContent:'';
    if(btn){btn.textContent='بحدد…';btn.disabled=true;}
    function done(){if(btn){btn.textContent=label;btn.disabled=false;}}
    var get=window.GeoGet||function(ok,no){if(!navigator.geolocation){no&&no();return;}navigator.geolocation.getCurrentPosition(ok,no,{timeout:12000,maximumAge:600000});};
    get(function(pos){
      var la=pos.coords.latitude,lo=pos.coords.longitude,best=null,bd=1e9;
      CITIES.forEach(function(c){var d=km(la,lo,c.la,c.lo);if(d<bd){bd=d;best=c;}});
      if(best&&bd<=600){
        city=best;setSelect();saveCity();recompute();
        var note=document.getElementById('prayNote');
        if(note)note.textContent='أقرب مدينة لموقعك: '+best.n.replace(' — ','، ')+' (حوالي '+arDigits(Math.round(bd))+' كم). تقدر تغيّرها من القائمة.';
        toast('المدينة: '+best.n.split(' — ')[0]);
      }else{
        var tz='UTC';try{tz=Intl.DateTimeFormat().resolvedOptions().timeZone||'UTC';}catch(e){}
        city={n:'موقعي الحالي',la:la,lo:lo,tz:tz,m:'mwl'};
        if(CITIES.findIndex(function(c){return c.n==='موقعي الحالي';})<0)CITIES.unshift(city);
        setSelect();saveCity();recompute();
        var n2=document.getElementById('prayNote');
        if(n2)n2.textContent='المواقيت محسوبة على موقعك الحالي.';
        toast('المواقيت على موقعك الحالي');
      }
      done();
    },function(){
      done();toast('مش قادر أجيب موقعك — المدينة زي ما هي، اختارها من القائمة');
    });
  }
  function init(){
    initSelect();recompute();
    clearInterval(timer);timer=setInterval(tick,1000);
    document.getElementById('adhanNow').addEventListener('click',function(){
      if(typeof adhan==='undefined'||!adhan||!adhan.length){toast('الأذان هيتحمّل بعد لحظة');return;}
      playAdhan(Math.min(Math.max(Number(store.get('adhanIdx',0))||0,0),adhan.length-1));
    });
    document.getElementById('locBtn').addEventListener('click',function(){locate(this);});
    var lb2=document.getElementById('locBtn2');
    if(lb2)lb2.addEventListener('click',function(){locate(this);});
    renderDownloads();
    var dlTab=document.querySelector('.tab[data-view="downloads"]');
    if(dlTab)dlTab.addEventListener('click',renderDownloads);
  }
  /* ترتيب طبيعي: رقم السورة، أو رقم الكتاب/الحلقة من أول اسم الملف */
  function dlNum(u){
    var n=dlFileName(u);
    var m=/^(\d{1,3})/.exec(n);
    if(m)return parseInt(m[1],10);
    var s=/^s(\d{1,3})\d{3}\.mp3$/i.exec(n);
    if(s)return parseInt(s[1],10);
    return 9999;
  }
  var GROUP_ORDER=['القرآن','البخاري','السيرة','الدروس والتفسير','الأذكار','الرقية','الأذان','أخرى'];
  function groupRank(g){var i=GROUP_ORDER.indexOf(g);return i<0?99:i;}
  function reciterRank(name){
    try{
      if(typeof reciters!=='undefined'&&reciters){
        for(var i=0;i<reciters.length;i++){if(reciters[i].name===name)return i;}
      }
    }catch(e){}
    return 999;
  }
  function dlGroup(url){
    if(!url)return 'أخرى';
    var u=url.toLowerCase();
    if(u.indexOf('everyayah.com')>=0)return 'القرآن';
    if(u.indexOf('mp3quran')>=0)return 'القرآن';
    if(u.indexOf('nida2at')>=0)return 'الأذان';
    if(u.indexOf('al-seerah-nabawiyyah')>=0||u.indexOf('seera_sheikh')>=0||u.indexOf('/seera_')>=0||
       u.indexOf('mohamed-hassan_qrtoba')>=0||u.indexOf('samir-mustafa-archive')>=0)return 'السيرة';
    if(u.indexOf('roqya-shar2ya')>=0)return 'الرقية';
    if(u.indexOf('adhkar-audio')>=0||u.indexOf('adhkar')>=0)return 'الأذكار';
    if(u.indexOf('bukhari')>=0)return 'البخاري';
    if(u.indexOf('archive.org')>=0)return 'الدروس والتفسير';
    return 'أخرى';
  }
  function dlName(url){
    var name='';try{name=decodeURIComponent(url.split('/').pop()||'');}catch(e){name=url.split('/').pop()||'';}
    return name.replace(/\.mp3$/i,'');
  }
  function dlFileName(u){
    try{return decodeURIComponent((u.split('/').pop()||''));}catch(e){return (u.split('/').pop()||'');}
  }
  function isLegacy(u){
    if(/everyayah\.com/i.test(u))return true;
    return /^\d{6}\.mp3$/i.test(dlFileName(u));
  }
  function dlReciterAr(u){
    try{
      if(typeof reciters!=='undefined'&&reciters){
        var r=reciters.find(function(x){return x.base&&u.indexOf(x.base)===0;});
        if(r)return r.name;
      }
    }catch(e){}
    /* رابط قديم بقاعدة اتغيرت: جمّع حسب مجلد القارئ في الرابط نفسه
       بدل ما كله يقع تحت «قاريء» واحد ويختلط ببعضه */
    try{
      var seg=u.split('?')[0].split('/').filter(Boolean);
      var folder=seg[seg.length-2]||'';
      if(/^r\d+$/i.test(folder)&&seg.length>=3)folder=seg[seg.length-3];
      if(folder)return decodeURIComponent(folder).replace(/[_-]+/g,' ');
    }catch(e){}
    return '';
  }
  function dlSurahTitle(u){
    var m=/^(\d{3})\.mp3$/i.exec(dlFileName(u));
    if(m){
      var n=Number(m[1]);
      if(!(n>=1&&n<=114))return '';
      try{
        if(typeof surahs!=='undefined'&&surahs&&surahs[n-1])return 'سورة '+surahs[n-1].name;
      }catch(e){}
      return 'السورة '+arDigits(n);
    }
    /* ملف آية قديم SSSAAA.mp3 */
    var a=/^(\d{3})(\d{3})\.mp3$/i.exec(dlFileName(u));
    if(a){
      var sn=Number(a[1]),an=Number(a[2]);
      if(sn>=1&&sn<=114){
        try{
          if(typeof surahs!=='undefined'&&surahs&&surahs[sn-1])return 'سورة '+surahs[sn-1].name+' — آية '+arDigits(an);
        }catch(e){}
        return 'السورة '+arDigits(sn)+' — آية '+arDigits(an);
      }
    }
    return '';
  }
  function dlRowHtml(u,idx,title,sub){
    var t=String(title).replace(/"/g,'&quot;'), sb=String(sub).replace(/"/g,'&quot;');
    return '<li data-url="'+u+'" data-title="'+t+'" data-sub="'+sb+'"><span class="num">'+arDigits(idx+1)+'</span>'+
      '<span class="row-main"><span class="row-title">'+title+'</span>'+
      '<span class="row-sub">'+sub+'</span></span>'+
      '<span class="row-play"><svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z" fill="currentColor"/></svg></span>'+
      '<button class="row-del" data-del="'+u+'" type="button" aria-label="حذف"><svg viewBox="0 0 24 24"><path d="M6 7h12M9 7V5h6v2M8 7l1 12h6l1-12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg></button></li>';
  }
  var DL_ICONS={
    'القرآن':'<path d="M4 5.5c3-1.4 5.6-1.4 8 0v13c-2.4-1.4-5-1.4-8 0zM20 5.5c-3-1.4-5.6-1.4-8 0v13c2.4-1.4 5-1.4 8 0z" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/>',
    'البخاري':'<path d="M6 3h12a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H6zM6 3v18M9.5 7h6M9.5 10.5h6" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/>',
    'السيرة':'<path d="M19 14.5A8 8 0 1 1 9.5 5a6.5 6.5 0 0 0 9.5 9.5z" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/>',
    'الدروس والتفسير':'<path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20V4a1 1 0 0 0-1-1H6.5A2.5 2.5 0 0 0 4 5.5zM4 19.5A2.5 2.5 0 0 0 6.5 22H20v-5" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/>',
    'الأذكار':'<circle cx="12" cy="7" r="2.2" fill="none" stroke="currentColor" stroke-width="1.7"/><circle cx="6.5" cy="11" r="2.2" fill="none" stroke="currentColor" stroke-width="1.7"/><circle cx="17.5" cy="11" r="2.2" fill="none" stroke="currentColor" stroke-width="1.7"/><circle cx="8.5" cy="16.5" r="2.2" fill="none" stroke="currentColor" stroke-width="1.7"/><circle cx="15.5" cy="16.5" r="2.2" fill="none" stroke="currentColor" stroke-width="1.7"/>',
    'الرقية':'<path d="M12 3l7 3v6c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6z" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/><path d="M9 12l2 2 4-4" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/>',
    'الأذان':'<path d="M6 16V11a6 6 0 1 1 12 0v5l1.6 2H4.4z" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/><path d="M10 19.5a2 2 0 0 0 4 0" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/>',
    'أخرى':'<path d="M9 18V6l10-2v11" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/><circle cx="6.5" cy="18" r="2.5" fill="none" stroke="currentColor" stroke-width="1.7"/><circle cx="16.5" cy="15" r="2.5" fill="none" stroke="currentColor" stroke-width="1.7"/>'
  };
  var dlOpenCat='';
  function dlCatIcon(g){return '<svg viewBox="0 0 24 24" width="26" height="26">'+(DL_ICONS[g]||DL_ICONS['أخرى'])+'</svg>';}
  async function renderDownloads(){
    var list=document.getElementById('dlList'),hint=document.getElementById('dlHint');
    if(!list)return;
    /* نتحقق من الملفات الأول: التالف بيتشال، والمحفوظ في IndexedDB بيتعرف عليه المشغّل */
    try{if(typeof verifiedSet==='function')await verifiedSet();}catch(e){}
    var keys=[];try{keys=await audioKeys();}catch(e){}
    if(!keys.length){list.innerHTML='';hint.hidden=false;return;}
    hint.hidden=true;
    /* المحمّلات القديمة (آية آية) تظهر وتشتغل زي غيرها، ما تتمسحش */
    var fresh=keys;
    var cats=[];

    var quran=fresh.filter(function(u){return dlGroup(u)==='القرآن';});
    if(quran.length){
      var byRec={};
      quran.forEach(function(u){
        var rn=dlReciterAr(u)||'قاريء';
        (byRec[rn]=byRec[rn]||[]).push(u);
      });
      Object.keys(byRec).sort(function(a,b){
        return reciterRank(a)-reciterRank(b)||a.localeCompare(b,'ar');
      }).forEach(function(rn){
        var files=byRec[rn].slice().sort(function(a,b){
          return dlNum(a)-dlNum(b)||dlFileName(a).localeCompare(dlFileName(b),'ar');
        });
        cats.push({g:'القرآن',name:'القرآن — '+rn,n:files.length,rows:files.map(function(u,i){
            var t=dlSurahTitle(u)||dlFileName(u).replace(/\.mp3$/i,'');
            return dlRowHtml(u,i,t,rn);
          }).join('')});
      });
    }

    var others={};
    fresh.filter(function(u){return dlGroup(u)!=='القرآن';}).forEach(function(u){
      var g=dlGroup(u);(others[g]=others[g]||[]).push(u);
    });
    Object.keys(others).sort(function(a,b){return groupRank(a)-groupRank(b)||a.localeCompare(b,'ar');}).forEach(function(g){
      var arr=others[g].slice().sort(function(a,b){
        return dlNum(a)-dlNum(b)||dlFileName(a).localeCompare(dlFileName(b),'ar');
      });
      cats.push({g:g,name:g,n:arr.length,rows:arr.map(function(u,i){return dlRowHtml(u,i,dlFileName(u).replace(/\.mp3$/i,''),'محفوظ على الجهاز');}).join('')});
    });

    /* أيقونات تصنيفات: اضغط الأيقونة تظهر قائمة اللي اتحمّل فيها بس */
    var html='<div class="dl-cats">'+cats.map(function(c,i){
      var open=dlOpenCat===c.name;
      return '<button class="dl-cat'+(open?' open':'')+'" data-cat="'+i+'" type="button" aria-expanded="'+open+'">'+
        '<span class="dl-cat-ico">'+dlCatIcon(c.g)+'</span>'+
        '<span class="dl-cat-name">'+c.name+'</span>'+
        '<span class="dl-cat-n">'+arDigits(c.n)+' ملف</span>'+
        '<span class="dl-cat-chev">⌄</span></button>';
    }).join('')+'</div>'+cats.map(function(c,i){
      var open=dlOpenCat===c.name;
      return '<div class="dlg dl-panel" data-panel="'+i+'"'+(open?'':' hidden')+'>'+
        '<div class="dlg-head"><h3>'+c.name+'</h3><span class="dlg-n">'+arDigits(c.n)+' ملف</span></div>'+
        '<ul class="list">'+c.rows+'</ul></div>';
    }).join('');
    list.innerHTML=html;
    Array.prototype.forEach.call(list.querySelectorAll('button[data-cat]'),function(b){
      b.addEventListener('click',function(){
        var c=cats[Number(b.dataset.cat)];
        dlOpenCat=(dlOpenCat===c.name)?'':c.name;
        Array.prototype.forEach.call(list.querySelectorAll('button[data-cat]'),function(x){
          var on=cats[Number(x.dataset.cat)].name===dlOpenCat;
          x.classList.toggle('open',on);x.setAttribute('aria-expanded',on);
        });
        Array.prototype.forEach.call(list.querySelectorAll('[data-panel]'),function(pn){
          var on=cats[Number(pn.dataset.panel)].name===dlOpenCat;
          pn.hidden=!on;
          if(on)pn.scrollIntoView({behavior:'smooth',block:'start'});
        });
      });
    });
    var sz=document.getElementById('dlSize');
    if(sz){var n=Object.keys(dlLoad()).length;sz.textContent=n?('عدد الملفات المحفوظة على جهازك: '+arDigits(n)):'مفيش ملفات محفوظة لسه';}

    Array.prototype.forEach.call(list.querySelectorAll('button[data-del]'),function(b){
      b.addEventListener('click',async function(ev){
        ev.stopPropagation();
        var u=b.dataset.del;
        if(!window.confirm('تحذف الملف من الجهاز؟ لو عايزه تاني بدون نت هتحتاج تحمّله من جديد.'))return;
        await window.deleteAudio(u);
        try{if(typeof window.refreshDlMarks==='function')window.refreshDlMarks();}catch(e){}
        renderDownloads();
      });
    });

    Array.prototype.forEach.call(list.querySelectorAll('li[data-url]'),function(li){
      li.addEventListener('click',function(){
        var ul=li.parentNode;
        var rows=Array.prototype.slice.call(ul.querySelectorAll('li[data-url]'));
        var idx=rows.indexOf(li);
        var items=rows.map(function(r){return {url:r.dataset.url,title:r.dataset.title,sub:r.dataset.sub};});
        playQueue(items,Math.max(0,idx),{section:'downloads',repeat:0,pause:0});
      });
    });
  }
  /* صفحة التنزيلات تتعاد كل مرة تفتح، عشان الملف اللي نزل جديد يظهر */
  window.renderDownloads=renderDownloads;
  window.Home={
    city:function(){return city;},
    today:function(){return today;},
    method:function(){return METHODS[city.m]||METHODS.mwl;},
    cities:function(){return CITIES;},
    locate:function(){var b=document.getElementById('locBtn');if(b)locate(b);else locate(null);}
  };
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',init);else init();
})();
