# Phone setup and problems

## Phone settings

Android has several settings that can keep a phone quiet. Check them after login and send the user to the right screen:

```js
const status = RingAlarm.getStatus();
if (status && !status.fullScreen) await RingAlarm.openSettings('fullScreen');
```

| `getStatus()` | Should be | Otherwise | `openSettings` |
| :--- | :--- | :--- | :--- |
| `notifications` | `true` | No banner and no full screen | `'notifications'` |
| `fullScreen` | `true` | Only a banner, also on the lock screen | `'fullScreen'` |
| `batteryUnrestricted` | `true` | A sleeping phone may ring late | `'battery'` |
| `totalSilence` | `false` | "Do not disturb: total silence" mutes alarms too | `'dnd'` |
| `needsAutostart` | | `true` on brands that stop closed apps. Android cannot tell whether autostart is allowed, so ask the user | `'autostart'` |

| Brand | Also allow |
| :--- | :--- |
| Xiaomi, Redmi, Poco | Autostart, "Show on lock screen", battery "No restrictions" |
| Vivo, iQOO | Autostart, high background power use |
| Oppo, Realme, OnePlus | Auto launch, background activity |
| Samsung | Add the app to "Never sleeping apps" |

Names differ between versions.

## It does not ring

**From JS**

1. Is `RingAlarm.isSupported` true? If not, this is Expo Go, or the app was not built again after installing.
2. Is the notification permission allowed?

**From a push**

1. Does it ring from JS? Fix that first.
2. Is the message **data-only** with `priority: 'high'`?
3. Is `ringAlarm` JSON **text**, not an object?
4. Do `google-services.json` and the service account come from the same Firebase project?
5. Was the app **Force stopped**? Android then blocks every push until it is opened again.
6. Look at the log: `adb logcat -s RingAlarm`. A push that is ignored says why.

**The wrong sound plays.** The name in `sound` does not exist, so the default plays. Check the [sound names](reference.md#plugin-options), and build again after adding a file.

**Only a banner, no full screen.** That is normal while the phone is unlocked. On a locked phone, check `getStatus().fullScreen`.

**It rings without the full screen and cannot raise the volume.** Android did not allow the ringing service to start, usually because the push was not high priority. A repeating alarm notification rings instead.

## What no app can do

A phone that is switched off, offline or Force stopped does not ring. For critical work, alert more than one phone and send the alert again until someone handles it.

## Google Play

Apps installed outside Google Play are not affected by this section.

- **Full screen:** Play limits `USE_FULL_SCREEN_INTENT` to apps whose main purpose is alarms or calls. Read the [policy](https://support.google.com/googleplay/android-developer/answer/13392821) first. Other apps can still ring, with a banner, when the user has not allowed the full screen.
- **Foreground service:** you must declare why the app uses `mediaPlayback`: it plays the alert sound until the user responds.
- **Battery:** turn on `batteryExemption` only if your app meets Play's rules for it.
