# Gate Rush

<img src="docs/icon.png" width="96" align="right" alt="App icon">

A simple gate-runner shooter for Android. Your squad stands near the bottom of a road and only slides left and right: **drag** anywhere on the screen to move it. The road scrolls toward you, bringing gates in pairs, one on each side. Slide into the side you want to take that gate. Your squad fires by itself at the zombies walking down the road. Survive to the end of the road and beat the boss or the big horde there to clear the level.

- **Gates** change your squad: **+N** and **×N** add soldiers, **−N** takes them away, **+% / −% FIRE RATE** speeds up or slows down your shooting, **GUN UPGRADE** gives a stronger gun (rifle, assault rifle, machine gun, minigun) and **SPREAD SHOT** makes every shot fan out into 3, then 5, bullets. Some pairs are both good or both bad, so think about which helps more right now.
- **Zombies** walk toward your squad and drift across to meet it. Any zombie that reaches your squad takes soldiers with it: as many as the shots it still needed, so hurting it first still helps. Runners are fast and weak, brutes are big and tough, and every third level ends with a **boss** that you must bring down before it reaches you. The other levels end with a big horde.
- **Obstacles**: concrete barriers, and from level 14 sliding blade rails. Soldiers who run into one are lost, and they block your bullets. A big squad is wider, so it is harder to squeeze past them.
- You lose if your squad is wiped out or the boss gets through.
- There are **36 levels**. Later levels are longer, with more gate pairs, more and tougher zombies, more obstacles and trickier gate pairs. Your current level and the highest level you've reached are saved, and you can replay any level you've reached from the title screen.
- The faded speaker (top left) turns sound off. The faded ⓘ (top right) shows the version and links.

No ads, no shop, no currencies, no upgrade screens, no tracking, and **no permissions at all** (not even internet).

| Title | Level 8 | Level 17 | Level 27 boss | Level 36 | Cleared |
|---|---|---|---|---|---|
| <img src="docs/title.png" width="140"> | <img src="docs/level8.png" width="140"> | <img src="docs/level17.png" width="140"> | <img src="docs/boss.png" width="140"> | <img src="docs/level36.png" width="140"> | <img src="docs/cleared.png" width="140"> |

## Fair and skill based

Nothing is random. The game runs in fixed steps of 1/60 s, and every level is built from a fixed seed, so the same moves always give exactly the same result. The road moves at a steady, phone-friendly pace (about 3 seconds between gate pairs), and the squad slides at a fixed top speed however fast you drag.

`tools/Lab.java` (not part of the app) is a test bot that tunes and checks every level. Every half second it drags the squad to one of eight spots across the road, searching ahead for the best way to play: picking gates, getting under the zombies and around the obstacles. Each move is also tried a little late and a little off, and only counts as well as the worst of those, so the bot doesn't rely on pixel-perfect timing. For each level it finds the toughest zombies the bot can handle in a way that holds up to sloppy play, and sets the level to a share of that (75% at level 1, rising to 95% at level 36). A layout is only kept if all of these hold:

- the bot's run wins;
- at least 11 of 12 runs win when every move is up to 25 units off and up to 0.15 s late, at random (a person's play);
- standing still anywhere on the road (checked every 20 units across) loses: ignoring the gates and the obstacles never wins.

`GameTest` checks the rules (gates, sliding speed, obstacles, bites, the boss) and replays the bot's runs (stored in `Plans.java`) to prove that every level can be won, with and without the sloppiness, and that standing still loses. `ScreenshotTest` uses Robolectric to drive the real screen off-device and writes PNGs to `app/build/screenshots/`.

```
javac -d /tmp/lab app/src/main/java/io/github/solutions418/gaterush/{Gate,Level,Levels,Game}.java tools/Lab.java
java -cp /tmp/lab io.github.solutions418.gaterush.Lab 12 write
```

## Install

Download `gate-rush-2.0.0.apk` from the [latest release](https://github.com/solutions418/gate-rush/releases/latest) and open it on your phone. If asked, allow your browser or file manager to install apps. Needs Android 10 or newer. It installs over version 1.0.0 and keeps your sound setting and the levels you had reached.

## Build

```
./gradlew testDebugUnitTest assembleRelease
```

The release APK is signed if `~/.android-keys/gate-rush.properties` exists (with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`). If it doesn't, the APK is built unsigned.

## Licence

GNU General Public License v3.0. See [LICENSE](LICENSE).
