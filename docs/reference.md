# Reference

## Plugin options

```json
["expo-ring-alarm", {
  "sounds": ["./assets/new_order.wav", "./assets/urgent.mp3"],
  "defaultSound": "new_order",
  "color": "#1D4ED8",
  "silenceLabel": "Mute",
  "openLabel": "View"
}]
```

All are optional. Build the app again after a change.

| Option | Meaning | Default |
| :--- | :--- | :--- |
| `sounds` | `.wav`, `.mp3` or `.ogg` files. The sound repeats, so 1 to 5 seconds is enough | |
| `defaultSound` | Name used when an alert has no `sound` | Built-in tone |
| `color` | `#RRGGBB` | `#B91C1C` |
| `minVolume` | From 0 to 1. A lower alarm volume is raised to this when the ring starts, then put back. `0` = never | `0.5` |
| `silenceLabel`, `openLabel`, `waitingLabel` | Words on the screen | `Silence`, `Open`, `Waiting` |
| `channelName` | Name in the phone's notification settings | `Ringing alerts` |
| `batteryExemption` | Adds the permission that lets `openSettings('battery')` ask directly. Google Play limits it | `false` |

**Sound names:** the file name without its extension, in lower case, with other characters as `_`. `./assets/New-Order.wav` becomes `new_order`.

## Alert

The same fields work in `ring()` and in a push.

| Field | Meaning | Default |
| :--- | :--- | :--- |
| `id` | Your own text. The same id again updates the alert | Required |
| `title` | Large text | Required |
| `body` | Text below it | |
| `label` | Small tag above the title | |
| `details` | List of extra lines, only on the full screen | |
| `sound` | A sound name | `defaultSound` |
| `color` | `#RRGGBB` | The plugin's `color` |
| `priority` | Highest rings first. With equal priority, the oldest | `0` |
| `url` | Deep link into **your** app for Open | Opens the app |
| `startedAt` | When it began, in ms. Shown as waiting time | When it arrives |
| `timeoutMs` | Stops this long after `startedAt`. `0` = never | 10 minutes |
| `sentAt` | Server time in ms, to put ring and stop in order | |

The lock screen shows this text to anyone who sees the phone. Leave out private details.

## Functions

| Function | Returns | |
| :--- | :--- | :--- |
| `ring(alert)` | `Promise<boolean>` | `false` when it could not start |
| `ringAfter(alert, ms)` | `Promise<void>` | To try the lock screen. Not for scheduling: it is lost when Android ends the app |
| `stop(id)` | `Promise<void>` | |
| `stopAll()` | `Promise<void>` | |
| `getRingingIds()` | `string[]` | Most urgent first |
| `takeActions()` | `{ id, action, at }[]` | What the user did: `silence`, `open` or `timeout`. Each is returned once, also from while the app was closed |
| `addChangeListener(fn)` | `{ remove() }` | Called when the list changes. Then read `getRingingIds()` or `takeActions()` |
| `getStatus()` | `PhoneStatus` or `null` | See [phone settings](troubleshooting.md#phone-settings) |
| `openSettings(kind)` | `Promise<boolean>` | |
| `isSupported` | `boolean` | `false` on iOS, web and Expo Go |

TypeScript types are included.

## What it looks like

| App open | Phone locked | More urgent |
| :---: | :---: | :---: |
| <img src="images/banner.png" width="200" alt="A banner with Silence and Open above the app" /> | <img src="images/order.png" width="200" alt="Full-screen alert for a new order" /> | <img src="images/critical.png" width="200" alt="Full-screen alert for a critical incident" /> |

[Video](images/demo.mp4), without sound.

## What each button does

| | Ring on this phone | Your app | Other phones |
| :--- | :--- | :--- | :--- |
| **Silence** | Stops | Gets `silence` | Keep ringing |
| **Open** | Stops, after unlocking | Opens at `url`, gets `open` | Keep ringing |
| **Time runs out** | Stops | Gets `timeout` | Each stops by its own clock |
