<img src="common/src/main/resources/mercurizer-icon.png" width="128">

# Mercurizer

A Sodium addon for Fabric that gets more FPS out of integrated graphics, older laptops and phones. It measures your hardware, finds out what is slowing the game down, and takes work off that part.

[Download on Modrinth](https://modrinth.com/mod/mercurizer) · [How much it helps](#how-much-it-helps) · [Features](#features) · [Testing](#testing)

## Installation

1. Install [Fabric](https://fabricmc.net/use/) and [Sodium](https://modrinth.com/mod/sodium). The exact Sodium version you need is at the end of the Mercurizer file name.
2. Put Mercurizer in your `mods` folder.
3. Start the game. A short benchmark runs on the first launches, after that everything is set.

Every branch is one Minecraft version. They have nearly the same features, the main difference is that Fewer visibility checks needs 26.1.2 or newer. Vulkan works from 26.2 on.

## How much it helps

Typical FPS in the same world and on the same route:

| Device | | Sodium only | Sodium + Mercurizer | Sodium + Mercurizer + upscaling |
| --- | --- | --- | --- | --- |
| Samsung S20+ (Mali-G77) | Standing | 159 | 173 (+9%) | 195 (+23%) |
| | Flying | 115 | 156 (+36%) | 178 (+55%) |
| Laptop, Intel UHD 630 | Standing | 85 | 90 (+5%) | 94 (+10%) |
| | Flying | 66 | 72 (+9%) | 77 (+17%) |
| Laptop, GTX 1650 | Standing | 290 | 288 (same) | no clear gain |
| | Flying | 220 | 220 (same) | no clear gain |

- **Sodium + Mercurizer:** all features that are on by default, with the world at full resolution.
- **Upscaling:** the same, but render scale also draws the world at 66% resolution and scales it back up. By default this is on Auto, so it only happens when your FPS are too low.

Every gain is compared with Sodium only. Tested with Mercurizer 1.0.5, the phone on Minecraft 1.21.11, the laptop on 26.2 with OpenGL on the UHD 630 and Vulkan on the GTX 1650. Differences of 2 or 3% are measurement noise.

On the GTX 1650 the CPU was the limit, and drawing less doesn't help then. The same goes for fast desktop cards like the RTX 5070.

What the features bring one by one while flying, measured earlier with older test builds:

| Feature | Mali-G77 | UHD 630 | GTX 1650 |
| --- | --- | --- | --- |
| Distance meshing | about 26% | 0 to 18%, depending on the scene | none |
| Render scale at 66% | 10 to 15% | 12 to 14% | not listed |
| Simpler distant leaves | 19% | 7% | none |

These come from separate tests, so they don't add up exactly.

## Features

**Render scale** (Auto) draws the world at 80, 72 or 66% resolution when the GPU can't keep up, and sharpens it back up. The hand, HUD and menus stay at full resolution. After each step it checks whether FPS really went up, and goes back if not. Phones and integrated graphics aim for the full refresh rate or your FPS limit, dedicated cards only get help below 60 FPS. Where it is cheap enough, the last few frames are combined for smoother edges.

**Distance meshing** (on if the benchmark expects a gain) merges identical block faces of chunks that were built far away into bigger ones. In those chunks, our tests saved about 37% of the triangles on a Samsung S20+, 25% on an Intel UHD 630 and 10% on a GTX 1650.

**Simpler distant leaves** (on) leaves out the sides between two leaf blocks from 4 chunks away.

**Chunk upload tuning** (on) limits how much of each frame goes into uploading chunks, based on the benchmark, and slows it down for two seconds after a stutter. Its effect alone was too small to measure so far.

**Chunk threads and animations** (on) keep CPU time free for the game. Half of your CPU threads build chunks, fewer on phones. Water, lava and fire pause on slow frames, unless you have a fast CPU.

**Fewer visibility checks** (on, 26.1.2 and newer) leaves out most of the repeated checks Sodium does while you move to find out which chunks are visible. This can make flying smoother on slower CPUs.

**Safe staging path** (off) uploads chunks in a slower way. Only turn it on if the game crashes with a very old GPU.

**Fewer distant mobs** (off) stops drawing the furthest mobs in a big crowd while the CPU keeps you below your FPS goal. Players, bosses and mobs that are named, leashed, glowing or ridden always stay visible.

**Help with finding problems:** a tip that shows whether the CPU or GPU limits you, a guess at what caused a stutter in F3, a warning when the game runs on the wrong graphics card, and **Save report**, which writes your hardware, settings and mods to a text file.

**Compare with Sodium** switches between Mercurizer and Sodium alone for one to three minutes while you stand still, then shows the FPS of both in chat. VSync, render scale and Fewer distant mobs are off meanwhile.

**What costs the most here?** lowers one graphics setting after the other and shows which ones would gain FPS where you are. It takes two to four minutes and puts your settings back. You can then use the faster ones, and undo that later.

**Fix memory stutters** appears in the menu when memory cleanup keeps causing stutters or Minecraft's memory is nearly full, and your PC has room for a fix. It copies the Java arguments for your launcher. It isn't shown on phones.

Distance meshing and render scale are off while a shader pack is in use. Render scale also stays off with Better Resolution.

## Reporting a bug

Open the Mercurizer menu from the title screen or pause menu and press **Save report**. Attach that file and, if the game crashed, the crash log.

## Testing

Results from other devices help a lot. The jar in [`test-jar/`](test-jar/) flies a fixed route and compares Mercurizer with Sodium alone. It takes about 20 minutes, longer on phones and slow PCs.

1. Install it with the Sodium version from its file name, ideally without other mods. Plug in the charger and close other programs.
2. On the title screen, open **Mercurizer Settings** and press **Run Mercurizer test**.
3. Don't touch the game until chat says the test is finished.
4. Send these from your Minecraft folder to Zellior on Discord: the `mercurizer-test-...txt` report and the screenshots folder next to it, zipped.

To stop early, open the pause menu and go to **Mercurizer Settings**, **Stop Mercurizer test**. Your settings are restored.

When you read a report, look at `NOISE` first: differences smaller than that mean nothing. `UNSURE` marks results that moved too much to trust.

## Building

Requires JDK 25. Run `.\gradlew.bat build` on Windows or `./gradlew build` on Linux and macOS. The jars end up in `build/mods/`.

## Credits

- Mercurizer authors: Zellior and pxdritz ([Edonme](https://edonme.dev/))
- Mercurizer is an addon for [Sodium](https://github.com/CaffeineMC/sodium) by CaffeineMC. A few files are based on Sodium and stay under Sodium's license, see [LICENSE-SODIUM.md](LICENSE-SODIUM.md).

## License

Copyright © 2026 Zellior. All Rights Reserved.

You may not modify, redistribute, or resell this mod or its source code. See [LICENSE.md](LICENSE.md) for the full terms, including the modpack exception.
