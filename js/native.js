/* Native layer: background audio controls (lock screen), local notifications, geolocation */
(function(){
  var CAP=(window.Capacitor&&window.Capacitor.Plugins)||{};
  var MC=CAP.CapacitorMusicControls||null;
  var LN=CAP.LocalNotifications||null;
  var GE=CAP.Geolocation||null;

  var REM_BASE=7000, PRAY_BASE=5000;
  var LABELS={fajr:'الفجر',dhuhr:'الظهر',asr:'العصر',maghrib:'المغرب',isha:'العشاء'};
  function arN(n){return String(n).replace(/[0-9]/g,function(d){return '٠١٢٣٤٥٦٧٨٩'[d];});}
  function ids(base,n){var a=[];for(var i=0;i<n;i++)a.push({id:base+i});return a;}

  /* ---------- geolocation ---------- */
  window.GeoGet=function(ok,no){
    if(GE){
      GE.requestPermissions().then(function(p){
        if(p&&p.location==='denied'){if(no)no();return;}
        return GE.getCurrentPosition({enableHighAccuracy:true,timeout:15000}).then(ok,function(){if(no)no();});
      }).catch(function(){if(no)no();});
      return;
    }
    if(!navigator.geolocation){if(no)no();return;}
    navigator.geolocation.getCurrentPosition(ok,no,{enableHighAccuracy:true,timeout:15000,maximumAge:600000});
  };

  /* ---------- lock-screen / notification media controls ---------- */
  var mcLive=false, mcTitle='', mcArtist='', mcBlocked=false;
  function mcCreate(playing){
    if(!MC||mcBlocked)return;
    try{
      MC.create({track:mcTitle||'Ashraf',artist:mcArtist||'Ashraf',album:'Ashraf',
        isPlaying:!!playing,hasPrev:true,hasNext:true,hasClose:true,dismissable:true,
        duration:0,elapsed:0,
        ticker:(mcTitle?mcTitle+' — ':'')+(mcArtist||'Ashraf')})
        .then(function(){mcLive=true;}).catch(function(){mcBlocked=true;mcLive=false;});
    }catch(e){mcBlocked=true;}
  }
  window.MC={
    /* only for on-demand audio with a real duration; live streams skip native controls */
    track:function(t,a){
      mcTitle=t||'';mcArtist=a||'';
      if(mcBlocked)return;
      mcCreate(true);
    },
    playing:function(on){
      if(!MC||mcBlocked)return;
      if(!mcLive){if(on)mcCreate(true);return;}
      try{MC.updateIsPlaying({isPlaying:!!on});}catch(e){mcBlocked=true;}
    },
    stop:function(){
      if(!MC||!mcLive)return;
      try{MC.destroy();}catch(e){}
      mcLive=false;
    }
  };
  document.addEventListener('controlsNotification',function(ev){
    var msg=(ev&&ev.message)||'';
    if(!msg)return;
    if(msg==='music-controls-next'){if(typeof next==='function')next(false);}
    else if(msg==='music-controls-previous'){if(typeof prev==='function')prev();}
    else if(msg==='music-controls-play'){if(typeof audio!=='undefined'&&audio.paused&&typeof togglePlay==='function')togglePlay();}
    else if(msg==='music-controls-pause'){if(typeof audio!=='undefined'&&!audio.paused&&typeof togglePlay==='function')togglePlay();}
    else if(msg==='music-controls-destroy'){var c=document.getElementById('pClose');if(c)c.click();}
  });

  /* ---------- notifications ---------- */
  async function ensurePerm(){
    if(!LN)return false;
    try{
      var p=await LN.checkPermissions();
      if(p.display!=='granted')p=await LN.requestPermissions();
      return p.display==='granted';
    }catch(e){return false;}
  }
  async function setupChannels(){
    if(!LN)return;
    try{
      await LN.createChannel({id:'adan',name:'الأذان',description:'صوت الأذان وقت الصلاة',importance:5,sound:'adan',visibility:1,vibration:true});
      await LN.createChannel({id:'adhkar',name:'تذكير الأذكار',description:'أذكار الصباح والمساء',importance:4,visibility:1,vibration:true});
    }catch(e){}
  }
  function prayerDays(days){
    var out=[];
    if(!window.Home)return out;
    var city=Home.city(), meth=Home.method?Home.method():{fajrAngle:18,ishaAngle:17};
    if(!city)return out;
    var now=Date.now();
    for(var i=0;i<days;i++){
      var d=new Date(now+i*86400000);
      var y=d.getFullYear(),m=d.getMonth(),dd=d.getDate();
      try{
        var t=Prayer.times(y,m,dd,city.la,city.lo,meth);
        out.push({day:i,inst:Prayer.toInstants(y,m,dd,t)});
      }catch(e){}
    }
    return out;
  }

  async function syncPrayerNotifications(){
    if(!LN)return 0;
    try{await LN.cancel({notifications:ids(PRAY_BASE,60)});}catch(e){}
    if(!store.get('adhanAuto',false))return 0;
    if(!(await ensurePerm()))return 0;
    await setupChannels();
    var now=Date.now(),list=[];
    prayerDays(7).forEach(function(day){
      Object.keys(LABELS).forEach(function(k,idx){
        var at=day.inst[k];
        if(!at||at.getTime()<=now+60000)return;
        list.push({id:PRAY_BASE+day.day*8+idx,title:'حان وقت صلاة '+LABELS[k],
          body:'حي على الصلاة — اضغط لتفتح التطبيق.',autoCancel:true,channelId:'adan',
          schedule:{at:at,allowWhileIdle:true}});
      });
    });
    if(!list.length)return 0;
    try{await LN.schedule({notifications:list});}catch(e){return 0;}
    return list.length;
  }

  async function syncAdhkarReminders(){
    if(!LN)return 0;
    try{await LN.cancel({notifications:ids(REM_BASE,40)});}catch(e){}
    if(!store.get('adhkarRem',false))return 0;
    if(!(await ensurePerm()))return 0;
    await setupChannels();
    var now=Date.now(),list=[];
    prayerDays(7).forEach(function(day){
      var f=day.inst.fajr,a=day.inst.asr;
      if(f){
        var m1=new Date(f.getTime()+25*60000);
        if(m1.getTime()>now+60000)list.push({id:REM_BASE+day.day*2,title:'أذكار الصباح',
          body:'ابدأ يومك بأذكار الصباح — اضغط لتفتح الأذكار.',autoCancel:true,channelId:'adhkar',
          schedule:{at:m1,allowWhileIdle:true}});
      }
      if(a){
        var m2=new Date(a.getTime()+25*60000);
        if(m2.getTime()>now+60000)list.push({id:REM_BASE+day.day*2+1,title:'أذكار المساء',
          body:'وقت أذكار المساء — اضغط لتفتح الأذكار.',autoCancel:true,channelId:'adhkar',
          schedule:{at:m2,allowWhileIdle:true}});
      }
    });
    if(!list.length)return 0;
    try{await LN.schedule({notifications:list});}catch(e){return 0;}
    return list.length;
  }

  async function syncAll(){
    var p=await syncPrayerNotifications();
    var a=await syncAdhkarReminders();
    return {prayer:p,adhkar:a};
  }

  /* ---------- settings sheet ---------- */
  function setSwitch(el,on){if(el)el.setAttribute('aria-checked',on?'true':'false');}
  function fillAdhanSel(){
    var sel=document.getElementById('adhanSel');if(!sel)return;
    var items=(typeof adhan!=='undefined'&&adhan)||[];
    if(!items.length){setTimeout(fillAdhanSel,700);return;}
    sel.innerHTML=items.map(function(x,i){return '<option value="'+i+'">'+x.name+'</option>';}).join('');
    sel.value=String(Math.min(store.get('adhanIdx',0),items.length-1));
  }
  function remNote(){
    var el=document.getElementById('remNote');if(!el)return;
    if(!LN){el.textContent='التذكير والإشعارات بيشتغلوا جوه نسخة الأندرويد بس.';return;}
    LN.checkPermissions().then(function(p){
      if(p.display==='granted')el.textContent='الإشعارات مسموحة على الجهاز.';
      else el.textContent='الإشعارات مقفولة — اسمح بيها من إعدادات الموبايل عشان التذكير يوصلك.';
    }).catch(function(){el.textContent='';});
  }
  function openSet(){
    fillAdhanSel();remNote();
    setSwitch(document.getElementById('swTheme'),document.documentElement.dataset.theme==='dark');
    setSwitch(document.getElementById('swAdhan'),!!store.get('adhanAuto',false));
    setSwitch(document.getElementById('swRem'),!!store.get('adhkarRem',false));
    var s=document.getElementById('setSheet');if(s)s.hidden=false;
  }
  function closeSet(){var s=document.getElementById('setSheet');if(s)s.hidden=true;}

  document.getElementById('setBtn').addEventListener('click',openSet);
  document.getElementById('setClose').addEventListener('click',closeSet);
  document.getElementById('setSheet').addEventListener('click',function(e){if(e.target===this)closeSet();});

  document.getElementById('swAdhan').addEventListener('click',async function(){
    var on=this.getAttribute('aria-checked')!=='true';
    setSwitch(this,on);store.set('adhanAuto',on);
    if(on){
      if(!LN){toast('الأذان التلقائي اتفعّل — الإشعارات والتطبيق مقفول بتشتغل في نسخة الأندرويد بس');remNote();return;}
      var n=await syncPrayerNotifications();
      toast(n?'الأذان هيشتغل تلقائيًا وقت الصلاة':'فعّل إذن الإشعارات عشان الأذان يوصلك والتطبيق مقفول');
    }else{
      try{await LN.cancel({notifications:ids(PRAY_BASE,60)});}catch(e){}
      toast('الأذان التلقائي اتوقف');
    }
    remNote();
  });

  document.getElementById('adhanSel').addEventListener('change',function(){
    store.set('adhanIdx',Number(this.value)||0);
  });

  document.getElementById('swRem').addEventListener('click',async function(){
    var on=this.getAttribute('aria-checked')!=='true';
    setSwitch(this,on);store.set('adhkarRem',on);
    if(on){
      if(!LN){toast('التذكير بيتجدد جوه نسخة الأندرويد بس');remNote();return;}
      var n=await syncAdhkarReminders();
      toast(n?'هيوصلك تذكير بأذكار الصباح والمساء':'فعّل إذن الإشعارات عشان التذكير يوصلك');
    }else{
      try{await LN.cancel({notifications:ids(REM_BASE,40)});}catch(e){}
      toast('تذكير الأذكار اتوقف');
    }
    remNote();
  });

  document.getElementById('remTest').addEventListener('click',async function(){
    if(!LN){toast('الإشعارات بتشتغل جوه نسخة الأندرويد بس');return;}
    if(!(await ensurePerm())){toast('الإشعارات مقفولة من إعدادات الموبايل');return;}
    await setupChannels();
    try{
      await LN.schedule({notifications:[{id:9999,title:'أذكار الصباح',body:'دي تجربة — التذكير بيشتغل.',
        channelId:'adhkar',autoCancel:true,schedule:{at:new Date(Date.now()+8000)}}]});
      toast('الإشعار هيظهر بعد ٨ ثواني');
    }catch(e){toast('مش قادر أجدول الإشعار');}
  });

  document.getElementById('locBtn2').addEventListener('click',function(){if(window.Home&&Home.locate)Home.locate();});

  var swTheme=document.getElementById('swTheme');
  if(swTheme){
    swTheme.addEventListener('click',function(){
      var on=this.getAttribute('aria-checked')!=='true';
      setSwitch(this,on);
      if(typeof setTheme==='function')setTheme(on?'dark':'light');
    });
  }

  /* ---------- adhan at prayer time ---------- */
  window.onPrayerDue=function(key){
    if(!store.get('adhanAuto',false))return;
    if(typeof adhan==='undefined'||!adhan||!adhan.length)return;
    var idx=Math.min(store.get('adhanIdx',0),adhan.length-1);
    if(typeof playAdhan==='function'){
      playAdhan(idx);
      toast('حان وقت صلاة '+(LABELS[key]||''));
    }
  };

  /* keep the app alive: report instead of dying silently */
  window.addEventListener('error',function(e){
    try{
      if(e&&e.message&&/musiccontrols|MediaSession|foreground/i.test(e.message)){mcBlocked=true;mcLive=false;}
      toast('حصلت مشكلة — التطبيق شغال، جرّب تاني');
    }catch(_){}
  });
  window.addEventListener('unhandledrejection',function(){try{toast('حصلت مشكلة — جرّب تاني');}catch(_){}});

  /* ---------- boot ---------- */
  if(LN&&LN.addListener){
    try{LN.addListener('localNotificationActionPerformed',function(){
      if(typeof showView==='function')showView('adhkar');
    });}catch(e){}
  }
  setTimeout(function(){
    /* Android 13+: without notification permission a foreground service notification
       cannot be posted, which can kill the app. Ask once, quietly. */
    if(LN&&!store.get('notifAsked',false)){
      store.set('notifAsked',true);
      ensurePerm().then(function(){setupChannels();}).catch(function(){});
    }
    if(LN&&(store.get('adhanAuto',false)||store.get('adhkarRem',false)))syncAll();
    fillAdhanSel();remNote();
  },2500);
})();
