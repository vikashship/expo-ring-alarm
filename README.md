# expo-ring-alarm

Make an Android phone ring like an incoming call, from a push, even when your Expo app is closed.

[![npm](https://img.shields.io/npm/v/expo-ring-alarm)](https://www.npmjs.com/package/expo-ring-alarm)
[![Test](https://github.com/vikashship/expo-ring-alarm/actions/workflows/test.yml/badge.svg)](https://github.com/vikashship/expo-ring-alarm/actions/workflows/test.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

<img src="https://raw.githubusercontent.com/vikashship/expo-ring-alarm/master/docs/images/demo.gif" width="240" alt="A new order rings on the full screen until it is opened." />

- Rings with the app closed, the phone locked, and in silent mode
- Shows a full screen with **Silence** and **Open**, in your colour, words and sound
- Has your own buttons, such as **Accept**, that work from the lock screen with the app closed
- Tells your server what happened, and repeats until someone acts

Made for new orders, ride requests, server incidents and other alerts that must not be missed.

## Quick start

**1. Install**

```bash
npx expo install expo-ring-alarm
```

**2. Add the plugin** to `app.json`, then **build the app again**. A reload is not enough, and Expo Go cannot run it.

```json
{ "expo": { "plugins": ["expo-ring-alarm"] } }
```

```bash
npx expo run:android
```

Already have an `android` folder, no Android Studio, or a bare React Native app? See [all ways to build and start](docs/install.md).

**3. Ring**

```js
import * as RingAlarm from 'expo-ring-alarm';
import { PermissionsAndroid } from 'react-native';

await PermissionsAndroid.request('android.permission.POST_NOTIFICATIONS'); // once
await RingAlarm.ring({ id: '42', title: 'Order #42' });
await RingAlarm.stop('42');
```

Next: [ring from your server](docs/push.md).

## Docs

- [Install, build and start](docs/install.md): every way, with commands, and when to build again
- [Push from your server](docs/push.md): Firebase, keys, and code for Node.js, Python and curl
- [Customize](docs/customize.md): look, words, buttons, sound, volume, pauses and quiet hours
- [Server events](docs/server-events.md): who heard it, who accepted, and which phones no longer work
- [Complete example](docs/complete-example.md): an orders app and its server, start to end
- [Use cases](docs/use-cases.md): short patterns to copy
- [Reference](docs/reference.md): plugin options, alert fields and functions
- [Phone setup and problems](docs/troubleshooting.md): when a phone does not ring, and Google Play rules
- [Compatibility and versions](docs/versions.md): what was tested, and how updates work

## Good to know

- **Android only.** On iOS, web and Expo Go every function is safe to call and does nothing.
- **Early version.** So far it was tested on Android 16 and 17 emulators with simulated pushes. Try it on your own phones first, and [tell us how it went](https://github.com/vikashship/expo-ring-alarm/issues/new/choose).

[Contributions](CONTRIBUTING.md) are welcome. MIT © [Vikash Sharma](https://github.com/vikashship)
