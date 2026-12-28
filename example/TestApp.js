import * as RingAlarm from 'expo-ring-alarm';
import { useEffect, useState } from 'react';
import { Linking, Text, View } from 'react-native';

/** Remote control for test/device/run.mjs: it asks for the next call, makes it and sends the result. */
export default function TestApp({ server }) {
  const [last, setLast] = useState('waiting');
  useEffect(() => {
    let isOpen = true;
    let changes = 0;
    const changed = RingAlarm.addChangeListener(() => changes++);
    const links = [];
    Linking.getInitialURL().then((url) => url && links.push(url));
    const linked = Linking.addEventListener('url', ({ url }) => links.push(url));
    const own = {
      changes: () => changes,
      links: () => links,
      isSupported: () => RingAlarm.isSupported,
      ringThenStop: async (times) => {
        for (let i = 0; i < times; i++) {
          await Promise.all([RingAlarm.ring({ id: 'race', title: 'Race' }), RingAlarm.stop('race')]);
          await new Promise((resolve) => setTimeout(resolve, 300));
        }
        return times;
      },
    };
    let done = 0;
    // A lost connection must not lose a call, so both sides try again.
    const ask = async (path, options) => {
      const abort = new AbortController();
      const timer = setTimeout(() => abort.abort(), 4000);
      try {
        return await (await fetch(server + path, { ...options, signal: abort.signal })).json();
      } finally {
        clearTimeout(timer);
      }
    };
    const work = async () => {
      let result;
      while (isOpen) {
        try {
          if (result) {
            await ask('/result', { method: 'POST', body: JSON.stringify(result) });
            result = null;
          }
          const { number, call, args } = await ask(`/next?after=${done}`);
          if (!call) continue;
          done = number;
          setLast(call);
          try {
            result = { number, value: (await (own[call] ?? RingAlarm[call])(...args)) ?? null };
          } catch (error) {
            result = { number, error: error.message };
          }
        } catch {
          await new Promise((resolve) => setTimeout(resolve, 300));
        }
      }
    };
    work();
    return () => {
      isOpen = false;
      changed.remove();
      linked.remove();
    };
  }, [server]);
  return (
    <View style={{ flex: 1, justifyContent: 'center', alignItems: 'center' }}>
      <Text>Device test: {last}</Text>
    </View>
  );
}
