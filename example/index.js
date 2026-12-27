import { registerRootComponent } from 'expo';
import App from './App';
import OrdersApp from './OrdersApp';
import TestApp from './TestApp';

// Expo fills these in only when they are written out in full.
const testServer = process.env.EXPO_PUBLIC_TEST_SERVER;

// With the address of example/server, the complete orders example runs instead. The device test,
// test/device/run.mjs, sets the other one.
if (testServer) registerRootComponent(() => <TestApp server={testServer} />);
else registerRootComponent(process.env.EXPO_PUBLIC_API_URL ? OrdersApp : App);
