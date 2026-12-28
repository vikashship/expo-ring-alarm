const assert = require('node:assert/strict');
const { test } = require('node:test');
const plugin = require('../app.plugin');
const { check, metaData, resource } = plugin;

test('sound files get a name Android accepts', () => {
  assert.deepEqual(resource('./assets/New-Order 2.WAV'), { name: 'new_order_2', file: 'ring_alarm_new_order_2.wav' });
});

test('mistakes in the options stop the build with a clear message', () => {
  assert.throws(() => check({ sounds: ['a.caf'] }), /must be a \.wav/);
  assert.throws(() => check({ sounds: ['x/a.wav', 'y/A.mp3'] }), /both named "a"/);
  assert.throws(() => check({ sounds: ['default.wav'] }), /cannot be named/);
  assert.throws(() => check({ sounds: ['a.wav'], defaultSound: 'b' }), /"sounds" has: a/);
  assert.throws(() => check({ color: 'red' }), /"color"/);
  assert.throws(() => check({ minVolume: 70 }), /"minVolume"/);
  assert.throws(() => check({ icon: 'icon.svg' }), /"icon" must be a \.png/);
  assert.throws(() => check({ defaults: [] }), /must be an object/);
  assert.throws(() => check({ defaults: { data: {} } }), /cannot have "data"/);
  assert.throws(() => check({ defaults: { textColor: 'white' } }), /"defaults\.textColor"/);
});

test('works without options, and passes on only what is set', () => {
  check({});
  assert.deepEqual(metaData({}), []);
  assert.deepEqual(metaData({ minVolume: 0, openLabel: 'View' }), [['MIN_VOLUME', 0], ['OPEN_LABEL', 'View']]);
  assert.deepEqual(metaData({ defaults: { snoozeMs: 1 } }), [['DEFAULTS', '{"snoozeMs":1}']]);
});

/** What the options make of an empty manifest: { permission: true, or false when it is taken out }. */
async function permissions(options) {
  const config = plugin({ name: 'a', slug: 'a' }, options);
  const manifest = { $: {}, application: [{ $: { 'android:name': '.MainApplication' } }] };
  const { modResults } = await config.mods.android.manifest({ ...config, modRequest: {}, modResults: { manifest } });
  return Object.fromEntries(
    (modResults.manifest['uses-permission'] ?? []).map(({ $ }) => [
      $['android:name'].replace('android.permission.', ''),
      $['tools:node'] !== 'remove',
    ])
  );
}

test('permissions change only when the app asks for it in the options', async () => {
  assert.deepEqual(await permissions(), {});
  assert.deepEqual(await permissions({ fullScreen: true, exactAlarms: false }), {});
  assert.deepEqual(await permissions({ fullScreen: false }), { USE_FULL_SCREEN_INTENT: false });
  assert.deepEqual(await permissions({ exactAlarms: true }), { SCHEDULE_EXACT_ALARM: true });
  assert.throws(() => check({ fullScreen: 'no' }), /"fullScreen" must be true or false/);
  assert.throws(() => check({ exactAlarms: 1 }), /"exactAlarms" must be true or false/);
});
