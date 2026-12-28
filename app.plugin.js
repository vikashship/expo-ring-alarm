const { AndroidConfig, withAndroidManifest, withDangerousMod } = require('expo/config-plugins');
const fs = require('fs');
const path = require('path');

const FORMATS = ['.wav', '.mp3', '.ogg'];
const COLOR = /^#[0-9a-f]{6}$/i;
const PICTURES = { icon: 'ring_alarm_custom_icon.png', logo: 'ring_alarm_custom_logo.png' };
// These belong to one alert, so they cannot be a default.
const NO_DEFAULT = ['id', 'startedAt', 'sentAt', 'data'];
const BATTERY = 'android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS';
const FULL_SCREEN = 'android.permission.USE_FULL_SCREEN_INTENT';
const EXACT_ALARM = 'android.permission.SCHEDULE_EXACT_ALARM';
const fail = (text) => {
  throw new Error(`expo-ring-alarm: ${text}`);
};

/** "./assets/New-Order.wav" -> { name: "new_order", file: "ring_alarm_new_order.wav" } */
function resource(sound) {
  const ext = path.extname(sound).toLowerCase();
  if (!FORMATS.includes(ext)) fail(`"${sound}" must be a ${FORMATS.join(', ')} file.`);
  const name = path.basename(sound, path.extname(sound)).toLowerCase().replace(/[^a-z0-9_]/g, '_');
  return { name, file: `ring_alarm_${name}${ext}` };
}

function check(props) {
  const { sounds = [], color, defaultSound, minVolume } = props;
  if (!Array.isArray(sounds)) fail('"sounds" must be a list of files.');
  const names = sounds.map((s) => resource(s).name);
  const twice = names.find((n, i) => names.indexOf(n) !== i);
  if (twice) fail(`two sounds are both named "${twice}".`);
  if (names.includes('default')) fail('a sound cannot be named "default".');
  if (defaultSound && !names.includes(defaultSound)) {
    fail(`"defaultSound" is "${defaultSound}", but "sounds" has: ${names.join(', ') || 'nothing'}.`);
  }
  if (color && !COLOR.test(color)) fail('"color" must look like "#103264".');
  for (const key of Object.keys(PICTURES)) {
    if (props[key] && path.extname(props[key]).toLowerCase() !== '.png') fail(`"${key}" must be a .png file.`);
  }
  for (const key of ['fullScreen', 'exactAlarms']) {
    if (props[key] !== undefined && typeof props[key] !== 'boolean') fail(`"${key}" must be true or false.`);
  }
  const { defaults = {} } = props;
  if (typeof defaults !== 'object' || Array.isArray(defaults)) fail('"defaults" must be an object with alert fields.');
  const wrong = Object.keys(defaults).find((key) => NO_DEFAULT.includes(key));
  if (wrong) fail(`"defaults" cannot have "${wrong}": it belongs to one alert.`);
  for (const key of ['color', 'backgroundColor', 'textColor']) {
    if (defaults[key] && !COLOR.test(defaults[key])) fail(`"defaults.${key}" must look like "#103264".`);
  }
  if (minVolume !== undefined && !(minVolume >= 0 && minVolume <= 1)) fail('"minVolume" must be from 0 to 1.');
}

/** Read by RingConfig.kt. */
const metaData = (props) =>
  Object.entries({
    COLOR: props.color,
    DEFAULT_SOUND: props.defaultSound,
    MIN_VOLUME: props.minVolume,
    CHANNEL_NAME: props.channelName,
    SILENCE_LABEL: props.silenceLabel,
    OPEN_LABEL: props.openLabel,
    WAITING_LABEL: props.waitingLabel,
    FAILED_LABEL: props.failedLabel,
    QUIET_CHANNEL_NAME: props.quietChannelName,
    DEFAULTS: props.defaults && JSON.stringify(props.defaults),
  }).filter(([, value]) => value !== undefined);

function withRingAlarm(config, props) {
  props = props || {};
  check(props);

  config = withAndroidManifest(config, (mod) => {
    const app = AndroidConfig.Manifest.getMainApplicationOrThrow(mod.modResults);
    for (const [key, value] of metaData(props)) {
      // "=" keeps it text: Android turns "#103264" and "1" into numbers.
      AndroidConfig.Manifest.addMetaDataItemToMainApplication(app, `expo.modules.ringalarm.${key}`, `=${value}`);
    }
    return mod;
  });
  if (props.batteryExemption) config = AndroidConfig.Permissions.withPermissions(config, [BATTERY]);
  if (props.exactAlarms) config = AndroidConfig.Permissions.withPermissions(config, [EXACT_ALARM]);
  // The package's own manifest has it, so it must be taken out.
  if (props.fullScreen === false) config = AndroidConfig.Permissions.withBlockedPermissions(config, [FULL_SCREEN]);

  return withDangerousMod(config, [
    'android',
    (mod) => {
      const { projectRoot, platformProjectRoot } = mod.modRequest;
      const raw = path.join(platformProjectRoot, 'app/src/main/res/raw');
      fs.mkdirSync(raw, { recursive: true });
      for (const sound of props.sounds || []) {
        const from = path.resolve(projectRoot, sound);
        if (!fs.existsSync(from)) fail(`sound not found: ${sound}`);
        fs.copyFileSync(from, path.join(raw, resource(sound).file));
      }
      const drawable = path.join(platformProjectRoot, 'app/src/main/res/drawable-nodpi');
      for (const [key, file] of Object.entries(PICTURES)) {
        const to = path.join(drawable, file);
        fs.rmSync(to, { force: true }); // from an earlier build, when the option was set
        if (!props[key]) continue;
        const from = path.resolve(projectRoot, props[key]);
        if (!fs.existsSync(from)) fail(`${key} not found: ${props[key]}`);
        fs.mkdirSync(drawable, { recursive: true });
        fs.copyFileSync(from, to);
      }
      return mod;
    },
  ]);
}

module.exports = withRingAlarm;
module.exports.resource = resource;
module.exports.check = check;
module.exports.metaData = metaData;
