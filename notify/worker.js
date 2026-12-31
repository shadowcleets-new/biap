/**
 * Sends the order notifications (Cloudflare Worker, free plan).
 *
 * The app calls POST / with the signed-in user's Firebase ID token and a request id. The request
 * is read with that same token, so firestore.rules decide who may ask; this file holds no rules of
 * its own. The wording is fixed here, so a caller cannot send arbitrary text.
 *
 * No Google key exists (the organisation forbids them). The Worker signs its own short note with
 * the secret WIF_KEY, whose public half Google holds in a workload identity pool, and trades it for
 * an hour-long token of biap-notify@, whose only permission is sending messages.
 */

const PROJECT = 'biap-67a71';
const POOL =
  '//iam.googleapis.com/projects/641571185711/locations/global/workloadIdentityPools/biap-notify/providers/worker';
const SENDER = `biap-notify@${PROJECT}.iam.gserviceaccount.com`;
const DOCS = `https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents/companies/main`;

// status -> [who hears about it, title]
const MESSAGES = {
  SENT: ['supplier', 'New order request'],
  WITHDRAWN: ['supplier', 'Order request withdrawn'],
  ACCEPTED: ['buyer', 'Your order was accepted'],
  DECLINED: ['buyer', 'Your order was declined'],
  DISPATCHED: ['buyer', 'Your order was dispatched'],
  CANCELLED: ['buyer', 'Your order was cancelled'],
};

export default {
  async fetch(request, env) {
    const auth = request.headers.get('Authorization') || '';
    if (request.method !== 'POST' || !auth.startsWith('Bearer ')) return new Response(null, { status: 401 });
    const { requestId } = await request.json().catch(() => ({}));
    // The id goes into a URL, so nothing but a plain document id is accepted.
    if (!/^[A-Za-z0-9_-]{1,64}$/.test(requestId || '')) return new Response(null, { status: 400 });

    const read = async (path) => {
      const res = await fetch(`${DOCS}/${path}`, { headers: { Authorization: auth } });
      return res.ok ? res.json() : null;
    };
    const doc = await read(`requests/${requestId}`);
    const message = doc && MESSAGES[doc.fields?.status?.stringValue];
    if (!message) return new Response(null, { status: 403 });
    const [audience, title] = message;

    // The read above is what proves the token is genuine, so its subject can be believed here.
    const caller = JSON.parse(atob(auth.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).sub;
    // The same news once a minute, and no more than ten alerts a minute from one person.
    const allowed =
      (await env.PER_PERSON.limit({ key: caller })).success &&
      (await env.PER_NEWS.limit({ key: `${requestId}:${doc.fields.status.stringValue}` })).success;
    if (!allowed) return new Response(null, { status: 429 });

    const tokens =
      audience === 'buyer'
        ? [doc.fields.pushToken?.stringValue]
        : ((await read('pushTokens'))?.documents || []).map((d) => d.fields?.token?.stringValue);
    const shop = (doc.fields.buyerShopName?.stringValue || '').slice(0, 40);

    const access = await this.accessToken(JSON.parse(env.WIF_KEY));
    const results = await Promise.all(
      tokens.filter(Boolean).map((token) =>
        fetch(`https://fcm.googleapis.com/v1/projects/${PROJECT}/messages:send`, {
          method: 'POST',
          headers: { Authorization: `Bearer ${access}` },
          body: JSON.stringify({
            message: {
              token,
              data: { requestId },
              notification: { title, body: audience === 'supplier' ? shop : 'Tap to open it' },
              // HIGH wakes a phone that has been idle.
              // One tag for all: the newest replaces the last. Android folds two into a card that opens
              // the app's first page, while one alone opens its request; the app lists the rest.
              android: { priority: 'HIGH', notification: { channel_id: 'orders', tag: 'orders' } },
            },
          }),
        }),
      ),
    );
    return Response.json({ sent: results.filter((r) => r.ok).length });
  },

  accessToken,
};

/** Trades the Worker's own signature for a short-lived token that can only send messages. */
async function accessToken({ kid, privateKey }) {
  const b64 = (data) =>
    btoa(String.fromCharCode(...new Uint8Array(data))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  const text = (value) => b64(new TextEncoder().encode(JSON.stringify(value)));
  const now = Math.floor(Date.now() / 1000);
  const unsigned = `${text({ alg: 'RS256', typ: 'JWT', kid })}.${text({
    iss: 'https://biap-notify.somebodyunknownms.workers.dev',
    sub: 'biap-notify-worker',
    aud: `https:${POOL}`,
    iat: now,
    exp: now + 600,
  })}`;
  const der = Uint8Array.from(atob(privateKey.replace(/-----[^-]+-----|\s/g, '')), (c) => c.charCodeAt(0));
  const algorithm = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' };
  const signer = await crypto.subtle.importKey('pkcs8', der, algorithm, false, ['sign']);
  const signature = await crypto.subtle.sign(algorithm, signer, new TextEncoder().encode(unsigned));

  const post = async (url, body, headers = {}) => {
    const res = await fetch(url, { method: 'POST', headers, body: JSON.stringify(body) });
    if (!res.ok) throw new Error(`${new URL(url).host} refused (${res.status})`);
    return res.json();
  };
  const federated = await post('https://sts.googleapis.com/v1/token', {
    grantType: 'urn:ietf:params:oauth:grant-type:token-exchange',
    audience: POOL,
    scope: 'https://www.googleapis.com/auth/cloud-platform',
    requestedTokenType: 'urn:ietf:params:oauth:token-type:access_token',
    subjectTokenType: 'urn:ietf:params:oauth:token-type:jwt',
    subjectToken: `${unsigned}.${b64(signature)}`,
  });
  const sender = await post(
    `https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts/${SENDER}:generateAccessToken`,
    { scope: ['https://www.googleapis.com/auth/firebase.messaging'] },
    { Authorization: `Bearer ${federated.access_token}` },
  );
  return sender.accessToken;
}
