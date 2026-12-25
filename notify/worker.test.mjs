// node --test notify/
import assert from 'node:assert';
import { generateKeyPairSync } from 'node:crypto';
import { test } from 'node:test';
import worker from './worker.js';

const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const open = { limit: async () => ({ success: true }) };
const env = {
  PER_NEWS: open,
  PER_PERSON: open,
  WIF_KEY: JSON.stringify({ kid: 'k', privateKey: privateKey.export({ type: 'pkcs8', format: 'pem' }) }),
};
const str = (stringValue) => ({ stringValue });

function fake(status) {
  const sent = [];
  globalThis.fetch = async (url, init) => {
    if (url.includes('/requests/')) {
      return status ? Response.json({ fields: { status: str(status), pushToken: str('buyer'), buyerShopName: str('Shop') } }) : new Response(null, { status: 403 });
    }
    if (url.endsWith('/pushTokens')) return Response.json({ documents: [{ fields: { token: str('owner') } }] });
    if (url.includes('sts.googleapis')) return Response.json({ access_token: 'f' });
    if (url.includes('iamcredentials')) return Response.json({ accessToken: 'a' });
    sent.push(JSON.parse(init.body).message.token);
    return Response.json({});
  };
  return sent;
}

const token = `h.${Buffer.from(JSON.stringify({ sub: 'buyer1' })).toString('base64url')}.s`;
const call = (requestId, headers = { Authorization: `Bearer ${token}` }, using = env) =>
  worker.fetch(new Request('https://w/', { method: 'POST', headers, body: JSON.stringify({ requestId }) }), using);

test('a new request goes to the supplier, a decision goes to the buyer', async () => {
  let sent = fake('SENT');
  assert.deepEqual(await (await call('r1')).json(), { sent: 1 });
  assert.deepEqual(sent, ['owner']);
  sent = fake('ACCEPTED');
  await call('r1');
  assert.deepEqual(sent, ['buyer']);
});

test('nothing is sent without sign-in, with a path for an id, or for a request the caller cannot read', async () => {
  const sent = fake(null);
  assert.equal((await call('r1', {})).status, 401);
  assert.equal((await call('../secret')).status, 400);
  assert.equal((await call('r1')).status, 403);
  assert.deepEqual(sent, []);
});

test('the same news is not sent twice in a minute', async () => {
  const sent = fake('SENT');
  const seen = new Set();
  const once = { limit: async ({ key }) => ({ success: !seen.has(key) && !!seen.add(key) }) };
  const limited = { ...env, PER_NEWS: once };
  assert.equal((await call('r1', undefined, limited)).status, 200);
  assert.equal((await call('r1', undefined, limited)).status, 429);
  assert.deepEqual(sent, ['owner']);
});
