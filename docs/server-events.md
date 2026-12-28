# Tell your server what happens

The phone can tell your server that an alert arrived, rang, and what the user did. This is native code, so it also works **while the app is closed**.

Use it to:

- see which phones really rang, and call someone when none did
- accept from the lock screen, and stop at the first person who accepts
- find phones that no longer work, and catch up on missed pushes

## Set it up

After signing in:

```js
await RingAlarm.configure({
  server: {
    url: 'https://api.example.com/ring-events',
    headers: { Authorization: `Bearer ${phoneKey}` },
    checkInMinutes: 30, // optional
  },
});
```

It is kept until you change it, also after a restart. `configure` rejects when the address or a header is not usable.

| Field | Meaning |
| :--- | :--- |
| `url` | Gets each event as a `POST` with JSON. `https` only; a development build may use `http` |
| `headers` | Sent with each event |
| `events` | Only these, such as `['ringing', 'button']`. Default: all. Buttons with `waitForServer` and check-ins are always sent |
| `checkInMinutes` | Also [checks in](#check-in) regularly. At least 15 |

**Use a key made for this phone**, not the user's access token. An access token expires while the app is closed, and nobody is there to renew it. The key should only be able to send events, and you should be able to cancel it.

When the user signs out:

```js
await RingAlarm.reset(); // ends every alert, forgets the server, the key and what waits
```

## Events

```json
{
  "event": "button",
  "eventId": "0b9f6e0e-2a53-4a4f-9a39-6f0c1f1f7a52",
  "at": 1798350319463,
  "id": "order-42",
  "button": "accept",
  "data": { "shopId": 7 }
}
```

| `event` | When |
| :--- | :--- |
| `received` | The push arrived |
| `ringing` | It rings. After a pause it is sent again |
| `silence` | The user pressed Silence |
| `open` | The user opened it |
| `timeout` | Time ran out |
| `button` | The user pressed one of your buttons. `button` is its id |
| `checkIn` | See [below](#check-in) |

`at` is the phone's clock. `data` is what you put in the alert.

**No internet?** Events wait on the phone, at most 24 hours and the newest 200, and arrive later in the same order. The same event can arrive twice, for example when your answer got lost. Ignore an `eventId` that you already have.

| Your answer | The phone |
| :--- | :--- |
| `2xx` | Done |
| `408`, `425`, `429`, `5xx`, a redirect, or none within 8 seconds | Tries again later |
| Other `4xx` | Drops the event |

Each answer also tells the phone the right time, which helps [phones with a wrong clock](push.md#phones-with-a-wrong-clock).

Redirects are not followed, so your key never goes to another address.

## A button that asks first

With `waitForServer: true`, the phone rings on until your server answers:

```js
buttons: [{ id: 'accept', label: 'Accept', icon: 'check', waitForServer: true }]
```

| Your answer | The user sees | The ring |
| :--- | :--- | :--- |
| `2xx` | It worked | Ends. The app gets the action `button` |
| `404`, `409`, `410` | Your `message`, such as "Asha took it" | Ends. The app gets the action `refused` |
| Anything else, or none | Your `message`, or "That did not work. Try again." | Goes on |

`message` is optional: `{ "message": "Asha took it" }`. Afterwards, send `stop` to the other phones.

A lost answer means the user presses again, with a new `eventId`. So the second "accept" from the same person must also get `200`.

## Check-in

With `checkInMinutes`, the phone reports regularly, also when nothing rings. `RingAlarm.checkIn()` does it now.

```json
{
  "event": "checkIn",
  "eventId": "7c4e…",
  "at": 1798350319463,
  "alerts": ["order-42"],
  "silencedUntil": 0,
  "status": { "notifications": true, "fullScreen": true, "alarmVolume": 71, "problems": ["battery"], "model": "Pixel 9" }
}
```

`status` is the same as [`getStatus()`](troubleshooting.md#phone-settings). If a phone stops checking in, it is off, offline, or it stopped your app.

Your answer can correct the phone. This saves you when a push got lost:

```json
{ "alerts": [{ "id": "order-43", "title": "Order #43" }] }
```

`alerts` is the full list of what should ring now. Missing alerts start, and alerts that came from an earlier push and are not in the list end. Leave `alerts` out to change nothing; `[]` ends them all. Alerts that your JS started stay.

Android decides the exact moment. A sleeping phone can be hours late, so this is a safety net and not a replacement for pushes.

## Sign a phone out from the server

Answer any event with `{ "signedOut": true }`, with any status code. The phone ends every alert and forgets your server and its key.

## Example with Express

```js
app.post('/ring-events', express.json(), async (req, res) => {
  const phone = await db.phoneByKey(req.get('authorization')?.replace('Bearer ', ''));
  if (!phone) return res.status(401).json({ signedOut: true });

  const { event, eventId, id, button } = req.body;

  if (event === 'checkIn') {
    await db.savePhoneStatus(phone, req.body.status);
    return res.json({ alerts: await openAlerts(phone) });
  }

  if (event === 'button' && button === 'accept') {
    // One UPDATE decides, so two people can never both win:
    // UPDATE orders SET accepted_by = ? WHERE id = ? AND (accepted_by IS NULL OR accepted_by = ?)
    const won = await db.acceptOrder(id, phone.userId);
    if (!won) return res.status(409).json({ message: 'Someone else took it' });
    await sendRingAlarm(await db.otherTokens(phone), { action: 'stop', id });
    return res.json({});
  }

  await db.saveEventOnce(eventId, phone, req.body);
  res.json({});
});
```

`id` comes from the phone. Check that this user may touch it, as you would for any other request.

## How it is protected

- The address, headers and key are encrypted with a key in the phone's Android Keystore. A copy of the app's files is worthless on another phone.
- Only your app's code can set the address. A push cannot.
- Answers over 256 KB are cut off. The address, headers and content are never written to the log.
- Alerts themselves are stored unencrypted in your app's private storage until they end. Do not put passwords or card numbers in them.
