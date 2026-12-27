# Install, build and start

This package contains native Android code. After installing it, **build your app again once**. Reloading, `npx expo start` or an over-the-air update is not enough, and Expo Go cannot run it.

- [Install](#install)
- [Build: choose one way](#build-choose-one-way)
- [Every day: start without building](#every-day-start-without-building)
- [When to build again](#when-to-build-again)
- [Check that it worked](#check-that-it-worked)
- [If something goes wrong](#if-something-goes-wrong)

## Install

```bash
npx expo install expo-ring-alarm
npx expo install expo-dev-client   # recommended: your own app instead of Expo Go
```

Add the plugin to `app.json` or `app.config.js`:

```json
{ "expo": { "plugins": ["expo-ring-alarm"] } }
```

**Does your project already have an `android` folder?** Then apply the plugin first, because `run:android` does not do it when the folder exists:

```bash
npx expo prebuild --platform android
```

This creates the `android` folder again, so **your own changes in it are lost**. Commit first. In SDK 58, `--no-clean` applies the plugin to the existing folder instead.

## Build: choose one way

| You want | Way |
| :--- | :--- |
| To develop, with Android Studio installed | [A. On your computer](#a-on-your-computer) |
| To develop without Android Studio | [B. EAS development build](#b-eas-development-build) |
| To try it like a real user, or give it to testers | [C. Release build](#c-release-build) |
| To build with Android Studio or Gradle | [D. Android Studio or Gradle](#d-android-studio-or-gradle) |
| A React Native app without Expo | [E. Bare React Native](#e-bare-react-native) |

### A. On your computer

Connect a phone with USB debugging, or start an emulator.

```bash
npx expo run:android            # builds, installs, and starts the dev server
npx expo run:android --device   # asks which phone or emulator
```

### B. EAS development build

Builds in the cloud. `eas.json` needs a development profile:

```json
{
  "build": {
    "development": { "developmentClient": true, "distribution": "internal" }
  }
}
```

```bash
npm install --global eas-cli
eas login
eas build --profile development --platform android
```

Install the APK from the link on your phone, then:

```bash
npx expo start --dev-client
```

### C. Release build

Has the JavaScript inside, so it runs without your computer. Use this to test pushes with the app closed.

```bash
npx expo run:android --variant release
```

Or with EAS, as an APK for testers. Add `"preview": { "distribution": "internal" }` to `build` in `eas.json`:

```bash
eas build --profile preview --platform android
eas build:run --platform android --latest   # installs it on an emulator or a connected phone
```

### D. Android Studio or Gradle

```bash
npx expo prebuild --platform android
```

Open the `android` folder in Android Studio and press **Run**, or:

```bash
cd android
./gradlew :app:installDebug     # Windows: gradlew.bat :app:installDebug
cd ..
npx expo start --dev-client
```

### E. Bare React Native

The package needs Expo modules. Your app stays a React Native app:

```bash
npx install-expo-modules@latest
npx expo install expo-ring-alarm
npx react-native run-android
```

Without `prebuild`, the plugin does not run. Ringing works with the built-in sound, the bell and the default words, and you can set the rest with [`configure({ defaults })`](customize.md#where-to-set-things) or in each alert. Your own `sounds`, `icon` and `logo` need the plugin.

## Every day: start without building

Once the app is on the phone, changes in your JavaScript need no build. Start the dev server and open your app:

```bash
npx expo start --dev-client
```

| You want | Command |
| :--- | :--- |
| Also open the app on the connected phone | `npx expo start --dev-client --android`, or press `a` |
| The phone is in another network | `npx expo start --dev-client --tunnel` |
| Connect over USB, without Wi-Fi | `adb reverse tcp:8081 tcp:8081`, then `npx expo start --dev-client --localhost` |
| Old code keeps showing | `npx expo start --dev-client --clear` |

## When to build again

| You changed | Build again? |
| :--- | :--- |
| JavaScript or TypeScript, or an alert's fields | No, reload |
| `configure()`, volume, words from the app | No, reload |
| What your server sends | No |
| Installed or updated `expo-ring-alarm` | **Yes** |
| Plugin options, such as `sounds`, `logo`, `icon`, `color` | **Yes**, with `prebuild` first if you have an `android` folder |
| `google-services.json` or the package name | **Yes**, the same way |

For users, that means a new version in the store or a new APK. An over-the-air update (`eas update`) cannot add the package to an app that was built without it. In such an app `isSupported` is `false` and every function does nothing.

## Check that it worked

```js
import * as RingAlarm from 'expo-ring-alarm';
import { PermissionsAndroid } from 'react-native';

console.log(RingAlarm.isSupported); // true = the build contains the package

await PermissionsAndroid.request('android.permission.POST_NOTIFICATIONS');
await RingAlarm.ringAfter({ id: 'test', title: 'It works' }, 5000); // now lock the phone
```

Next: [ring from your server](push.md) or [customize](customize.md).

## If something goes wrong

| Problem | Do |
| :--- | :--- |
| `isSupported` is `false` on Android | You are in Expo Go, or in the app from before you installed the package. [Build again](#build-choose-one-way) and start with `--dev-client` |
| A new sound, logo or colour does not show | `npx expo prebuild --platform android`, then build again |
| The app cannot find the dev server | Phone and computer need the same Wi-Fi. Or use `--tunnel`, or USB as [above](#every-day-start-without-building) |
| `SDK location not found` | Install Android Studio and set `ANDROID_HOME`, see the [Expo guide](https://docs.expo.dev/get-started/set-up-your-environment/) |
| The phone does not ring | [Phone setup and problems](troubleshooting.md) |
