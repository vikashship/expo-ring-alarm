import { sendRingAlarm } from './ring-alarm.js';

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
