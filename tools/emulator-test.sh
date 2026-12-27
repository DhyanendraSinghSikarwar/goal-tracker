#!/usr/bin/env bash
# Installs the debug build on a running emulator and uses it like a person: share a plan, build the
# day, and wait for a real alert. Pictures and logs go to the folder given as the second argument.
set -euo pipefail
APK=$1; OUT=$2; PKG=${3:-app.goaltracker.planner.debug}
mkdir -p "$OUT"
adb() { timeout 60 "$(type -P adb)" "$@" </dev/null; } # nothing here may wait forever

# A picture for people, and the words on the screen for the log.
shot() {
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "== $1"; screen | grep -oE ' (text|content-desc)="[^"]+"' | cut -d'"' -f2 | paste -sd'|' || true
}
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb shell cat /sdcard/ui.xml; }
wait_for() { echo "Looking for: $1"; for _ in $(seq 1 30); do if screen | grep -qF "$1"; then return 0; fi; sleep 1; done; echo "Never saw: $1"; screen > "$OUT/last-screen.xml" || true; shot failed; adb logcat -d > "$OUT/log.txt"; grep -E -A 15 "FATAL EXCEPTION|ANR in" "$OUT/log.txt" | head -60; exit 1; }
tap() { # taps the middle of the last thing with this text or description
  wait_for "$1"
  local at; at=$(screen | python3 -c '
import re,sys,html
want=sys.argv[1].lower(); hit=None
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    a={k:html.unescape(v) for k,v in re.findall(r"([\w-]+)=\"([^\"]*)\"", n)}
    if want in (a.get("text","").lower(), a.get("content-desc","").lower()): hit=a["bounds"]
l,t,r,b=map(int,re.findall(r"\d+",hit)); print((l+r)//2,(t+b)//2)' "$1")
  adb shell input tap $at; sleep 1
}

# A busy emulator can freeze its own home screen, and that message would cover the app.
adb shell settings put global hide_error_dialogs 1
for _ in $(seq 1 30); do [ "$(adb shell cat /proc/loadavg | cut -d. -f1)" -lt 4 ] && break; sleep 3; done
adb install -r "$APK"
adb logcat -c || true # Android 8 sometimes refuses
# A plan whose only session starts 12 minutes from now, so its alert is due in about 2.
NOW=$(adb shell date +%s | tr -d '\r'); ZONE=$(adb shell getprop persist.sys.timezone | tr -d '\r')
START=$(TZ="${ZONE:-UTC}" date -d "@$(( NOW + 720 ))" +%H:%M)
PLAN="## Goal: Reading
- Sessions: 5
- Length: 10 min
- Days: daily
- Time: $START
## My day
- Sleep: 3 AM to 3:30 AM
- Free time: 1 hour"
adb shell am start -W -n "$PKG/app.goaltracker.planner.MainActivity" -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'$PLAN'"
wait_for "Read this plan"
# Android makes the screen anew when the text size changes. The plan must still be there.
adb shell settings put system font_scale 1.15; sleep 4
tap "Read this plan"; wait_for "Check your goals"; shot 1-check
tap "Looks right"; wait_for "Your fixed hours"; shot 2-hours
tap "Build my day"; sleep 2
if screen | grep -qF "Allow"; then shot 3-permission; tap "Allow"; fi
wait_for "Reading 1"; shot 4-today
adb shell dumpsys alarm > "$OUT/alarms.txt"
grep -q "$PKG" "$OUT/alarms.txt"
adb shell input keyevent KEYCODE_HOME
echo "Waiting for the alert before $START"
for i in $(seq 1 24); do
  adb shell dumpsys notification --noredact > "$OUT/notifications.txt"
  if grep -q "Reading 1 starts in 10 minutes" "$OUT/notifications.txt"; then echo "The alert came."; break; fi
  [ "$i" = 24 ] && { echo "No alert came."; adb logcat -d > "$OUT/log.txt"; exit 1; }
  sleep 10
done
adb shell cmd statusbar expand-notifications; sleep 2; shot 5-alert; adb shell cmd statusbar collapse
# An update must keep the progress: install the same file again and look.
adb install -r "$APK"
adb shell am start -W -n "$PKG/app.goaltracker.planner.MainActivity"
wait_for "Reading 1"; shot 6-after-update
for t in Week Goals Plans; do tap "$t"; shot "7-$t"; done
# A real read from GitHub: a well-known public repo with one Markdown file that isn't a plan.
tap "Add a plan"; tap "Read it from GitHub. A link to any public repo, no login"
tap "github.com/name/repo"; adb shell input text "github.com/octocat/Spoon-Knife"; sleep 1
tap "Find plans"; wait_for "1 MD file in this place"; shot 8-github
adb logcat -d > "$OUT/log.txt"
if grep -q "FATAL EXCEPTION" "$OUT/log.txt"; then echo "The app crashed."; grep -A 20 "FATAL EXCEPTION" "$OUT/log.txt"; exit 1; fi
echo "All good."
