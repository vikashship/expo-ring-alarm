import { addPushTokenListener, getDevicePushTokenAsync } from 'expo-notifications';
import * as RingAlarm from 'expo-ring-alarm';
import { useCallback, useEffect, useState } from 'react';
import { AppState, PermissionsAndroid, Pressable, StyleSheet, Text, View } from 'react-native';

async function api(path, body) {
  const response = await fetch(process.env.EXPO_PUBLIC_API_URL + path, {
    method: body ? 'POST' : 'GET',
    headers: { 'content-type': 'application/json' },
    body: body && JSON.stringify(body),
  });
  const result = response.status === 204 ? null : await response.json();
  if (!response.ok) throw new Error(result.error);
  return result;
}

/** The staff side of a shop: rings for each new order until someone accepts it. */
export default function OrdersApp() {
  const [orders, setOrders] = useState([]);
  const [message, setMessage] = useState('');
  const showError = useCallback((error) => setMessage(error.message), []);

  const refresh = useCallback(() => api('/orders').then(setOrders).catch(showError), [showError]);

  // This phone can ring from now on.
  useEffect(() => {
    const save = ({ data }) => api('/tokens', { token: data }).catch(showError);
    PermissionsAndroid.request('android.permission.POST_NOTIFICATIONS');
    getDevicePushTokenAsync().then(save, showError);
    const subscription = addPushTokenListener(save);
    return () => subscription.remove();
  }, [showError]);

  // The list is new after each ring or stop, and when the app comes to the front.
  useEffect(() => {
    refresh();
    const subscriptions = [
      RingAlarm.addChangeListener(refresh),
      AppState.addEventListener('change', (state) => state === 'active' && refresh()),
    ];
    return () => subscriptions.forEach((s) => s.remove());
  }, [refresh]);

  const accept = async (order) => {
    setMessage('');
    await RingAlarm.stop(`order-${order.id}`); // quiet here at once; the server stops the other phones
    await api('/accept', { id: order.id }).catch(showError);
    await refresh();
  };

  return (
    <View style={styles.page}>
      <Text style={styles.heading}>Orders</Text>
      {message ? <Text style={styles.message}>{message}</Text> : null}
      {orders.length === 0 ? <Text style={styles.muted}>Nothing is waiting.</Text> : null}
      {orders.map((order) => (
        <View key={order.id} style={styles.card}>
          <View style={styles.text}>
            <Text style={styles.title}>Order #{order.id}</Text>
            <Text style={styles.muted}>{order.items}</Text>
          </View>
          <Pressable style={styles.button} onPress={() => accept(order)}>
            <Text style={styles.buttonText}>Accept</Text>
          </Pressable>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  page: { flex: 1, padding: 20, paddingTop: 56, gap: 10, backgroundColor: '#F1F5F9' },
  heading: { fontSize: 24, fontWeight: '800', color: '#0F172A' },
  message: { fontSize: 15, color: '#B91C1C' },
  muted: { fontSize: 15, color: '#475569' },
  card: { flexDirection: 'row', alignItems: 'center', padding: 14, borderRadius: 10, backgroundColor: '#FFFFFF' },
  text: { flex: 1 },
  title: { fontSize: 17, fontWeight: '700', color: '#0F172A' },
  button: { paddingVertical: 12, paddingHorizontal: 20, borderRadius: 10, backgroundColor: '#1D4ED8' },
  buttonText: { fontSize: 15, fontWeight: '700', color: '#FFFFFF' },
});
