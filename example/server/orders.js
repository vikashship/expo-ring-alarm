import { createServer } from 'node:http';

/**
 * Rings every phone for a new order, again and again, until one person accepts it.
 * A demo: it keeps everything in memory and has no login. A real server needs both.
 */
export function createOrdersServer(sendRingAlarm, ringAgainMs = 60_000) {
  const tokens = new Set();
  const waiting = new Map();
  let lastId = 0;

  async function push(alert) {
    if (!tokens.size) return;
    try {
      const gone = await sendRingAlarm([...tokens], alert);
      gone.forEach((token) => tokens.delete(token));
    } catch (error) {
      console.error(`Push failed: ${error.message}`); // the next round tries again
    }
  }

  const ring = (order) =>
    push({
      id: `order-${order.id}`,
      label: 'New order',
      title: `Order #${order.id}`,
      body: order.items,
      sound: 'chime',
      url: `ringalarmexample://orders/${order.id}`,
    });

  const routes = {
    'POST /tokens': ({ token }) => {
      if (typeof token !== 'string' || !token) return [400, { error: '"token" is required' }];
      tokens.add(token);
      return [204];
    },
    'GET /orders': () => [200, [...waiting.values()]],
    'POST /orders': async ({ items }) => {
      if (typeof items !== 'string' || !items) return [400, { error: '"items" is required' }];
      const order = { id: ++lastId, items };
      waiting.set(order.id, order);
      await ring(order);
      return [201, order];
    },
    'POST /accept': async ({ id }) => {
      // The first person wins. Everyone after that hears it is taken.
      if (!waiting.delete(id)) return [409, { error: 'Already accepted' }];
      await push({ action: 'stop', id: `order-${id}` });
      return [204];
    },
  };

  const server = createServer(async (request, response) => {
    const reply = (status, body) =>
      response.writeHead(status, { 'content-type': 'application/json' }).end(body && JSON.stringify(body));
    const route = routes[`${request.method} ${request.url}`];
    if (!route) return reply(404, { error: 'Not found' });

    let body = '';
    for await (const chunk of request) body += chunk;
    let input;
    try {
      input = JSON.parse(body || '{}') ?? {};
    } catch {
      return reply(400, { error: 'Not JSON' });
    }
    reply(...(await route(input)));
  });

  const timer = setInterval(() => waiting.forEach(ring), ringAgainMs);
  server.on('close', () => clearInterval(timer));
  return server;
}
