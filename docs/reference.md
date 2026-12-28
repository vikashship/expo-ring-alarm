# Reference

For examples, see [Customize](customize.md).

## Plugin options

```json
["expo-ring-alarm", {
  "sounds": ["./assets/new_order.wav", "./assets/urgent.mp3"],
  "defaultSound": "new_order",
  "logo": "./assets/logo.png",
  "color": "#1D4ED8"
}]
```

All are optional. [Build the app again](install.md#when-to-build-again) after a change.

| Option | Meaning | Default |
| :--- | :--- | :--- |
| `sounds` | `.wav`, `.mp3` or `.ogg` files. The sound repeats, so 1 to 5 seconds is enough | |
| `defaultSound` | Name used when an alert has no `sound` | Built-in tone |
| `color` | `#RRGGBB` | `#B91C1C` |
| `icon` | Status bar icon: white `.png` on a transparent background | A bell |
| `logo` | Picture on the full screen: square `.png` | A bell |
| `defaults` | [Alert fields](#alert) used when an alert does not say otherwise | |
| `minVolume` | From 0 to 1. A lower alarm volume is raised to this when the ring starts, then put back. `0` = never | `0.5` |
| `silenceLabel`, `openLabel`, `waitingLabel` | Words on the screen | `Silence`, `Open`, `Waiting` |
| `failedLabel` | Shown when a button with `waitForServer` did not work | `That did not work. Try again.` |
| `channelName`, `quietChannelName` | Names in the phone's notification settings | `Ringing alerts`, `Silenced alerts` |
| `batteryExemption` | Adds the permission that lets `openSettings('battery')` ask directly. Google Play limits it | `false` |
| `fullScreen` | `false` leaves out the permission for the full screen. Alerts then only show a banner | `true` |
| `exactAlarms` | Adds the "Alarms & reminders" permission, so a pause ends on time. [The user has to allow it](troubleshooting.md#permissions) | `false` |

**Sound names:** the file name without its extension, in lower case, with other characters as `_`. `./assets/New-Order.wav` becomes `new_order`.

## Alert

The same fields work in `ring()`, in a push and in `defaults`.

**What it says**

| Field | Meaning | Default |
| :--- | :--- | :--- |
| `id` | Your own text. The same id again updates the alert | Required |
| `title` | Large text | Required |
| `body` | Text below it | |
| `label` | Small tag above the title | |
| `details` | List of up to 10 extra lines, only on the full screen | |
| `url` | Deep link into **your** app for Open | Opens the app |
| `data` | Your own object, not shown. Comes back in actions and events. At most 4000 characters as JSON | |

**How it looks**

| Field | Meaning | Default |
| :--- | :--- | :--- |
| `color` | `#RRGGBB` | The plugin's `color` |
| `backgroundColor` | One plain colour instead of shades of `color` | |
| `textColor` | | Black or white, whichever is readable |
| `buttons` | Up to 2 [buttons](#button) of your own | |
| `showSilence`, `showOpen` | `false` hides the button | `true` |
| `silenceLabel`, `openLabel`, `waitingLabel` | Words on the screen | The plugin's |
| `countdown` | Shows the time left instead of the time waited. Needs Android 7 | `false` |
| `fullScreen` | `false`: only a notification | `true` |
| `bannerInApp` | `false`: [no banner over your own app](customize.md#while-your-app-is-open) while it is open | `true` |
| `private` | Hides `body` and `details` on a locked phone | `false` |

**How it rings**

| Field | Meaning | Default |
| :--- | :--- | :--- |
| `sound` | A sound name | `defaultSound` |
| `vibrate` | `false`, or a pattern in ms: wait, vibrate, wait, vibrate... | `true` |
| `fadeInMs` | Gets louder over this time. At most 60 seconds | `0` |
| `priority` | Highest rings first. With equal priority, the oldest | `0` |
| `startedAt` | When it began, in ms. Shown as waiting time. In a push it is server time, see [wrong clocks](push.md#phones-with-a-wrong-clock) | When it arrives |
| `timeoutMs` | Stops this long after `startedAt`. `0` = never | 10 minutes |
| `snoozeMs` | Silence pauses for this long instead of ending the ring | `0` |
| `persistent` | Only your buttons, `stop` or `timeoutMs` end it. [More](customize.md#until-someone-answers) | `false` |
| `ignoreSilence` | Rings also during `silenceUntil` | `false` |
| `sentAt` | Server time in ms, new for each push, to put ring and stop in order | |

Without `private`, the lock screen shows this text to anyone who sees the phone. Very long texts are cut, and a wrong value in a push is ignored, so the alert still rings.

### Button

| Field | Meaning |
| :--- | :--- |
| `id`, `label` | Required |
| `color` | `#RRGGBB` |
| `icon` | `check`, `close`, `call`, `open` or `silence`. Only on the full screen |
| `waitForServer` | Rings on until [your server](server-events.md#a-button-that-asks-first) agrees |
| `unlock` | Works only after unlocking the phone |
| `opensApp`, `url` | Also opens the app, at this link or else the alert's |

## Functions

| Function | Returns | |
| :--- | :--- | :--- |
| `ring(alert)` | `Promise<boolean>` | `false` when it could not start |
| `ringAfter(alert, ms)` | `Promise<void>` | To try the lock screen. Not for scheduling: it is lost when Android ends the app |
| `stop(id)` | `Promise<void>` | |
| `stopAll()` | `Promise<void>` | |
| `getRingingIds()` | `string[]` | What makes a sound now, most urgent first |
| `getAlerts()` | `ActiveAlert[]` | Every alert that has not ended, also paused ones. `isRinging` tells which make a sound, `snoozedUntil` when a pause ends |
| `takeActions()` | `RingAction[]` | See [actions](#actions). Each is returned once, also from while the app was closed |
| `addChangeListener(fn)` | `{ remove() }` | Called when the list changes. Then read `getRingingIds()` or `takeActions()` |
| `configure({ volume, defaults, server })` | `Promise<void>` | Remembered. Changes only what you name; `null` removes it. See [Customize](customize.md) and [server events](server-events.md) |
| `getVolume()` | `number` or `null` | The volume from `configure` |
| `silence(id)` | `Promise<void>` | The same as the Silence button of that alert |
| `silenceUntil(time)` | `Promise<void>` | No noise until the phone's clock shows that time: ms or a `Date`. `0` = ring again now |
| `getSilencedUntil()` | `number` or `null` | |
| `checkIn()` | `Promise<boolean>` | Reports to your server now |
| `reset()` | `Promise<void>` | For signing out: ends every alert and forgets the server and its key. A late push for an alert that was ended here stays silent, when it has `sentAt`. Volume and defaults stay |
| `getStatus()` | `PhoneStatus` or `null` | See [phone settings](troubleshooting.md#phone-settings) |
| `openSettings(kind)` | `Promise<boolean>` | |
| `requestNotificationPermission()` | `Promise<'granted' \| 'denied' \| 'blocked' \| null>` | See [permissions](troubleshooting.md#permissions) |
| `setAutostartConfirmed(yes)` | `void` | See [autostart](troubleshooting.md#autostart) |
| `isSupported` | `boolean` | `false` on iOS, web and Expo Go |

TypeScript types are included.

### Actions

`{ id, action, at, button?, message?, data? }`

| `action` | What happened |
| :--- | :--- |
| `silence`, `open`, `timeout` | See [what each button does](#what-each-button-does) |
| `button` | One of your buttons, its id is in `button` |
| `refused` | Your server said that the button came too late. `message` is its answer |

## What it looks like

| App open | Phone locked | More urgent |
| :---: | :---: | :---: |
| <img src="images/banner.png" width="200" alt="A banner with Silence and Open above the app" /> | <img src="images/order.png" width="200" alt="Full-screen alert for a new order" /> | <img src="images/critical.png" width="200" alt="Full-screen alert for a critical incident" /> |

[Video](images/demo.mp4), without sound.

## What each button does

| | Ring on this phone | Your app | Other phones |
| :--- | :--- | :--- | :--- |
| **Silence** | Stops, or pauses with `snoozeMs` | Gets `silence` | Keep ringing |
| **Open** | Stops, after unlocking. A `persistent` alert rings on | Opens at `url`, gets `open` | Keep ringing |
| **Your button** | Stops. With `waitForServer`, when the server agrees | Gets `button` or `refused` | Keep ringing |
| **Time runs out** | Stops | Gets `timeout` | Each stops by its own clock |

A phone never stops another one by itself. When someone accepts, [send `stop`](push.md) from your server.
