<img src="common/src/main/resources/mercurizer-icon.png" width="128">

# Mercurizer

Mercurizer is a Sodium addon for Fabric that makes Minecraft run smoother on low-end PCs, laptops, integrated graphics and phones. It works with Sodium and does not replace it.

## What it does

- **Benchmark on first start.** Measures your CPU's chunk building speed and your GPU's upload speed and delay, then sets the values below from that, so you don't have to tune anything by hand. You can re-run it or override any value in the config.
- **Chunk upload tuning.** Sets how much of each frame may be spent uploading chunks, with a minimum per frame, instead of Sodium's fixed defaults. Lowers it while frame times are worse than usual, halves it for two seconds after a sudden spike, uses a smaller share with VSync on, and adjusts itself after 30 seconds of play. Meant for smoother frame times while chunks load, its effect alone was too small to measure on the devices tested so far.
- **Chunk builder threads.** Uses half of your CPU threads for building chunk meshes (fewer on phones and on the safe staging path), so the game itself keeps CPU time while chunks load.
- **Texture animation.** Animated textures like water, lava and fire pause on frames slower than a limit, meant to save CPU time on slow frames. The benchmark sets the limit from your CPU speed: 16 ms on slow CPUs, 22 ms on medium ones, none on fast ones. On the safe staging path it is 33 ms (below 30 FPS). You can set your own limit in the config. No test so far has shown a measurable gain from it.
- **Distance meshing.** Merges identical block faces of far terrain into bigger ones. Close chunks stay untouched. Measured: 23 to 31% fewer triangles, which also means less chunk geometry in GPU memory, and more FPS on weak GPUs: about 18% while flying on an Intel UHD 630 on the charger (on battery the gain was gone), about 26% on a Mali-G77 phone. Fast GPUs like a GTX 1650 or RTX 5070 gained nothing, so it only turns on where it helps, and it is off while a shader pack is in use.
- **Safe staging path.** A slower but safer upload path for old Intel GPUs and AMD drivers that crash with the fast one, turned on automatically where needed. Its point is no crashes, not more FPS.
- **Integrated GPU warning.** Tells you when Minecraft runs on the integrated GPU of a PC that has a dedicated one, and how to switch.
- **Bottleneck tip.** Checks whether the CPU or the GPU limits your FPS and suggests which setting to lower.
- **Stutter analysis.** Detects stutters and guesses the cause (garbage collection, memory, chunks, light, server), shown in F3.

## Results

Sodium alone → Sodium with Mercurizer on a new world with the seed `mercurizer`. On each device both sides ran with the same settings, but the devices differ: the phone ran at render distance 8, the PCs at 16, each at its own resolution, so the rows can't be compared with each other. Triangles are everything drawn in view, close chunks included.

The numbers differ with the terrain: flat ground, sand and water merge well, mountains, caves and forests less. Other worlds, spots and render distances give other results.

| Device | GPU | Resolution, render distance | FPS standing | FPS flying | 1% low flying | Triangles |
| --- | --- | --- | --- | --- | --- | --- |
| Samsung S20+ | Mali-G77 | 2400x1080, 8 | 57 → 62 (+10%) | 76 → 98 (+30%) | 14 → 23 (+58%) | 293,100 → 241,992 (-17%) |
| Desktop | RTX 5070 | 2560x1440, 16 | 890 → 883 (-1%) | 798 → 803 (+1%) | 310 → 320 (+3%) | 827,412 → 726,528 (-12%) |
| Laptop | Intel UHD 630 | 1920x1080, 16 | 137 → 146 (+6%) | 105 → 111 (+5%) | 33 → 37 (+11%) | 1,019,176 → 892,840 (-12%) |
| Desktop | GTX 1650 | – | – | no clear gain | – | – |

On the S20+ there were also about 4 spikes per run instead of 31. The UHD 630 laptop was on the charger. For the GTX 1650 only the result was kept, not the full numbers. On fast GPUs single runs differ by up to 14%, so small differences there are noise.

Memory: fewer triangles means less chunk geometry in GPU memory. How many MB of RAM or VRAM that saves has not been measured yet.

Every supported Minecraft version has the same features, on OpenGL and, from 26.2 on, on Vulkan.

## Credits

- Mercurizer authors: Zellior and pxdritz ([Edonme](https://edonme.dev/))
- Mercurizer is an addon for [Sodium](https://github.com/CaffeineMC/sodium) by CaffeineMC. A few files are based on Sodium and stay under Sodium's license, see [LICENSE-SODIUM.md](LICENSE-SODIUM.md).

## Building

Requires JDK 21.

```powershell
.\gradlew.bat build
```

On Linux and macOS use `./gradlew build`. Jars are written to `build/mods/`.

## Testing

The test jar in [`test-jar/`](test-jar/) contains an in-game test that compares Mercurizer with Sodium alone and checks each feature on its own. Release builds leave it out.

If you run it, please DM the results to Zellior on Discord, every device helps.

### Running the test

1. Install the jar from `test-jar/` with the Sodium version listed in `fabric.mod.json`, ideally no other mods.
2. Laptops: plug in the charger and close other programs.
3. Title screen: **Mercurizer Settings**, then **Run Mercurizer test**.
4. Don't touch the game. It creates its own world and flies a fixed route, about 30 minutes.
5. When chat says the test finished, the report is in the Minecraft folder, next to `mods`.

To stop it: pause menu, **Mercurizer Settings**, **Config**, **More features...**, **Stop Mercurizer test**. It writes what it measured so far and restores your settings.

Environment variables for test runs: `MERCURIZER_COMPARE_AUTOSTART` starts the test from the title screen. `MERCURIZER_COMPARE_QUICK` makes rounds four times shorter and skips repeats and cooling pauses, enough to see that everything works but too rough for numbers.

### What it does

- Two warm-up rounds load the route and the jump target and don't count.
- Each other round is either full Mercurizer or full Mercurizer with one thing changed. Full rounds sit between the changed ones, so every change is compared with the rounds right next to it.
- Changes: Sodium alone, meshing on or off, Sodium's upload limits, upload held at the measured value, Sodium's chunk threads, more chunk threads, all textures animated, Sodium's sorting, the safe staging path, and with meshing on far merging, merging distance, merging while chunks load and every section merged. Only changes that do something on that device and Minecraft version are run.
- A round stands still 10 seconds, takes a screenshot, flies 20 seconds, hovers 10 seconds, then jumps 800 blocks and measures how fast the view fills.

The test protects its own numbers:

- If the world doesn't load in time during the warm-up, it starts over at a lower render distance (16, 12, 8). Phones start at 8.
- Before each round it checks the CPU. If the CPU is more than 30% slower than at the start, the game caps at 30 FPS and waits, at most 3 minutes at a time and 10 minutes in total.
- If the full rounds around a change differ by more than 10% while flying, that change runs again at the end (up to three changes). The report keeps the steadier try.

### What to send

From the Minecraft folder:

- `mercurizer-test-<version>-<date>.txt`, the report
- the `mercurizer-test-<version>-<date> screenshots` folder, zipped
- the `mercurizer` folder, zipped

### Reading the report

- `RESULT`: FPS, 1% low, spikes, sections in view and fill times for Sodium alone and for Mercurizer.
- `DIFFERENCE`: Mercurizer against Sodium alone, each Sodium round held against the full rounds next to it.
- Compare `sections in view while flying`, `view filled` and `after a jump` first. An FPS gain only counts if both sides draw the same number of sections and fill just as fast, otherwise it comes from drawing less.
- `NOISE`: how much the full rounds moved among themselves. Differences smaller than this mean nothing.
- `FEATURE`: one line per change. `UNSURE` means the full rounds around it differ by more than 5% while flying.
- `picture differs from Sodium`: pixel difference of the screenshots, near 0% means the same image.
- `WARNING`: the device got slower during the test from heat, battery saver or another program. Rerun with nothing else open.
- On Android and Linux the report also lists the temperature sensors it can read.

Defaults only change when about three different devices agree.

## License

Copyright © 2026 Zellior. All Rights Reserved.

You may not modify, redistribute, or resell this mod or its source code. See [LICENSE.md](LICENSE.md) for the full terms, including the modpack exception.
