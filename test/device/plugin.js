const { AndroidConfig, withAndroidManifest } = require('expo/config-plugins');

/**
 * Only for test/device/run.mjs. Lets adb send pushes like Google Play services does, and lets the
 * app talk to the test server over plain http. Never use this in a real app.
 */
module.exports = (config) =>
  withAndroidManifest(config, (mod) => {
    const { manifest } = mod.modResults;
    AndroidConfig.Manifest.ensureToolsAvailable(mod.modResults);
    const app = AndroidConfig.Manifest.getMainApplicationOrThrow({ manifest });
    app.$['android:usesCleartextTraffic'] = 'true';
    app.receiver = [
      ...(app.receiver ?? []).filter((r) => r.$['android:name'] !== 'expo.modules.ringalarm.RingPushReceiver'),
      {
        $: {
          'android:name': 'expo.modules.ringalarm.RingPushReceiver',
          'android:exported': 'true',
          'tools:remove': 'android:permission',
        },
      },
    ];
    return mod;
  });
