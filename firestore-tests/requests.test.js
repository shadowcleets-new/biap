// Order requests and notification tokens (ordering step 1).
import { test, before, beforeEach, after } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, deleteDoc, collection, query, where, getDocs, serverTimestamp } from 'firebase/firestore';

let env;
const M = 'companies/main';

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-biap-requests',
    firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8180 },
  });
});
after(async () => { await env.cleanup(); });

// Shop A is linked (owner, manager, staff); shop B was removed.
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    for (const [uid, role] of Object.entries({ owner: 'OWNER', staff: 'STAFF' })) {
      await setDoc(doc(db, `${M}/members/${uid}`), { role, status: 'active' });
    }
    for (const [shop, members, status] of [
      ['shopA', { buyer: 'OWNER', clerk: 'MANAGER', helper: 'STAFF' }, 'active'],
      ['shopB', { other: 'OWNER' }, 'removed'],
    ]) {
      for (const [uid, role] of Object.entries(members)) {
        await setDoc(doc(db, `companies/${shop}/members/${uid}`), { role, status: 'active' });
        await setDoc(doc(db, `users/${uid}`), { company: shop });
      }
      await setDoc(doc(db, `${M}/buyers/${shop}`), { name: shop, status });
    }
    await setDoc(doc(db, `${M}/requests/old`), { buyerCid: 'shopB', status: 'SENT' });
  });
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const request = (uid, extra = {}) => ({
  buyerCid: 'shopA', buyerShopName: 'shopA', createdBy: uid, createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
  lines: [{ designId: 'd1', size: 'L', quantity: 2, name: 'Green' }], note: '', status: 'SENT', pushToken: 't', ...extra,
});
const send = (uid, extra, id = 'r1') => setDoc(doc(as(uid), `${M}/requests/${id}`), request(uid, extra));

test('a linked shop Owner or Manager sends a request; its Staff, a removed shop and our staff cannot', async () => {
  await assertSucceeds(send('buyer'));
  await assertSucceeds(send('clerk', {}, 'r2'));
  await assertFails(send('helper', {}, 'r3'));
  await assertFails(send('other', { buyerCid: 'shopB', buyerShopName: 'shopB' }, 'r4'));
  await assertFails(send('owner', {}, 'r5'));
});

test('a request cannot name another shop, start decided, be empty or carry extra fields', async () => {
  await assertFails(send('buyer', { buyerCid: 'shopB' }));
  await assertFails(send('buyer', { buyerShopName: 'Someone else' }));
  await assertFails(send('buyer', { status: 'ACCEPTED' }));
  await assertFails(send('buyer', { lines: [] }));
  await assertFails(send('buyer', { price: 1 }));
  await assertFails(send('buyer', { note: 'x'.repeat(501) }));
  await assertFails(send('buyer', { note: [] }));
  await assertFails(send('buyer', { pushToken: { a: 1 } }));
});

test('the shop sees only its own requests; we see all', async () => {
  await send('buyer');
  await assertSucceeds(getDocs(query(collection(as('buyer'), `${M}/requests`), where('buyerCid', '==', 'shopA'))));
  await assertSucceeds(getDoc(doc(as('owner'), `${M}/requests/r1`)));
  await assertFails(getDoc(doc(as('buyer'), `${M}/requests/old`)));
  await assertFails(getDoc(doc(as('other'), `${M}/requests/old`)));
  await assertFails(getDoc(doc(as('staff'), `${M}/requests/r1`)));
});

test('the shop can only withdraw, only while SENT, and nobody deletes', async () => {
  await send('buyer');
  const mine = doc(as('buyer'), `${M}/requests/r1`);
  await assertFails(updateDoc(mine, { status: 'ACCEPTED' }));
  await assertFails(updateDoc(mine, { note: 'changed' }));
  await assertSucceeds(updateDoc(mine, { status: 'WITHDRAWN', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(mine, { status: 'SENT' }));
  await assertFails(deleteDoc(mine));
  await assertFails(deleteDoc(doc(as('owner'), `${M}/requests/r1`)));
});

test('we save our own notification token; a linked buyer may read it, a removed one may not', async () => {
  await assertSucceeds(setDoc(doc(as('owner'), `${M}/pushTokens/owner`), { token: 't' }));
  await assertFails(setDoc(doc(as('owner'), `${M}/pushTokens/someone`), { token: 't' }));
  await assertFails(setDoc(doc(as('buyer'), `${M}/pushTokens/buyer`), { token: 't' }));
  await assertSucceeds(getDocs(collection(as('buyer'), `${M}/pushTokens`)));
  await assertFails(getDocs(collection(as('other'), `${M}/pushTokens`)));
});

test('we accept or decline a SENT request once; then it only follows its order', async () => {
  await send('buyer');
  await send('buyer', {}, 'r2');
  const ours = (id) => doc(as('owner'), `${M}/requests/${id}`);
  const decide = (status) => ({ status, decidedBy: 'owner', updatedAt: serverTimestamp() });
  await assertFails(updateDoc(ours('r1'), { ...decide('ACCEPTED'), note: 'x' }));
  await assertFails(updateDoc(ours('r1'), { status: 'ACCEPTED', decidedBy: 'someone' }));
  await assertFails(updateDoc(doc(as('staff'), `${M}/requests/r1`), { status: 'ACCEPTED', decidedBy: 'staff' }));
  await assertSucceeds(updateDoc(ours('r1'), decide('ACCEPTED')));
  await assertFails(updateDoc(ours('r1'), decide('DECLINED')));
  await assertSucceeds(updateDoc(ours('r1'), decide('CANCELLED')));
  await assertSucceeds(updateDoc(ours('r1'), decide('ACCEPTED')));
  await assertSucceeds(updateDoc(ours('r2'), decide('DECLINED')));
  await assertFails(updateDoc(ours('r2'), decide('ACCEPTED')));
});
