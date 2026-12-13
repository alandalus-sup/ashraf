/* Prayer times computed locally (no API). NOAA solar equations. */
(function(root){
  var rad=Math.PI/180;
  function sun(date){
    var jd=date.getTime()/86400000+2440587.5, T=(jd-2451545)/36525;
    var L0=(280.46646+T*(36000.76983+T*0.0003032))%360;
    var M=357.52911+T*(35999.05029-0.0001537*T);
    var e=0.016708634-T*(0.000042037+0.0000001267*T);
    var C=Math.sin(M*rad)*(1.914602-T*(0.004817+0.000014*T))+Math.sin(2*M*rad)*(0.019993-0.000101*T)+Math.sin(3*M*rad)*0.000289;
    var trueLong=L0+C, omega=125.04-1934.136*T;
    var lambda=trueLong-0.00569-0.00478*Math.sin(omega*rad);
    var eps0=23+(26+(21.448-T*(46.815+T*(0.00059-T*0.001813)))/60)/60;
    var eps=eps0+0.00256*Math.cos(omega*rad);
    var decl=Math.asin(Math.sin(eps*rad)*Math.sin(lambda*rad))/rad;
    var y=Math.pow(Math.tan(eps*rad/2),2);
    var eq=4*(y*Math.sin(2*L0*rad)-2*e*Math.sin(M*rad)+4*e*y*Math.sin(M*rad)*Math.cos(2*L0*rad)-0.5*y*y*Math.sin(4*L0*rad)-1.25*e*e*Math.sin(2*M*rad))/rad;
    return {decl:decl,eq:eq}; /* eq in minutes */
  }
  /* minutes (UTC) from local midnight of y-m-d, for given lon/lat */
  function times(y,m,d,lat,lon,opt){
    opt=opt||{};
    var fajrA=opt.fajrAngle!=null?opt.fajrAngle:18.5;
    var ishaA=opt.ishaAngle!=null?opt.ishaAngle:null;
    var ishaMin=opt.ishaMinutes!=null?opt.ishaMinutes:90;
    var asrF=opt.asrFactor!=null?opt.asrFactor:1;
    var noonDate=new Date(Date.UTC(y,m,d,12,0,0));
    var s=sun(noonDate);
    var noonUTC=720-4*lon-s.eq;                 /* minutes UTC */
    function hourAngle(alt){
      var c=(Math.sin(alt*rad)-Math.sin(lat*rad)*Math.sin(s.decl*rad))/(Math.cos(lat*rad)*Math.cos(s.decl*rad));
      c=Math.max(-1,Math.min(1,c));
      return Math.acos(c)/rad;
    }
    var H0=hourAngle(-0.833);
    var asrAlt=Math.atan(1/(asrF+Math.tan(Math.abs(lat-s.decl)*rad)))/rad;
    var HA=hourAngle(asrAlt);
    var t={};
    t.fajr=noonUTC-4*hourAngle(-fajrA);
    t.sunrise=noonUTC-4*H0;
    t.dhuhr=noonUTC;
    t.asr=noonUTC+4*HA;
    t.maghrib=noonUTC+4*H0;
    t.isha=ishaA!=null?(noonUTC+4*hourAngle(-ishaA)):(t.maghrib+ishaMin);
    return t;
  }
  function toInstants(y,m,d,t){
    var base=Date.UTC(y,m,d);
    var out={};
    for(var k in t) out[k]=new Date(base+Math.round(t[k]*60000));
    return out;
  }
  var API={sun:sun,times:times,toInstants:toInstants};
  if(typeof module!=='undefined'&&module.exports) module.exports=API; else root.Prayer=API;
})(this);
