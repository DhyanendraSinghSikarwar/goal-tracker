# Goal Tracker

Android app in Kotlin. It reads a plan file (Markdown), places every session in the day around fixed hours, alerts before a session, tracks done and missed, and shows how far finish dates move. It is for anyone with a plan file, so nothing in the app, the template or the tests may be about one person.

## Must not change

- **This repo is public.** Everyone can read the code, the whole history, commit messages, release notes and workflow logs. Nothing personal goes in: no real plan or schedule file, no names, routine, job or money matters, private links or study notes, and no keys. Tests and examples use made-up people. Something pushed by mistake stays in the history, so look at `git diff --cached` before every commit.
- **The signing key.** Phones only accept an update signed with the same key. It lives in two repository secrets (`SIGNING_KEY`, `SIGNING_PASSWORD`) and with the owner. Never print it, commit it or make a new one.
- **The app id** `app.goaltracker.planner`. With another id, phones treat it as another app and the progress is gone.
- **Saved progress.** `state.json` on people's phones was written by older versions. `StateJson.kt` must keep reading them. Give new fields a default. For a bigger change, raise the version number in the file, convert the old form, and add a test with a file in the old form.
- **Read-only GitHub.** The app sends only GET, only to `api.github.com` and `raw.githubusercontent.com`, with no login. `GitHubLink.mayRead` guards plans and `Updates.mayRead` guards updates. No key or token goes into the app.
- **The app never installs anything itself.** No `REQUEST_INSTALL_PACKAGES`, no `PackageInstaller`: Google Play Protect blocks apps from outside the Play Store that have the permission as "Harmful app" (tried on an emulator with the Play Store on 28 Dec 2026: with it blocked, without it "This app looks safe"). The browser gets the address of the file, and Android checks the signing key. Phones read `versions.json` in the form `Updates.kt` knows, so only add optional fields to it.
- **Marks survive a new plan.** When a plan is read again, sessions already done stay done. `Actions.usePlan` does this, and tests cover it.

## Layout

- `core/`: all the thinking, in plain Kotlin with no Android. Dates and times come in as arguments; nothing in here reads the clock.
  - `PlanParser.kt`, `Times.kt`: the plan file, and reading days, times and lengths
  - `Model.kt`: `AppState` and everything in it, all immutable
  - `DayLayout.kt`: finds room in a day around sleep, fixed hours and events
  - `Planner.kt`: walks day by day from an `AppState`: sessions, finish dates, real pace, catch-up, advice
  - `Actions.kt`: every change a person can make, as a function from one `AppState` to the next
  - Class numbers aren't tied to days: `Planner` gives the open classes (`AppState.openNumbers`) to the places from today on. So a class that isn't taken moves by itself. `Skip` is a place that can't be used, `Again` a class that needs more sessions, `Join` more classes in one place
  - A session marked `PART` ("Not finished") takes the goal's next place with the same number, so everything after it moves by one. It is no miss and doesn't count for the pace
  - `Actions.retime` gives a session its real times (`Move.exact`: the day is built around them, even over fixed hours), and says which open sessions it runs into, with the choices for each. "Not finished" uses up a session that was already added for the same class (`openNumbers`)
  - When a session is over, the alert asks "Did you finish this topic?", and Today asks again until there is an answer (`Planner.waiting`). No answer changes nothing
  - `Plan.day` holds the hours the file had when it was last read, so a new version changes only the hours that changed in the file. Hours changed in the app stay
  - `Actions.renames` finds a goal that only got a new name. The preview shows it, with a switch to start over instead
  - `Source`: something to open. `GoalSpec.sources` holds what to practise from by session number in the file, and 0 stands for every session. `GoalSpec.places` holds where it is done in the same way, but a session with its own place doesn't show the one under 0
  - `Holidays.kt`: the lists of public holidays. **Every year, when Telangana publishes the general holidays for the next year (usually in November or December), add them there**, check the weekday of every date and raise the version. Code that asks for a weekday must use `Settings.weekday(date)`, which gives the weekend day for a holiday, and never `date.dayOfWeek`. A change of holidays goes through `Actions.holidays`, so that nobody counts as late because of one
  - `Updates.kt`: the list of published versions, and which one to offer
  - `Planner.week`, `behind` and `find`: the look back and the search
  - `Todo`: small things without a time. `AppState.todosOn` moves what isn't done to today
  - `Alerts.kt`: which alerts are due and what they say
  - `StateJson.kt`: saving and loading. `GitHubLink.kt`: understanding links. `Words.kt`: dates and lengths as text
- `app/`: the Android part. Screens are built in code from Android's own views, without AndroidX or any other library.
  - `Store.kt`: the only place that saves. Every save sets the alarms again
  - `Alarms.kt`: exact alarms, notifications and their buttons, and setting alarms again after a restart or update
  - `MainActivity.kt`: which screen shows, back, undo, permissions, files. Android can remake the activity at any time, so the open screens move over to the new one, and `AppTest` checks that typed text survives
  - `Updater.kt`, `UpdateScreen.kt`: the app's own updates, from the repo and branch named in `assets/updates.txt`. `UpdateJob` looks once a day, and one notification announces each version. The debug build reads from the computer that runs its emulator instead (`src/debug`)
  - `YouScreens.kt`: the profile, the short page "You", and a page for each of the five groups of settings. A new setting goes into one of those pages, not on "You", and into `Settings` with a default. The test "the settings are in five groups" lists them all
  - `Focus.kt`: the timer. It lives in its own preferences, not in `AppState`, and an alarm ends it. While it runs, the question of the schedule waits
  - `JobScreens.kt` and `EveningScreen.kt`: job applications, and the questions of the evening. Their rules are in `core/Jobs.kt` and `core/Evenings.kt`, which also adds up the time of the timer. What the evenings show is a comparison, so its words never claim a cause
  - `CardScreens.kt`: flashcards. Reading a file and the days a card comes back are in `core/Cards.kt`. A file whose first heading is "# Flashcards" is never read as a plan, whichever way it comes in (`CheckScreen.open`)
  - `PhoneUse.kt`: the time in other apps, off until the person turns it on, with limits and warnings. The counting is in `core/Usage.kt`. **It has its own file and must never get into `AppState`, a backup, `Trouble` or a log.** There is no service: `Usage.nextLook` says when a limit can be passed at the earliest, and one alarm looks then. The alarm doesn't wake a sleeping phone
  - `NextWidget.kt`: the home screen widget. Its words come from `Glance.kt` in `core`. `res/layout` exists only for it
  - `HelpScreens.kt`: the first guide, the help page, and `Trouble`, which keeps where the app last failed. It never holds words from a plan. When something works in a new way, change the answers here too
  - `GoalForm.kt`: a goal without a file, and the list of all its sessions. Such goals share one plan with the source `BY_HAND`
  - `Backup.kt`: the daily copy in a folder the person chose. It only deletes its own files
  - `SetupScreens.kt`, `MainScreens.kt`, `Sheets.kt`: the screens. `Ui.kt`: colours, fonts and building blocks
  - `DayViews.kt`: four layouts of a day beside the full one, and `Motion`, every movement in the app. `DayLooks.kt` holds the six later ones. `DayStyle` in `Palette.kt` names all eleven and their groups; never rename an entry, because the name is what is saved on the phone. Each layout must lead to all of a session: its answer, its sheet, its places and its sources. Movement goes through `Motion`, which stands still when animations are off on the phone. `Motion.still` is for the tests
- `docs/plan-file/`: the format guide, the template, and the prompts for an assistant. All ship inside the app, so change them together with `PlanParser.kt`. The app takes the two ````text blocks out of `CREATE_SCHEDULE_PROMPT.md`, so keep them. The prompt for changes tells the assistant to keep goal and session names, because marks follow them.

To add something a person can do: write it in `Actions.kt` with a test, then add a screen that shows the moved dates before saving (`Sheets.kt` has the pattern) and saves through `app.change(...)`, which gives an Undo.

## Run the tests

```sh
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

This needs the Android SDK and Google's Maven server. Some cloud sessions can't reach that server. There, don't look for a way around it. Use these two, and let GitHub do the full build:

```sh
./gradlew -PcoreOnly :core:test
cd tools/local-check && SCREENS=/tmp/screens ../../gradlew test
```

The second compiles the app against a copy of Android from Maven Central, taps through the screens, and saves a picture of each one in the folder in `SCREENS`. Look at the pictures after changing a screen.

On every push, `.github/workflows/check.yml` runs the tests, lint and a debug build, then installs the app on Android 8, 14 and 16 emulators, shares a plan with it, waits for a real alert, installs it again over itself, marks a session as not finished, reads a public repo, and updates the app to a next version through its own offer (`tools/emulator-test.sh`). A release does the same with the published file, and starts from the release before it, so the update is tested too. The log lists the words on each screen. The pictures are in the run's artifacts.

## Release

Release in small steps: one or two features each, named 1.4.0, 1.4.1, 1.4.2 and so on. `code` always rises by 1 and never goes back.

1. Raise `code` by 1 and set `name` in `version.properties`, and add a part to `CHANGELOG.md`. The app shows those lines, so write them for the person who uses it.
2. Push to `main`. `.github/workflows/release.yml` does the rest, each step only when the one before it passed: all tests and the emulator checks, the signed install file on the Releases page as `v<name>`, a try of that file on an emulator as an update from the release before, and last the branch `updates`.
3. Phones read the branch `updates` once a day and when the app is opened, and show a notification: "Version x is out". Look at the run until the job `announce` is green. Before that, no phone knows about the version.

Several versions can wait in line: push them one at a time, the lower one first. Each is checked at once and published when the ones before it have ended. Don't change `.github/workflows` while versions wait: GitHub refuses to publish a commit whose workflows differ from the newest ones on `main`.

When a check fails, fix it and push again. A push that doesn't change `version.properties` doesn't start a release, so start it with `gh api -X POST repos/<owner>/<repo>/actions/workflows/release.yml/dispatches -f ref=main`. Never write to the branch `updates` by hand, and never put a file there that hasn't passed.

It stops when the signing secrets are missing, and does nothing when that version is already released. `signing-certificate.sha256` holds the fingerprint that every release must match.

## Style

- Text in the app: short, plain and kind. Say what happened and which date moves. A missed session is never scolded.
- Check a new screen with large text too; `AppTest` has a run for that and fails when text is cut off.
- Warnings in `core` fail the build.
