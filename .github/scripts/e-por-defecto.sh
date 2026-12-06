#!/bin/bash
# E por defecto (dic. 2026): instalación limpia, sin hooks. Ocho botones con el celular en el penúltimo, sin pestaña
# en el borde, y las páginas de la tarjeta siguen igual (se pasan desde el borde y desde la barra).
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
OUT=capturas; mkdir -p $OUT
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 10
adb shell wm size 2048x1200; adb shell wm density 320; sleep 5
adb uninstall $PKG >/dev/null 2>&1
adb install -g app-prueba.apk | tail -1
shot() { adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png "$OUT/$1.png" >/dev/null; echo "captura $1"; }
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-5}"; }
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 18
go idioma:en 8; go tema:oscuro 5; go diseno:base 5; go pista-demo:Night_Drive 4
shot 1-inicio-defecto
go paginas-apps:com.android.settings,com.android.documentsui,com.android.deskclock 8
shot 2-paginas
adb shell input swipe 1990 600 1690 600 250; sleep 3; shot 3-desliz-derecha
adb shell input swipe 60 600 360 600 250; sleep 3; shot 4-desliz-izquierda
adb shell input tap 1587 1004; sleep 3; shot 5-boton-celular
adb shell wm size 964x1460; adb shell wm density 320; sleep 10
shot 6-vertical
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" > $OUT/pager.txt
ls -l $OUT
