#!/bin/bash
# Temas con páginas (dic. 2026): capturas de la tarjeta del reproductor con apps asignadas (cuatro páginas) en cada
# tema premium y en el clásico, en horizontal (1024x600, el diseño de casa estándar) y en vertical (964x1460, como la
# unidad del usuario). Además desliza con el dedo de verdad sobre la tarjeta del clásico (las coordenadas salen del
# diseño: la tarjeta queda en 760..1008 x 64..444 en horizontal y en 328..704 x 554..934 en vertical) y saca la
# pantalla antes y después, para comprobar que el gesto cambia de página y no solo el gancho de prueba.
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
OUT=capturas; mkdir -p $OUT
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 10
adb shell input keyevent 82 || true
adb shell wm size 2048x1200; adb shell wm density 320; sleep 5
adb install -r -g app-prueba.apk | tail -1
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION >/dev/null 2>&1 || true
shot() { adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png "$OUT/$1.png" >/dev/null; echo "captura $1"; }
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-5}"; }
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 15
go idioma:en 8; go tema:oscuro 6; go diseno:base 6; go pista-demo:Night_Drive 4
go paginas-apps:com.android.settings,com.android.documentsui,com.android.deskclock 8

# Deslizar con el dedo sobre la tarjeta con páginas: desde 8 dp dentro del borde izquierdo hacia la derecha.
swipe_test() {
  adb shell input keyevent 4; sleep 1   # por si quedó abierto el diálogo de «¿con qué app abrir Música?»
  shot "$1-antes"
  adb shell input swipe $2 $3 $4 $5 260; sleep 3
  shot "$1-despues"
  adb shell input swipe $4 $5 $2 $3 260; sleep 3
  shot "$1-vuelta"
}

for TH in "" aurora cobalto faro carbono cockpit cards mirage; do
  N=${TH:-clasico}
  go "tema-premium:$TH" 10
  go tarjeta-pagina:0 3; shot "h-$N-1-reproductor"
  go tarjeta-pagina:1 1; shot "h-$N-2-1s"; sleep 4; shot "h-$N-2-apps"
done
go "tema-premium:" 8
go tarjeta-pagina:0 4
swipe_test h-clasico-dedo 1536 508 1880 508
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" > $OUT/pager.txt

adb shell wm size 964x1460; adb shell wm density 320; sleep 10
for TH in "" aurora cobalto faro carbono cockpit cards mirage; do
  N=${TH:-clasico}
  go "tema-premium:$TH" 10
  go tarjeta-pagina:0 3; shot "v-$N-1-reproductor"
  go tarjeta-pagina:1 1; shot "v-$N-2-1s"; sleep 4; shot "v-$N-2-apps"
done
go "tema-premium:" 8
go tarjeta-pagina:0 4
swipe_test v-clasico-dedo 450 996 814 996
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" >> $OUT/pager.txt; cat $OUT/pager.txt
ls -l $OUT
