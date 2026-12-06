#!/bin/bash
# Opción E: el celular como botón fijo de la barra de abajo (8 botones), sin pestaña en el borde.
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
OUT=capturas; mkdir -p $OUT
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 10
adb shell wm size 2048x1200; adb shell wm density 320; sleep 5
adb install -r -g app-prueba.apk | tail -1
shot() { adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png "$OUT/$1.png" >/dev/null; echo "captura $1"; }
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-5}"; }
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 15
go idioma:en 8; go tema:oscuro 5; go diseno:base 5; go pista-demo:Night_Drive 4
go paginas-apps:com.android.settings,com.android.documentsui,com.android.deskclock 8
go dock-celular:1 6
shot e-1-barra
adb shell input tap 1536 1080; sleep 3; shot e-2-boton-celular
adb shell wm size 964x1460; adb shell wm density 320; sleep 10
shot e-3-vertical
adb logcat -d -s StradaI18n:* | tail -40 > $OUT/textos.txt
ls -l $OUT
