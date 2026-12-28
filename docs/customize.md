# Customize

Everything can be left out. Then you get a red screen with a bell, **Silence**, **Open** and the built-in tone.

| Own colours, words and buttons | A button that asks your server | Private, on a locked phone |
| :---: | :---: | :---: |
| <img src="images/custom.png" width="200" alt="Light screen with Accept, Reject, Later and View" /> | <img src="images/try-again.png" width="200" alt="Accept failed, so it rings on and says why" /> | <img src="images/private.png" width="200" alt="Only the title shows while the phone is locked" /> |

- [Where to set things](#where-to-set-things)
- [Look](#look)
- [While your app is open](#while-your-app-is-open)
- [Words and languages](#words-and-languages)
- [Buttons](#buttons)
- [Sound, volume and vibration](#sound-volume-and-vibration)
- [How long it rings](#how-long-it-rings)
- [Private alerts](#private-alerts)
- [Quiet hours](#quiet-hours)
- [Several restaurants, teams or tenants](#several-restaurants-teams-or-tenants)

## Where to set things

| Place | For | Changes |
| :--- | :--- | :--- |
| Plugin options in `app.json` | Your brand: sounds, icon, logo, colour | With a new build |
| `configure()` in the app | What the user chooses: volume, language | At once, and it is remembered |
| The alert, from `ring()` or a push | This one alert | With each alert |

If the same field is set in more than one place, **the alert wins, then `configure()`, then the plugin**.

```json
["expo-ring-alarm", {
  "sounds": ["./assets/new_order.wav"],
  "defaultSound": "new_order",
  "icon": "./assets/notification.png",
  "logo": "./assets/logo.png",
  "color": "#1D4ED8",
  "defaults": { "timeoutMs": 300000, "countdown": true }
}]
```

```js
await RingAlarm.configure({
  volume: 80,
  defaults: { silenceLabel: 'Stumm', openLabel: 'Öffnen', snoozeMs: 60_000 },
});
```

`defaults` takes every [alert field](reference.md#alert) except `id`, `startedAt`, `sentAt` and `data`. `configure()` changes only the settings you name, but `defaults` replaces the whole earlier `defaults`.

## Look

| You want | Set |
| :--- | :--- |
| Shades of your colour | `color` |
| One plain colour | `backgroundColor`, and `textColor` if black or white does not suit |
| Your logo instead of the bell | Plugin `logo`: a square `.png`, 512 × 512 is enough. It is cut to a circle |
| Your icon in the status bar | Plugin `icon`: a white `.png` on a transparent background, 96 × 96 |
| No full screen, only a notification | `fullScreen: false` |

## While your app is open

The banner stays on top of the screen for as long as it rings, also over your own app. If your app shows the alert itself, turn the banner off there:

```json
"defaults": { "bannerInApp": false }
```

It still rings, and the notification is in the list when the user pulls it down. The banner comes back when the user leaves your app. Show the alert and a way to end it in your app:

```js
const [alert] = RingAlarm.getAlerts().filter((a) => a.isRinging);
// Your own button: await RingAlarm.stop(alert.id)
```

Use [`addChangeListener`](reference.md#functions) to notice when it changes.

## Words and languages

`silenceLabel`, `openLabel` and `waitingLabel` can be set per alert or in `defaults`, so your server or your app can choose the language. The words of your own [buttons](#buttons) belong to the alert.

When a button fails and your server gave no message, the plugin's `failedLabel` shows.

## Buttons

Up to two of your own, above Silence and Open:

```js
await RingAlarm.ring({
  id: 'order-42',
  title: 'Order #42',
  buttons: [
    { id: 'accept', label: 'Accept', icon: 'check', color: '#15803D' },
    { id: 'reject', label: 'Reject', icon: 'close', color: '#B91C1C' },
  ],
});
```

A press ends the ring on this phone. Your app gets `{ id: 'order-42', action: 'button', button: 'accept' }` from [`takeActions()`](reference.md#functions), also when it was closed.

| Add to a button | Then |
| :--- | :--- |
| `waitForServer: true` | It asks [your server](server-events.md) and rings on until the server agrees. Best for "Accept" |
| `unlock: true` | The phone must be unlocked first, so nobody else can press it |
| `opensApp: true` | Also opens the app, at the button's `url` or else the alert's `url` |

Hide the standard buttons with `showSilence: false` or `showOpen: false`. If no button would be left, Silence stays: something has to end the noise.

The notification shows at most three buttons, yours first. The full screen shows all four.

## Sound, volume and vibration

| You want | Set |
| :--- | :--- |
| Another sound for some alerts | `sound`, a file from the plugin's `sounds` |
| A fixed volume, chosen by the user | `configure({ volume: 80 })`, in percent |
| Never too quiet, otherwise the phone's own alarm volume | Plugin `minVolume`. The default is `0.5` |
| Starts quietly and gets louder | `fadeInMs: 10000` |
| Your own vibration | `vibrate: [0, 300, 200, 300]`: wait, vibrate, wait, vibrate, and again |
| No vibration | `vibrate: false` |

The alarm volume goes back to what it was when the ring ends.

A slider for the user, with `@react-native-community/slider`:

```jsx
<Slider
  minimumValue={10}
  maximumValue={100}
  value={RingAlarm.getVolume() ?? 50}
  onSlidingComplete={(volume) => RingAlarm.configure({ volume })}
/>
```

If an alert rings while the volume changes, it is heard at once.

## How long it rings

| You want | Set |
| :--- | :--- |
| Stop after 30 seconds | `timeoutMs: 30000` |
| Never stop by itself | `timeoutMs: 0` |
| Show the time left | `countdown: true` |
| Silence pauses for a minute, then it rings again | `snoozeMs: 60000` |

A pause can last a little longer than you ask, because Android wakes a sleeping phone only at certain moments. With the plugin option [`exactAlarms`](troubleshooting.md#permissions) it ends on time. A paused alert stays visible as a quiet notification. If the server repeats its push, the pause goes on.

## Until someone answers

```js
{ id: 'order-7', title: 'New order', persistent: true, snoozeMs: 120000, buttons: [{ id: 'accept', label: 'Accept', waitForServer: true }] }
```

A `persistent` alert rings on when someone opens the app, taps the notification or turns the volume down. Silence is only there with `snoozeMs`, as a pause. So your app or server must end it: with a button, `stop`, or `timeoutMs`. Give it at least one of them that the user can reach.

Android's "Total silence" still mutes it. `getStatus()` tells you with `totalSilence`.

## Private alerts

With `private: true`, a locked phone shows only `title` and `label`. `body` and `details` appear after unlocking. Add `unlock: true` to buttons that only the owner may press.

## Quiet hours

```js
await RingAlarm.silenceUntil(Date.now() + 60 * 60_000); // one hour
RingAlarm.getSilencedUntil(); // when it ends, or null
await RingAlarm.silenceUntil(0); // ring again now
```

Alerts still arrive as a quiet notification. What still waits when the time is over rings then. An alert with `ignoreSilence: true` always rings.

## Several restaurants, teams or tenants

Give each its own colour and say whose alert it is. Send the owner's id along, so your app can switch to it:

```js
await sendRingAlarm(tokens, {
  id: `order-${order.id}`,
  label: 'Blue Cafe',
  color: '#1D4ED8',
  title: `Order #${order.number}`,
  url: `myapp://orders/${order.id}`,
  data: { shopId: order.shopId },
});
```

A push holds at most 4000 bytes, so send ids and not whole records.

`data` is not shown. It comes back in `takeActions()`, `getAlerts()` and in the [events](server-events.md) for your server.
