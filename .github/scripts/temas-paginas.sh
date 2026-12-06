#!/bin/bash
# Temas con páginas (dic. 2026): capturas de la tarjeta del reproductor con apps asignadas (cuatro páginas) en cada
# tema premium y en el clásico, en horizontal (1024x600, el diseño de casa estándar) y en vertical (964x1460, como la
# unidad del usuario). Además desliza con el dedo sobre el paginador que encuentra en la pantalla para comprobar que
# el gesto cambia de página, no solo el gancho de prueba.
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

# Deslizar con el dedo sobre el paginador alto que haya en pantalla (el de la tarjeta con páginas): el dump de vistas
# da sus coordenadas reales, así el gesto empieza en la franja del borde izquierdo de la tarjeta.
swipe_test() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 || true
  [ -s /tmp/ui.xml ] || { echo "sin dump de vistas"; return; }
  grep -o 'class="com.stradaos.launcher.CenterPager"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' /tmp/ui.xml \
    | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/' > /tmp/boxes.txt
  echo "paginadores en pantalla:"; cat /tmp/boxes.txt
  local i=0
  while read -r x1 y1 x2 y2; do
    [ -n "$x1" ] || continue
    local w=$((x2 - x1)) h=$((y2 - y1))
    [ "$h" -ge 560 ] || continue          # 280 dp: solo la tarjeta alta con páginas
    local ym=$((y1 + h / 2))
    shot "$1-dedo-$i-antes"
    adb shell input swipe $((x1 + 24)) $ym $((x1 + w * 7 / 10)) $ym 260; sleep 3
    shot "$1-dedo-$i-despues"
    adb shell input swipe $((x1 + w * 7 / 10)) $ym $((x1 + 24)) $ym 260; sleep 3
    i=$((i + 1))
  done < /tmp/boxes.txt
  echo "deslizadas: $i"
}

for TH in "" aurora cobalto faro carbono cockpit cards mirage; do
  N=${TH:-clasico}
  go "tema-premium:$TH" 10
  go tarjeta-pagina:0 3; shot "h-$N-1-reproductor"
  go tarjeta-pagina:1 1; shot "h-$N-2-1s"; sleep 4; shot "h-$N-2-apps"
done
go "tema-premium:" 8
swipe_test h-clasico
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" > $OUT/pager.txt

adb shell wm size 964x1460; adb shell wm density 320; sleep 10
for TH in "" aurora cobalto faro carbono cockpit cards mirage; do
  N=${TH:-clasico}
  go "tema-premium:$TH" 10
  go tarjeta-pagina:0 3; shot "v-$N-1-reproductor"
  go tarjeta-pagina:1 1; shot "v-$N-2-1s"; sleep 4; shot "v-$N-2-apps"
done
go "tema-premium:" 8
swipe_test v-clasico
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" >> $OUT/pager.txt; cat $OUT/pager.txt
ls -l $OUT
