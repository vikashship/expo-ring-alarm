import { createOrdersServer } from './orders.js';
import { sendRingAlarm } from './ring-alarm.js';

createOrdersServer(sendRingAlarm).listen(3000, () => console.log('Orders server on port 3000'));
