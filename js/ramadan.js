/* Ramadan section: countdown, imsak/iftar, daily dua, khatma tracker,
   taraweeh + laylat al-qadr duas, optional reminders. Text only. */
(function(){
  var DUAS=['اللهم إني أسألك من الخير كله عاجله وآجله، ما علمت منه وما لم أعلم، وأعوذ بك من الشر كله عاجله وآجله، ما علمت منه وما لم أعلم.',
  'اللهم أعني على ذكرك وشكرك وحسن عبادتك.','اللهم إني أسألك العفو والعافية في الدنيا والآخرة.',
  'يا مقلب القلوب ثبت قلبي على دينك.','اللهم اغفر لي ذنبي كله، دقه وجله، وأوله وآخره، وعلانيته وسره.',
  'اللهم إني أعوذ بك من علم لا ينفع، ومن قلب لا يخشع، ومن نفس لا تشبع، ومن دعوة لا يستجاب لها.',
  'ربنا آتنا في الدنيا حسنة وفي الآخرة حسنة وقنا عذاب النار.','اللهم مصرف القلوب صرف قلوبنا على طاعتك.',
  'اللهم إني أسألك الهدى والتقى والعفاف والغنى.','اللهم بارك لنا فيما رزقتنا وقنا عذاب النار.',
  'اللهم اجعل في قلبي نورًا، وفي لساني نورًا، واجعل في سمعي نورًا، واجعل في بصري نورًا.',
  'اللهم إني أعوذ بك من الهم والحزن، والعجز والكسل، والبخل والجبن، وضلع الدين وغلبة الرجال.',
  'سبحان الله وبحمده، سبحان الله العظيم.','اللهم صل وسلم وبارك على نبينا محمد وعلى آله وصحبه أجمعين.',
  'اللهم تقبل صيامنا وقيامنا وصالح أعمالنا، واجعلنا من عتقائك من النار.',
  'اللهم إنك عفو تحب العفو فاعف عني.','اللهم ارزقني حسن الخاتمة، واجعل خير أيامي يوم ألقاك.',
  'اللهم إني أسألك الجنة وما قرب إليها من قول أو عمل، وأعوذ بك من النار وما قرب إليها من قول أو عمل.',
  'يا حي يا قيوم برحمتك أستغيث، أصلح لي شأني كله ولا تكلني إلى نفسي طرفة عين.',
  'اللهم اغفر لوالدينا وارحمهما كما ربياني صغيرًا، واجعل قبورهم روضة من رياض الجنة.',
  'اللهم اشف مرضانا ومرضى المسلمين، وعاف مبتلانا ومبتلى المسلمين.',
  'اللهم إني أعوذ برضاك من سخطك، وبمعافاتك من عقوبتك، وأعوذ بك منك.',
  'اللهم اهدني فيمن هديت، وعافني فيمن عافيت، وتولني فيمن توليت، وبارك لي فيما أعطيت.',
  'اللهم قني عذابك يوم تبعث عبادك.','اللهم إني أسألك من فضلك ورحمتك، فإنه لا يملكها إلا أنت.',
  'حسبنا الله ونعم الوكيل.','اللهم اجعل القرآن العظيم ربيع قلوبنا، ونور صدورنا، وجلاء أحزاننا، وذهاب همومنا.',
  'اللهم إني أسألك الثبات في الأمر، والعزيمة على الرشد، وأسألك موجبات رحمتك وعزائم مغفرتك.',
  'اللهم اختم لنا رمضان برضوانك، والعتق من نيرانك، واجعلنا فيه من المقبولين.',
  'ربنا تقبل منا إنك أنت السميع العليم، وتب علينا إنك أنت التواب الرحيم.'];
  var TARA=['اللهم لك الحمد أنت نور السماوات والأرض ومن فيهن، ولك الحمد أنت قيوم السماوات والأرض ومن فيهن.',
  'اللهم اهدني فيمن هديت، وعافني فيمن عافيت، وتولني فيمن توليت، وبارك لي فيما أعطيت، وقني شر ما قضيت.',
  'سبحان الملك القدوس، سبحان الملك القدوس، سبحان الملك القدوس.','اللهم إني أعوذ برضاك من سخطك، وبمعافاتك من عقوبتك، وأعوذ بك منك، لا أحصي ثناء عليك، أنت كما أثنيت على نفسك.',
  'اللهم اغفر لي ما قدمت وما أخرت، وما أسررت وما أعلنت، وما أسرفت، وما أنت أعلم به مني.'];
  var QADR=['اللهم إنك عفو تحب العفو فاعف عني.','اللهم إني أسألك من الخير كله عاجله وآجله، ما علمت منه وما لم أعلم.',
  'يا حي يا قيوم برحمتك أستغيث، أصلح لي شأني كله ولا تكلني إلى نفسي طرفة عين.',
  'اللهم اجعلني في هذه الليلة من عتقائك من النار، واكتب لي فيها خير ما كتبت لعبادك الصالحين.',
  'ربنا آتنا في الدنيا حسنة وفي الآخرة حسنة وقنا عذاب النار.'];
  function $(s){return document.querySelector(s);}
  function ar(n){return String(n).replace(/[0-9]/g,function(d){return '٠١٢٣٤٥٦٧٨٩'[d];});}
  function fmt(d){if(!d)return '—';var h=d.getHours(),m=d.getMinutes(),ap=h>=12?'م':'ص';h=h%12||12;return ar(h)+':'+ar(('0'+m).slice(-2))+' '+ap;}
  function startDate(){var s=null;try{s=store.get('ramStart',null);}catch(e){}
    var d=s?new Date(s+'T00:00:00'):new Date(2027,1,8);
    if(isNaN(d))d=new Date(2027,1,8);return d;}
  function timesFor(offset){try{
      if(!window.Home||!window.Prayer)return null;
      var city=Home.city(),meth=Home.method?Home.method():{fajrAngle:18,ishaAngle:17};
      if(!city)return null;
      var d=new Date(Date.now()+(offset||0)*86400000);
      var t=Prayer.times(d.getFullYear(),d.getMonth(),d.getDate(),city.la,city.lo,meth);
      return Prayer.toInstants(d.getFullYear(),d.getMonth(),d.getDate(),t);
    }catch(e){return null;}}
  function render(){
    var root=$('#v-ramadan');if(!root)return;
    var now=new Date(),start=startDate(),ms=start-now;
    var day=Math.floor((now-start)/86400000)+1;
    var inRam=day>=1&&day<=30;
    $('#ramCount').innerHTML=inRam?('<b>رمضان كريم</b> · اليوم '+ar(day)+' من ٣٠')
      :(ms>0?('<b>'+ar(Math.floor(ms/86400000))+'</b> يوم على رمضان'):'<b>رمضان كريم</b>');
    var inp=$('#ramStartInput');
    if(inp&&document.activeElement!==inp)inp.value=start.getFullYear()+'-'+('0'+(start.getMonth()+1)).slice(-2)+'-'+('0'+start.getDate()).slice(-2);
    var t=timesFor(0),t1=timesFor(1);
    $('#ramImsak').textContent=t?fmt(t.fajr):'—';
    $('#ramIftar').textContent=t?fmt(t.maghrib):'—';
    var next=null,label='';
    if(t&&now<t.fajr){next=t.fajr;label='الإمساك بعد';}
    else if(t&&now<t.maghrib){next=t.maghrib;label='الإفطار بعد';}
    else if(t1){next=t1.fajr;label='إمساك الغد بعد';}
    if(next){var s=Math.max(0,Math.floor((next-now)/1000));
      $('#ramNext').textContent=label+' '+ar(Math.floor(s/3600))+':'+ar(('0'+Math.floor(s%3600/60)).slice(-2))+':'+ar(('0'+s%60).slice(-2));}
    else $('#ramNext').textContent='حدد موقعك من الرئيسية لحساب الإمساك والإفطار';
    var idx=inRam?day-1:((Math.floor(now/86400000)%30)+30)%30;
    $('#ramDua').textContent=DUAS[idx];
    $('#ramDuaDay').textContent='دعاء اليوم '+(inRam?ar(day):'');
    var done=[];try{done=store.get('khatma',[])||[];}catch(e){}
    var grid=$('#khatmaGrid');
    if(grid&&grid.children.length!==30){
      grid.innerHTML='';
      for(var i=1;i<=30;i++){(function(n){
        var b=document.createElement('button');b.type='button';b.className='juz';
        b.innerHTML='<b>'+ar(n)+'</b><span>الجزء</span>';
        b.addEventListener('click',function(){
          var d=[];try{d=store.get('khatma',[])||[];}catch(e){}
          var j=d.indexOf(n);if(j>=0)d.splice(j,1);else d.push(n);
          try{store.set('khatma',d);}catch(e){}render();
        });grid.appendChild(b);})(i);}
    }
    if(grid)Array.prototype.forEach.call(grid.children,function(b,i){
      b.classList.toggle('done',done.indexOf(i+1)>=0);});
    var pct=Math.round(done.length/30*100);
    $('#khatmaBar').style.width=pct+'%';
    $('#khatmaTxt').textContent='أنجزت '+ar(done.length)+' من ٣٠ جزءًا ('+ar(pct)+'٪)'+(done.length===30?' — تقبل الله، ختمة كاملة':'');
    var sw=$('#ramRemSw');var on=false;try{on=store.get('ramRem',false)===true;}catch(e){}
    if(sw){sw.classList.toggle('on',on);sw.setAttribute('aria-checked',on?'true':'false');}
  }
  function list(id,arr){var el=$(id);if(!el||el.children.length)return;
    arr.forEach(function(x){var li=document.createElement('li');li.className='ram-dua-li';li.textContent=x;el.appendChild(li);});}
  async function syncReminders(){
    var LN=window.Capacitor&&Capacitor.Plugins&&Capacitor.Plugins.LocalNotifications;
    if(!LN)return;
    var ids=[];for(var i=0;i<30;i++)ids.push({id:30000+i});
    try{await LN.cancel({notifications:ids});}catch(e){}
    var on=false;try{on=store.get('ramRem',false)===true;}catch(e){}
    if(!on)return;
    try{var p=await LN.checkPermissions();if(p.display!=='granted')p=await LN.requestPermissions();
      if(p.display!=='granted')return;}catch(e){return;}
    var listN=[],now=Date.now();
    for(var d=0;d<7;d++){var t=timesFor(d);if(!t)continue;
      [['fajr','الإمساك','حان وقت الإمساك — صيامًا مقبولًا'],['maghrib','الإفطار','حان وقت الإفطار — صيامًا مقبولًا وإفطارًا شهيًا']].forEach(function(x,j){
        var at=t[x[0]];if(at&&at.getTime()>now+60000)
          listN.push({id:30000+d*2+j,title:x[1],body:x[2],autoCancel:true,
            smallIcon:'ic_stat_ashraf',largeIcon:'portrait',iconColor:'#0b4f3c',
            schedule:{at:at,allowWhileIdle:true}});});}
    if(listN.length){try{await LN.schedule({notifications:listN});}catch(e){
      try{await LN.schedule({notifications:listN.map(function(n){delete n.smallIcon;delete n.largeIcon;return n;})});}catch(e2){}}}
  }
  document.addEventListener('DOMContentLoaded',function(){
    list('#taraList',TARA);list('#qadrList',QADR);render();setInterval(render,1000);
    var inp=$('#ramStartInput');
    if(inp)inp.addEventListener('change',function(){if(inp.value){try{store.set('ramStart',inp.value);}catch(e){}render();}});
    var rs=$('#khatmaReset');
    if(rs)rs.addEventListener('click',function(){try{store.set('khatma',[]);}catch(e){}render();});
    var sw=$('#ramRemSw');
    if(sw)sw.addEventListener('click',function(){
      var on=false;try{on=store.get('ramRem',false)===true;}catch(e){}
      try{store.set('ramRem',!on);}catch(e){}
      render();syncReminders();
      if(window.toast)toast(!on?'تنبيهات الإمساك والإفطار شغالة':'تنبيهات رمضان وقفت');});
    syncReminders();
  });
  window.RamadanRender=render;
})();
