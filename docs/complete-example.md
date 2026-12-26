# Complete example: orders

A shop app that rings on every staff phone for a new order, until one person accepts it. The code is in this repository and runs as it is.

| File | What it does |
| :--- | :--- |
| [`example/OrdersApp.js`](../example/OrdersApp.js) | The app: registers the phone, lists orders, accepts one |
| [`example/server/orders.js`](../example/server/orders.js) | The server: rings, rings again, stops |
| [`example/server/ring-alarm.js`](../example/server/ring-alarm.js) | Sends the push. Copy this one into your own server |

## How it works

```
New order ──► server ──► every phone rings
                │            │
                │        no answer: rings again each minute
                │            │
                └◄── Accept ─┘  one phone
                │
                └──► every phone stops
```

1. The app sends its FCM token to `POST /tokens`.
2. `POST /orders` saves the order and rings every phone.
3. Each minute the server rings again for orders that still wait. This also reaches phones that were silenced.
4. `POST /accept` removes the order and sends `stop` to every phone. If two people tap Accept, the second one is told it is taken.

The order is safe on the server the whole time. The ring only calls for attention, so a missed push never loses an order.

## Run it

You need the Firebase files from [Push from your server](push.md#1-set-up-firebase). Use the package name `expo.modules.ringalarm.example`, and put `google-services.json` in `example/`.

**Server**

```bash
cd example/server
cp .env.example .env    # then set GOOGLE_APPLICATION_CREDENTIALS
npm install
npm run orders
```

**App**, in a second terminal. Use your computer's address in the same Wi-Fi:

```bash
cd example
npm install
EXPO_PUBLIC_API_URL=http://192.168.1.10:3000 npx expo run:android
```

**Try it.** Close the app, lock the phone, and create an order:

```bash
curl -X POST http://localhost:3000/orders -d '{"items":"2 × Pizza, 1 × Cola"}'
```

## Before you use it for real

The server is a demo. Add these:

- **Login** on every route, and only that shop's phones for each order
- **A database** for tokens and orders, so a restart loses nothing
- **HTTPS.** Android blocks plain `http` in release builds
- **Log out:** delete the token on the server and call `RingAlarm.stopAll()`
- **A check of the phone settings** after login, see [Phone settings](troubleshooting.md#phone-settings)
