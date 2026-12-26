import { registerRootComponent } from 'expo';
import App from './App';
import OrdersApp from './OrdersApp';

// With the address of example/server, the complete orders example runs instead.
registerRootComponent(process.env.EXPO_PUBLIC_API_URL ? OrdersApp : App);
