# Contributing

Thank you for helping. You do not need to write code: a report from a real phone is worth a lot here.

- **Something is wrong, or it works on your phone:** [open an issue](https://github.com/vikashship/expo-ring-alarm/issues/new/choose)
- **A small fix:** send a pull request
- **A new feature or a changed API:** open an issue first, so no work is wasted
- **A security problem:** see [SECURITY.md](SECURITY.md), not a public issue

## Set up

You need Node.js 22 or newer, and Android Studio with an emulator or a phone.

```bash
git clone https://github.com/vikashship/expo-ring-alarm.git
cd expo-ring-alarm
npm install
npm test

cd example
npm install
npx expo run:android
```

The example uses a **copy** of the package. After changing the package, run `npm install` in `example` again, then build.

## Where things are

| Path | What |
| :--- | :--- |
| `src/index.ts` | The functions and types |
| `app.plugin.js` | Plugin options |
| `android/.../RingReceivers.kt` | Receives pushes and button taps |
| `android/.../RingEngine.kt` | Decides what rings, and when it stops |
| `android/.../RingService.kt` | Plays the sound |
| `android/.../RingActivity.kt` | The full screen |
| `android/.../RingServer.kt` | Tells the app's server what happens |
| `android/.../RingClock.kt` | Corrects the times in a push when the phone's clock is wrong |
| `android/.../RingStatus.kt` | The phone's settings |
| `test/device/run.mjs` | Tests everything on an emulator |
| `docs/`, `example/` | Docs, and the app to try things in |

## Device test

It needs Android Studio's SDK and Java. Start an emulator without a screen lock, then:

```bash
cd example && npm install
export ANDROID_HOME=~/Library/Android/sdk   # where your SDK is
export RING_ALARM_TEST=1 EXPO_PUBLIC_TEST_SERVER=http://localhost:8099
npx expo prebuild --clean --platform android
cd android && ./gradlew :app:assembleRelease -Pandroid.enableMinifyInReleaseBuilds=true
adb install -r app/build/outputs/apk/release/app-release.apk
node ../../test/device/run.mjs emulator-5554
```

It sends pushes like Google Play services does, presses the buttons, and looks at the sound, the screen and what the server gets. Add a pattern to run only the tests whose names match. Use an emulator: it changes volume, screen lock and settings.

## Before you send a pull request

1. `npm test` passes.
2. For native changes, the [device test](#device-test) passes.
3. A changed option, field or function is also changed in `docs/reference.md`.
4. Add a line to `CHANGELOG.md` under `## Unreleased`, unless users will not notice the change.

Keep the package small: no new dependency without a strong reason. An app that is already in use must keep understanding the pushes it gets today.

Everyone is expected to follow the [code of conduct](CODE_OF_CONDUCT.md). Your contribution is published under the [MIT license](LICENSE).

Maintainers: see [RELEASING.md](RELEASING.md).
