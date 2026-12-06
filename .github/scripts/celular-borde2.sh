#!/bin/bash
# Celular en el borde (2): la tarjeta ocupa toda la pantalla (sin reproductor ni tarjeta del vehículo), como en la
# unidad de Mohamed: así la pestaña del celular queda ENCIMA del borde de la tarjeta y se puede ver si el paginador
# (franja de 28 dp) se queda el dedo. Toque en la pestaña antes y después de asignar páginas, en vertical y horizontal.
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
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui-$1.xml" >/dev/null 2>&1; }

adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 15
go idioma:en 8; go tema:oscuro 6; go diseno:base 6; go pista-demo:Night_Drive 4
# sin reproductor ni tarjeta del vehículo: la tarjeta del mapa se queda con toda la pantalla
go diseno:sinauto 6; go diseno:sinreproductor 6; go "celular-prueba:1" 6
shot 1-lleno
dump 1

# horizontal 2048x1200
adb shell input tap 26 600; sleep 3; shot 2-h-toque-izq; go celular-cerrar 2
adb shell input tap 2022 600; sleep 3; shot 3-h-toque-der; go celular-cerrar 2
# con páginas asignadas
go paginas-apps:com.android.settings,com.android.documentsui,com.android.deskclock 8
adb shell input tap 26 600; sleep 3; shot 4-h-paginas-toque-izq; go celular-cerrar 2
adb shell input tap 2022 600; sleep 3; shot 5-h-paginas-toque-der; go celular-cerrar 2
dump 2

# vertical 964x1460
adb shell wm size 964x1460; adb shell wm density 320; sleep 10
shot 6-v-lleno; dump 3
adb shell input tap 26 730; sleep 3; shot 7-v-toque-izq; go celular-cerrar 2
adb shell input tap 938 730; sleep 3; shot 8-v-toque-der; go celular-cerrar 2
go "paginas-apps:" 6
adb shell input tap 26 730; sleep 3; shot 9-v-sinpag-toque-izq; go celular-cerrar 2
go paginas-apps:com.android.settings,com.android.documentsui,com.android.deskclock 8
adb shell input tap 26 730; sleep 3; shot 10-v-paginas-toque-izq; go celular-cerrar 2
adb shell input tap 938 730; sleep 3; shot 11-v-paginas-toque-der; go celular-cerrar 2
dump 4
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" > $OUT/pager.txt
ls -l $OUT
