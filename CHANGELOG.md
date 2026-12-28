# Changelog

What the numbers mean: [Compatibility and versions](https://github.com/vikashship/expo-ring-alarm/blob/master/docs/versions.md).

## 0.4.0 (2026-12-28)

Nothing to change in your code. New:

- `getStatus()` and the check-in tell `alarmVolume`, the phone's alarm volume in percent. While an alert rings it is the volume from before the ring
- `openSettings('volume')` opens the phone's sound settings
- `requestNotificationPermission()` asks the user and tells `granted`, `denied` or `blocked`. The package still never asks by itself
- Plugin option `fullScreen: false` leaves out the full-screen permission, for an app that needs only a banner
- Plugin option `exactAlarms: true` adds the "Alarms & reminders" permission, so a pause ends on time on a sleeping phone. The user allows it, see `openSettings('exactAlarms')` and `getStatus().exactAlarms`. Without it everything works as before

Changed:

- `addChangeListener` is no longer called when a push only repeats an alert that rings already
- With `sentAt`, the same push or an older one no longer rings again for an alert that was ended on this phone. Send a new `sentAt` each time you want it to ring

Fixed:

- The app crashed when an alert was stopped at the moment it started
- An alert stayed silent after a restart of the phone, an update of the app, or when Android had ended the app
- Two pushes within a second could silence the ring when Android does not let the service start
- A delayed "stop" ended a newer ring, and a delayed "ring" replaced a newer one
- After Android ended the app during a ring, the alarm volume stayed raised, and a later ring could undo a volume that the user had chosen
- A delayed push could ring for the next person after `reset()`
- Android's backup brought alerts that were long over to a new phone, or back after the app was installed again
- A pause or a timeout lasted too long, or was over too soon, after the phone's clock was changed

If your TypeScript code has a list with every `PhoneSetting`, add `volume` to it.

## 0.3.0 (2026-12-28)

Nothing to change in your code. New:

- **`persistent`**: an alert that only your buttons, `stop` or `timeoutMs` end. Opening the app does not, and the volume comes back when someone turns it down. With `snoozeMs`, Silence pauses it
- **Several alerts at once** are listed on the ringing screen, and a tap brings one to the front. The notification lists them too
- `silence(id)` does the same as the Silence button, and `getAlerts()` tells `snoozedUntil`
- `getStatus()` also tells `backgroundRestricted`, `dataSaver`, and whether the phone has an `autostartScreen`. `openSettings('dataSaver')` is new
- Autostart screens of Huawei, Honor, Tecno, Infinix, itel and Asus, and more of the other brands. Each is checked before it opens

Changed:

- `totalSilence` is also true when Do Not Disturb mutes alarms
- `openSettings('battery')` opens your app's own battery page from Android 12, except on Xiaomi

Fixed:

- A pause ends on time in an app without battery limits, or while the app runs. Before, it could be more than a minute late
- The sound starts again when Android's media service fails during a ring

New permission: `ACCESS_NETWORK_STATE`.

Tested on Android 16 emulators. Not yet tested on real phones, so the makers' own autostart screens are still unproven.

## 0.2.2 (2026-12-27)

Nothing to change in your code.

- Fixed: a phone whose clock was ahead by more than `timeoutMs` did not ring for a push with `startedAt`, and said nothing. One whose clock was behind rang for too long. The package now [corrects the time](https://github.com/vikashship/expo-ring-alarm/blob/master/docs/push.md#phones-with-a-wrong-clock) with your server's answers, or with Android's internet time from Android 13
- New: `bannerInApp: false` keeps the banner off your own app while it is open. It still rings
- The log says when a push does not ring because it is over

## 0.2.1 (2026-12-27)

The same code as 0.2.0. npm's website did not show the README of 0.2.0, so this version was published in another way.

## 0.2.0 (2026-12-27)

Nothing to change in your code, and your server's pushes keep working. New:

- **Your own buttons**, up to two, such as Accept and Reject. They work with the app closed, can ask for unlocking, open the app, or ring on until your server agrees (`waitForServer`)
- **Server events**: the phone tells your server what arrived, rang and was pressed, also while the app is closed and later when it was offline. Optional check-ins report the phone's settings and catch up on missed pushes
- **`configure()`** for volume, defaults and the server, and `defaults` in the plugin
- **Look**: `backgroundColor`, `textColor`, `logo`, `icon`, `countdown`, `fullScreen`, and words per alert
- **Ring**: `fadeInMs`, `vibrate`, `snoozeMs`, and `silenceUntil()` with `ignoreSilence`
- **`private`** hides details on a locked phone
- `getAlerts()`, `getVolume()`, `reset()`, and `data` that comes back in actions
- `getStatus()` tells whether autostart is on where the phone allows it, lists `problems`, and names the phone
- Ready for apps that target Android 17, which mutes sounds started from the background

Fixed:

- **Open** lost the alert's `url` when Android had ended the app but still listed it in the recent apps
- A ring that Android did not let start as a service went on after `timeoutMs`
- The alarm volume was not put back when Android ended the app during a ring
- `null` in a push was shown as the word "null"

New dependency: `androidx.work`, for sending events later. New permission: `INTERNET`.

Tested on Android 16 and 17 emulators with a minified release build and simulated pushes. Not yet tested with real pushes on real phones.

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
