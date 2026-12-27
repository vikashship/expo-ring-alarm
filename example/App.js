import { getDevicePushTokenAsync } from 'expo-notifications';
import * as RingAlarm from 'expo-ring-alarm';
import { useEffect, useState } from 'react';
import { AppState, PermissionsAndroid, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { ALERTS } from './alerts';

const SETTINGS = [
  ['notifications', 'Notifications', (s) => s.notifications],
  ['fullScreen', 'Full screen', (s) => s.fullScreen],
  ['battery', 'No battery limits', (s) => s.batteryUnrestricted],
  ['dnd', 'Alarms not muted', (s) => !s.totalSilence],
  ['autostart', 'Autostart', (s) => !s.problems.includes('autostart')],
];

export default function App() {
  const [ringing, setRinging] = useState([]);
  const [actions, setActions] = useState([]);
  const [volume, setVolume] = useState(RingAlarm.getVolume());
  const [silencedUntil, setSilencedUntil] = useState(RingAlarm.getSilencedUntil());
  const [status, setStatus] = useState(RingAlarm.getStatus());

  useEffect(() => {
    const update = () => {
      setRinging(RingAlarm.getRingingIds());
      setSilencedUntil(RingAlarm.getSilencedUntil());
      const taken = RingAlarm.takeActions(); // also what was done while the app was closed
      if (taken.length) setActions((old) => [...taken.reverse(), ...old]);
    };
    const refreshStatus = () => setStatus(RingAlarm.getStatus());
    update();
    PermissionsAndroid.request('android.permission.POST_NOTIFICATIONS').then(refreshStatus);
    const subscriptions = [
      RingAlarm.addChangeListener(update),
      AppState.addEventListener('change', refreshStatus), // back from the settings
    ];
    return () => subscriptions.forEach((s) => s.remove());
  }, []);

  const changeVolume = async () => {
    const next = { null: 40, 40: 100, 100: null }[volume];
    await RingAlarm.configure({ volume: next });
    setVolume(next);
  };

  const showToken = () =>
    getDevicePushTokenAsync()
      .then(({ data }) => console.log(`FCM token: ${data}`))
      .catch((error) => console.log(`No token, see docs/push.md: ${error.message}`));

  return (
    <ScrollView style={styles.page} contentContainerStyle={styles.content}>
      <Text style={styles.heading}>Ring now</Text>
      {ALERTS.map((alert) => (
        <Pressable
          key={alert.id}
          style={[styles.card, { borderLeftColor: alert.color }]}
          onPress={() => RingAlarm.ring(alert)}
        >
          <Text style={styles.title}>{alert.title}</Text>
          <Text style={styles.muted}>{alert.label}</Text>
        </Pressable>
      ))}
      <View style={styles.row}>
        <Button label="Ring in 5 s" onPress={() => RingAlarm.ringAfter(ALERTS[0], 5000)} />
        <Button label="Stop all" onPress={RingAlarm.stopAll} />
      </View>
      <View style={styles.row}>
        <Button label={`Volume: ${volume ? `${volume}%` : 'phone'}`} onPress={changeVolume} />
        <Button
          label={silencedUntil ? 'Ring again' : 'Quiet for 1 hour'}
          onPress={() => RingAlarm.silenceUntil(silencedUntil ? 0 : Date.now() + 3600_000)}
        />
      </View>

      <Text style={styles.heading}>Activity</Text>
      <Text style={styles.muted}>Ringing: {ringing.join(', ') || 'nothing'}</Text>
      {actions.slice(0, 4).map((a) => (
        <Text key={`${a.id}${a.at}`} style={styles.muted}>
          {a.id}: {a.button ?? a.action}
        </Text>
      ))}

      <Text style={styles.heading}>This phone</Text>
      {status
        ? SETTINGS.map(([kind, label, isOk]) => (
            <Pressable key={kind} style={styles.setting} onPress={() => RingAlarm.openSettings(kind)}>
              <Text style={styles.settingText}>{label}</Text>
              <Text style={isOk(status) ? styles.ok : styles.fix}>{isOk(status) ? 'OK' : 'Fix'}</Text>
            </Pressable>
          ))
        : null}
      <Button label="Print FCM token in the terminal" onPress={showToken} />
    </ScrollView>
  );
}

const Button = ({ label, onPress }) => (
  <Pressable style={styles.button} onPress={onPress}>
    <Text style={styles.buttonText}>{label}</Text>
  </Pressable>
);

const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: '#F1F5F9' },
  content: { padding: 20, paddingTop: 56, paddingBottom: 48, gap: 10 },
  heading: { marginTop: 10, fontSize: 20, fontWeight: '800', color: '#0F172A' },
  card: { padding: 14, borderRadius: 10, borderLeftWidth: 6, backgroundColor: '#FFFFFF' },
  title: { fontSize: 17, fontWeight: '700', color: '#0F172A' },
  muted: { fontSize: 15, color: '#475569' },
  row: { flexDirection: 'row', gap: 10 },
  button: { flex: 1, padding: 14, borderRadius: 10, alignItems: 'center', backgroundColor: '#1E293B' },
  buttonText: { fontSize: 15, fontWeight: '700', color: '#FFFFFF' },
  setting: { flexDirection: 'row', justifyContent: 'space-between', padding: 12, borderRadius: 10, backgroundColor: '#FFFFFF' },
  settingText: { fontSize: 15, color: '#0F172A' },
  ok: { fontSize: 15, fontWeight: '700', color: '#047857' },
  fix: { fontSize: 15, fontWeight: '700', color: '#B91C1C' },
});
