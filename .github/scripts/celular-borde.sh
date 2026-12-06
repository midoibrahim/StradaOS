#!/bin/bash
# Celular en el borde (dic. 2026): con el dedo, en el emulador. ¿La pestaña del celular (la del borde de la pantalla,
# 26 dp de ancho) sigue abriendo el panel con un toque y con un deslizamiento desde el borde, ahora que la tarjeta
# con páginas tiene una franja de 28 dp en sus bordes? Se prueba en los dos bordes, con páginas y sin páginas, en
# horizontal (1024x600) y en vertical (964x1460).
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

# Un turno por orientación: recibe el ancho y el alto físicos y el alto de la pestaña (centrada en vertical).
turno() {
  local P=$1 W=$2 H=$3 SX=$4
  local Y=$(( H / 2 ))
  go "celular-prueba:1" 5
  shot "$P-1-pestana"
  adb shell input tap 26 $Y; sleep 3; shot "$P-2-toque-izquierda"; go celular-cerrar 2
  adb shell input tap $(( W - 26 )) $Y; sleep 3; shot "$P-3-toque-derecha"; go celular-cerrar 2
  adb shell input swipe 26 $Y 120 $Y 250; sleep 3; shot "$P-4-desliz-izquierda"; go celular-cerrar 2
  adb shell input swipe $(( W - 26 )) $Y $(( W - 120 )) $Y 250; sleep 3; shot "$P-5-desliz-derecha"; go celular-cerrar 2
  # la franja nueva de la tarjeta: 40 dp adentro del borde derecho de la tarjeta, con páginas y sin páginas
  go paginas-apps:com.android.settings,com.android.documentsui,com.android.deskclock 8
  go tarjeta-pagina:0 3
  shot "$P-6-antes-tarjeta"
  adb shell input swipe $SX $Y $(( SX - 300 )) $Y 250; sleep 3; shot "$P-7-desliz-en-la-tarjeta"
  go "paginas-apps:" 8
  go tarjeta-pagina:0 3
  shot "$P-8-antes-sin-paginas"
  adb shell input swipe $SX $Y $(( SX - 300 )) $Y 250; sleep 3; shot "$P-9-desliz-sin-paginas"
}

turno h 2048 1200 1990
adb shell wm size 964x1460; adb shell wm density 320; sleep 10
turno v 964 1460 925
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" > $OUT/pager.txt
ls -l $OUT
