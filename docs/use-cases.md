# Use cases

| App | Rings for | Rings until |
| :--- | :--- | :--- |
| Restaurant, shop, delivery | A new order | Someone accepts it |
| Taxi, courier | A ride request | The driver answers or time runs out |
| On-call, DevOps | A server is down | An engineer takes it |
| Clinic, field service | A new job | The team responds |
| Security, IoT, cold storage | A door, a sensor, a temperature | Someone checks |

For a whole app and server that run, see the [complete example](complete-example.md).

The server examples use `sendRingAlarm(tokens, alert)` from [Push from your server](push.md#nodejs). Names such as `db` and `api` stand for your own code.

## New order: ring every phone until one person accepts

```js
// Server
async function onNewOrder(order) {
  await sendRingAlarm(await db.staffTokens(order.shopId), {
    id: `order-${order.id}`,
    label: 'New order',
    title: `Order #${order.number}`,
    details: [order.items, order.total],
    sound: 'new_order',
    url: `myapp://orders/${order.id}`,
  });
}

async function onAccepted(order) {
  await sendRingAlarm(await db.staffTokens(order.shopId), { action: 'stop', id: `order-${order.id}` });
}
```

**Open** on one phone stops only that phone. The others go on until your server sends `stop`, so an order that was opened but not accepted is not forgotten.

### Accept from the lock screen

Add a button that asks your server first. It rings on until the server agrees, so two people cannot accept the same order:

```js
buttons: [{ id: 'accept', label: 'Accept', icon: 'check', color: '#15803D', waitForServer: true }],
```

This needs [server events](server-events.md), where you also find the server's part.

## Ring again when nobody acted

Silence ends the ring on that phone. With `snoozeMs: 60_000` it only pauses for a minute. To make sure someone acts, send the alert again until it is handled:

```js
// Server, in a job that runs every minute
for (const order of await db.ordersWaitingLongerThan('1 minute')) {
  await onNewOrder(order);
}
```

Phones that still ring keep ringing without a break, and silenced phones start again.

## Ride request: a limited time to answer

```js
await sendRingAlarm([driver.token], {
  id: `ride-${ride.id}`,
  label: 'New ride',
  title: 'Pickup in 4 min',
  body: 'Central Station to Airport',
  countdown: true, // shows the time left
  timeoutMs: 30_000, // then it stops, and the app gets the action "timeout"
  startedAt: ride.offeredAt, // counts the time the push needed too
  url: `myapp://rides/${ride.id}`,
});
```

`startedAt` is compared with the phone's clock. Leave it out if exact seconds do not matter.

## On-call: critical first, and never stop by itself

```js
await sendRingAlarm(engineer.tokens, {
  id: `incident-${incident.id}`,
  label: 'Critical',
  title: 'API is down',
  color: '#B91C1C',
  priority: 10, // rings before everything with a lower priority
  timeoutMs: 0, // never stops by itself
});
```

## Sensor or door: ring without a server

An alert can also start from your own JS while the app runs:

```js
if (temperature > 8) {
  await RingAlarm.ring({ id: 'fridge-1', title: 'Fridge is too warm', body: `${temperature} °C` });
} else {
  await RingAlarm.stop('fridge-1');
}
```

Calling `ring` again with the same `id` updates the text without starting the sound again.

## Tell your server what the user did

```jsx
import * as RingAlarm from 'expo-ring-alarm';
import { useEffect } from 'react';

export function useRingActions(onAction) {
  useEffect(() => {
    const read = () => RingAlarm.takeActions().forEach(onAction);
    read(); // what was done while the app was closed
    const subscription = RingAlarm.addChangeListener(read);
    return () => subscription.remove();
  }, [onAction]);
}

// const report = useCallback(({ id, action, at }) => api.report(id, action, at), []);
// useRingActions(report);
```

This runs only while your app runs, so your server hears about "silence" the next time the app opens. To hear it at once, use [server events](server-events.md).

## Log out

```js
await RingAlarm.reset(); // ends every alert and forgets the server's key
await api.deleteToken(token); // otherwise this phone keeps ringing
```

## When another package fits better

| You need | Use |
| :--- | :--- |
| Ordinary notifications | [expo-notifications](https://docs.expo.dev/versions/latest/sdk/notifications/) |
| Real voice or video calls | A call library, such as [react-native-callkeep](https://github.com/react-native-webrtc/react-native-callkeep) |
| An alarm at a set time, such as 7:00 | An alarm scheduler. This package does not schedule |
