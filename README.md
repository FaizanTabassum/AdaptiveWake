# AdaptiveWake

**Wake during estimated light sleep, or at your latest alarm time.** The new Wear OS preview uses heart rate patterns on your watch. Wrist movement cannot trigger an alarm.

[Try the interactive watch](https://faizantabassum.github.io/AdaptiveWake/#demo)

## How it works

1. Set your latest wake time, for example **07:00**, and choose a window of 15 to 60 minutes.
2. With a 30-minute window, the watch can wake you from **06:30**. It waits for two consecutive confident light sleep estimates, 30 seconds apart.
3. If there’s no clear match or heart rate becomes unavailable, the **07:00** alarm stays scheduled. Dismissing an early alarm cancels the backup.

## Preview status

The v0.7 sleep-only build is in local testing. The public v0.4 release uses the previous alarm rules. The simulation illustrates the new design. Overnight accuracy, battery use and alarm delivery still need testing on real watches. Keep an independent backup alarm while testing.

Heart rate variability is recorded separately when supported. It does not determine the alarm time. Sleep estimates run on the watch without a phone or internet connection.

If you test it, include your watch model, Wear OS version, mode, and whether it rang with the screen off. Please leave personal sensor logs out of public issues.

Made by [Faizan Tabassum](https://github.com/FaizanTabassum). Also on Wear OS · [GalaxyReels](https://faizantabassum.github.io/galaxyreels/).
