# Decisions, measurements and traps

What the code of Battle Cats Plan Clicker doesn't say by itself. [README.md](README.md) says what the app does
and how to build and test it.

## Decisions

- **Three modes** (`Mode`). 1 by 1 checks every prize before the next draw, exchanges it right away and never touches the
  Cat Storage. 10 by 10 is about 5 times faster, but a wrong prize costs ten tickets, and it empties the storage. So
  1 by 1 is what you get without choosing, and choosing 10 by 10 asks first. The third one is in between: ten draws at
  once, but each prize is exchanged right away like in 1 by 1, so the storage never fills up and is never touched.
- **Plain 10 by 10 puts every prize away with "Ok"** and empties the storage only when the game says that it's full,
  before a single draw as well. If it's still full then, it stops. The other two stop at once.
- **An exchange that has begun is always finished**, whichever mode the next run is in. After that, each mode does what
  it always does. So 1 by 1 also exchanges what's left of ten draws at once.
- **"Only watch" in 10 by 10 goes by the ticket count.** Whoever closes ten prizes in a row can be quicker than the
  looks. So a prize that nobody could read doesn't end the run there. On the next banner screen the count tells how
  many are missing, and the app asks about them. In 1 by 1 it stops, as it always did.
- **What a mode mustn't tap is refused there** (`Mode.allows`), so no mistake elsewhere can open the storage in the two
  modes that exchange everything. The "Yes" of "Use all" would use up all upgrades. `ScreenReader` doesn't even tell where
  it is.
- **Questions about prizes that the user closed come on the banner screen.** From there it's possible to look into
  the storage before answering.
- **Stop instead of guessing.** On a wrong prize or an unknown screen the app doesn't tap any more and leaves
  the game as it is.
- **English game text only.** Buttons and names are recognised as pictures, and each language has others.
- **Base upgrades are maxed**, so the blue orbs show "Trade for Ticket".
- **A name without a picture:** the app pauses, shows it, lets the user confirm, and saves it.
- **Before a run it asks for the default system font and no blue light filter.** The game writes the names in the
  system's font, and some things are told apart by their colors.
- **It always shares the whole screen**, never a single app. That goes for "Only watch" too. See the traps below.
- **A small app of its own** and not a fork of Smart AutoClicker, whose scenarios don't know that draw 37 should
  be a certain item. None of its code was needed.
- **No log file.** The app writes to Android's log: `adb logcat -s PlanClicker`.
- **No OpenCV.** Up to version 0.3 the app was 90 MB, 82 of which were OpenCV. The reader now has the few functions
  it needs itself: `Scaled` makes the screen smaller, `Search` finds one picture in another and groups pixels, `Png`
  opens files. `LikeOpenCvTest` compares them with OpenCV. To be sure, both versions also read the screenshots in
  14 sizes and positions (1,414 readings) and every frame of the recording (1,715): the screen, every spot to tap
  and the ticket count were the same each time, and the right name's score changed by 0.0004 at most.
- **Real names in the release build** (`-dontobfuscate`), so that error messages stay readable. It costs 20 KB.

## How it's built

- `core`: the plan importer (`PlanReader`) and the loop (`PlanRunner`), a pure state machine that is given looks at
  the screen and answers with taps. `TenWatcher` is another one, for watching somebody make ten draws at once. They share how a
  prize is judged (`Judge.kt`) and the way through the storage (`Cleanup`), and to the app both are a `Follower`.
  `FakeGame` is a pretend game that loses taps, reacts late and gives wrong prizes, for random tests of all ways to
  use the loops.
- `vision`: `ScreenReader` turns a picture of the screen into what it shows: which screen, which buttons and where,
  the name of the prize, the ticket count.
- `app`: `ScreenCapture` takes the pictures, `Watcher` runs the loop, `Front` tells whether the game is in front,
  `TapService` is the accessibility service that makes the taps, and `Overlay` draws the bar, the arrow and the
  cards.
- `standin`: an app that looks like the game and reacts to real touches with the rules of `FakeGame`, for trying the
  whole app on an emulator. It can be slow, lose taps, give a wrong prize, show a message or have a full storage.

## Plan file (version 1)

The site writes it in `src/exportPlan.js`. An example is `core/src/test/resources/sample-plan.json`.

`start` = seed, last item and tickets. `draws` = in order: `pos`, `banner`, `item`, `seed` (the seed
right after that draw) and `target` on wanted items. `link` reopens the site. To hand progress back
after a stop, replace `s`, `last` and `t` in the link's `#...` part with the last finished draw's seed
and item, and the tickets left (normal.lucky.luckyG): `Plan.linkAfter`.

Banner ids: `n` Normal, `np` Normal+, `cf` Catfruit, `ce` Catseye, `lt` Lucky, `ltg` Lucky G.
Item ids and each banner's pool: `src/engine/banners.js` in the site, copied to `Catalogue.kt`. A test
compares them with `site-catalogue.json`.

## Measured facts

"Game units" = screen scaled to 900 px high. The game scales by height only; side margins and notches
shift things horizontally, so x must always come from detection.

- Buttons and names matched at 0.95 to 1.00 across devices. Use 0.85 as the threshold for buttons.
- Matching ignores brightness: a greyed "Try once!" (0 tickets) scores 0.88 and an "Ok" behind a dialog
  0.99, so brightness is checked too.
- A button is searched at a quarter of the size first, where there is 16 times less to compare. The right
  place scored 0.63 or more there and was the best one every time, on all screenshots in 8 sizes and positions.
  The three best places above 0.4 are then compared at half size, and the best of those at full size.
- Time to read one picture on an Android 11 emulator, with OpenCV and without: banner screen 37-48 and 30-33 ms,
  prize 16-21 and 22-24 ms, anything else 4-30 and 6-17 ms. A debug build takes about 1.6 times as long.
  In the game the app looks every 150 ms, and at most 162 ms passed on a Redmi Note 8T, 153 in MuMu Player.
- Selected banner: solid yellow (255,240,0) or magenta (255,0,255) ring at y 83-88 above its tab. The
  title bar can't tell Normal+ from Catseye.
- A screen wipe can show "Try once!" before the rest: require the ring and "Storage" as well.
- "Try once!" moves right when the 10-draw button is absent (1 or 0 tickets).
- "Lucky Capsules" may show a video badge and a red "Draw for Free!" button. A tab can vanish at
  0 tickets. Find the tabs again before every draw.
- During a roll the title bar is the only thing left that the reader knows.
- Ticket count: yellow digits 41 px apart in a black pill at the bottom. The last digit's place is
  measured from the end of the pill, on rows above and below the digits (`PILL_ROWS`). The game shows 999
  for any more, too: with 1,004 tickets it said 999, and 994 after ten draws.
- Trading base upgrades gives Rare Tickets, one for every five. It never changes the counts above.
- With the Cat Storage full, "Try once!" brings up "Unable to draw a Cat Capsule as there is no more space in the Cat
  Storage." The screen goes dark at once, the text follows 0.1 s later, and no ticket is used. The app looks for the
  words "no more space": they score 0.989 or more on all devices, and 0.42 at most on any other screenshot. The
  message's "Ok" is 307 units right of the middle, at y 594. In the game, in MuMu Player and on a Redmi Note 8T, the
  app saw it 0.6 s after its tap and stopped 0.3 s later.
- "Try 10 times!" says "Try 3 times!" with 3 tickets, and that text scores up to 0.74 as "10 times". So the button only
  counts if the ticket count says 10 or more, too.
- Every prize comes up behind a white screen: after a roll 4.8 s after the tap, and in a pull of ten also after each
  "Ok". By itself it would take about 3.6 s to fade, and a tap anywhere ends it. In a recording every one of them was
  ended like that, after 0.3 to 0.73 s. Nobody has tried sooner. So the app taps as soon as two looks have shown that the
  last prize is gone. That also makes sure that the next one, even if it's equal, is a new one. In the game, on a Redmi
  Note 8T, that first tap ended the white screen.
- Ten draws at once: "Ok" looks different for two frames when it's pressed, the prize stays for 0.13 s more, and one frame
  later the screen is white. While a prize goes away it can flicker: gone for one frame, and back for one. The banner
  screen is back 0.7 s after the last. In the game, on a Redmi Note 8T, every pull of ten took the app 17.0 s. Without
  those taps it would be 45 s.
- An exchange in a pull of ten ends in the same way: "Yes" is there for 0.13 s after it's pressed, "Traded" for 0.17 s,
  and after one to three frames of an empty scene the next prize's screen is white. So the same tap ends it. After the
  tenth prize, the banner screen is back in 0.7 s, too. The game's title is dark behind every question and between two of
  them, on every frame of three recordings. As soon as it's lit without a prize, the last one is gone. In the game, in MuMu
  Player, the app needed 3.0 s for a cat and 3.8 s for a base upgrade, and 39.6 s on average for ten draws (six times, 37.7 to
  42.2 s). The first tap ended every white screen, and only "Traded" needed a second one each time.
- "Ok" is always 482 units right of the middle, at y 758 (854 readings: 480 to 484, and 757.5 to 758.3). So the reader
  can find the name while "Ok" is pressed, too. A quick player's finger is there as soon as the prize is.
- After "Ok" on a cat or an upgrade that was drawn alone, "Sent to Cat Storage" comes up, with its own "Ok" at the same
  place as the one of the full storage. After ten draws at once it doesn't. When it's closed, the prize behind it can
  be seen again for 0.13 s.
- "Try 10 times!" needs 10 empty spaces, also if everything is exchanged afterwards. With 122 of 128 in use it brought up
  the message about the full storage.
- Emptying the storage: Storage > (steel doors, 1.5 s) > Use all > Trade for Ticket > Yes > tap anywhere > Exchange all
  for NP/XP > Exchange for NP > Yes > back. The banner is the one from before. The app needs 12 s on an emulator. When
  there is nothing left to exchange, both buttons are grey.
- Near the limit of 9,999 NP, "Exchange for NP" is disabled. The app doesn't know that screen: it waits and stops. That
  stays like this, and the README says what to do.
- In the storage every question has a "Yes" or "NP" somewhere else, so the app goes by a word of the text: "activated",
  "receive", "Everything", and "units" with "NP". All score 0.966 or more on all devices, and 0.56 at most on others.
- Names: right 0.984 or more, closest wrong one at least 0.073 behind (Catamin [B]/[C]). Compare against
  the banner's whole pool, require 0.95 and a clear gap to the runner-up.
- Names are cut by a rule, not by eye, and some lose their first letters: the picture for Axe Cat says
  "e Cat". Letters that touch count as one, and anything wider than 45 px is dropped. The reader cuts
  the same way, so they match. Make new ones with `ScreenReader.namePicture()`, never by hand.
- Names to know: Accounting is "Bounty Up"; Lucky G shows "XP 100000" and "XP 500000", other banners
  "100000 XP". `100k-xp-beta` is Lucky G's 100K XP.
- In MuMu Player and on a Redmi Note 8T every button reacted to the app's first tap, within 0.25 to 0.7 s. Only
  the "Traded" message takes no taps while it comes up: one after 0.3 s did nothing, one after 1.3 s closed it.
- Timing: result readable about 5.5 s after tapping "Try once!", with one tap as the white flash fades.
  Whole cycle about 7 s for an item and 10-11 s for a cat or orb. Between draws, a quick player leaves
  the banner screen up for only 0.6 s, and a prize for 1.1 s. The app needs 8 s for an item, 10 s for a cat and
  11 s for a base upgrade, with a change of banner included.

## No reference image yet

50K XP, 200K XP, the five Catfruit Seeds, the five Catfruits, Epic Catfruit and Catfruit's 500K XP, so only
prizes of the Catfruit banner. The app asks about them. Epic Catfruit, and the Normal and Catfruit tabs, are
only known from internet images.

## Loop per draw

1. Wait for the banner screen (ring + Storage), the same in 2 looks in a row.
2. Compare the ticket count with the last one, less the draws since. Fewer: something was drawn that
   wasn't seen, so stop.
3. Wrong banner: tap its tab and return to 1. Tab missing: stop.
4. Tap "Try once!" once.
5. Poll. After 5 s without a result, tap an empty spot away from every button; repeat slowly.
   Still on the banner screen with the same count: the tap was lost, retry. Count changed but no result
   seen: stop. The storage is full: stop, and nothing was drawn.
6. Read the name in 2 looks. Different from the plan: stop.
7. Save progress, then finish by item kind:
   - cat or Li'l cat: Exchange for NP/XP > Exchange for NP > Yes
   - base upgrade: Trade for Ticket > Yes > tap anywhere on the "Traded" message
   - anything else: Ok
8. Back on the banner screen: the count must be exactly one lower, unless it was 999. Otherwise stop.

Never tap: Try 10 times, Draw for Free, Use now, Exchange for XP, Change to XP, Cat Food, Storage, back,
No, X, the side arrows.

Both kinds of 10 by 10 differ in this:

- 4: with ten draws in a row on this banner and 10 tickets or more, tap "Try 10 times!" instead. If that button isn't
  there for 1.5 s, "Try once!" will do.
- 7: tap the white screen away after each prize, and return to 6 for the next of the ten.
- 8: after ten draws the count must be exactly ten lower.

And only plain 10 by 10 in this:

- 5: the storage is full: empty it, once per draw, and return to 1.
- 7: always "Ok", and "Ok" again on "Sent to Cat Storage".

## Between two runs

A run can end in the middle of a draw. Starting again would then make that draw twice and waste a ticket, as
the seed has moved on. Two things prevent it:

- `PlanStore.trouble` remembers that the last draw may have been made. The next start asks what it gave. After
  a wrong prize the plan can't go on at all.
- `PlanStore.tickets` remembers how many tickets there should be. If the banner screen shows fewer, the run
  ends before the first tap, whatever the user has answered.

After ten draws at once, `PlanStore.unchecked` remembers how many prizes weren't checked. They wait in the game, so the
next run can go on with them without a question. If the banner screen is there instead, the ticket count tells whether
the ten draws were made at all, and if so, the user has to tell what they gave. A run that was only watching can't know how
many draws were made at once. If there were fewer than it thought, the count tells that, too. After 999 it doesn't, so
then the app asks about all of them.

A run can also end in the middle of an exchange. The question on screen doesn't say which prize it's about. It's nearly
always the last one that was checked. But the user can also have closed some and begun to exchange another one, whose name
nobody has read then. So the next run finishes the exchange and keeps every place in the plan where such a prize can be.
The prizes that follow leave only the right one, and it asks about those that it didn't see.

## Traps, and what guards against them

- **"Ok" sits where a roll button appears next**: "Try 10 times!", or "Try once!" for the last ticket. A
  second tap on "Ok" that the game takes in late would roll. So the loop taps "Ok" where the next
  screen has its gap between both buttons, and taps only once when it can't tell where that is.
- **One odd look**: a single blurred frame of the recording read as another screen. Good news needs 2
  looks, bad news 3 looks and 1.5 s.
- **Which of the ten prizes is it?** Nothing on screen tells. Two equal ones in a row look like one whose "Ok" got
  lost, and between two runs the user may have closed some. So the loop keeps every place in the plan that fits
  (`PlanRunner.places`). The prizes that follow, and how many there are, leave only the right one. In between it
  counts only what's certain. And with exactly ten taps on "Ok", each of them was for the next prize. So at the end the
  names that were there at each tap have to be the plan's, one by one.
- **999 tickets can be more.** Up to version 0.8 both loops took that number literally. Ten draws after 1,004 tickets, the
  app expected 989 and stopped at 994. And if a run had ended in the middle of those ten and the user had closed the prizes,
  it believed that only five draws had been made, and made ten more at the wrong place. So after 999, a lower number only
  tells how many draws were made at least, and more than one at once are ten (`beganFull`, `FullRoll`). When it's still 999,
  it doesn't even tell whether there was a draw.
- **In the storage the middle of the screen isn't empty.** Things float there and open when touched, so a late tap to
  close "Traded" could hit one. There the app taps on the bar at the bottom, beside the arrow back.
- **A quick player** can roll again between two looks, so watching has its own timing
  (`Timing.WATCHING`), and every prize is checked, also one whose roll wasn't seen. A stall can hide a
  whole draw: only a ticket count from before can clear that up.
- **What a recording shows isn't always the game's own doing.** The pauses between ten prizes looked as if the game made
  them shorter and shorter, but it was the player who tapped sooner every time. Version 0.7 was first tested like that,
  and in the game it waited 3.6 s for every prize.
- **A quick player with ten prizes** can close one between two looks, or two equal ones can look like one. `TenWatcher`
  keeps all explanations that fit what it saw (`Guess`), the ones with the fewest missing prizes first. It doesn't take
  more than one look at a prize to see that somebody is that quick, and from then on it doesn't call a prize wrong that
  could also be a later one. The ticket count then leaves one explanation, or shows that none fits.
- **A tab that can't be seen hasn't always vanished.** The last ticket takes its banner away. But the reader also doesn't
  find a tab for two frames while a finger is on it, and in the first look after an answer the card with the question
  can still cover it. Both made the app ask about draws that nobody had made. So a tab only counts as gone after 1.5 s,
  and after an answer both loops start looking afresh.
- **A question tells that a prize is there**, even if nobody saw it. Someone who exchanges prizes quickly, or a phone that
  didn't look for a while, can leave `TenWatcher` with nothing but the question. So it counts that prize as one that it
  couldn't read, and it knows whether it was a cat or an upgrade. Only "Traded" also comes up in the storage.
- **The storage's doors look like the beginning of a roll**: there is nothing but the title. So `TenWatcher` forgets a
  roll that ended in the storage, and doesn't expect one on the way out.
- **Smart AutoClicker's detector** stops taking in new pictures 10 minutes after it starts inside any
  other app. Its matching would go on, and tap, using an old picture. This app has its own.
- **The overlay is in the pictures too**, so its windows stay off everything the reader looks at. To be sure, the bar
  and the arrow at every button it can point at were drawn onto all screenshots (604 pictures): none was read
  differently.
- **A tap by the app ends any touch that is under way**, also the user's. A press on Stop could get lost that
  way, so Stop reacts as soon as the finger is down. Measured on Android 11 and 14 with the app tapping all
  the time: Stop felt 80 of 80 presses, and 15 of them were cut off before the finger was up again. Test this
  with `adb emu event mouse`, which is like a finger. `adb shell input tap` counts as the same device as the
  app's taps, and Android drops one of the two.
- **Which app is in front**: Android tells the service whose window opened last, but that can be a small one,
  such as another app's bar. So `Front` also needs the pictures: it doesn't tap until they have shown the game
  for 2 s after such a window, and ends the run if they don't show it for 2 s. Pictures from before the window
  don't count, as the screen capture can get stuck. While Android's own notifications are open, it only waits:
  a tap to skip the animation would land right on the quick settings.
- **After a forced stop** Android keeps an accessibility service off, and sometimes shows its switch as on.
  Turning it off and on again helps, and the app says so.
- **On Android 14 and newer** the user can share a single app. The app asks for the whole screen instead
  (`createConfigForDefaultDisplay`), because with a single app Android leaves everything else out of the
  pictures: notifications, messages of other apps, a call. The app would see the game as if nothing covered it,
  and tap on what does. For watching only it would be harmless.
- **The capture mustn't change its size when the screen turns.** On Android 16 the picture then sometimes
  stayed fitted to the old shape, small and cut off in a corner, and the game wasn't recognised any more. So
  `ScreenCapture` always has the size of the phone on its side, like the game.
- **A screen that stands still sends no pictures**, and that's fine. Starting the capture afresh to get one
  makes the app blind for up to 3 s on a slow phone.
- **An emulator's display can get stuck** and drop nearly every frame. `ReplayActivity` logs how many
  were dropped: if it's many, restart the emulator before looking for a bug. A new Android 16 emulator needs
  4.5 GB of memory and a few minutes to settle down: before that, apps "aren't responding".

## Making a release

Android installs an update only if it's signed with the same key as the app that's already there. That key isn't in
this repository. Without it, or without its password, nobody can update the app any more, so keep a copy of both.

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Run the tests, and then `./gradlew :app:assembleRelease`.
3. Sign the result again with the real key. This replaces the debug key's signature and asks for the password:

   ```bash
   apksigner sign --ks plan-clicker.jks --out battle-cats-plan-clicker-<version>.apk \
     app/build/outputs/apk/release/app-release.apk
   ```

4. Attach that file to a new release on GitHub, with the version as its tag.

The key was made once, with:

```bash
keytool -genkeypair -keystore plan-clicker.jks -alias plan-clicker -keyalg RSA -keysize 4096 \
  -validity 10000 -dname "CN=Battle Cats Plan Clicker"
```

## What's left

- Draws on Normal and Catfruit in the game. Nobody has tried those yet.
- What "Use all" asks when there are no upgrades in the storage. If "Trade for Ticket" is missing there, the app taps
  "No" and goes on.
- Pictures of the names above.
- A question with a third answer, "Not made". With 999 tickets before and after, nothing tells whether the last ten draws
  were made, if all their prizes were closed between two runs. Tapping, the app then asks if they gave what's in the plan.
  When it only watches, it takes them for not made.
