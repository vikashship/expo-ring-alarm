# Compatibility and versions

## Tested

| expo-ring-alarm | Expo SDK | React Native | Android | How |
| :--- | :--- | :--- | :--- | :--- |
| 0.4 | 58 | 0.88 | 16 | Emulator, minified release build with simulated pushes, [automatic device test](../test/device/run.mjs) |
| 0.3 | 58 | 0.88 | 16 | Emulator, minified release build with simulated pushes, [automatic device test](../test/device/run.mjs). Debug build with real pushes |
| 0.2 | 58 | 0.88 | 16, 17 | Emulator, minified release build, simulated pushes, [automatic device test](../test/device/run.mjs) |
| 0.1 | 58 | 0.88 | 16 | Emulator, release build, simulated pushes |

Other versions may work, but nobody has checked them yet. If you try one, a [phone report](https://github.com/vikashship/expo-ring-alarm/issues/new?template=phone.yml) helps everyone.

## What a version number means

The package follows [semantic versioning](https://semver.org).

| Change | Before 1.0 | From 1.0 |
| :--- | :--- | :--- |
| Fix or small addition, nothing to change in your code | 0.1.0 → 0.1.**1** | 1.0.0 → 1.0.**1** |
| New feature | 0.1.0 → 0.**2**.0 | 1.0.0 → 1.**1**.0 |
| Something you must change | 0.1.0 → 0.**2**.0, and the changelog says what | 1.0.0 → **2**.0.0 |

`npx expo install` writes a range such as `^0.1.0` or `~0.1.0`. Both get only 0.1.x, so 0.2.0 comes only when you ask for it.

These count as the public API:

- the functions and types
- the plugin options
- the alert fields and the push message

**The push message gets extra care.** Your server talks to phones that still have an older app. A new version keeps understanding the old message, and older apps ignore fields they do not know.

## Updating

1. Read the [changelog](../CHANGELOG.md).
2. Run `npm install expo-ring-alarm@latest`.
3. [Build the app again](install.md#build-choose-one-way). It has native code, so an over-the-air update is not enough.

1.0 will come after the package has proved itself with real pushes on real phones from several brands.
