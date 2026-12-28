# Push from your server

A push rings the phone even when the app is closed. You need a Firebase project, which is free for this.

```
Your server ──► Firebase (FCM) ──► phone ──► expo-ring-alarm rings
```

## 1. Set up Firebase

1. Create a project in the [Firebase console](https://console.firebase.google.com).
2. Add an **Android app** with the same package name as `android.package` in your app config.
3. Download **`google-services.json`** into your app folder. The app needs it.
4. Open **Project settings > Service accounts** and generate a private key. Your **server** needs this file.

| File | Goes in | Secret? |
| :--- | :--- | :--- |
| `google-services.json` | The app | No, it ends up inside every APK |
| Service account key | The server only | **Yes.** Anyone who has it can send pushes to your users. Never put it in the app or in git |

Both must come from the **same** Firebase project. If they do not, no push arrives.

## 2. Connect the app

```json
{
  "expo": {
    "android": {
      "package": "com.example.app",
      "googleServicesFile": "./google-services.json"
    }
  }
}
```

Build the app again. Then get the phone's token and save it on your server:

```bash
npx expo install expo-notifications
```

```js
import { addPushTokenListener, getDevicePushTokenAsync } from 'expo-notifications';

const { data: token } = await getDevicePushTokenAsync();
await saveToken(token); // your own API

// The token can change. Save the new one.
addPushTokenListener(({ data }) => saveToken(data));
```

Use the **device** token. Expo push tokens (`ExponentPushToken[...]`) do not work here. `@react-native-firebase/messaging` gives the same token with `getToken()`.

### Separate staging and production

Use one Firebase project for each, and choose the file with an environment variable in `app.config.js`:

```js
module.exports = ({ config }) => ({
  ...config,
  android: {
    ...config.android,
    googleServicesFile:
      process.env.APP_ENV === 'production' ? './google-services.production.json' : './google-services.json',
  },
});
```

```json
{
  "build": {
    "production": { "env": { "APP_ENV": "production" } }
  }
}
```

The second part goes in `eas.json`. If you keep `google-services.json` out of git, EAS Build does not receive it. Upload it as an [EAS file variable](https://docs.expo.dev/eas/environment-variables/) and read its path from `process.env`.

## 3. Send

### Environment variables on the server

| Variable | Value |
| :--- | :--- |
| `GOOGLE_APPLICATION_CREDENTIALS` | Path of the service account key |

The app itself needs no environment variable for this package.

### Node.js

```js
import { applicationDefault, initializeApp } from 'firebase-admin/app';
import { getMessaging } from 'firebase-admin/messaging';

initializeApp({ credential: applicationDefault() });

export const sendRingAlarm = (tokens, alert) =>
  getMessaging().sendEachForMulticast({
    tokens, // up to 500
    android: { priority: 'high', ttl: 10 * 60_000 },
    data: { ringAlarm: JSON.stringify({ ...alert, sentAt: Date.now() }) },
  });

await sendRingAlarm(tokens, { id: '42', title: 'Order #42' });       // ring
await sendRingAlarm(tokens, { action: 'stop', id: '42' });           // stop on every phone
```

### Python

```python
import json, time
import firebase_admin
from firebase_admin import messaging

firebase_admin.initialize_app()

def send_ring_alarm(tokens, alert):
    alert = {**alert, "sentAt": int(time.time() * 1000)}
    return messaging.send_each_for_multicast(messaging.MulticastMessage(
        tokens=tokens,
        android=messaging.AndroidConfig(priority="high"),
        data={"ringAlarm": json.dumps(alert)},
    ))

send_ring_alarm(tokens, {"id": "42", "title": "Order #42"})
```

### curl

```bash
curl -X POST "https://fcm.googleapis.com/v1/projects/$PROJECT_ID/messages:send" \
  -H "Authorization: Bearer $ACCESS_TOKEN" -H "Content-Type: application/json" \
  -d '{"message":{"token":"'"$FCM_TOKEN"'","android":{"priority":"HIGH"},"data":{"ringAlarm":"{\"id\":\"42\",\"title\":\"Order #42\"}"}}}'
```

## The message

`data.ringAlarm` is JSON **text**, because FCM allows only text in `data`. It holds an [alert](reference.md#alert) and an optional `action`:

| `action` | Does |
| :--- | :--- |
| `ring` (default) | Rings, or updates the alert with the same `id` |
| `stop` | Ends the alert with this `id` |
| `stopAll` | Ends every alert on the phone |

Three rules:

- **`priority: 'high'`.** Otherwise Android may deliver the push late, or not let the ring start.
- **No `notification` field.** With it, Android shows an ordinary notification while the app is closed.
- **`sentAt` on both ring and stop.** Pushes can arrive in the wrong order. With `sentAt`, a delayed push cannot undo a newer one. Take a new time for every push, also when you repeat one: the phone ignores the same push when its alert was already ended there.

### Phones with a wrong clock

With `startedAt`, a push that arrives after `startedAt + timeoutMs` does not ring: it is over. On a phone whose clock is wrong, that could hit a new alert. So the package corrects `startedAt` when it knows the real time:

| It knows the time from | When |
| :--- | :--- |
| The `Date` header of your server's answers | With [`configure({ server })`](server-events.md). Nearly every web server sends it |
| Android's own internet time | Android 13 and newer |

Otherwise it trusts the phone's clock. Without `startedAt` the clock does not matter, because the time then counts from when the push arrives.

## Try it with the example app

1. Put a `google-services.json` for the package `expo.modules.ringalarm.example` in `example/`.
2. Run `npm install && npx expo run:android` in `example/`, and tap **Print FCM token in the terminal**.
3. In `example/server/`, copy `.env.example` to `.env` and fill it in.
4. Close the app, lock the phone and run:

```bash
npm install
npm run ring
npm run stop
```
