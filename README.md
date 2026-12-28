# Battle Cats Plan Clicker

An Android app that follows a plan from
[Battle Cats Normal Gacha Explorer](https://bc-normal-gacha.xirba13.com) in the
game, one draw at a time or ten at once, and checks every prize against it. It taps
for you, or only shows you what to tap.

> ⚠️ **Experimental.** It spends real tickets, and a draw can't be undone. It
> stops as soon as something doesn't match the plan, but try a short plan first.

It isn't made or approved by PONOS, who make The Battle Cats. Their terms may
forbid auto-clickers and tools like this one. **Use it at your own risk:** the
creator of this app is not responsible for any bans or lost accounts.

## What it does

1. **Open a plan** — on the site, **Export for auto-clicker** downloads a path
   as a file. Open that file in the app.
2. **Start it** — choose **Start tapping** or **Only watch**. The app needs to
   display over other apps, for its bar with the **Stop** button, and to share
   the entire screen, which is how it sees the game, and whether anything covers
   it.
3. **Open Cat Capsules in the game** — the bar at the top says which draw is next.
   The app makes it, or an arrow points at what to tap.
4. **Every prize is checked** — the app reads its name. Only if it's the planned
   one, the draw counts as done and the prize is put away.

Progress is saved after every draw. **Open on the site**, **Copy link** and, when a
run ends, **Copy new seed link** use the seed, last item and tickets from right after
the last draw that was done, so you can look for a new path from there.

When you only watch, wait for "as planned" in the bar before you close a prize.

## Three modes

| | 1 by 1 | 10 by 10 | 10 by 10, exchanging as it goes |
| --- | --- | --- | --- |
| Draws | One at a time. | Ten at once with "Try 10 times!", wherever the plan has ten in a row on the same banner and you have ten tickets. The others one at a time. | Like 10 by 10. |
| Time for ten draws | About 95 seconds | About 17 seconds | About 40 seconds |
| Cats and Li'l cats | Exchange for NP | Ok, so they go to the Cat Storage | Exchange for NP |
| Base upgrades | Trade for Ticket | Ok, so they go to the Cat Storage | Trade for Ticket |
| Anything else | Ok | Ok | Ok |
| Cat Storage | Never touched. When it's full, the app stops. | When it's full, the app empties it and goes on. | Never touched. With fewer than 10 empty spaces, the app stops. |
| A prize that isn't in the plan | costs one ticket. | costs all ten, as they were used at once. | costs all ten, too. |

On average, 10 by 10 saves about 78 seconds for every ten draws in a row on the same
banner, and about 55 if it exchanges as it goes. That's 13 or 9 minutes for 100 draws.
(Measured in the game, on a Redmi Note 8T, and exchanging as it goes in MuMu Player.)

> ⚠️ **Plain 10 by 10 empties the whole Cat Storage**, with everything you had there
> before: all maxed base upgrades are traded for tickets, and all units are exchanged
> for NP. That can't be undone. If you have anything important there, use one of the
> other two modes.

**Only watch** works with all three. It shows you the same steps, and nothing happens to
your storage unless you do it. When you close prizes faster than the app can look, both
kinds of 10 by 10 ask you about the ones it missed, and 1 by 1 stops.

## Prerequisites

- **Android 8 or newer.** An emulator works too.
- **The game in English.** Other languages aren't recognised.
- **The default system font.** With another one, the prizes' names can look
  different, and the app compares them as pictures.
- **No blue light filter**, or anything else that changes the screen's colors.
  The app tells some things apart by their color, such as which banner is chosen.
- **Maxed base upgrades**, so that they can be traded for tickets.
- **At least one empty space in the Cat Storage** for 1 by 1, as the game doesn't
  draw when it's full, and at least 10 for 10 by 10, exchanging as it goes. For plain
  10 by 10, nothing in it that you want to keep.
- **The right seed and last item** on the site. If one is wrong, the prizes
  won't match and the app stops.
- **No draws outside the plan** on these banners. Each one moves the seed and
  changes every later result.

## Installing it

1. On the phone or emulator with the game, download the APK from the
   [latest release](https://github.com/xirba13/battle-cats-plan-clicker/releases/latest)
   and open it. Android asks whether your browser may install apps, and Google
   Play Protect may warn you, because it doesn't know this one.
2. Open a plan and start it. The app asks for each permission when it needs it,
   and says what for.

If Android doesn't let you turn a permission on, open the App info screen of this
app, tap the three dots there and choose **Allow restricted settings**. With
Android's Advanced Protection turned on, Android 17 doesn't let apps like this one
tap at all, but **Only watch** works.

To update the app, install the new APK over the old one. Your plan stays.

## Tapping

For this, the app has to be turned on under **Accessibility**: Android has no
other way for one app to tap in another. It asks for nothing more there. It hears
which app opens a window, but can't read what's in it. Android's warning about
"full control" is the same for every app in that list.

- It never touches "Draw for Free!", "Use now", anything for XP or Cat Food, nor the
  "Yes" that would use up everything in the Cat Storage. Only plain 10 by 10 touches the
  storage at all, and 1 by 1 never touches "Try 10 times!" either.
- It only taps on a screen that it knows and that holds still, while the game is
  in front. If you open the notifications, it waits. If you go to another app, the
  run ends.
- Keep your hands off the game while it taps. **Stop** works at any time.

## When it stops

It leaves the game as it is and says why when:

- the prize isn't the planned one, or was closed before it could be read
- the ticket count doesn't fit the draws it saw
- the plan needs a banner that isn't on screen, or a ticket you don't have
- the Cat Storage is full, so the game can't draw. In plain 10 by 10 only if it still
  is after the app has emptied it
- the game doesn't react, or shows something it doesn't know
- it couldn't see the game for so long that it can't tell what happened
- you press **Stop** in the bar, in the notification or in the app

If a run ends in the middle of a draw, the next one begins with a question: did
that draw give what it should? The app also remembers how many tickets there
should be. If there are fewer, it stops before it spends another one.

After ten draws at once, the prizes wait in the game until someone closes them. If a
run ends in between, leave them there: the next one goes on with them. If you close
some yourself, the app asks you what they were.

## Known problem

**NP close to the limit of 9,999.** The game then disables the button for NP, so the
app can't exchange any units. After a while it stops. Spend some NP, or exchange the
units for XP yourself, and start again: the app goes on where it stopped.

## Names it asks about

It has no picture yet of some prizes on the Catfruit banner: 50K XP, 200K XP,
500K XP, Epic Catfruit, and the other Catfruits and their seeds. When the plan
expects one of them, the app shows you the name it sees and asks. After a **Yes**
it knows it.

## What it sees and keeps

While a run goes on, the app sees the whole screen. It looks at each picture and
forgets it. Nothing leaves the phone: it has no internet permission.

It keeps only one picture, and only if it stopped by itself: `last-stop.png` in
`Android/data/io.github.xirba13.planclicker/files/` shows the game at that moment,
until the next run. When you press **Stop** or go to another app, it keeps none.

## Tested so far

- tapping in the game itself, with Normal+, Catseye, Lucky Ticket and Lucky Ticket
  G: plans of 9 and 15 draws in MuMu Player (Android 15), and of 13 and 9 draws on
  a Redmi Note 8T (Android 11). It also stopped on both at a full storage, and on
  the Redmi at plans that didn't fit the game
- the same 10 by 10, with Normal+, Catseye and Lucky Ticket: plans of 138 and 114
  draws on the Redmi Note 8T, during which the app also emptied the full storage, and
  of 60 draws in MuMu Player
- 10 by 10, exchanging as it goes: a plan of 79 draws in MuMu Player, with ten at once
  on Normal+ and single draws on Catseye, Lucky Ticket and Lucky Ticket G, and one of
  12 draws that began with more than 999 tickets. Also tried on a Redmi Note 8T
- the game itself, while somebody played and the app watched: a plan of 7 draws in
  MuMu Player and one of 5 draws on a Redmi Note 8T, and 10 by 10 a plan of 11 draws
  in MuMu Player
- 130 screenshots from an emulator and three phones, also scaled to 720p, 1080p
  and 1440p screens
- a recording of five draws, on a PC and played on emulators with Android 11
  (1600x900) and Android 16 (2400x1080), and recordings of ten draws at once, with
  "Ok" and with exchanges, and of the storage being emptied, on a PC
- tapping, and watching a pretend player, with a stand-in for the game on emulators
  with Android 11 and 14 (partly also 16): with lost taps, slow reactions, wrong
  prizes, messages, other apps coming up, a full storage and Stop at bad moments
- hundreds of thousands of random games against a pretend game that loses taps,
  reacts late, stalls and gives wrong prizes, also with pretend players who are quick
  or careless

Not yet in the game itself: draws on Normal and Catfruit.

## Building it

Open the folder in Android Studio. Without it you need a JDK 17 or newer in
`JAVA_HOME` and the Android SDK in `ANDROID_HOME`:

```bash
./gradlew :app:installRelease       # on the connected phone or emulator
./gradlew :core:test :vision:test   # no phone needed
```

The release build leaves out everything the app doesn't use of its libraries, and
is only 1.6 MB. It's signed with your debug key, so it can replace a debug build,
but not the app from the releases: uninstall that one first.

Some tests need files or settings from outside the project:

| Variable | For |
| --- | --- |
| `BC_SCREENSHOTS` | The folder with the pictures named in [`screenshots.tsv`](vision/src/testFixtures/resources/screenshots.tsv). They aren't included, as they show the game. Without it those tests are skipped. |
| `BC_RECORDING` | The recording that `RecordingTest` follows. Without it that test is skipped. |
| `RANDOM_RUNS` | Which random games to play, such as `4000-20000`. Without it, each of those tests plays a few thousand. |

To read the screenshots on a phone too, and see how long that takes there:

```bash
adb push <folder> /data/local/tmp/screenshots
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w -e screenshots /data/local/tmp/screenshots \
  io.github.xirba13.planclicker.test/androidx.test.runner.AndroidJUnitRunner
```

### Without spending tickets

`standin` is a small app that looks and reacts like the game, and logs every touch
that reaches it. `standin/prepare.py` makes its pictures from the screenshots and
the recording above. It needs Python with OpenCV:

```bash
python standin/prepare.py <screenshots> <recording> standin-files
adb push standin-files/. /data/local/tmp/standin/
adb push plan.json /data/local/tmp/standin/     # the same plan as in the app
./gradlew :app:installDebug :standin:installDebug
adb logcat -s PlanClicker StandIn
```

Without the game on the phone, the app opens the stand-in instead. A file
`settings.txt` next to the plan makes it slow, forgetful or wrong; see
[`GameActivity`](standin/src/main/kotlin/io/github/xirba13/planclicker/standin/GameActivity.kt).

To only watch, the debug build can also play a recording of the game:

```bash
adb shell am start -n io.github.xirba13.planclicker/.ReplayActivity   # makes the folder
adb push replay.mp4 /sdcard/Android/data/io.github.xirba13.planclicker/files/
```

Open a plan that fits the recording, start watching, open the replay again with
the first command and touch it. Every other touch pauses it. The video has to
show the game's screen and nothing else. (Android 11 keeps `adb` out of that
folder unless it runs as root.)

## Project layout

```
core/        # plan file, banners and items, and the loop: looks in, taps out
vision/      # reads the screen: tabs, buttons, names, ticket count
app/         # Android: screen capture, taps, and the bar and cards over the game
standin/     # looks and reacts like the game, to try the app without tickets
reference/   # the pictures it looks for, cut from a screen 900 px high
DECISIONS.md # design choices, measurements, traps, and how to make a release
```

`core` knows nothing about Android, and neither does `vision`, so nearly
everything is tested on a PC.

## Credits

- Made with Claude Opus 5.6 by [Anthropic](https://www.anthropic.com).
- The small pictures in `reference/` are cut from The Battle Cats and belong to
  PONOS.
- [Smart AutoClicker](https://github.com/Nain57/Smart-AutoClicker) — the idea of
  finding every button by its picture. None of its code is used here.
- [OpenCV](https://opencv.org) — the reader began with it. The app now compares
  the pictures itself, as OpenCV would have made it 82 MB bigger, but the tests
  still check that both come to the same result.
- The app contains AndroidX, Material Components and Kotlin libraries, all under
  the Apache License 2.0.
