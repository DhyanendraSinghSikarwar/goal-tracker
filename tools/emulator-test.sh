#!/usr/bin/env bash
# Installs the debug build on a running emulator and uses it like a person: share a plan, build the
# day, wait for a real alert, mark sessions and install an update. Pictures and logs go to the folder
# given as the second argument. With an older install file as the fourth, the test starts from that one.
# With a folder made by publish-update.py as the fifth, the app then updates itself from there. With
# "live:1.4.0" as the fifth, the app only has to find, download and install that version from GitHub.
set -euo pipefail
APK=$1; OUT=$2; PKG=${3:-app.goaltracker.planner.debug}; FIRST=${4:-$APK}; NEXT=${5:-}
mkdir -p "$OUT"
adb() { timeout 60 "$(type -P adb)" "$@" </dev/null; } # nothing here may wait forever

# A picture for people, and the words on the screen for the log.
shot() {
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "== $1"; screen | grep -oE ' (text|content-desc)="[^"]+"' | cut -d'"' -f2 | paste -sd'|' || true
}
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb shell cat /sdcard/ui.xml; }
wait_for() { echo "Looking for: $1"; for _ in $(seq 1 30); do if screen | grep -qiF "$1"; then return 0; fi; sleep 1; done; echo "Never saw: $1"; screen > "$OUT/last-screen.xml" || true; shot failed; adb logcat -d > "$OUT/log.txt"; grep -E -A 15 "FATAL EXCEPTION|ANR in" "$OUT/log.txt" | head -60; exit 1; }
tap() { # taps the middle of the last thing with this text or description. A * at the end stands for any more words
  wait_for "${1%\*}"
  local at; at=$(screen | python3 -c '
import re,sys,html
want=sys.argv[1].lower(); hit=None
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    a={k:html.unescape(v) for k,v in re.findall(r"([\w-]+)=\"([^\"]*)\"", n)}
    if want in (a.get("text","").lower(), a.get("content-desc","").lower()) or want[-1:]=="*" and a.get("content-desc","").lower().startswith(want[:-1]): hit=a["bounds"]
l,t,r,b=map(int,re.findall(r"\d+",hit)); print((l+r)//2,(t+b)//2)' "$1")
  adb shell input tap $at; sleep 1
}

# Android 8 sometimes waits for ever when the app comes back over Android's own settings. What is on the screen is checked after this anyway.
open_app() { adb shell am start -W -n "$PKG/app.goaltracker.planner.MainActivity" || { echo "Opened without word that it is there."; adb shell am start -n "$PKG/app.goaltracker.planner.MainActivity"; }; }
# Taps the first of these texts that is on the screen.
any() { for _ in $(seq 1 30); do for w in "$@"; do if screen | grep -iE "text=\"$w\"" >/dev/null; then tap "$w"; return 0; fi; done; sleep 1; done; echo "Saw none of: $*"; wait_for "$1"; }

# How bright the ground is just left of a text, from 0 to 765.
ground() {
  local at; at=$(screen | python3 -c '
import re,sys,html
b=[re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n) for n in re.findall(r"<node [^>]*>", sys.stdin.read()) if "text=\""+sys.argv[1] in html.unescape(n)][-1]
l,t,r,d=map(int,b.groups()); print(l-12,(t+d)//2)' "$1")
  adb exec-out screencap > "$OUT/raw"; python3 -c '
import struct,sys
d=open(sys.argv[1],"rb").read(); w,h=struct.unpack("<II",d[:8]); x,y=map(int,sys.argv[2:4]); o=len(d)-w*h*4+(y*w+x)*4; print(sum(d[o:o+3]))' "$OUT/raw" $at; rm -f "$OUT/raw"
}

# The app asks for a name once.
no_name() { sleep 1; if screen | grep 'text="Skip"' > /dev/null; then shot name; tap "Skip"; fi; }

# The app gives the address to the browser, and the person downloads and opens the file there.
in_browser() {
  local chrome=com.android.chrome; if ! adb shell pm list packages | grep -x "package:$chrome" > /dev/null; then chrome=; fi
  if [ -n "$chrome" ]; then
    adb shell am set-debug-app --persistent $chrome; adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line"
    adb shell appops set $chrome REQUEST_INSTALL_PACKAGES allow; adb shell pm grant $chrome android.permission.POST_NOTIFICATIONS || true
  fi
  # Counted before and after, because Android 8 sometimes refuses to empty its log.
  opened() { adb logcat -d | grep -F "act=android.intent.action.VIEW" | grep -E "dat=http" || true; }
  local before; before=$(opened | wc -l)
  tap "Get it in the browser"; sleep 6; shot 9-browser; opened | tail -1 | grep -oE "dat=[^ ]+" || true
  [ "$(opened | wc -l)" -gt "$before" ] || { echo "The browser didn't get the address."; exit 1; }
  if [ -n "$chrome" ]; then
    # The words of the browser change from one version to the next.
    local spot l t r b now w; for i in $(seq 1 20); do
      if adb shell dumpsys package "$PKG" | grep "versionName=$1" > /dev/null; then break; fi
      now=$(screen || true)
      for w in "Use without an account" "No thanks" "Got it" "Not now" "Download anyway" "Download" "Keep" "Open file" "Open" "Update" "Install" "goal-tracker-$1.apk"; do
        # Tapped where it was just seen: the browser takes some of these away again after a few seconds.
        spot=$(grep -oE "<node [^>]*text=\"$w\"[^>]*>" <<< "$now" | tail -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ' || true)
        if [ -n "$spot" ]; then echo "Tapping: $w"; read -r l t r b <<< "$spot"; adb shell input tap $(( (l+r)/2 )) $(( (t+b)/2 )); sleep 3; shot "9-browser-$i"; break; fi
      done
      # The question whether to open the file is gone: open it from the list of downloads instead.
      if [ -z "$spot" ] && [ $((i % 4)) = 0 ]; then adb shell am start -a android.intent.action.VIEW_DOWNLOADS > /dev/null || true; sleep 2; fi
      sleep 2
    done
  fi
  if ! adb shell dumpsys package "$PKG" | grep "versionName=$1" > /dev/null; then
    echo "::warning::No browser here that downloads. Installing the file that the app pointed to."
    if [[ "$NEXT" == live:* ]]; then curl -fsSL -o /tmp/next.apk "https://raw.githubusercontent.com/$(sed 's/@/\//' <<< "$(grep -v '^#' app/src/main/assets/updates.txt | head -1)")/goal-tracker-$1.apk"; else cp "$NEXT/goal-tracker-$1.apk" /tmp/next.apk; fi
    adb install -r /tmp/next.apk
    # The emulators come with a test browser that can crash, and on Android 8 its message covers the app.
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null || true; adb shell am force-stop org.chromium.webview_shell || true
    screen | grep -E 'text="(Open app again|Close app)"' > /dev/null && { adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_HOME; sleep 1; } || true
  fi
  updated "$1"
}

# From the notification to the new version, as a person would do it.
update_itself() { # the name of the new version
  for i in $(seq 1 15); do adb shell dumpsys notification --noredact | grep -F "Version $1 is out" >/dev/null && { echo "The new version was announced."; break; }; [ "$i" = 15 ] && { echo "No word of the new version."; adb logcat -d > "$OUT/log.txt"; exit 1; }; sleep 2; done
  adb shell cmd statusbar expand-notifications; sleep 2; shot 9-announced; tap "Version $1 is out"; sleep 3
  # Next to another notification of the app, the first tap only opens the group.
  if ! screen | grep "App updates" > /dev/null; then adb shell cmd statusbar expand-notifications; sleep 2; tap "Version $1 is out"; fi
  wait_for "App updates"; wait_for "is ready"; shot 9-update
  if screen | grep 'text="Get it in the browser"' > /dev/null; then in_browser "$1"; return 0; fi
  # Versions up to 1.4.14 installed their updates themselves.
  tap "Download and install"; wait_for "One setting first"; tap "Open the setting"; sleep 3; shot 9-setting
  any "Allow from this source" "Allow app installs"; sleep 2
  # Newer Android closes the app when this setting changes. The offer is still there after that.
  adb shell input keyevent KEYCODE_BACK; sleep 2; open_app; sleep 2
  if ! screen | grep -qE 'text="(Install|Download and install)"'; then tap "Update"; fi
  any "Install" "Download and install"; sleep 5; shot 9-android-asks
  any "Update" "Install"
  updated "$1"
}

# The new version is there, says what is new, and has kept everything.
updated() {
  for i in $(seq 1 30); do adb shell dumpsys package "$PKG" | grep "versionName=$1" >/dev/null && break; [ "$i" = 30 ] && { echo "The update wasn't installed."; shot failed; exit 1; }; sleep 2; done
  # Android stops the old copy once more when the install ends, and that can close an app opened too early.
  sleep 5; open_app; sleep 5; screen | grep "New in version" > /dev/null || open_app
  wait_for "New in version"; shot 9-whats-new; tap "Good"
  tap "Today"; no_name; wait_for "Reading 1"; wait_for 'text="Done"'; shot 9-updated
  echo "The app updated itself and kept the marks."
}

# A busy emulator can freeze its own home screen, and that message would cover the app.
adb shell settings put global hide_error_dialogs 1
for _ in $(seq 1 30); do [ "$(adb shell cat /proc/loadavg | cut -d. -f1)" -lt 4 ] && break; sleep 3; done
if [[ "$NEXT" == live:* ]]; then
  # GitHub keeps what it gave out for some minutes, so the new version may not be there yet.
  LIST=https://raw.githubusercontent.com/$(sed 's/@/\//' <<< "$(grep -v '^#' app/src/main/assets/updates.txt | head -1)")/versions.json
  for i in $(seq 1 40); do curl -fsS "$LIST" 2>/dev/null | grep -qF "\"${NEXT#live:}\"" && break; [ "$i" = 40 ] && { echo "The list doesn't name ${NEXT#live:}."; exit 1; }; sleep 20; done
fi
adb install -r "$FIRST"
if [[ "$NEXT" == live:* ]]; then adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS; fi # as on a phone where the app is in use
adb logcat -c || true # Android 8 sometimes refuses
# The test plans sessions within the next hour, and those must not run into the night. So it is morning here.
AHEAD=$(( 10 - 10#$(date -u +%H) )); [ $AHEAD -lt -12 ] && AHEAD=$(( AHEAD + 24 ))
adb shell service call alarm 3 s16 "Etc/GMT$(printf '%+d' $(( -AHEAD )))" > /dev/null || true; sleep 2
echo "The emulator's time: $(adb shell date)"
# Drawing starts in 5 minutes with an alert 3 minutes before, so that is due in about 2. It is over 10 minutes from now.
NOW=$(adb shell date +%s | tr -d '\r'); ZONE=$(adb shell getprop persist.sys.timezone | tr -d '\r')
START=$(TZ="${ZONE:-UTC}" date -d "@$(( NOW + 300 ))" +%H:%M)
LATER=$(TZ="${ZONE:-UTC}" date -d "@$(( NOW + 1800 ))" +%H:%M)
LAST=$(TZ="${ZONE:-UTC}" date -d "@$(( NOW + 2700 ))" +%H:%M)
PLAN="## Goal: Drawing
- Sessions: 5
- Length: 5 min
- Days: daily
- Time: $START
## Goal: Reading
- Sessions: 5
- Length: 10 min
- Days: daily
- Time: $LATER
## Goal: Writing
- Sessions: 5
- Length: 10 min
- Days: daily
- Time: $LAST
## My day
- Sleep: 3 AM to 3:30 AM
- Free time: 1 hour
- Alert: 3 min"
adb shell am start -W -n "$PKG/app.goaltracker.planner.MainActivity" -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'$PLAN'"
wait_for "Read this plan"
# Android makes the screen anew when the text size changes. The plan must still be there.
adb shell settings put system font_scale 1.15; sleep 4
tap "Read this plan"; wait_for "Check your goals"; shot 1-check
tap "Looks right"; wait_for "Your fixed hours"; shot 2-hours
tap "Build my day"; sleep 2
if screen | grep -qF "Allow"; then shot 3-permission; tap "Allow"; fi
no_name; wait_for "Reading 1"; shot 4-today
if [[ "$NEXT" == live:* ]]; then
  # The published version before this one looks at the real list. It must hear of the new one, and install it.
  tap "Reading 1 at*"; any "Completed" "Done" "Yes, completed"; tap "No tests for this one"
  # It looked when it was opened. Stopping it by force would take its notifications away, so it is only left.
  adb shell input keyevent KEYCODE_HOME; adb shell cmd jobscheduler run -f "$PKG" 7 || true
  update_itself "${NEXT#live:}"
  exit 0
fi
adb shell dumpsys alarm > "$OUT/alarms.txt"
grep -q "$PKG" "$OUT/alarms.txt"
adb shell input keyevent KEYCODE_HOME
echo "Waiting for the alert before $START"
for i in $(seq 1 24); do
  adb shell dumpsys notification --noredact > "$OUT/notifications.txt"
  if grep -q "Drawing 1 starts in 3 minutes" "$OUT/notifications.txt"; then echo "The alert came."; break; fi
  [ "$i" = 24 ] && { echo "No alert came."; adb logcat -d > "$OUT/log.txt"; exit 1; }
  sleep 10
done
adb shell cmd statusbar expand-notifications; sleep 2; shot 5-alert; adb shell cmd statusbar collapse
# An update must keep the plan and the marks: mark one session, install the new file and look.
adb shell am start -W -n "$PKG/app.goaltracker.planner.MainActivity"
tap "Reading 1 at*"; any "Completed" "Done" "Yes, completed"; tap "No tests for this one"
adb install -r "$APK"
adb shell am start -W -n "$PKG/app.goaltracker.planner.MainActivity"
no_name; wait_for "Reading 1"; wait_for 'text="Done"'; shot 6-after-update
for t in Week Goals You Plans; do tap "$t"; shot "7-$t"; done; tap "Back"
tap "Week"; tap "Month"; wait_for "Tap a day to open it"; shot 7-Month
tap "Today"; for _ in 1 2 3 4; do screen | grep "Add something to do" > /dev/null && break; adb shell input swipe 500 1500 500 500; sleep 1; done
tap "Add something to do"; tap "For example, call the dentist"; adb shell input text "Letter"; sleep 1; tap "Save"; wait_for "Letter"; shot 7-todo
# A real read from GitHub: a well-known public repo with one Markdown file that isn't a plan.
LINK=github.com/octocat/Spoon-Knife
# Some of GitHub's test machines point api.github.com at themselves, and the emulator takes that over. No app on
# it can list a repo then. The link to the file itself uses another address, so the test reads that one there.
if adb shell ping -c 1 -W 5 api.github.com 2>/dev/null | head -1 | grep -qF "(127."; then
  echo "::warning::This machine points api.github.com at itself. Reading one file by its link, not the repo's list."
  LINK=$LINK/blob/main/README.md
fi
tap "You"; tap "Plans"; tap "Add a plan"; tap "Read it from GitHub. A link to any public repo, no login"
tap "github.com/name/repo"; adb shell input text "$LINK"; sleep 1
# The network or GitHub can fail for a moment. The app says so, and a person would tap again.
for n in 10 20 40 60 0; do
  tap "Find plans"; sleep 8
  said=$(screen | grep -oE 'Couldn’t reach GitHub|GitHub answered with an error \([0-9]+\)|GitHub is limiting requests' | head -1 || true)
  [ -z "$said" ] && break
  echo "The app said: $said"
  # Test machines share their internet address, so others can use up what GitHub allows without a login. The file itself has no such limit.
  if [ "$said" = "GitHub is limiting requests" ] && [ "$n" -ge 20 ] && [[ "$LINK" != *README.md ]]; then
    echo "::warning::GitHub limits this machine. Reading one file by its link, not the repo's list."
    tap "$LINK"; adb shell input keyevent KEYCODE_MOVE_END; adb shell input text "/blob/main/README.md"; LINK=$LINK/blob/main/README.md; sleep 1; continue
  fi
  sleep "$n"
done
wait_for "1 MD file in this place"; shot 8-github
# Time in other apps. A person allows it in Android's settings; here that is one command. Then five minutes in one app pass its limit.
find_text() { for _ in 1 2 3 4 5 6 7 8; do screen | grep -F "\"$1" > /dev/null && return 0; adb shell input swipe 500 1300 500 800; sleep 1; done; }
SDK=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
for _ in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 1; done # from the GitHub page back to "You"
tap "You"; find_text "Phone use"; tap "Phone use, Off"; wait_for "Only on this phone"; shot 8-use-off
tap "Open the setting"; sleep 4; shot 8-use-setting; screen | grep "Goal Tracker" > /dev/null || echo "::warning::Android's page for usage access doesn't show the app at once."
adb shell appops set "$PKG" GET_USAGE_STATS allow; open_app
if ! screen | grep "in your apps today" > /dev/null; then adb shell input keyevent KEYCODE_BACK; sleep 1; open_app; fi
wait_for "in your apps today"; find_text "Set a limit for an app"; tap "Set a limit for an app"; wait_for "Which app?"; find_text "Settings"; tap "Settings"
tap "Limit for a day, Off"; for _ in 1 2 3 4 5; do tap "Less, Each day"; done; wait_for "5 min"; shot 8-use-limit; tap "Save"
adb shell settings put system screen_off_timeout 1800000
# The hardest case: battery saving is on. Android 8 can't be switched over like this.
if [ "$SDK" -ge 31 ]; then adb shell dumpsys battery unplug; adb shell settings put global low_power 1; sleep 1; echo "Battery saving: $(adb shell settings get global low_power)"; fi
adb shell am start -W -a android.settings.SETTINGS > /dev/null; OPENED=$(adb shell date +%s | tr -d '\r')
for i in $(seq 1 140); do
  if adb shell dumpsys notification --noredact | grep "Settings: 5 min today" > /dev/null; then WAITED=$(( $(adb shell date +%s | tr -d '\r') - OPENED )); echo "The warning came after $WAITED seconds in the app. The limit was 300."; break; fi
  [ "$i" = 140 ] && { echo "No warning at the limit."; adb shell dumpsys alarm | grep -A 12 "$PKG" | head -60; adb logcat -d > "$OUT/log.txt"; exit 1; }
  sleep 3
done
shot 8-use-warning; [ "$WAITED" -le 380 ] || { echo "The warning came too late."; exit 1; }
if [ "$SDK" -ge 31 ]; then adb shell settings put global low_power 0; adb shell dumpsys battery reset; fi
open_app; wait_for "in your apps today"; shot 8-use-day
# When its time is over, the app asks about the session by itself, though it was updated in between.
adb shell input keyevent KEYCODE_HOME
for i in $(seq 1 75); do
  if adb shell dumpsys notification --noredact | grep "Did you finish this topic" >/dev/null; then echo "The question came."; break; fi
  [ "$i" = 75 ] && { echo "The question never came."; adb logcat -d > "$OUT/log.txt"; exit 1; }
  sleep 10
done
adb shell cmd statusbar expand-notifications; sleep 2; shot 8-question; adb shell cmd statusbar collapse
# Without an answer nothing changes, and it asks again when the app is opened.
adb shell am force-stop "$PKG"; open_app; wait_for "Did you finish this topic?"; shot 8-asks-again
tap "No, continue next time"; wait_for "Where did you stop?"; tap "No note"
tap "Next day"; wait_for "goes on from last time"; wait_for "Reading 2"; shot 8-next-day
# A class that can't be done goes to the next session, and can be put back.
tap "Reading 2 at*"; shot 8-plan-changes; tap "I can’t do this one*"; wait_for "Reading goes to the next session"; tap "Put it back"; wait_for "Reading 2"
# The timer goes on while the app is closed, and can be ended early.
tap "Today"; tap "Writing 1 at*"; tap "Start the timer*"; wait_for "min more"; shot 8-timer
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell dumpsys notification --noredact > "$OUT/notifications.txt"; grep "Time left" "$OUT/notifications.txt" > /dev/null || { echo "The timer isn't among the notifications."; exit 1; }
adb shell cmd statusbar expand-notifications; sleep 2; shot 8-timer-notification; adb shell cmd statusbar collapse
adb shell am force-stop "$PKG"; open_app; wait_for "The timer runs"; tap "Open"; tap "I’m done"; tap "Yes, completed"; tap "No tests for this one"
# The backup goes to a folder the person picks in Android's own window.
adb shell mkdir -p /sdcard/Documents; tap "You"; for _ in 1 2 3; do screen | grep "Automatic backup" > /dev/null && break; adb shell input swipe 500 1500 500 500; sleep 1; done
tap "Automatic backup*"; tap "Choose a folder"; sleep 4; shot 8-folder
any "Use this folder" "Select"; sleep 2; if screen | grep -i 'text="Allow"' > /dev/null; then tap "Allow"; fi
for i in $(seq 1 15); do adb shell ls /sdcard/Documents | grep "goal-tracker-.*json" && break; [ "$i" = 15 ] && { echo "No backup in the folder."; shot failed; exit 1; }; sleep 1; done
wait_for "Saved today"; shot 8-backup
# The widget, where the home screen lets an app offer one.
for _ in 1 2 3; do screen | grep "Add the next session" > /dev/null && break; adb shell input swipe 500 700 500 1500; sleep 1; done
if screen | grep "Add the next session" > /dev/null; then
  tap "Home screen*"; sleep 3; shot 8-widget-offer; any "Add automatically" "Add to home screen" "Add"; sleep 3
  adb shell input keyevent KEYCODE_HOME; sleep 3; adb shell am force-stop "$PKG"; sleep 1; shot 8-widget
  if screen | grep "Drawing 1" > /dev/null; then
    LIGHT=$(ground "Drawing 1"); open_app; tap "You"; for _ in 1 2 3; do screen | grep 'text="Dark"' > /dev/null && break; adb shell input swipe 500 1200 500 700; sleep 1; done
    tap "Dark"; adb shell input keyevent KEYCODE_HOME; sleep 3; shot 8-widget-dark; DARK=$(ground "Drawing 1")
    echo "The widget's ground, light and dark: $LIGHT and $DARK of 765"
    [ "$LIGHT" -gt 400 ] && [ "$DARK" -lt 360 ] || { echo "The widget doesn't follow the theme."; exit 1; }
  else echo "::warning::The widget isn't on the first page of the home screen."; fi
  open_app
fi
if [ -n "$NEXT" ]; then
  # The app finds the next version by itself, and gives its address to the browser.
  python3 -m http.server 8088 --directory "$NEXT" > "$OUT/server.txt" 2>&1 & SERVER=$!
  trap 'kill $SERVER' EXIT
  for _ in $(seq 1 20); do curl -fsS http://localhost:8088/versions.json > /dev/null 2>&1 && break; sleep 1; done; sleep 3
  # The daily look runs while the app is closed, and a notification says that a version is out.
  adb shell input keyevent KEYCODE_HOME; adb shell cmd jobscheduler run -f "$PKG" 7
  update_itself "$(ls "$NEXT" | sed -n 's/^goal-tracker-\(.*\)\.apk$/\1/p')"
fi
if [ -z "$NEXT" ]; then
  # Starting again leaves an empty app, and that begins with the short guide.
  tap "You"; for _ in 1 2 3 4 5; do screen | grep "Delete everything" > /dev/null && break; adb shell input swipe 500 1500 500 500; sleep 1; done
  tap "Delete everything*"; wait_for "Delete everything?"; shot 9-delete; tap "Delete everything"; wait_for "No plan yet"
  adb shell am force-stop "$PKG"; open_app; wait_for "Your goals become a day"; shot 9-guide; tap "Skip"; wait_for "No plan yet"
fi
adb logcat -d > "$OUT/log.txt"
# Only its own crashes count. The emulators' test browser has some too.
if grep -A 1 "FATAL EXCEPTION" "$OUT/log.txt" | grep -q "Process: $PKG"; then echo "The app crashed."; grep -A 20 "FATAL EXCEPTION" "$OUT/log.txt"; exit 1; fi
echo "All good."
