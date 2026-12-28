const { existsSync } = require('fs');

// Only needed for real pushes. See docs/push.md.
const googleServicesFile = process.env.GOOGLE_SERVICES_JSON || './google-services.json';

module.exports = {
  name: 'Ring Alarm',
  slug: 'ring-alarm-example',
  scheme: 'ringalarmexample',
  version: '1.0.0',
  android: {
    package: 'expo.modules.ringalarm.example',
    ...(existsSync(googleServicesFile) ? { googleServicesFile } : {}),
  },
  plugins: [
    ['expo-ring-alarm', { sounds: ['./assets/chime.wav'], color: '#1D4ED8', exactAlarms: !!process.env.RING_ALARM_TEST }],
    // Set by test/device/run.mjs. Leave it out of your own app.
    ...(process.env.RING_ALARM_TEST ? ['../test/device/plugin.js'] : []),
  ],
};
