const assert = require('node:assert/strict');
const { test } = require('node:test');
const { check, metaData, resource } = require('../app.plugin');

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
