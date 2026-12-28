// Tests the package on a running emulator or phone, with the example app and simulated pushes.
// See CONTRIBUTING.md. `node test/device/run.mjs [emulator-5554] [pattern for the tests' names]`
import { execFile } from 'node:child_process';
import { mkdirSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import http from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { promisify } from 'node:util';
import assert from 'node:assert/strict';

const run = promisify(execFile);
const [, , serial = 'emulator-5554', only = ''] = process.argv;
const APP = 'expo.modules.ringalarm.example';
const SHOTS = process.env.SHOTS;
const PIN = '1234';
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

const adb = async (...args) =>
  (await run('adb', ['-s', serial, ...args], { maxBuffer: 64e6, encoding: 'buffer' })).stdout;
const sh = async (command) => (await adb('shell', command)).toString();
const quote = (text) => `'${text.replaceAll("'", `'\\''`)}'`;

/** Tries until `check` gives something true, and fails with `what` when it never does. */
async function until(what, check, ms = 12_000) {
  const end = Date.now() + ms;
  let last;
  do {
    last = await check();
    if (last) return last;
    await sleep(250);
  } while (Date.now() < end);
  throw new Error(`never happened: ${what}`);
}

// The server: gives TestApp.js its next call, and gets the package's events.

let current = null; // the call that waits for its result
let number = 0;
let events = [];
let answer = () => ({ code: 200 });
const read = async (req) => {
  let text = '';
  for await (const part of req) text += part;
  return JSON.parse(text || 'null');
};
const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://localhost');
  if (url.pathname === '/next') {
    const isNew = () => current && current.number > Number(url.searchParams.get('after'));
    for (let i = 0; i < 40 && !isNew(); i++) await sleep(25);
    return res.end(JSON.stringify(isNew() ? current : {}));
  }
  const body = await read(req);
  if (url.pathname === '/result') {
    if (current?.number === body.number) current.done(body);
    return res.end('{}');
  }
  if (req.url === '/moved') {
    events.push({ event: 'followed a redirect', headers: req.headers });
    return res.end('{}');
  }
  const { code, wait = 0, json = {}, headers = {} } = answer(body);
  events.push({ ...body, headers: req.headers, code });
  await sleep(wait);
  res.writeHead(code, headers).end(JSON.stringify(json));
});
/** Calls a function of the package in the app, which has to run. */
async function js(call, ...args) {
  const result = await Promise.race([
    new Promise((done) => (current = { number: ++number, call, args, done })),
    sleep(20_000).then(() => ({ error: `the app did not answer to ${call}()` })),
  ]);
  current = null;
  if (result.error) throw new Error(result.error);
  return result.value;
}

// The phone

const openApp = async () => {
  await sh(`am start -W -n ${APP}/.MainActivity`);
  await js('isSupported');
};
const home = () => sh('input keyevent HOME');
const pid = async () => (await sh(`pidof ${APP} || true`)).trim();
/** Like Android does with an app that nobody uses: not the same as "Force stop". */
async function closeApp() {
  await home();
  await until('the app is gone', async () => {
    await sh(`am kill ${APP}`);
    return !(await pid());
  });
}
let testBegan = 0;
/** `sentAt` counts from the start of the test: a phone remembers older stops, also after reset(). */
async function push(alert, { urgent = true } = {}) {
  if (alert.sentAt) alert = { ...alert, sentAt: testBegan + alert.sentAt };
  // Google Play services gives an app this permission with a high priority message.
  if (urgent) await sh(`cmd deviceidle tempwhitelist -d 10000 ${APP}`);
  const text = typeof alert === 'string' ? alert : JSON.stringify(alert);
  await sh(
    `am broadcast --receiver-foreground -n ${APP}/expo.modules.ringalarm.RingPushReceiver ` +
      `-a com.google.android.c2dm.intent.RECEIVE --es ringAlarm ${quote(text)}`
  );
}

const sounds = async () =>
  (await sh('dumpsys audio')).split('\n').filter((l) => /state:started.*USAGE_ALARM/.test(l) && !/mutedState:(?!none)/.test(l)).length;
const rings = () => until('it rings', async () => (await sounds()) > 0);
const quiet = () => until('it is quiet', async () => (await sounds()) === 0);
const vibration = async () => (await sh('dumpsys vibrator_manager')).match(/CurrentVibration:\n([\s\S]*?)\n\s*(NextVibration|Next)/)?.[1] ?? '';
const volume = async () => Number((await sh('dumpsys audio')).match(/- STREAM_ALARM:[\s\S]*?streamVolume:(\d+)/)[1]);
async function notifications() {
  const text = (await sh('dumpsys notification --noredact')).split('Notification List:')[1] ?? '';
  return text
    .split('NotificationRecord(')
    .filter((r) => r.includes(`pkg=${APP}`))
    .map((r) => ({
      id: Number(r.match(/ id=(\d+)/)[1]),
      title: r.match(/android\.title=\w+ \((.*)\)/)?.[1],
      sub: r.match(/android\.subText=\w+ \((.*)\)/)?.[1],
      buttons: [...r.matchAll(/^\s+\[\d\] "(.*)" ->/gm)].map((m) => m[1]),
      fullScreen: /fullscreenIntent=PendingIntent/.test(r),
      visibility: r.match(/ vis=(\w+)/)?.[1],
      text: r,
    }));
}
const RINGING = 58101;
const SYSTEM_SOUND = 58102;
const QUIET = 58103;
const notification = (id) => until(`notification ${id}`, async () => (await notifications()).find((n) => n.id === id));

const READER = '/data/local/tmp/ring-alarm-screen.jar';
async function installReader() {
  const sdk = process.env.ANDROID_HOME;
  if (!sdk) throw new Error('set ANDROID_HOME to the Android SDK');
  const newest = (folder) => join(sdk, folder, readdirSync(join(sdk, folder)).sort((x, y) => x.localeCompare(y, 'en', { numeric: true })).at(-1));
  const out = mkdtempSync(join(tmpdir(), 'ring-alarm-'));
  const jar = join(newest('platforms'), 'android.jar');
  await run('javac', ['-nowarn', '-source', '11', '-target', '11', '-cp', jar, '-d', out, join(import.meta.dirname, 'Screen.java')]);
  await run(join(newest('build-tools'), 'd8'), ['--lib', jar, '--output', join(out, 'screen.jar'), join(out, 'Screen.class')]);
  await adb('push', join(out, 'screen.jar'), READER);
  rmSync(out, { recursive: true });
}
/** What rings. An app that targets Android 17 lets the system play it while the app is not visible. */
const ringing = () =>
  until('the ringing notification', async () =>
    (await notifications()).find((n) => n.id === RINGING || (systemMayPlay && n.id === SYSTEM_SOUND)));
async function screen() {
  const text = await sh(`CLASSPATH=/system/framework/uiautomator.jar:${READER} app_process / Screen 2>/dev/null || true`);
  return JSON.parse(text.trim() || '[]');
}
const ringScreen = async () => (await sh('dumpsys activity activities')).match(/(topResumedActivity|ResumedActivity).*RingActivity/) !== null;
const showsRing = () => until('the full screen', ringScreen);
const showsNoRing = () => until('no full screen', async () => !(await ringScreen()));
const texts = async () => (await screen()).filter((n) => n.app === APP).map((n) => n.text).filter(Boolean);
const shows = (...wanted) =>
  until(`on the screen: ${wanted}`, async () => {
    const all = await texts();
    return wanted.every((w) => all.some((t) => t.includes(w)));
  }, 30_000); // reading the screen is slow on a busy computer
async function tap(label) {
  const node = await until(`"${label}" to tap`, async () => {
    const found = (await screen()).filter((n) => (label instanceof RegExp ? label.test(n.text) : n.text === label));
    return found.find((n) => n.clickable) ?? found[0];
  });
  await sh(`input tap ${node.x} ${node.y}`);
}
async function tapNotification(label) {
  await sh('cmd statusbar expand-notifications');
  await sleep(900);
  const find = async () => (await screen()).find((n) => n.text.toLowerCase() === label.toLowerCase());
  let node = await find();
  if (!node) {
    const more = (await screen()).find((n) => n.text === 'Expand');
    if (more) await sh(`input tap ${more.x} ${more.y}`);
    node = await until(`"${label}" in the notification`, find);
  }
  await sh(`input tap ${node.x} ${node.y}`);
}
async function shot(name) {
  if (!SHOTS) return;
  mkdirSync(SHOTS, { recursive: true });
  writeFileSync(`${SHOTS}/${name}.png`, await adb('exec-out', 'screencap', '-p'));
}
const hasBanner = async (title) => (await screen()).some((n) => n.text === title);
const banner = (title) => until(`a banner "${title}"`, () => hasBanner(title), 20_000);
const noBanner = (title) => until(`no banner "${title}"`, async () => !(await hasBanner(title)), 20_000);
/** The screen changes colours a little, so nearly the same is good enough. */
async function hasColor(x, y, color) {
  const raw = await adb('exec-out', 'screencap');
  const width = raw.readUInt32LE(0);
  const at = raw.length - width * raw.readUInt32LE(4) * 4 + (y * width + x) * 4;
  const wanted = Buffer.from(color.slice(1), 'hex');
  assert.ok(wanted.every((part, i) => Math.abs(part - raw[at + i]) < 6), `${raw.subarray(at, at + 3).toString('hex')} is not ${color}`);
}
/** Until it is really off, Android shows a banner instead of the full screen. */
const screenOff = async () => {
  await sh('input keyevent SLEEP');
  await until('the screen is off', async () => /mWakefulness=(Asleep|Dozing)/.test(await sh('dumpsys power')));
  await sleep(500);
};
const lock = async () => {
  await screenOff();
  await until('locked', async () => /mDreamingLockscreen=true|isKeyguardShowing=true|KeyguardShowing=true/.test(await sh('dumpsys window')));
};
const typePin = async () => {
  await sleep(1200);
  await sh(`input text ${PIN}`);
  await sh('input keyevent ENTER');
};
const isLocked = async () => /KeyguardShowing=true/.test(await sh('dumpsys window | grep -i KeyguardShowing'));
const unlock = async () => {
  await sh('input keyevent WAKEUP');
  await sh('wm dismiss-keyguard');
  if (await isLocked()) await typePin();
  await until('unlocked', async () => !(await isLocked()));
};
const event = (name, id) => until(`event ${name}`, () => events.find((e) => e.event === name && (!id || e.id === id)));
const withServer = (options = {}) =>
  js('configure', { server: { url: 'http://localhost:8099/events', headers: { Authorization: 'Bearer phone-1' }, ...options } });

const accept = { id: 'accept', label: 'Accept', icon: 'check', color: '#15803D' };
const reject = { id: 'reject', label: 'Reject', icon: 'close', color: '#B91C1C' };

const tests = {
  async 'a push of version 0.1 rings a closed app, and "stop" ends it'() {
    await closeApp();
    await push({ action: 'ring', id: 'a', title: 'Order A', body: "It's 2 × “tea”", sentAt: 100, priority: 1, timeoutMs: 60000 });
    await rings();
    const n = await ringing();
    assert.equal(n.title, 'Order A');
    assert.deepEqual(n.buttons, ['Silence', 'Open']);
    assert.match(await vibration(), /running/);
    await push({ action: 'stop', id: 'a', sentAt: 200 });
    await quiet();
    assert.deepEqual(await notifications(), []);
    await push({ id: 'a', title: 'late', sentAt: 150 });
    await sleep(1500);
    assert.equal(await sounds(), 0, 'a late ring does not undo a stop');
    await push({ id: 'a', title: 'again', sentAt: 300 });
    await rings();
    await push({ action: 'stopAll', sentAt: 250 });
    await sleep(1000);
    assert.equal(await sounds(), 1, 'stopAll leaves what was sent later');
    await push({ action: 'stopAll', sentAt: 400 });
    await quiet();
  },
  async 'JS is told about a change, not about a repeated push'() {
    await openApp();
    await push({ id: 'c', title: 'Order', sentAt: 100 });
    await rings();
    await sleep(1500);
    const before = await js('changes');
    assert.ok(before > 0, 'a new alert is a change');
    for (const sentAt of [200, 300]) await push({ id: 'c', title: 'Order', sentAt });
    await sleep(1500);
    assert.equal(await js('changes'), before, 'the same alert again is not');
    await push({ id: 'c', title: 'Order for two', sentAt: 400 });
    await until('another title is a change', async () => (await js('changes')) > before);
    const titled = await js('changes');
    await push({ action: 'stop', id: 'c', sentAt: 500 });
    await quiet();
    await until('a stop is a change', async () => (await js('changes')) > titled);
  },
  async 'broken and huge pushes do nothing bad'() {
    await closeApp();
    for (const bad of ['{', '[]', '""', 'null', '{}', '{"id":""}', '{"action":"format","id":"x"}']) await push(bad);
    await sleep(800);
    assert.equal(await sounds(), 0);
    await push({
      id: 'x', title: null, body: 7, details: { a: 1 }, buttons: [null, 'x', { id: 'y' }, { label: 'z' }], vibrate: [0, 0],
      color: 'red-ish', sound: '../../secret', priority: 'high', timeoutMs: 'soon', data: 'x'.repeat(50), fadeInMs: -4,
    });
    await rings();
    assert.deepEqual((await ringing()).buttons, ['Silence', 'Open']);
    await push({ id: 'big', title: 't'.repeat(1000), body: 'b'.repeat(3000), details: Array(40).fill('d'.repeat(90)), priority: 9, data: { a: 'x'.repeat(5000) } });
    await openApp();
    const [big] = await js('getAlerts');
    assert.equal(big.id, 'big');
    assert.ok(big.title.length <= 300 && big.body.length <= 1000 && big.details.length <= 10 && !big.data);
    assert.ok(!(await sh('logcat -d -b crash')).includes(APP), 'no crash');
  },
  async 'every text, colour and button is on the screen'() {
    await screenOff();
    await push({
      id: 's', title: 'Table 7', body: 'Two guests wait', label: 'New booking', details: ['Asha', '₹ 420'], buttons: [accept, reject],
      silenceLabel: 'Later', openLabel: 'View', waitingLabel: 'Since', backgroundColor: '#FFF7ED', textColor: '#7C2D12',
    });
    await showsRing();
    await shows('Table 7', 'Two guests wait', 'New booking', 'Asha', '₹ 420', 'Accept', 'Reject', 'Later', 'View', 'Since 00:');
    await shot('light');
    await hasColor(40, 1200, '#FFF7ED');
    const button = await until('the button', async () => (await screen()).find((n) => n.text === 'Accept' && n.clickable));
    await hasColor(button.left + 40, button.y, '#15803D');
    await push({ id: 's', title: 'Table 8', color: '#1D4ED8', buttons: [{ id: 'ok', label: 'OK' }], showSilence: false, showOpen: false });
    await shows('Table 8', 'OK');
    const all = await texts();
    assert.ok(!all.includes('Silence') && !all.includes('Open') && !all.includes('Asha'), String(all));
    await shot('one-button');
    await push({ id: 's', title: 'No way out', showSilence: false, showOpen: false });
    await shows('No way out', 'Silence'); // something must end the noise
  },
  async 'a button works while the app is closed, and JS hears about it later'() {
    await closeApp();
    await push({ id: 'b', title: 'Job', buttons: [accept, reject], data: { order: 7 } });
    await rings();
    await tapNotification('Reject');
    await quiet();
    await openApp();
    const [action, ...rest] = await js('takeActions');
    assert.deepEqual(rest, []);
    assert.deepEqual({ ...action, at: 0 }, { id: 'b', action: 'button', button: 'reject', data: { order: 7 }, at: 0 });
    assert.ok(Math.abs(action.at - Date.now()) < 120_000);
    assert.deepEqual(await js('takeActions'), []);
  },
  async 'waitForServer rings on until the server agrees'() {
    await withServer();
    await closeApp();
    const buttons = [{ ...accept, waitForServer: true }, reject];
    answer = ({ event }) => (event === 'button' ? { code: 500, wait: 2500 } : { code: 200 });
    await screenOff();
    await push({ id: 'w', title: 'Ride', buttons, data: { ride: 1 } });
    await showsRing();
    await tap('Accept');
    await event('button', 'w');
    await sleep(300);
    const waiting = (await screen()).filter((n) => n.clickable && ['Accept', 'Reject'].includes(n.text));
    assert.ok(waiting.every((n) => !n.enabled), 'one answer at a time');
    await shot('waiting');
    await shows('That did not work. Try again.');
    await shot('failed');
    assert.equal(await sounds(), 1, 'still rings after an error');

    answer = ({ event }) => (event === 'button' ? { code: 503, json: { message: 'Closed for a minute' } } : { code: 200 });
    await tap('Accept');
    await shows('Closed for a minute');

    answer = () => ({ code: 200 });
    events = [];
    await tap('Accept');
    await quiet();
    const sent = await event('button', 'w');
    assert.equal(sent.button, 'accept');
    assert.deepEqual(sent.data, { ride: 1 });
    assert.equal(sent.headers.authorization, 'Bearer phone-1');
    await sleep(1000);
    assert.equal(events.filter((e) => e.event === 'button').length, 1, 'sent once');

    answer = ({ event }) => (event === 'button' ? { code: 409, json: { message: 'Ravi took it' } } : { code: 200 });
    await push({ id: 'w2', title: 'Ride 2', buttons });
    await rings();
    await tapNotification('Accept');
    await quiet();
    await openApp();
    const actions = await js('takeActions');
    assert.deepEqual(actions.map((a) => [a.id, a.action, a.message]), [['w', 'button', undefined], ['w2', 'refused', 'Ravi took it']]);
  },
  async 'without internet a waiting button fails, and other events arrive later'() {
    await withServer();
    await closeApp();
    await adb('reverse', '--remove', 'tcp:8099');
    try {
      await push({ id: 'n', title: 'Offline', buttons: [{ ...accept, waitForServer: true }] });
      await rings();
      await tapNotification('Accept');
      await until('the reason', async () => (await ringing()).text.includes('That did not work'));
      // Opening the notifications ends a sound that the system plays.
      if (!systemMayPlay) assert.equal(await sounds(), 1);
      await tapNotification('Silence');
      await quiet();
      assert.deepEqual(events, []);
      await closeApp();
    } finally {
      await connect();
    }
    // WorkManager starts the closed app by itself.
    await sh(`cmd jobscheduler run -f ${APP} 0 >/dev/null 2>&1 || true`);
    await until('the events', () => events.length >= 3, 45_000);
    assert.deepEqual(events.map((e) => e.event), ['received', 'ringing', 'silence']);
    assert.equal(new Set(events.map((e) => e.eventId)).size, 3);
  },
  async 'a button can unlock the phone and open the app'() {
    await openApp();
    await js('takeActions');
    await sh(`locksettings set-pin ${PIN}`);
    try {
      await lock();
      await push({ id: 'u', title: 'Locked', body: 'secret body', details: ['secret line'], private: true, url: 'ringalarmexample://orders/9',
        buttons: [{ ...accept, unlock: true, opensApp: true, url: 'ringalarmexample://orders/9/accept' }] });
      await showsRing();
      await shows('Locked', 'Accept');
      assert.ok(!(await texts()).join().includes('secret'), 'private while locked');
      await shot('private');
      assert.equal((await ringing()).visibility, 'PRIVATE');
      await tap('Accept');
      await sleep(1500);
      assert.equal(await sounds(), 1, 'rings until it is really unlocked');
      await typePin();
      await quiet();
      await until('the link', async () => (await js('links')).includes('ringalarmexample://orders/9/accept'));
      assert.deepEqual((await js('takeActions')).map((a) => [a.id, a.action, a.button]), [['u', 'button', 'accept']]);
    } finally {
      await unlock().catch(() => {});
      await sh(`locksettings clear --old ${PIN}`);
    }
  },
  async 'Open opens the link, and only in this app'() {
    await closeApp();
    await screenOff();
    await push({ id: 'o', title: 'Open me', url: 'ringalarmexample://chat/3' });
    await showsRing();
    await tap('Open');
    await quiet();
    await until('the link', async () => (await js('links')).includes('ringalarmexample://chat/3'));
    await push({ id: 'o2', title: 'Elsewhere', url: 'https://example.com/' });
    await rings();
    await tapNotification('Open');
    await quiet();
    assert.match(await sh('dumpsys activity activities | grep -m1 ResumedActivity'), new RegExp(APP));
  },
  async 'Silence pauses with snoozeMs, and rings again by itself'() {
    await openApp();
    await js('ring', { id: 'z', title: 'Snooze', snoozeMs: 9000 });
    await rings();
    await home();
    await tapNotification('Silence');
    await quiet();
    assert.equal((await notification(QUIET)).title, 'Snooze');
    await push({ id: 'z', title: 'Snooze', snoozeMs: 9000 }); // a repeated push keeps the pause
    await sleep(1000);
    assert.equal(await sounds(), 0);
    await until('it rings again', async () => (await sounds()) > 0, 75_000);
    await push({ action: 'stop', id: 'z' });
    await quiet();
  },
  async 'a persistent alert rings on after Open and a lower volume, until its button'() {
    await openApp();
    await js('takeActions');
    await js('configure', { volume: 80 });
    await closeApp();
    await screenOff();
    await push({ id: 'k', title: 'Answer me', persistent: true, buttons: [accept] });
    await showsRing();
    await shows('Answer me', 'Accept', 'Open');
    assert.ok(!(await texts()).includes('Silence'), 'without snoozeMs there is no pause');
    await tap('Open');
    await showsNoRing();
    await openApp();
    await rings();
    const loud = await volume();
    await sh('cmd audio set-volume 4 1');
    await until('the volume comes back', async () => (await volume()) === loud, 15_000);
    await js('silence', 'k');
    await sleep(800);
    assert.equal(await sounds(), 1, 'silence() cannot end it');
    await tapNotification('Accept');
    await quiet();
    assert.deepEqual((await js('takeActions')).map((x) => [x.id, x.action, x.button]), [['k', 'open', undefined], ['k', 'button', 'accept']]);
    await push({ id: 'k2', title: 'Nobody', persistent: true, timeoutMs: 9000 });
    await rings();
    await until('its time runs out', async () => (await sounds()) === 0, 25_000);
  },
  async 'several alerts are listed, and a pause of one ends on time'() {
    await openApp();
    await screenOff();
    const pausing = { persistent: true, snoozeMs: 12_000, silenceLabel: 'Pause', buttons: [accept] };
    await push({ id: 'm1', title: 'First', body: 'one', ...pausing });
    await push({ id: 'm2', title: 'Second', body: 'two', ...pausing });
    await showsRing();
    await shows('First', 'Second', 'Pause');
    await shot('several');
    assert.match((await ringing()).text, /First[\s\S]*Second|Second[\s\S]*First/);
    await js('silence', 'm1');
    const until1 = (await js('getAlerts')).find((x) => x.id === 'm1').snoozedUntil;
    assert.ok(until1 > Date.now() && until1 < Date.now() + 13_000);
    assert.deepEqual(await js('getRingingIds'), ['m2']);
    assert.equal(await sounds(), 1, 'the other one rings on');
    await js('stop', 'm2');
    await quiet();
    await push({ id: 'm1', title: 'First', ...pausing }); // a repeated push keeps the pause
    await until('it rings again', async () => (await sounds()) > 0, 20_000);
    const late = Date.now() - until1;
    assert.ok(late > -1500 && late < 4000, `${late} ms after the pause`);
    await push({ action: 'stop', id: 'm1' });
    await quiet();
  },
  async 'silenceUntil keeps the phone quiet, except for ignoreSilence'() {
    await openApp();
    await js('ring', { id: 'q', title: 'Before' });
    await rings();
    await js('silenceUntil', Date.now() + 3600_000);
    await quiet();
    assert.ok((await js('getSilencedUntil')) > Date.now());
    await push({ id: 'q2', title: 'During', priority: 2 });
    await until('both in one notification', async () => (await notification(QUIET)).sub === '+1');
    assert.deepEqual((await js('getAlerts')).map((a) => [a.id, a.isRinging]), [['q2', false], ['q', false]]);
    await push({ id: 'fire', title: 'Fire', ignoreSilence: true });
    await rings();
    assert.deepEqual(await js('getRingingIds'), ['fire']);
    await js('stop', 'fire');
    await quiet();
    await js('silenceUntil', 0);
    await rings();
    assert.equal(await js('getSilencedUntil'), null);
    assert.deepEqual(await js('getRingingIds'), ['q2', 'q']);
  },
  async 'timeout ends it, also while silenced, and countdown shows the time left'() {
    await withServer({ events: ['timeout'] });
    await screenOff();
    await push({ id: 't', title: 'Short', timeoutMs: 14000, countdown: true, startedAt: Date.now() - 2000 });
    await showsRing();
    await shows('Time left 00:');
    await shot('countdown');
    await until('quiet', async () => (await sounds()) === 0, 25_000);
    await event('timeout', 't');
    assert.ok(events.every((e) => e.event === 'timeout'), '"events" chooses');
    await showsNoRing();
    assert.deepEqual((await js('takeActions')).map((a) => a.action), ['timeout']);
    assert.equal(await js('ring', { id: 'old', title: 'Too old', startedAt: Date.now() - 700_000 }), false);
  },
  async 'a phone with a wrong clock rings, and stops in time'() {
    // Instead of the phone's clock, the server's is changed. That is the same for the phone.
    const hour = 3600_000;
    const serverIs = async (ms) => {
      answer = () => ({ code: 200, headers: { Date: new Date(Date.now() + ms).toUTCString() } });
      await js('checkIn');
    };
    try {
      await withServer({ events: ['timeout'] });
      await serverIs(-hour); // the phone is an hour ahead
      await closeApp(); // it is remembered
      await push({ id: 'over', title: 'Over', startedAt: Date.now() - hour - 40_000, timeoutMs: 30_000 });
      await sleep(1000);
      assert.equal(await sounds(), 0, 'what is over by the server\'s clock does not ring');
      await push({ id: 'ahead', title: 'Ahead', startedAt: Date.now() - hour - 5000, timeoutMs: 40_000 });
      await rings();
      await openApp();
      const [alert] = await js('getAlerts');
      assert.ok(Math.abs(Date.now() - 5000 - alert.startedAt) < 60_000, 'startedAt is in the phone\'s time');
      await until('it stops in time', async () => (await sounds()) === 0, 60_000);
      await serverIs(hour); // the phone is an hour behind
      await push({ id: 'behind', title: 'Behind', startedAt: Date.now() + hour - 5000, timeoutMs: 20_000 });
      await rings();
      await until('it stops in time', async () => (await sounds()) === 0, 40_000);
      await js('ring', { id: 'own', title: 'From JS', startedAt: Date.now() - 5000, timeoutMs: 60_000 });
      await rings(); // the app's own times are the phone's
    } finally {
      await openApp();
      await withServer();
      await serverIs(0);
    }
    const startedAt = Date.now() - 5000;
    await push({ id: 'right', title: 'Right', startedAt });
    await rings();
    assert.equal((await js('getAlerts')).find((a) => a.id === 'right').startedAt, startedAt, 'a right clock changes nothing');
  },
  async 'bannerInApp: false keeps the banner off the app only while it is open'() {
    await openApp();
    await push({ id: 'usual', title: 'Usual' });
    await banner('Usual');
    await js('stopAll');
    await quiet();
    await js('configure', { defaults: { bannerInApp: false } });
    await sleep(3000);
    await push({ id: 'n', title: 'No banner' });
    await rings();
    await sleep(2500);
    await shot('no-banner');
    await noBanner('No banner');
    assert.equal((await ringing()).id, RINGING, 'it is still in the notifications');
    await home();
    await banner('No banner');
    assert.equal(await sounds(), 1);
    await shot('banner-outside');
    await openApp();
    await noBanner('No banner');
    assert.equal(await sounds(), 1, 'rings on');
    await screenOff();
    await until('the full screen is allowed again', async () => (await ringing()).fullScreen);
    assert.equal(await sounds(), 1, 'rings on');
    await push({ action: 'stopAll' });
    await quiet();
    await unlock();
    await closeApp();
    await push({ id: 'c', title: 'Closed app' });
    await rings();
    await banner('Closed app');
    await openApp();
    await noBanner('Closed app');
    await rings();
  },
  async 'defaults: the alert wins, then configure()'() {
    await openApp();
    await js('configure', { defaults: { silenceLabel: 'Mute', color: '#7C3AED', buttons: [accept], timeoutMs: 0, vibrate: false } });
    await closeApp();
    await push({ id: 'd', title: 'Defaults' });
    await rings();
    let n = await ringing();
    assert.deepEqual(n.buttons, ['Accept', 'Mute', 'Open']);
    assert.match(n.text, /color=0xff7c3aed/i);
    assert.ok(!/running/.test(await vibration()), 'no vibration');
    await push({ id: 'd', title: 'Own', silenceLabel: 'Hush', buttons: [], showOpen: false });
    n = await until('the update', async () => (await notifications()).find((x) => x.title === 'Own'));
    assert.deepEqual(n.buttons, ['Hush']);
    await openApp();
    assert.equal((await js('getAlerts'))[0].timeoutMs, 0);
    await js('configure', { defaults: null });
    await js('ring', { id: 'd', title: 'Plain' });
    n = await until('the update', async () => (await notifications()).find((x) => x.title === 'Plain'));
    assert.deepEqual(n.buttons, ['Silence', 'Open']);
  },
  async 'fullScreen: false only notifies, and priority decides what shows'() {
    await openApp();
    await push({ id: 'low', title: 'Low', fullScreen: false });
    await rings();
    assert.equal((await ringing()).fullScreen, false);
    await push({ id: 'high', title: 'High', priority: 5 });
    const n = await until('the higher one', async () => (await notifications()).find((x) => x.title === 'High'));
    assert.equal(n.sub, '+1');
    assert.equal(n.fullScreen, true);
    assert.deepEqual(await js('getRingingIds'), ['high', 'low']);
    await js('stopAll');
    await quiet();
  },
  async 'the volume is raised, chosen and put back, also when Android ends the app'() {
    await openApp();
    await js('configure', { volume: null });
    await sh('cmd audio set-volume 4 1');
    await js('ring', { id: 'v', title: 'Volume' });
    await rings();
    await until('minVolume, 0.5 of 7', async () => (await volume()) === 4);
    await js('configure', { volume: 100 });
    await until('louder at once', async () => (await volume()) === 7);
    assert.equal(await js('getVolume'), 100);
    await js('stop', 'v');
    await until('put back', async () => (await volume()) === 1);
    await assert.rejects(js('configure', { volume: 101 }), /volume/);
    await js('configure', { volume: null });
    assert.equal(await js('getVolume'), null);
    // The service comes back by itself, and still knows the volume from before the ring.
    await js('ring', { id: 'v2', title: 'Killed' });
    await until('raised', async () => (await volume()) === 4);
    const before = await pid();
    await sh(`am crash ${APP}`);
    await until('a new process', async () => (await pid()) && (await pid()) !== before, 30_000);
    await rings();
    await push({ action: 'stop', id: 'v2' });
    await until('put back after the crash', async () => (await volume()) === 1);
  },
  async 'silent mode does not matter, fade in and own vibration work'() {
    await openApp();
    await sh('cmd audio set-ringer-mode SILENT');
    try {
      await js('ring', { id: 'f', title: 'Fade', fadeInMs: 4000, vibrate: [0, 111, 222, 333], sound: 'chime' });
      await rings();
      assert.match(await vibration(), /111[\s\S]*222[\s\S]*333/);
    } finally {
      await sh('cmd audio set-ringer-mode NORMAL');
    }
  },
  async 'a low priority push still rings, through the system'() {
    await openApp();
    await withServer();
    await closeApp();
    await sh(`cmd deviceidle tempwhitelist -r ${APP}`);
    await push({ id: 'p', title: 'Not urgent', buttons: [accept], timeoutMs: 15000 }, { urgent: false });
    await rings();
    const n = await notification(SYSTEM_SOUND);
    assert.deepEqual(n.buttons, ['Accept', 'Silence', 'Open']);
    await event('ringing', 'p');
    await until('it times out without the service', async () => (await notifications()).length === 0, 90_000);
    await quiet();
  },
  async 'two low priority pushes at once still ring'() {
    await openApp();
    await closeApp();
    await sh(`cmd deviceidle tempwhitelist -r ${APP}`);
    await Promise.all(['a', 'b'].map((id) => push({ id, title: `Order ${id}` }, { urgent: false })));
    await notification(SYSTEM_SOUND);
    await sleep(4000);
    assert.ok((await sounds()) > 0);
    await push({ action: 'stopAll' });
    await quiet();
  },
  async 'check-in reports the phone and takes over the list'() {
    await openApp();
    await js('ring', { id: 'mine', title: 'From JS' });
    await push({ id: 'gone', title: 'Handled elsewhere' });
    await rings();
    answer = ({ event }) => ({ code: 200, json: event === 'checkIn' ? { alerts: [{ id: 'missed', title: 'Missed push' }] } : {} });
    await withServer({ checkInMinutes: 15 });
    const sent = await event('checkIn');
    assert.deepEqual(sent.alerts.toSorted(), ['gone', 'mine']);
    assert.equal(sent.status.notifications, true);
    assert.ok(Array.isArray(sent.status.problems) && sent.status.model);
    await until('the new list', async () => (await js('getRingingIds')).toSorted().join() === 'mine,missed');
    assert.match(await sh(`dumpsys jobscheduler ${APP}`), /RingCheckIn|SystemJobService/);
    answer = () => ({ code: 200, json: {} });
    assert.equal(await js('checkIn'), true);
    assert.equal((await js('getAlerts')).length, 2, 'no list in the answer changes nothing');
    answer = () => ({ code: 200, json: { alerts: [] } });
    await js('checkIn');
    assert.deepEqual((await js('getAlerts')).map((a) => a.id), ['mine']);
  },
  async 'the server can sign the phone out, and reset() forgets everything'() {
    await openApp();
    await withServer();
    await js('configure', { volume: 60, defaults: { snoozeMs: 1000 } });
    answer = ({ event }) => (event === 'checkIn' ? { code: 401, json: { signedOut: true } } : { code: 200 });
    await js('ring', { id: 'r', title: 'Bye' });
    await rings();
    await js('checkIn');
    await quiet();
    assert.deepEqual([await js('getAlerts'), await js('takeActions')], [[], []]);
    events = [];
    assert.equal(await js('checkIn'), false);
    await js('ring', { id: 'r2', title: 'After' });
    await rings();
    await sleep(800);
    assert.deepEqual(events, [], 'nothing is sent after signing out');
    await js('reset');
    await quiet();
    assert.equal(await js('getVolume'), 60);
  },
  async 'unsafe server settings are refused, and redirects are not followed'() {
    await openApp();
    const refused = (server, why) => assert.rejects(js('configure', { server }), why);
    const files = await sh(`run-as ${APP} ls shared_prefs 2>&1 || true`);
    const isDebuggable = files.includes('expo_ring_alarm.xml');
    if (!isDebuggable) await refused({ url: 'http://example.com/x' }, /https/);
    await refused({ url: 'file:///data/x' }, /https/);
    await refused({ url: 'not a url' }, /expo-ring-alarm/);
    await refused({ url: 'https://me:pass@example.com/' }, /server\.headers/);
    await refused({ url: 'https://example.com', headers: { 'X-A': 'a\r\nX-B: b' } }, /header/);
    await refused({ url: 'https://example.com', headers: { 'X A': 'a' } }, /header/);
    await refused({ url: '' }, /required/);
    answer = () => ({ code: 302, headers: { Location: 'http://localhost:8099/moved' } });
    await withServer();
    await js('checkIn');
    assert.deepEqual(events.map((e) => e.event), ['checkIn']);
    const log = await sh('logcat -d');
    assert.ok(!log.includes('phone-1') && !log.includes('Bearer'), 'the key is not in the log');
    if (isDebuggable) {
      const stored = await sh(`run-as ${APP} cat shared_prefs/expo_ring_alarm.xml`);
      assert.match(stored, /name="server"/);
      assert.ok(!/phone-1|Bearer|localhost/.test(stored), 'the address and key are encrypted');
      console.log('        (checked the stored file)');
    }
  },
  async 'ring() and stop() at once do not crash the app'() {
    await openApp();
    const before = await pid();
    assert.equal(await js('ringThenStop', 5), 5);
    await sleep(1000);
    assert.equal(await pid(), before, 'the same process');
    await quiet();
    await js('ring', { id: 'next', title: 'Next' });
    await rings();
  },
  async 'an old or repeated push does not undo a newer one'() {
    await openApp();
    const order = { id: 'o', title: 'New', sentAt: 300 };
    await push(order);
    await rings();
    await push({ ...order, title: 'Old', sentAt: 200 });
    await push({ action: 'stop', id: 'o', sentAt: 200 });
    await sleep(1000);
    assert.deepEqual((await js('getAlerts')).map((a) => a.title), ['New']);
    for (const end of ['silence', 'stop', 'stopAll']) {
      await js(end, 'o');
      await quiet();
      await push(order); // Firebase can deliver the same push twice
      await sleep(1000);
      assert.equal(await sounds(), 0, `the same push after ${end}()`);
      order.sentAt += 100;
      await push(order);
      await rings();
    }
    await push({ action: 'stop', id: 'o', sentAt: order.sentAt });
    await quiet();
  },
  async 'after reset() an old push does not ring for the next person'() {
    await openApp();
    for (const end of [() => js('stop', 'x'), () => js('reset')]) {
      await push({ id: 'x', title: 'Of the last person', sentAt: 100 });
      await end();
      await quiet();
    }
    await js('reset');
    await push({ id: 'x', title: 'Late', sentAt: 100 });
    await sleep(1000);
    assert.equal(await sounds(), 0);
    await push({ id: 'x', title: 'New', sentAt: 200 });
    await rings();
  },
  async 'a backup brings no old alert and no old volume to another phone'() {
    const apk = '/data/local/tmp/ring-alarm-again.apk';
    await openApp();
    await sh('cmd audio set-volume 4 1');
    await js('configure', { volume: 80 });
    await push({ id: 'b', title: 'From the old phone', timeoutMs: 0 });
    await rings();
    await sh('bmgr enable true; settings put secure backup_local_transport_parameters is_encrypted=true');
    const transport = (await sh('bmgr list transports')).match(/\* (\S+)/)?.[1];
    await sh('bmgr transport com.android.localtransport/.LocalTransport');
    try {
      await home();
      assert.match(await sh(`bmgr backupnow ${APP}`), /Success/);
      await sh(`cp $(pm path ${APP} | head -1 | cut -d: -f2) ${apk}; pm uninstall ${APP}; cmd audio set-volume 4 5; pm install ${apk}`);
      await sh(`bmgr restore 1 ${APP}; pm grant ${APP} android.permission.POST_NOTIFICATIONS`);
      await openApp();
      assert.equal(await js('getVolume'), 80, 'the backup is there');
      assert.deepEqual(await js('getAlerts'), []);
      assert.equal(await volume(), 5);
    } finally {
      await sh(`rm -f ${apk}; bmgr transport ${transport}`);
    }
  },
  async 'JS is told when the silence changes'() {
    await openApp();
    const before = await js('changes');
    await js('silenceUntil', Date.now() + 60_000);
    await until('told of the start', async () => (await js('changes')) > before);
    const silenced = await js('changes');
    await js('silenceUntil', 0);
    await until('told of the end', async () => (await js('changes')) > silenced);
  },
  async 'it rings on after the app was stopped, and leaves a volume the person chose'() {
    await openApp();
    await sh('cmd audio set-volume 4 1');
    await push({ id: 'k', title: 'Stopped', timeoutMs: 0 });
    await until('raised', async () => (await volume()) === 4);
    await sh(`am stop-app ${APP}`);
    await quiet();
    await sh('cmd audio set-volume 4 5');
    await openApp();
    await rings();
    await js('stop', 'k');
    await quiet();
    await sleep(500);
    assert.equal(await volume(), 5);
    await sh('cmd audio set-volume 4 4');
  },
  async 'it rings on after an update of the app'() {
    await openApp();
    await sh('cmd audio set-volume 4 1');
    await push({ id: 'u', title: 'Update', timeoutMs: 0 });
    await rings();
    await home();
    const apk = '/data/local/tmp/ring-alarm-again.apk';
    await sh(`cp $(pm path ${APP} | head -1 | cut -d: -f2) ${apk}; pm install -r ${apk}; rm ${apk}`);
    await sleep(1500);
    await rings();
    await push({ action: 'stop', id: 'u' });
    await until('put back', async () => (await volume()) === 1);
    await sh('cmd audio set-volume 4 4');
  },
  async 'it rings on after a restart of the phone, also a pause'() {
    await openApp();
    await push({ id: 'b', title: 'Boot', timeoutMs: 0 });
    await rings();
    await push({ id: 'p', title: 'Paused', snoozeMs: 90_000, timeoutMs: 0, priority: 1 });
    await js('silence', 'p');
    // Android saves only after 10 seconds that the app is not "Force stopped" any more.
    await sleep(15_000);
    await adb('reboot');
    await sleep(5000);
    await adb('wait-for-device');
    await until('the start', async () => (await sh('getprop sys.boot_completed').catch(() => '')).trim() === '1', 120_000);
    await connect();
    // Android 15 and newer let only the system play a sound now.
    await until('it rings', async () => (await sounds()) > 0, 60_000);
    assert.ok((await notifications()).some((n) => n.title === 'Boot' && n.id !== QUIET));
    await until('the pause ends', async () => (await notifications()).some((n) => n.title === 'Paused' && n.id !== QUIET), 150_000);
    await openApp(); // now the package may play it itself
    await until('the service', async () => (await notifications()).some((n) => n.id === RINGING));
  },
  async 'a clock that is set back changes no pause and no timeout'() {
    await openApp();
    const move = async (ms) => sh(`cmd alarm set-time ${Number(await sh('date +%s%3N')) + ms}`);
    await sh('cmd time_detector set_auto_detection_enabled false');
    try {
      await js('ring', { id: 'z', title: 'Pause', snoozeMs: 12_000, timeoutMs: 30_000 });
      await rings();
      await js('silence', 'z');
      await quiet();
      await move(-3600_000);
      await until('the pause ends', async () => (await sounds()) > 0, 25_000);
      await until('the time runs out', async () => (await sounds()) === 0, 35_000);
      await move(3600_000);
      await sleep(1000);
      await push({ id: 'f', title: 'Forward', timeoutMs: 60_000 });
      await rings();
      await move(3600_000);
      await sleep(8000);
      assert.ok((await sounds()) > 0, 'its time is not over');
      await move(-3600_000);
    } finally {
      await sh('cmd time_detector set_auto_detection_enabled true');
      await sh(`cmd alarm set-time ${Date.now()}`);
      await sh(`am force-stop ${APP}`); // a JS timer from before now waits an hour
    }
  },
  async 'only the app asks for notifications, and hears the answer'() {
    const permission = 'android.permission.POST_NOTIFICATIONS';
    const asks = async () => /GrantPermissionsActivity/.test(await sh('dumpsys activity activities | grep -m1 ResumedActivity'));
    await sh(`pm revoke ${APP} ${permission}; pm clear-permission-flags ${APP} ${permission} user-set user-fixed`);
    try {
      await openApp();
      await js('ring', { id: 'q', title: 'Quiet' });
      await js('getStatus');
      await sleep(1000);
      assert.equal(await asks(), false, 'the package does not ask by itself');
      await js('stopAll');
      const answerWith = async (label) => {
        const press = async () => {
          await until('the question', asks);
          // Android ignores a tap on a question that has only just appeared.
          for (let i = 0; i < 5 && (await asks()); i++) await sleep(1000).then(() => tap(label));
        };
        return (await Promise.all([js('requestNotificationPermission'), press()]))[0];
      };
      assert.equal(await answerWith(/^Don.+t allow$/), 'denied');
      assert.equal(await answerWith(/^Don.+t allow$/), 'blocked');
      assert.equal(await js('requestNotificationPermission'), 'blocked', 'without a question');
      await sh(`pm clear-permission-flags ${APP} ${permission} user-set user-fixed`);
      assert.equal(await answerWith('Allow'), 'granted');
      assert.equal(await js('requestNotificationPermission'), 'granted');
    } finally {
      await sh(`pm grant ${APP} ${permission}`);
    }
  },
  async 'getStatus follows the phone, and wrong calls are explained'() {
    await openApp();
    const status = await js('getStatus');
    assert.deepEqual([status.notifications, status.autostart, status.needsAutostart], [true, 'notNeeded', false]);
    assert.deepEqual(status.problems.includes('battery'), !status.batteryUnrestricted);
    await sh(`dumpsys deviceidle whitelist +${APP}`);
    await until('no problems', async () => !(await js('getStatus')).problems.includes('battery'));
    await sh(`dumpsys deviceidle whitelist -${APP}`);
    const before = await volume();
    await sh('cmd audio set-volume 4 1');
    await until('the alarm volume', async () => (await js('getStatus')).alarmVolume === 14); // 1 of 7
    await js('ring', { id: 'volume', title: 'Volume' });
    await until('a raised volume', async () => (await volume()) > 1);
    assert.equal((await js('getStatus')).alarmVolume, 14, 'the volume of the person, not of the ring');
    await js('stop', 'volume');
    await sh(`cmd audio set-volume 4 ${before}`);
    await sh(`appops set ${APP} USE_FULL_SCREEN_INTENT deny`);
    await until('full screen problem', async () => (await js('getStatus')).problems.includes('fullScreen'));
    await sh(`appops set ${APP} USE_FULL_SCREEN_INTENT allow`);
    await assert.rejects(js('ring', { id: '', title: 'x' }), /required/);
    await assert.rejects(js('ring', { id: 'x', title: 'x', buttons: [accept, reject, { id: 'c', label: 'C' }] }), /at most 2/);
    await assert.rejects(js('ring', { id: 'x', title: 'x', buttons: [accept, accept] }), /same "id"/);
    assert.equal(await js('openSettings', 'notifications'), true);
    await until('settings', async () => /com\.android\.settings/.test(await sh('dumpsys activity activities | grep -m1 ResumedActivity')));
  },
  // The last one: after Doze an emulator can lose its connection to this test for a while.
  async 'exactAlarms: a pause ends on time once the user allowed it'() {
    await openApp();
    const allow = (mode) => sh(`cmd appops set ${APP} SCHEDULE_EXACT_ALARM ${mode}`);
    await allow('default');
    await openApp();
    const status = await js('getStatus');
    assert.deepEqual([status.exactAlarms, status.problems.includes('exactAlarms')], [false, false]);
    assert.equal(await js('openSettings', 'exactAlarms'), true);
    await until('its settings', async () => /com\.android\.settings/.test(await sh('dumpsys activity activities | grep -m1 ResumedActivity')));
    await sleep(1000);
    await home();
    await sleep(1000);
    try {
      await openApp();
      await js('ring', { id: 'e', title: 'Exact', snoozeMs: 20_000 });
      await rings();
      const from = Date.now();
      await js('silence', 'e');
      await allow('allow'); // also for the pause that runs already
      await until('allowed', async () => (await js('getStatus')).exactAlarms);
      await closeApp();
      await sh('dumpsys battery unplug; input keyevent SLEEP; dumpsys deviceidle force-idle');
      await until('it rings', async () => (await sounds()) > 0, 40_000);
      assert.ok(Date.now() - from < 24_000, `${Date.now() - from} ms`);
    } finally {
      await sh('dumpsys deviceidle unforce; dumpsys battery reset; input keyevent WAKEUP');
      await allow('default');
    }
  },
};

const connect = () => adb('reverse', 'tcp:8099', `tcp:${server.address().port}`);

async function reset() {
  testBegan = Date.now();
  answer = () => ({ code: 200 });
  await unlock();
  await openApp();
  await js('reset');
  await js('configure', { defaults: null, volume: null });
  await quiet();
  await js('takeActions');
  events = [];
  await sleep(2000); // Android still shows the last test's notification for a moment
}

await new Promise((resolve) => server.listen(0, resolve));
await connect();
await installReader();
await sh(`locksettings clear --old ${PIN}`).catch(() => {}); // from a run that was stopped
await sh('wm dismiss-keyguard; input keyevent WAKEUP');
await sh(`pm grant ${APP} android.permission.POST_NOTIFICATIONS; logcat -b all -c; am force-stop ${APP}`);
try {
  await openApp();
} catch {
  console.log('The app does not answer. Build it as CONTRIBUTING.md says, and install it.');
  process.exit(1);
}
const targets = Number((await sh(`dumpsys package ${APP}`)).match(/targetSdk=(\d+)/)[1]);
const systemMayPlay = targets >= 37 && Number(await sh('getprop ro.build.version.sdk')) >= 37;
const failed = [];
for (const [name, test] of Object.entries(tests).filter(([name]) => new RegExp(only).test(name))) {
  const began = Date.now();
  try {
    await reset();
    await test();
    console.log(`ok      ${name} (${Math.round((Date.now() - began) / 1000)} s)`);
  } catch (error) {
    failed.push(name);
    console.log(`FAILED  ${name}\n        ${error.stack.split('\n').slice(0, 12).join('\n        ')}`);
    await shot(`failed-${failed.length}`);
  }
}
await reset().catch(() => {});
console.log(failed.length ? `${failed.length} failed` : 'all passed');
process.exit(failed.length ? 1 : 0);
