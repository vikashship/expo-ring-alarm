# Phone setup and problems

## Phone settings

Android has several settings that can keep a phone quiet. Check them after login and send the user to the right screen:

```js
const [problem] = RingAlarm.getStatus()?.problems ?? []; // the most important one
if (problem) await RingAlarm.openSettings(problem);
```

| `getStatus()` | Should be | Otherwise | `openSettings` |
| :--- | :--- | :--- | :--- |
| `notifications` | `true` | No banner and no full screen | `'notifications'` |
| `fullScreen` | `true` | Only a banner, also on the lock screen | `'fullScreen'` |
| `batteryUnrestricted` | `true` | A sleeping phone may ring late | `'battery'` |
| `backgroundRestricted` | `false` | The battery is set to "Restricted": nothing rings while the app is closed | `'battery'` |
| `dataSaver` | `false` | Without Wi-Fi an alert can come late | `'dataSaver'` |
| `totalSilence` | `false` | Do Not Disturb mutes alarms too, with "Total silence" or without "Alarms" | `'dnd'` |
| `alarmVolume` | Not near `0` | Only a hint, in percent: a ring raises it to [`minVolume`](reference.md) and puts it back. Never in `problems` | `'volume'` |
| `exactAlarms` | `true`, if you need it | A pause can end some minutes late on a sleeping phone. Never in `problems` | `'exactAlarms'` |
| `autostart` | `notNeeded`, `on` or `confirmed` | The phone may stop a closed app, and pushes do not ring. See [autostart](#autostart) | `'autostart'` |

`manufacturer`, `model` and `osVersion` help you to give the right instructions, and tell your support which phone it is.

| Brand | Also allow |
| :--- | :--- |
| Xiaomi, Redmi, Poco | Autostart, "Show on lock screen", battery "No restrictions" |
| Vivo, iQOO | Autostart, high background power use |
| Oppo, Realme, OnePlus | Auto launch, background activity |
| Samsung | Add the app to "Never sleeping apps" |
| Huawei, Honor | App launch: "Manage manually" with all three switches |
| Tecno, Infinix, itel, Asus | Autostart |

Names differ between versions.

### Permissions

The package never asks for anything and never opens a settings screen by itself. Your app decides when, with its own words around it:

```js
const answer = await RingAlarm.requestNotificationPermission();
if (answer === 'blocked') await RingAlarm.openSettings('notifications'); // after telling the user why
```

`denied` means that you may ask again later. `blocked` means that Android shows no question any more, so only the settings help.

| Permission | In your app | The user |
| :--- | :--- | :--- |
| Notifications | Always | Is asked when you call `requestNotificationPermission()` |
| Full screen | Unless the plugin has `fullScreen: false` | `openSettings('fullScreen')` |
| Alarms & reminders | Only with `exactAlarms: true` | `openSettings('exactAlarms')` |
| Ignore battery limits | Only with `batteryExemption: true` | `openSettings('battery')` |

When the user takes "Alarms & reminders" away, Android ends the app and its timer. A paused alert then rings again when the app opens, at the next check-in, or with the next push for any alert.

### Autostart

Some brands stop closed apps unless the user allows autostart. Android has no official way to ask whether it is on:

| `autostart` | Meaning |
| :--- | :--- |
| `notNeeded` | This brand has no such setting |
| `on`, `off` | Read from the phone. Only Xiaomi, Redmi and Poco allow that |
| `unknown` | The phone does not tell. Ask the user |
| `confirmed` | The user told you that it is on |

`autostartScreen` is false when the package found no such screen on this phone. `openSettings` then opens the app's own settings, so tell the user what to look for.

```js
if (RingAlarm.getStatus()?.autostart === 'unknown') {
  await RingAlarm.openSettings('autostart');
  // Back in your app, ask "Did you turn it on?", and only after a yes:
  RingAlarm.setAutostartConfirmed(true);
}
```

Do not save that answer yourself. The package forgets it when it may be wrong: after a system update, and when [check-ins](server-events.md#check-in) show that the phone stopped the app.

## It does not ring

**From JS**

1. Is `RingAlarm.isSupported` true? If not, this is Expo Go, or the app was not [built again](install.md) after installing.
2. Is the notification permission allowed?

**From a push**

1. Does it ring from JS? Fix that first.
2. Is the message **data-only** with `priority: 'high'`?
3. Is `ringAlarm` JSON **text**, not an object?
4. Do `google-services.json` and the service account come from the same Firebase project?
5. Was the app **Force stopped**? Android then blocks every push until it is opened again.
6. Is the phone's clock right? See [phones with a wrong clock](push.md#phones-with-a-wrong-clock).
7. Look at the log: `adb logcat -s RingAlarm`. A push that is ignored says why.

**The wrong sound plays.** The name in `sound` does not exist, so the default plays. Check the [sound names](reference.md#plugin-options), and build again after adding a file.

**The banner covers my app.** Set [`bannerInApp: false`](customize.md#while-your-app-is-open).

**Only a banner, no full screen.** That is normal while the phone is unlocked. On a locked phone, check `getStatus().fullScreen`.

**It rings without the full screen and cannot raise the volume.** Android did not allow the ringing service to start, usually because the push was not high priority. A repeating alarm notification rings instead.

**A button with `waitForServer` works at once, or never.** At once: `configure({ server })` was not called, and the log says so. Never: look at your server's answer, the log shows its status code.

**It rings late after a pause.** Android wakes a sleeping phone only at certain moments, see [How long it rings](customize.md#how-long-it-rings).

## Android 17

This matters once your app **targets** Android 17 (API 37). Expo SDK 58 targets 36.

Such an app may not play a sound from the background, even when a push started it. The package then lets Android play your sound as a notification sound. It rings and repeats, but `volume`, `minVolume` and `fadeInMs` do not work until the full screen or your app is visible, and opening the notification shade can end the sound.

If your app has the "Alarms & reminders" permission, everything works as before. Set the plugin option [`exactAlarms`](#permissions), and ask the user to allow it. Google Play has [rules](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms) for it.

## What no app can do

After a restart, a phone rings only once it has been unlocked. Android 15 and newer then let only the system play the sound, so it rings with the phone's own alarm volume until the app is opened or the next push comes.

A phone that is switched off, offline or Force stopped does not ring. For critical work, alert more than one phone and send the alert again until someone handles it.

## Google Play

Apps installed outside Google Play are not affected by this section.

- **Full screen:** Play limits `USE_FULL_SCREEN_INTENT` to apps whose main purpose is alarms or calls. Read the [policy](https://support.google.com/googleplay/android-developer/answer/13392821) first. Other apps can still ring, with a banner, when the user has not allowed the full screen.
- **Foreground service:** you must declare why the app uses `mediaPlayback`: it plays the alert sound until the user responds.
- **Battery:** turn on `batteryExemption` only if your app meets Play's rules for it.
