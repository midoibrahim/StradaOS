#!/bin/bash
# Cierre: el boton Phone abre el panel con Link encendido, y la tarjeta premium en ingles (Free for everyone).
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
go "celular-prueba:1" 6
shot 1-inicio
adb shell input tap 1615 1010; sleep 4; shot 2-boton-phone
go celular-cerrar 3
go "ajustes:11" 6
shot 3-personalizacion-arriba
adb shell input swipe 1300 1000 1300 300 300; sleep 3
shot 4-personalizacion-premium
adb shell input swipe 1300 1000 1300 200 300; sleep 3
shot 5-personalizacion-premium-2
ls -l $OUT
