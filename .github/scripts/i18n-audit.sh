#!/bin/bash
# English-only audit (dic. 2026): opens the screens with the language set to English and saves what the app writes to
# StradaI18n: every visible text that stayed in Spanish because it has no entry in assets/i18n/en.txt.
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
OUT=capturas; mkdir -p $OUT
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 10
adb shell wm size 2048x1200; adb shell wm density 320; sleep 5
adb install -r -g app-prueba.apk | tail -1
shot() { adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png "$OUT/$1.png" >/dev/null; }
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-4}"; }
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 15
go idioma:en 8; go tema:oscuro 4; go diseno:base 4; go pista-demo:Night_Drive 4
shot inicio
for p in 0 1 2 3 4 5 6 7 8 9 10 11; do go "ajustes:$p" 4; shot "ajustes-$p"; done
go cajon 4; shot cajon; go "celular-prueba:1" 4; go celular-panel 4; shot celular; go celular-cerrar 2
go obd-demo 4; shot obd; go actualizacion-demo 4; shot actualizacion
go bienvenida:4000 4; shot bienvenida
for t in clasico cobalto faro carbono cockpit aurora cards mirage; do go "tema-premium:$t" 4; done
for t in clasico cobalto faro carbono cockpit aurora cards mirage; do go "tema:$t" 4; done
go diseno:base 4; shot final
adb logcat -d -s StradaI18n:* | sed 's/^.*StradaI18n[^:]*: //' | sort -u > $OUT/sin-traducir.txt
wc -l $OUT/sin-traducir.txt
