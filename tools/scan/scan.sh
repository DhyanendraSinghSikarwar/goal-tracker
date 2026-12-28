#!/usr/bin/env bash
# Installs one file on an emulator with the Play Store, as a person would, and writes down what the phone says.
set -uo pipefail
APK=$1; OUT=$2; V=${3:-x}; mkdir -p "$OUT"
adb() { timeout 60 "$(type -P adb)" "$@" </dev/null; }
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb shell cat /sdcard/ui.xml; }
words() { screen | grep -oE ' (text|content-desc)="[^"]+"' | cut -d'"' -f2 | paste -sd'|'; }
n=0; shot() { n=$((n+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $n)-$1.png"; echo "== $n $1: $(words)"; }
tap() { local at; at=$(screen | python3 -c '
import re,sys,html
w=sys.argv[1].lower(); hit=None
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    a={k:html.unescape(v) for k,v in re.findall(r"([\w-]+)=\"([^\"]*)\"", n)}
    if a.get("text","").lower()==w or a.get("content-desc","").lower()==w: hit=a["bounds"]
if hit: l,t,r,b=map(int,re.findall(r"\d+",hit)); print((l+r)//2,(t+b)//2)' "$1"); [ -n "$at" ] || return 1; echo "Tapped: $1"; adb shell input tap $at; sleep 2; }
adb shell getprop ro.build.version.release; adb shell dumpsys package com.google.android.gms | grep versionName | head -1; adb shell dumpsys package com.android.vending | grep versionName | head -1
case "$V" in over*) adb shell settings put global verifier_verify_adb_installs 0; adb install -r apk/before.apk; adb shell dumpsys package app.goaltracker.planner | grep versionName;; esac
adb shell settings put global package_verifier_enable 1; adb shell settings put global package_verifier_user_consent 1; adb shell settings put global verifier_verify_adb_installs 1
adb logcat -G 16M; sleep 170
adb push "$APK" /sdcard/Download/app.apk
for p in com.google.android.documentsui com.android.providers.downloads com.android.providers.downloads.ui com.google.android.providers.media.module; do adb shell cmd appops set --uid $p REQUEST_INSTALL_PACKAGES allow 2>&1; adb shell cmd appops set $p REQUEST_INSTALL_PACKAGES allow 2>&1; done
adb shell am start -a android.intent.action.VIEW_DOWNLOADS; sleep 6; shot downloads
tap app.apk || { adb shell am start -a android.intent.action.VIEW -d content://com.android.externalstorage.documents/root/primary -t vnd.android.document/root; sleep 5; shot files; tap Download; sleep 2; tap app.apk; }
sleep 5; shot opened
result=none; more=
for i in $(seq 1 60); do
  w=$(words); [ "$w" != "$more" ] && { more=$w; shot step; }
  case "$w" in
    *"armful app"*|*"armful"*blocked*) tap "More details"; sleep 1; shot harmful; result="HARMFUL"; break;;
    *"looks safe"*) result="SAFE"; shot safe; break;;
    *"App installed"*|*"Open|Done"*|*"Done|Open"*) result="INSTALLED"; break;;
    *"can request access to sensitive"*) result="SENSITIVE"; break;;
    *"allowed to install unknown apps"*) tap Settings; sleep 2; shot source; tap "Allow from this source"; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 2; screen | grep -q "nstall" || { adb shell am start -a android.intent.action.VIEW_DOWNLOADS; sleep 4; tap app.apk; };;
    *"Scan app"*) tap "Scan app";;
    *"app scan"*|*"hasn’t seen"*|*"unknown to Play Protect"*) tap "More details"; tap "Scan app" || tap "Send for a security check" || tap "Send";;
    *"Do you want to install"*|*"nstall this app"*) tap Install;;
    *"Do you want to update"*|*"pdate this app"*) tap Update;;
    *"Continue"*) tap Continue;;
  esac
  sleep 3
done
if [ "$result" = SAFE ]; then tap Install || tap Update; sleep 12; shot after; fi
echo "Now installed: $(adb shell dumpsys package app.goaltracker.planner | grep versionName | tr -d ' ')"
echo "RESULT $V: $result" | tee "$OUT/result.txt"
adb logcat -d > "$OUT/log.txt"; grep -E "VerifyApps|JIT scan|Verification package|VerificationCheck|generic_malware|threatType|POTENTIALLY" "$OUT/log.txt" | cut -c1-400 | head -40
exit 0
