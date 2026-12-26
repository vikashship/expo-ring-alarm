const { AndroidConfig, withAndroidManifest, withDangerousMod } = require('expo/config-plugins');
const fs = require('fs');
const path = require('path');

const FORMATS = ['.wav', '.mp3', '.ogg'];
const BATTERY = 'android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS';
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
  if (color && !/^#[0-9a-f]{6}$/i.test(color)) fail('"color" must look like "#103264".');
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
      return mod;
    },
  ]);
}

module.exports = withRingAlarm;
module.exports.resource = resource;
module.exports.check = check;
module.exports.metaData = metaData;
