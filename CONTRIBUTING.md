# Contributing

Thank you for helping. You do not need to write code: a report from a real phone is worth a lot here.

- **Something is wrong, or it works on your phone:** [open an issue](https://github.com/vikashship/expo-ring-alarm/issues/new/choose)
- **A small fix:** send a pull request
- **A new feature or a changed API:** open an issue first, so no work is wasted
- **A security problem:** see [SECURITY.md](SECURITY.md), not a public issue

## Set up

You need Node.js 22 or newer, and Android Studio with an emulator or a phone.

```bash
git clone https://github.com/vikashship/expo-ring-alarm.git
cd expo-ring-alarm
npm install
npm test

cd example
npm install
npx expo run:android
```

The example uses a **copy** of the package. After changing the package, run `npm install` in `example` again, then build.

## Where things are

| Path | What |
| :--- | :--- |
| `src/index.ts` | The functions and types |
| `app.plugin.js` | Plugin options: sounds, colour, words |
| `android/.../RingReceivers.kt` | Receives pushes and button taps |
| `android/.../RingEngine.kt` | Decides what rings, and when it stops |
| `android/.../RingService.kt` | Plays the sound |
| `android/.../RingActivity.kt` | The full screen |
| `docs/`, `example/` | Docs, and the app to try things in |

## Before you send a pull request

1. `npm test` passes.
2. For native changes, try these on a device: app open, app closed, phone locked, silent mode.
3. A changed option, field or function is also changed in `docs/reference.md`.
4. Add a line to `CHANGELOG.md` under `## Unreleased`, unless users will not notice the change.

Keep the package small: no new dependency without a strong reason. An app that is already in use must keep understanding the pushes it gets today.

Everyone is expected to follow the [code of conduct](CODE_OF_CONDUCT.md). Your contribution is published under the [MIT license](LICENSE).

Maintainers: see [RELEASING.md](RELEASING.md).
