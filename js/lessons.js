/* Lessons: sections + search, offline JSON */
(function(){
  var data=null;
  function esc(x){return String(x).replace(/[&<>"]/g,function(c){return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c];});}
  function render(q){
    var body=document.getElementById('lsnBody');
    if(!data){body.innerHTML='<p class="lsn-empty">بتحميل الدروس…</p>';return;}
    var query=(q||'').trim();
    var html='',total=0;
    data.sections.forEach(function(sec){
      var items=sec.lessons.filter(function(L){
        if(!query)return true;
        var hay=L.t+' '+L.s+' '+L.v.map(function(x){return x.t+' '+x.ref;}).join(' ');
        return hay.indexOf(query)>-1;
      });
      if(!items.length)return;
      total+=items.length;
      html+='<div class="lsn-sec"><h3 class="lsn-h">'+esc(sec.title)+'</h3>';
      items.forEach(function(L){
        html+='<details class="lsn"><summary><span class="lsn-t">'+esc(L.t)+'</span></summary>'+
          '<div class="lsn-body"><p class="lsn-s">'+esc(L.s)+'</p>'+
          L.v.map(function(v){return '<div class="lsn-v"><span class="lsn-ref">'+esc(v.ref)+'</span><p class="lsn-aya">'+esc(v.t)+'</p></div>';}).join('')+
          '</div></details>';
      });
      html+='</div>';
    });
    body.innerHTML=total?html:'<p class="lsn-empty">مفيش درس بالكلمة دي</p>';
  }
  function init(){
    var input=document.getElementById('lsnSearch');
    if(input)input.addEventListener('input',function(){render(input.value);});
    render('');
    fetch('data/lessons.json').then(function(r){return r.json();}).then(function(d){data=d;render(input?input.value:'');})
      .catch(function(){var b=document.getElementById('lsnBody');if(b)b.innerHTML='<p class="lsn-empty">مش قادر أحمّل الدروس دلوقتي</p>';});
  }
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',init);else init();
})();
