import { applicationDefault, initializeApp } from 'firebase-admin/app';
import { getMessaging } from 'firebase-admin/messaging';

initializeApp({ credential: applicationDefault() });

/** Rings or stops an alert on each phone. Returns the tokens that no longer work. */
export async function sendRingAlarm(tokens, alert) {
  const { responses } = await getMessaging().sendEachForMulticast({
    tokens,
    // Data only and high priority: the phone wakes up and rings without starting JS.
    android: { priority: 'high', ttl: 10 * 60_000 },
    data: { ringAlarm: JSON.stringify({ ...alert, sentAt: Date.now() }) },
  });
  responses.forEach((r) => r.error && console.error(r.error.message));
  return tokens.filter((_, i) => responses[i].error?.code === 'messaging/registration-token-not-registered');
}

const action = process.argv[2];
if (!process.env.FCM_TOKEN) throw new Error('Set FCM_TOKEN in .env');
await sendRingAlarm([process.env.FCM_TOKEN], {
  action,
  id: 'order-1042',
  title: 'Order #1042',
  label: 'New order',
  body: 'Paid online',
  details: ['Blue Cafe', '$18.50'],
  sound: 'chime',
  url: 'ringalarmexample://alert/order-1042',
});
console.log(`Sent: ${action}`);
