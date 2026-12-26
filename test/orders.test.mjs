import assert from 'node:assert/strict';
import { once } from 'node:events';
import { test } from 'node:test';
import { setTimeout as wait } from 'node:timers/promises';
import { createOrdersServer } from '../example/server/orders.js';

test('the orders example rings until one person accepts', async (t) => {
  const sent = [];
  const server = createOrdersServer(async (tokens, alert) => {
    sent.push({ tokens, action: alert.action ?? 'ring', id: alert.id });
    return tokens.filter((token) => token === 'old-phone');
  }, 50);
  server.listen(0);
  await once(server, 'listening');
  t.after(() => server.close());

  const call = async (method, path, body) => {
    const response = await fetch(`http://localhost:${server.address().port}${path}`, { method, body });
    return { status: response.status, text: await response.text() };
  };
  const post = (path, body) => call('POST', path, JSON.stringify(body));

  await post('/tokens', { token: 'phone' });
  await post('/tokens', { token: 'old-phone' });
  assert.equal((await post('/orders', { items: '2 pizza' })).status, 201);
  assert.deepEqual(sent[0], { tokens: ['phone', 'old-phone'], action: 'ring', id: 'order-1' });

  await wait(120);
  assert.deepEqual(sent[1], { tokens: ['phone'], action: 'ring', id: 'order-1' }, 'rings again, without the old phone');

  assert.equal((await post('/accept', { id: 1 })).status, 204);
  assert.equal((await post('/accept', { id: 1 })).status, 409);
  const count = sent.length;
  await wait(120);
  assert.equal(sent.length, count, 'nothing is sent after it was accepted');
  assert.deepEqual(sent.at(-1), { tokens: ['phone'], action: 'stop', id: 'order-1' });

  assert.equal((await call('GET', '/orders')).text, '[]');
  assert.equal((await call('POST', '/orders', 'x')).status, 400);
  assert.equal((await call('GET', '/nothing')).status, 404);
});
