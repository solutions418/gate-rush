# Gate Rush

<img src="docs/icon.png" width="96" align="right" alt="App icon">

A simple crowd-runner game for Android. A cannon sits at the bottom of a lane. **Hold** to fire a steady stream of small runners up the lane and **drag** left and right to aim. Gates along the lane change your crowd as it passes through, and a zombie horde waits at the far end. Runners and zombies cancel each other out when they touch. Clear the whole horde to win the level.

- **Blue gates help.** **×N** turns every runner through it into N runners. **+N** lets out N extra runners once, the first time a runner touches it.
- **Red gates hurt.** **−N** swallows runners until N have gone in, then it breaks. **÷N** lets only one in every N runners through.
- **Some gates slide** side to side (they have little arrows), so you need to time your shots.
- **Brutes** (big, dark zombies) take three runners each. From level 8 some levels also have a **zombie base** that keeps sending out zombies until you knock it down.
- The cannon holds a set number of runners (the number on it), and fires at a fixed rate. Tapping fast doesn't fire faster.
- The horde waits until your first shot, then marches slowly toward you. If it reaches the red line, you lose. If you run out of runners before it's gone, you also lose.
- There are **36 levels**. Each one has more zombies, more gate rows, and more sliding and bad gates than the last. Your current level and the highest level you've reached are saved, and you can replay any level you've reached from the title screen.
- The faded speaker (top left) turns sound off. The faded ⓘ (top right) shows the version and links.

No ads, no shop, no currencies, no tracking, and **no permissions at all** (not even internet).

| Title | Level 7 | Level 16 (base) | Level 36 | Cleared |
|---|---|---|---|---|
| <img src="docs/title.png" width="160"> | <img src="docs/level7.png" width="160"> | <img src="docs/base.png" width="160"> | <img src="docs/level36.png" width="160"> | <img src="docs/cleared.png" width="160"> |

## Fair and skill based

Nothing is random. The game runs in fixed steps of 1/120 s, and every level is built from a fixed seed, so the same shots always give exactly the same result. The whole lane is always on screen, so you can see every gate and the whole horde before you fire.

`tools/Lab.java` (not part of the app) is a test bot that tunes and checks every level. For each level it tries 40 layouts. On each one the bot plays a shot every 1/6 s: it works out how many runners a shot at each spot would get past the gates, fires where the area around it (±20 units) does best, and holds fire when a sliding gate is about to line up better. Then it sizes the horde. It finds the biggest horde the bot can beat, and the level gets 62% of that at level 1, rising to 85% at level 36. A layout is only kept if all of these hold:

- the bot's run wins;
- at least 11 of 12 runs win when every shot is aimed up to 20 units off and fired up to 50 ms late, at random (a person's aim);
- holding the cannon still in the middle loses (from level 3);
- holding it still at *any* spot loses (from level 12), so you have to move and pick gates.

`GameTest` checks the gate rules, and replays the bot's runs (stored in `Plans.java`) to prove that every level can be won, with and without the aim noise, and that standing still loses. `ScreenshotTest` uses Robolectric to drive the real screen off-device and writes PNGs to `app/build/screenshots/`.

```
javac -d /tmp/lab app/src/main/java/io/github/solutions418/gaterush/{Gate,Level,Levels,Game}.java tools/Lab.java
java -cp /tmp/lab io.github.solutions418.gaterush.Lab 40 write
```

## Install

Download `gate-rush-1.0.0.apk` from the [latest release](https://github.com/solutions418/gate-rush/releases/latest) and open it on your phone. If asked, allow your browser or file manager to install apps. Needs Android 10 or newer.

## Build

```
./gradlew testDebugUnitTest assembleRelease
```

The release APK is signed if `~/.android-keys/gate-rush.properties` exists (with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`). If it doesn't, the APK is built unsigned.

## Licence

GNU General Public License v3.0. See [LICENSE](LICENSE).
