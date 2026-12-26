# Changelog

What the numbers mean: [Compatibility and versions](https://github.com/vikashship/expo-ring-alarm/blob/master/docs/versions.md).

## 0.1.0 (2026-12-26)

First version, for Android.

- Ring from a data-only FCM push, with the app open or closed, or from JS with `ring`
- Full screen on a locked phone, a banner on an unlocked one, both with Silence and Open
- Plays on the alarm volume, so silent mode does not mute it
- Several alerts at once, the highest `priority` first
- `stop` and `stopAll` from JS or from a push. A late "ring" cannot undo a newer "stop"
- `takeActions` tells what the user did, also while the app was closed
- `getStatus` and `openSettings` for the phone settings that can keep it quiet
- Config plugin for sounds, colour, words and the lowest volume

Tested with Expo SDK 58 on an Android 16 emulator with simulated pushes. Not yet tested with real pushes on real phones.
