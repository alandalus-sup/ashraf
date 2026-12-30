/* Native layer: background audio controls (lock screen), local notifications, geolocation */
(function(){
  var CAP=(window.Capacitor&&window.Capacitor.Plugins)||{};
  var LN=CAP.LocalNotifications||null;
  var AP=CAP.AudioPlayer||null;
  var GE=CAP.Geolocation||null;

  var REM_BASE=7000, PRAY_BASE=5000, DHIKR_BASE=20000, DHIKR_COUNT=400;
  var ADHKAR5=['صلِّ على محمد','استغفر الله','الله أكبر','سبحان الله','الحمد لله','لا إله إلا الله','اللهم صل وسلم على نبينا محمد','أستغفر الله العظيم وأتوب إليه','سبحان الله وبحمده','لا حول ولا قوة إلا بالله'];
  function dhikrWindow(){var f=Number(store.get('dhikrFrom',7)),to=Number(store.get('dhikrTo',23));if(!(f>=0&&f<24))f=7;if(!(to>0&&to<=24))to=23;if(to<=f)to=23;return{from:f,to:to};}
  function dhikrOn(){return store.get('adhkar5',true)!==false;}
  function adhanPrayers(){var d=store.get('adhanPrayers',{})||{};var o={};Object.keys({fajr:1,dhuhr:1,asr:1,maghrib:1,isha:1}).forEach(function(k){o[k]=d[k]!==false;});return o;}
  function prayerOn(k){return adhanPrayers()[k]!==false;}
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

  /* ---------- media controls: disabled ----------
     The native media-session/foreground-service plugin killed the app on some
     devices, so playback stays on the plain <audio> element (as in 1.3).
     window.MC is kept as a no-op so the player code can call it safely. */
  var MC=null;
  window.MC={track:function(){},playing:function(){},stop:function(){}};
  document.addEventListener('controlsNotification',function(){});

  /* ---------- notifications ---------- */
  async function ensurePerm(){
    if(!LN)return false;
    try{
      var p=await LN.checkPermissions();
      if(p.display!=='granted')p=await LN.requestPermissions();
      return p.display==='granted';
    }catch(e){return false;}
  }
  /* Mohammed's photo on every notification.
     largeIcon 'portrait' + smallIcon 'ic_stat_ashraf' are Android drawable
     resources installed at build time by native/auto-setup.py (it copies
     assets/portrait.jpg into res/drawable and generates the monochrome status
     icon), so no workflow edit is needed. Without smallIcon the plugin falls
     back to android.R.drawable.ic_dialog_info — the generic "i" he saw.
     scheduleList() retries without photo fields if scheduling with them ever
     fails, so a notification is never lost. */
  function photoFields(){
    var url='assets/portrait.jpg';
    try{
      if(window.Capacitor&&typeof Capacitor.convertFileSrc==='function'){
        var c=Capacitor.convertFileSrc(url);
        if(c)url=c;
      }
    }catch(e){}
    try{
      if(!/^(https?|file|content):/i.test(url))url=new URL(url,window.location.href).href;
    }catch(e){}
    return {smallIcon:'ic_stat_ashraf',largeIcon:'portrait',iconColor:'#0b4f3c',
      attachments:[{id:'portrait',url:url}]};
  }
  function withPhoto(n){
    var p=photoFields();
    Object.keys(p).forEach(function(k){if(n[k]===undefined)n[k]=p[k];});
    return n;
  }
  async function scheduleList(list){
    try{await LN.schedule({notifications:list});return true;}
    catch(e){
      try{
        var plain=list.map(function(n){
          var c={};Object.keys(n).forEach(function(k){
            if(k!=='attachments'&&k!=='largeIcon'&&k!=='smallIcon')c[k]=n[k];
          });return c;
        });
        await LN.schedule({notifications:plain});return true;
      }catch(e2){return false;}
    }
  }
  async function setupChannels(){
    if(!LN)return;
    try{
      await LN.createChannel({id:'adan2',name:'الأذان',description:'صوت الأذان وقت الصلاة',importance:5,sound:'adan',visibility:1,vibration:true});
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

  function chosenMuezzin(){
    var items=(typeof adhan!=='undefined'&&adhan)||[];
    if(!items.length)return{url:'',name:''};
    var i=Math.min(Math.max(Number(store.get('adhanIdx',0))||0,0),items.length-1);
    var x=items[i]||{};
    return{url:'https://archive.org/download/Nida2at_Al_Ma2adhin_up-by-muslem/'+encodeURIComponent(x.f||''),name:x.name||''};
  }
  /* Exact alarm-clock alarms in native code: fire on time with the app
     closed and play the chosen muezzin. LocalNotifications alone were
     inexact (no exact-alarm grant) and got deferred by battery/Doze
     until the app was opened. */
  async function syncNativeAdhan(items){
    if(!AP||!AP.syncAdhan)return -1;
    try{
      var m=chosenMuezzin();
      var r=await AP.syncAdhan({enabled:!!store.get('adhanAuto',false),url:m.url,name:m.name,items:items||[]});
      return (r&&typeof r.scheduled==='number')?r.scheduled:-1;
    }catch(e){return -1;}
  }
  async function syncPrayerNotifications(){
    var now=Date.now(),items=[];
    if(store.get('adhanAuto',false)){
      prayerDays(7).forEach(function(day){
        Object.keys(LABELS).forEach(function(k){
          if(!prayerOn(k))return;
          var at=day.inst[k];
          if(!at||at.getTime()<=now+60000)return;
          items.push({at:at.getTime(),label:LABELS[k]});
        });
      });
    }
    var native=await syncNativeAdhan(items);
    if(native>=0){
      /* native alarms own the adhan now; clear the old notification ones */
      if(LN){try{await LN.cancel({notifications:ids(PRAY_BASE,60)});}catch(e){}}
      return native;
    }
    if(!LN)return 0;
    try{await LN.cancel({notifications:ids(PRAY_BASE,60)});}catch(e){}
    if(!store.get('adhanAuto',false))return 0;
    if(!(await ensurePerm()))return 0;
    await setupChannels();
    var list=[];
    prayerDays(7).forEach(function(day){
      Object.keys(LABELS).forEach(function(k,idx){
        if(!prayerOn(k))return;
        var at=day.inst[k];
        if(!at||at.getTime()<=now+60000)return;
        list.push(withPhoto({id:PRAY_BASE+day.day*8+idx,title:'حان وقت صلاة '+LABELS[k],
          body:'حي على الصلاة — اضغط لتفتح التطبيق.',autoCancel:true,channelId:'adan2',extra:{kind:'prayer'},
          schedule:{at:at,allowWhileIdle:true}}));
      });
    });
    if(!list.length)return 0;
    if(!(await scheduleList(list)))return 0;
    return list.length;
  }
  async function adhanStatusNote(){
    var el=document.getElementById('adhanNote');if(!el)return;
    if(!AP||!AP.adhanStatus){el.textContent='';return;}
    try{
      var st=await AP.adhanStatus();
      var parts=[];
      parts.push(st.exact?'المنبه الدقيق: شغال':'المنبه الدقيق: مقفول — فعّله من الزر اللي تحت');
      parts.push(st.battery?'البطارية: من غير قيود':'البطارية: مقيدة — اسمح للبرنامج يشتغل في الخلفية');
      parts.push(st.notifications?'الإشعارات: مسموحة':'الإشعارات: مقفولة');
      el.textContent=parts.join(' · ');
    }catch(e){el.textContent='';}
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
        if(m1.getTime()>now+60000)list.push(withPhoto({id:REM_BASE+day.day*2,title:'أذكار الصباح',
          body:'ابدأ يومك بأذكار الصباح — اضغط لتفتح الأذكار.',autoCancel:true,channelId:'adhkar',extra:{kind:'adhkar'},
          schedule:{at:m1,allowWhileIdle:true}}));
      }
      if(a){
        var m2=new Date(a.getTime()+25*60000);
        if(m2.getTime()>now+60000)list.push(withPhoto({id:REM_BASE+day.day*2+1,title:'أذكار المساء',
          body:'وقت أذكار المساء — اضغط لتفتح الأذكار.',autoCancel:true,channelId:'adhkar',extra:{kind:'adhkar'},
          schedule:{at:m2,allowWhileIdle:true}}));
      }
    });
    if(!list.length)return 0;
    if(!(await scheduleList(list)))return 0;
    return list.length;
  }

  async function syncDhikr5(){
    /* Native exact alarms first: LocalNotifications were inexact and got
       deferred by battery/Doze, so the 5-minute adhkar never arrived. */
    if(AP&&AP.syncDhikr){
      try{
        var win0=dhikrWindow();
        var r=await AP.syncDhikr({enabled:dhikrOn(),
          phrases:['صلِّ على محمد','استغفر الله','الله أكبر'],
          from:win0.from,to:win0.to});
        if(LN){try{await LN.cancel({notifications:ids(DHIKR_BASE,DHIKR_COUNT)});}catch(e){}}
        return (r&&typeof r.scheduled==='number')?r.scheduled:0;
      }catch(e){}
    }
    if(!LN)return 0;
    try{await LN.cancel({notifications:ids(DHIKR_BASE,DHIKR_COUNT)});}catch(e){}
    if(!dhikrOn())return 0;
    if(!(await ensurePerm()))return 0;
    await setupChannels();
    var now=Date.now(),list=[],off=store.get('dhikrIdx',0)||0,win=dhikrWindow();
    for(var day=0;day<2&&list.length<DHIKR_COUNT;day++){
      var base=new Date();base.setDate(base.getDate()+day);
      for(var mins=win.from*60;mins<win.to*60&&list.length<DHIKR_COUNT;mins+=5){
        var at=new Date(base.getFullYear(),base.getMonth(),base.getDate(),Math.floor(mins/60),mins%60,0,0);
        if(at.getTime()<=now+30000)continue;
        list.push(withPhoto({id:DHIKR_BASE+list.length,title:ADHKAR5[(off+list.length)%ADHKAR5.length],
          body:'منبه الأذكار · كل ٥ دقايق',autoCancel:true,channelId:'adhkar',extra:{kind:'adhkar'},
          schedule:{at:at,allowWhileIdle:true}}));
      }
    }
    store.set('dhikrIdx',(off+list.length)%ADHKAR5.length);
    if(!(await scheduleList(list)))return 0;
    return list.length;
  }
  var dhikrTimer=null;
  function stopDhikrTimer(){if(dhikrTimer){clearInterval(dhikrTimer);dhikrTimer=null;}}
  function startDhikrTimer(){
    stopDhikrTimer();
    if(!dhikrOn())return;
    dhikrTimer=setInterval(function(){
      if(!dhikrOn()){stopDhikrTimer();return;}
      var h=new Date().getHours(),win=dhikrWindow();
      if(h<win.from||h>=win.to)return;
      var off=store.get('dhikrIdx',0)||0;
      toast(ADHKAR5[off%ADHKAR5.length],4000);
      store.set('dhikrIdx',(off+1)%ADHKAR5.length);
      try{if(navigator.vibrate)navigator.vibrate(200);}catch(e){}
    },5*60000);
  }

  async function syncAll(){
    var p=await syncPrayerNotifications();
    var a=await syncAdhkarReminders();
    var d=await syncDhikr5();
    return {prayer:p,adhkar:a,dhikr5:d};
  }

  /* ---------- settings sheet ---------- */
  function setSwitch(el,on){if(el)el.setAttribute('aria-checked',on?'true':'false');}
  var adhanSelTries=0;
  function fillAdhanSel(){
    var sel=document.getElementById('adhanSel');if(!sel)return;
    var items=(typeof adhan!=='undefined'&&adhan)||[];
    if(!items.length){if(++adhanSelTries<20)setTimeout(fillAdhanSel,700);return;}
    adhanSelTries=0;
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
    fillAdhanSel();remNote();adhanStatusNote();
    setSwitch(document.getElementById('swTheme'),document.documentElement.dataset.theme==='dark');
    setSwitch(document.getElementById('swAdhan'),!!store.get('adhanAuto',false));
    setSwitch(document.getElementById('swRem'),!!store.get('adhkarRem',false));
    setSwitch(document.getElementById('swDhikr5'),!!dhikrOn());
    var df=document.getElementById('dhikrFrom'),dt=document.getElementById('dhikrTo'),dw=dhikrWindow();
    if(df)df.value=String(dw.from);if(dt)dt.value=String(dw.to);
    var ap=adhanPrayers();
    document.querySelectorAll('.prayer-sw').forEach(function(el){setSwitch(el,ap[el.dataset.prayer]!==false);});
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
      if(LN){try{await LN.cancel({notifications:ids(PRAY_BASE,60)});}catch(e){}}
      toast('الأذان التلقائي اتوقف');
    }
    remNote();
  });

  document.getElementById('adhanSel').addEventListener('change',function(){
    store.set('adhanIdx',Number(this.value)||0);
    var pk=document.getElementById('adhanPick');if(pk)pk.value=String(store.get('adhanIdx',0));
    if(typeof renderAdhan==='function')try{renderAdhan();}catch(e){}
    var items=(typeof adhan!=='undefined'&&adhan)||[];
    toast('المؤذن: '+((items[store.get('adhanIdx',0)]||{}).name||''));
    if(store.get('adhanAuto',false))syncPrayerNotifications();
  });

  document.getElementById('swRem').addEventListener('click',async function(){
    var on=this.getAttribute('aria-checked')!=='true';
    setSwitch(this,on);store.set('adhkarRem',on);
    if(on){
      if(!LN){toast('التذكير بيتجدد جوه نسخة الأندرويد بس');remNote();return;}
      var n=await syncAdhkarReminders();
      toast(n?'هيوصلك تذكير بأذكار الصباح والمساء':'فعّل إذن الإشعارات عشان التذكير يوصلك');
    }else{
      if(LN){try{await LN.cancel({notifications:ids(REM_BASE,40)});}catch(e){}}
      toast('تذكير الأذكار اتوقف');
    }
    remNote();
  });

  document.querySelectorAll('.prayer-sw').forEach(function(el){
    el.addEventListener('click',async function(){
      var k=el.dataset.prayer;
      var on=el.getAttribute('aria-checked')!=='true';
      setSwitch(el,on);
      var ap=adhanPrayers();ap[k]=on;store.set('adhanPrayers',ap);
      toast(on?('أذان '+LABELS[k]+' اشتغل'):('أذان '+LABELS[k]+' اتوقف'));
      if(store.get('adhanAuto',false))await syncPrayerNotifications();
    });
  });

  var swDhikr5=document.getElementById('swDhikr5');
  if(swDhikr5)swDhikr5.addEventListener('click',async function(){
    var on=this.getAttribute('aria-checked')!=='true';
    setSwitch(this,on);store.set('adhkar5',on);
    if(on){
      startDhikrTimer();
      if(!LN){toast('منبه الأذكار اشتغل جوه التطبيق — الإشعارات والتطبيق مقفول في نسخة الأندرويد بس');remNote();return;}
      var n=await syncDhikr5();
      toast(n?'منبه الأذكار هيوصلك كل ٥ دقايق من '+arN(dhikrWindow().from)+' لـ '+arN(dhikrWindow().to):'فعّل إذن الإشعارات عشان منبه الأذكار يوصلك');
    }else{
      stopDhikrTimer();
      if(LN){try{await LN.cancel({notifications:ids(DHIKR_BASE,DHIKR_COUNT)});}catch(e){}}
      toast('منبه الأذكار اتوقف');
    }
    remNote();
  });

  ['dhikrFrom','dhikrTo'].forEach(function(id){
    var el=document.getElementById(id);if(!el)return;
    el.addEventListener('change',async function(){
      store.set(id,Number(this.value));
      if(dhikrOn()&&LN){var n=await syncDhikr5();toast(n?'اتظبط وقت منبه الأذكار':'فعّل إذن الإشعارات عشان منبه الأذكار يوصلك');}
      else toast('اتحفظ وقت منبه الأذكار');
    });
  });
  document.getElementById('remTest').addEventListener('click',async function(){
    if(!LN){toast('الإشعارات بتشتغل جوه نسخة الأندرويد بس');return;}
    if(!(await ensurePerm())){toast('الإشعارات مقفولة من إعدادات الموبايل');return;}
    await setupChannels();
    try{
      var okTest=await scheduleList([withPhoto({id:9999,title:'أذكار الصباح',body:'دي تجربة — التذكير بيشتغل.',
        channelId:'adhkar',autoCancel:true,extra:{kind:'adhkar'},schedule:{at:new Date(Date.now()+8000)}})]);
      if(!okTest)throw new Error('schedule failed');
      toast('الإشعار هيظهر بعد ٨ ثواني');
    }catch(e){toast('مش قادر أجدول الإشعار');}
  });

  ['adhanExactBtn','adhanBatteryBtn'].forEach(function(id){
    var el=document.getElementById(id);if(!el)return;
    el.addEventListener('click',async function(){
      if(!AP||!AP.openAdhanSettings){toast('الإعدادات دي في نسخة الأندرويد بس');return;}
      try{await AP.openAdhanSettings({kind:id==='adhanBatteryBtn'?'battery':'exact'});}catch(e){}
      setTimeout(adhanStatusNote,1500);
    });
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
    if(key&&!prayerOn(key))return;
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
      toast('حصلت مشكلة — التطبيق شغال، جرّب تاني');
    }catch(_){}
  });
  window.addEventListener('unhandledrejection',function(){try{toast('حصلت مشكلة — جرّب تاني');}catch(_){}});


  /* ---------- automatic adhan: big in-app stop screen ----------
     Tapping the adhan notification (or opening the app while it plays)
     must show exactly where the sound comes from and how to stop it. */
  var adhanOverlay=null;
  function hideAdhanOverlay(){ if(adhanOverlay){adhanOverlay.remove();adhanOverlay=null;} }
  function showAdhanOverlay(st){
    if(adhanOverlay)return;
    var d=document.createElement('div');
    d.setAttribute('dir','rtl');
    d.style.cssText='position:fixed;inset:0;z-index:99999;background:linear-gradient(180deg,#06281e,#0b4f3c);color:#fff;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:16px;padding:28px;text-align:center;font-family:inherit';
    d.innerHTML='<img src="assets/portrait.jpg" alt="" style="width:130px;height:130px;border-radius:50%;object-fit:cover;border:3px solid #d4af37">'
      +'<div style="font-size:30px;font-weight:800">حان وقت صلاة '+(st.label||'')+'</div>'
      +'<div style="font-size:18px;opacity:.9">'+(st.name?('الأذان بصوت '+st.name):'الأذان شغال دلوقتي')+'</div>'
      +'<div style="font-size:15px;opacity:.75">صدقة جارية على أرواح المسلمين والمسلمات</div>'
      +'<button id="adhanStopBig" style="margin-top:10px;background:#c0392b;color:#fff;border:0;border-radius:999px;padding:20px 64px;font-size:24px;font-weight:800;font-family:inherit">إيقاف الأذان</button>'
      +'<div style="font-size:14px;opacity:.7">أو اقلب الموبايل على وشه وهيقف</div>';
    document.body.appendChild(d);
    adhanOverlay=d;
    d.querySelector('#adhanStopBig').addEventListener('click',function(){
      try{ if(AP&&AP.stopAdhan)AP.stopAdhan(); }catch(e){}
      hideAdhanOverlay();
    });
  }
  function pollAdhan(){
    if(!AP||!AP.adhanState)return;
    AP.adhanState().then(function(st){
      if(st&&st.playing)showAdhanOverlay(st); else hideAdhanOverlay();
    }).catch(function(){});
  }
  if(AP&&AP.adhanState){
    setInterval(pollAdhan,2000);
    document.addEventListener('visibilitychange',function(){ if(!document.hidden)pollAdhan(); });
    setTimeout(pollAdhan,600);
  }

  /* ---------- boot ---------- */
  if(LN&&LN.addListener){
    try{LN.addListener('localNotificationActionPerformed',function(ev){
      var kind=ev&&ev.notification&&ev.notification.extra&&ev.notification.extra.kind;
      if(typeof showView==='function')showView(kind==='prayer'?'home':'adhkar');
    });}catch(e){}
  }
  setTimeout(function(){
    /* Android 13+: without notification permission a foreground service notification
       cannot be posted, which can kill the app. Ask once, quietly. */
    if(LN&&!store.get('notifAsked',false)){
      store.set('notifAsked',true);
      ensurePerm().then(function(){setupChannels();}).catch(function(){});
    }
    if(dhikrOn())startDhikrTimer();
    if(store.get('adhanAuto',false)||store.get('adhkarRem',false)||dhikrOn())syncAll();
    fillAdhanSel();remNote();
  },2500);
})();
