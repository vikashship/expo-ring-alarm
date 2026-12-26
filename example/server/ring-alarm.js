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
