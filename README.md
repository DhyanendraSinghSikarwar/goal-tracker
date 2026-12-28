# Goal Tracker

An Android app that turns a plan file into a day with set times. It alerts you before each session, and shows how far a goal's finish date moves when sessions are missed or added.

- **Your plan:** a public GitHub link, an uploaded `.md` file, or pasted text. The app reads a GitHub plan again when you tap, and shows what changed before it uses it. A new version of a plan keeps your progress and brings its new hours.
- **Or no file at all:** type a goal in the app, with its days, time and topics.
- **Your day:** sleep, office, travel, sessions, habits and free time, on one screen.
- **Eleven layouts for a day:** the whole day in order, with a calmer copy and a line that folds away what is over; now and next in two ways; and a short list, parts of the day, the week on top, big cards, a time grid or a clock of 24 hours. Choose one under You, in "Day layout".
- **Where to do it:** a plan can name the place of each session, such as a course page, a folder or a tutor, and what to practise from. A tap opens it, from the day, the session or the alert.
- **Public holidays:** a holiday has the hours and sessions of your weekend, and finish dates move along without counting as late. The app knows the holidays of Telangana and the national days of India. Any day can be made a holiday, or stop being one.
- **After a session:** the app asks whether you finished the topic, and asks again until you answer: completed, continue next time, missed, or the short version. A session that isn't finished goes on in the next place of its goal, the later ones move by one, and so does the finish date.
- **Timer:** starts from a session or its alert, goes on when the app is closed, and asks at the end whether you finished. "Your week" shows the time it counted.
- **Notes:** write where you stopped. The app shows it the next time.
- **Your week:** hours done and planned for each goal, and the goal that is behind most.
- **Find:** any session by a word in its name or note.
- **Month:** a dot for each session, and the goals that finish in it. A tap opens a day.
- **To do:** small things to tick, which move to the next day until they are done.
- **Morning alert:** the plan of the day, when you want it.
- **Help:** a short guide for the first time, and answers under "You".
- **Flashcards:** questions and answers by topic, typed or from a text file. A card you know comes back later and later, one you missed comes back the next day.
- **Job applications:** where each one stands, its interviews and what was asked. Copy all questions for a tutor or an assistant.
- **Evening questions:** sleep, workout and energy in three taps, off until you turn them on. After some weeks "Your week" shows which days go best.
- **Phone use:** how long you spend in each app, by day and by week, and a warning when you pass a limit you set. It is off until you turn it on, and the times never leave the phone, not even in a backup.
- **Home screen:** a widget with the session that is on or comes next.
- **Finish dates:** for each goal, at the plan's pace and at your real pace.
- **When the plan changes:** tap any session, on any day. "I can't do this one" sends the class to the next session of its goal, "I need one more session" repeats it there, and the later ones move by one. Or do two classes in one session, pick another time, or swap two sessions. A class without an answer moves by itself.
- **When a session was done early:** tap "I did it already" on it. Its place in the schedule goes to the next class of that goal.
- **When a session takes longer:** set its real times. If it runs into the next one, the app asks what to do with that: use the time that is left and add a session for the rest, do all of it later, or leave it out that day. The finish dates move along.
- **Other changes:** extra classes, an appointment, a day off, another time. The app shows which dates move before you save.

It has no account and no server. Progress stays on the phone. The app can save a copy by itself each day, in a folder you choose, and keeps the last 7 days. It reads public GitHub repos without a login and never writes to them.

The app looks for its own updates once a day, and when you open it. A notification tells you about each new version once. It shows what is new and opens the file in your browser. Download it there, open it, and Android installs it over the version you have. The app can't install anything itself, because Google Play Protect blocks apps from outside the Play Store that can. You can skip a version, look yourself with **Check for updates** under You, or turn the messages off.

## Install it

You need Android 8 or later.

1. On the phone, open this repo's **Releases** page and download `goal-tracker.apk`. If the repo is private, sign in to GitHub in the browser first.
2. Open the file. If Android asks, allow your browser to install apps.
3. Tap **Install**, then open Goal Tracker and allow notifications.

A new version installs over the old one and keeps your progress.

## Write a plan

Start from [the template](docs/plan-file/template.md). [The format guide](docs/plan-file/PLAN_FORMAT.md) lists everything a plan can hold. You can also give that guide to an assistant such as Claude, together with a course outline, and ask it for a plan file. The app has a button that copies it.

The quickest way: [CREATE_SCHEDULE_PROMPT.md](docs/plan-file/CREATE_SCHEDULE_PROMPT.md) has a ready prompt that lets Claude or another assistant ask about your goals and hours and write the file, and a second one for later changes.

## Signing key

Android only installs an update that is signed with the same key as the version on the phone. So the key is made once, and kept.

1. Run `bash tools/make-signing-key.sh`, on your own computer or in a Codespace of this repo (**Code**, **Codespaces**, **Create codespace**). It makes two pieces of text, `SIGNING_KEY` and `SIGNING_PASSWORD`.
2. In the repo on GitHub, open **Settings**, **Secrets and variables**, **Actions**, and add both as repository secrets.
3. Save both in a password manager as well. Never put them in this repo.

`signing-certificate.sha256` holds the fingerprint of the key that signed the first release. A release stops if the key is ever a different one. The fingerprint isn't secret.

## Make a new version

Raise `code` and `name` in `version.properties` and push to `main`. GitHub runs the tests, builds and signs the app, and puts it on the Releases page. Write what changed in `CHANGELOG.md` first.

When all of that has passed, the workflow puts the install file and a list of versions on the branch `updates`. Phones look there once a day and when the app is opened, and announce the new version. This works only while the repo is public, because the app has no login. In a private repo, name a small public one in `app/src/main/assets/updates.txt`, as `owner/repo@branch`, and publish there with `tools/publish-update.py`. To let a copy of the app have no updates, leave only remarks in that file.

`CLAUDE.md` explains how the code is laid out.
