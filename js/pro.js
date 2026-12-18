/* Pro layer additions: hijri date chip + daily ayah (local data only). */
(function () {
  "use strict";
  try {
    var prayNext = document.querySelector("#v-home .pray-next");
    if (prayNext && window.Intl) {
      var hijri = new Intl.DateTimeFormat("ar-SA-u-ca-islamic-umalqura", {
        day: "numeric", month: "long", year: "numeric"
      }).format(new Date());
      var chip = document.createElement("span");
      chip.className = "hijri-chip";
      chip.textContent = hijri;
      prayNext.appendChild(chip);
    }
  } catch (e) { /* hijri is decorative; never block the app */ }

  var REFS = [
    [2, 152], [2, 186], [3, 139], [13, 28], [14, 7], [16, 97],
    [29, 69], [40, 60], [55, 13], [65, 3], [94, 5], [94, 6],
    [2, 286], [3, 160], [8, 46], [39, 53], [93, 4], [112, 1]
  ];
  try {
    var home = document.getElementById("v-home");
    var pray = home && home.querySelector(".pray");
    if (!home || !pray || !window.fetch) return;
    var now = new Date();
    var dayIndex = Math.floor((now - new Date(now.getFullYear(), 0, 0)) / 86400000);
    var ref = REFS[dayIndex % REFS.length];
    Promise.all([
      fetch("data/s/" + ref[0] + ".json").then(function (r) { return r.json(); }),
      fetch("data/surahs.json").then(function (r) { return r.json(); })
    ]).then(function (res) {
      var surah = res[0], meta = res[1];
      var ayah = (surah.ayahs || []).filter(function (a) { return a.n === ref[1]; })[0];
      var name = (meta.filter(function (s) { return s.n === ref[0]; })[0] || {}).name || "";
      if (!ayah || !ayah.t) return;
      var card = document.createElement("div");
      card.className = "ayah-card";
      var k = document.createElement("span"); k.className = "ay-k"; k.textContent = "آية اليوم";
      var t = document.createElement("p"); t.className = "ay-t"; t.textContent = "﴿ " + ayah.t + " ﴾";
      var r = document.createElement("span"); r.className = "ay-r";
      r.textContent = "سورة " + name + " · الآية " + ref[1];
      card.appendChild(k); card.appendChild(t); card.appendChild(r);
      pray.parentNode.insertBefore(card, pray.nextSibling);
    }).catch(function () { /* offline first run: skip silently */ });
  } catch (e) { /* never block the app */ }
})();
