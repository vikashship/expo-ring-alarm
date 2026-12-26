# expo-ring-alarm

**Make an Android phone ring like an incoming call, from a push, even when your app is closed.** It keeps ringing until someone acts.

For alerts that must not be missed: new orders, ride requests, server incidents, dispatch, security.

<p align="center">
  <img src="https://raw.githubusercontent.com/vikashship/expo-ring-alarm/master/docs/images/demo.gif" width="260" alt="A new order rings on the full screen. A more urgent alert takes its place, is silenced, and the order rings again until it is opened." />
</p>
<p align="center"><a href="docs/images/demo.mp4">Watch as video</a> (no sound)</p>

- **Works with the app closed and the phone locked.** The ring is native and does not wait for JavaScript
- **Rings in silent mode**, because it plays on the alarm volume
- **Full screen** with Silence and Open, in your colour, words and sound
- **Several alerts at once:** the most urgent rings first
- **Small:** 27 kB, no Firebase dependency of its own, works beside any push library

| App open | Phone locked | More urgent |
| :---: | :---: | :---: |
| <img src="https://raw.githubusercontent.com/vikashship/expo-ring-alarm/master/docs/images/banner.png" width="220" alt="A banner with Silence and Open above the app" /> | <img src="https://raw.githubusercontent.com/vikashship/expo-ring-alarm/master/docs/images/order.png" width="220" alt="Full-screen alert for a new order" /> | <img src="https://raw.githubusercontent.com/vikashship/expo-ring-alarm/master/docs/images/critical.png" width="220" alt="Full-screen alert for a critical incident" /> |

**Android only.** On iOS, web and Expo Go every function is safe to call and does nothing. iPhones do not allow a continuous ring without special approval from Apple.

> **Status: 0.1.** Tested on an Android 16 emulator with simulated pushes. Test on your own phones before you rely on it, and please [report](https://github.com/vikashship/expo-ring-alarm/issues) what you find.

## Quick start

**1. Install.** Until it is on npm, install from GitHub:

```bash
npm install github:vikashship/expo-ring-alarm
```

**2. Add the plugin** to `app.json`. Every option is optional.

```json
{
  "expo": {
    "plugins": [
      ["expo-ring-alarm", { "sounds": ["./assets/new_order.wav"], "color": "#1D4ED8" }]
    ]
  }
}
```

**3. Build the app again.** It has native code, so Expo Go cannot run it.

```bash
npx expo run:android
```

**4. Ring.**

```jsx
import * as RingAlarm from 'expo-ring-alarm';
import { Button, PermissionsAndroid } from 'react-native';

export default function App() {
  const ring = async () => {
    // Android 13+: without this permission no banner or full screen appears.
    await PermissionsAndroid.request('android.permission.POST_NOTIFICATIONS');
    await RingAlarm.ring({ id: '42', title: 'Order #42', sound: 'new_order' });
  };
  return <Button title="Ring" onPress={ring} />;
}
```

`RingAlarm.stop('42')` ends it. To see the full screen, call `RingAlarm.ringAfter(alert, 5000)` and lock the phone.

**5. Ring from your server.** Send a data-only, high-priority FCM message:

```js
await getMessaging().send({
  token,
  android: { priority: 'high' },
  data: { ringAlarm: JSON.stringify({ id: '42', title: 'Order #42', sentAt: Date.now() }) },
});
```

The full setup, from Firebase to environment variables, is in [Push from your server](docs/push.md).

## What people can build with it

| App | Rings for | Rings until |
| :--- | :--- | :--- |
| Restaurant, shop, delivery | A new order | Someone accepts it |
| Taxi, courier | A ride request | The driver answers or time runs out |
| On-call, DevOps | A server is down | An engineer takes it |
| Clinic, ambulance, field service | A new job | The team responds |
| Security, IoT, cold storage | A door, a sensor, a temperature | Someone checks |

[Use cases](docs/use-cases.md) has code to copy for each pattern.

## Documentation

| Page | Read it to |
| :--- | :--- |
| [Push from your server](docs/push.md) | Set up Firebase, keys and environment variables, and send from Node.js, Python or curl |
| [Use cases](docs/use-cases.md) | Copy a working pattern |
| [Reference](docs/reference.md) | Look up plugin options, alert fields and functions |
| [Phone setup and problems](docs/troubleshooting.md) | Fix a phone that does not ring, and prepare for Google Play |
| [Example app](example) | Try everything on your phone |

## Is it the right package?

| You need | Use |
| :--- | :--- |
| A ring that starts from a server and repeats until someone acts | This package |
| Ordinary notifications | [expo-notifications](https://docs.expo.dev/versions/latest/sdk/notifications/) |
| Real voice or video calls | A call library, such as [react-native-callkeep](https://github.com/react-native-webrtc/react-native-callkeep) |
| An alarm at a set time, such as 7:00 | An alarm scheduler. This package does not schedule |

## Contributing

Issues and pull requests are welcome. Reports from real phones help most: include the brand, the Android version and what `RingAlarm.getStatus()` returns.

```bash
npm install && npm test
cd example && npm install && npx expo run:android
```

After changing the package, run `npm install` in `example` again: it uses a copy.

## License

MIT © [Vikash Sharma](https://github.com/vikashship)
