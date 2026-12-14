const CACHE='ashraf-v45';
const SHELL=['./','index.html','styles.css','app.js','manifest.webmanifest','icon.svg','assets/icon-192.png','assets/icon-512.png','assets/icon-maskable.png','assets/favicon-32.png','assets/apple-touch-icon.png','assets/bg.jpg','assets/portrait.jpg','assets/kaaba.jpg','assets/avatar.png','js/prayer.js','js/home.js','js/native.js','js/lessons.js',
 'data/surahs.json','data/reciters.json','data/bukhari.json','data/seerah.json','data/adhkar.json','data/adhkar-audio.json','data/adhan.json','data/ruqyah.json','data/radio.json','data/lessons.json','data/seerah-badr.json','data/seerah-series.json','data/mutoon.json'];
self.addEventListener('install',e=>{
  e.waitUntil(caches.open(CACHE).then(c=>c.addAll(SHELL)).then(()=>self.skipWaiting()).catch(()=>self.skipWaiting()));
});
self.addEventListener('activate',e=>{
  e.waitUntil(caches.keys().then(ks=>Promise.all(ks.filter(k=>k!==CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim()));
});
self.addEventListener('fetch',e=>{
  const req=e.request;
  if(req.method!=='GET')return;
  const url=new URL(req.url);
  if(url.origin!==location.origin)return;              // الصوت والبث: من الشبكة مباشرة
  if(req.headers.get('range'))return;
  const fresh=req.mode==='navigate'||url.pathname.includes('/data/')||/\.(html|json)$/.test(url.pathname);
  e.respondWith((async()=>{
    const cache=await caches.open(CACHE);
    if(fresh){
      try{
        const res=await fetch(req);
        if(res&&res.ok){cache.put(req,res.clone());return res;}
      }catch(e){}
      const hit=await cache.match(req,{ignoreSearch:true});
      if(hit)return hit;
      if(req.mode==='navigate')return (await cache.match('index.html'))||Response.error();
      return Response.error();
    }
    const hit=await cache.match(req,{ignoreSearch:true});
    const net=fetch(req).then(res=>{if(res&&res.ok)cache.put(req,res.clone());return res;}).catch(()=>null);
    if(hit){e.waitUntil(net);return hit;}
    const res=await net;
    if(res)return res;
    return Response.error();
  })());
});
