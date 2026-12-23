// Buyer shops and the shop catalogue (stages 2 and 3 of buyers-and-companies).
import { test, before, beforeEach, after, describe } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import {
  doc, getDoc, setDoc, updateDoc, writeBatch, collection, query, where, getDocs, serverTimestamp, Timestamp,
} from 'firebase/firestore';

let env;
const future = () => Timestamp.fromMillis(Date.now() + 7 * 864e5);
const M = 'companies/main';

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-biap-buyers',
    firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8180 },
  });
});
after(async () => { await env.cleanup(); });

// The main company after the move, two buyer shops (A active, B removed), and copies:
// d1 shown to A only, d2 to B only.
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'company/main'), { owners: ['owner'], movedTo: M });
    await setDoc(doc(db, M), { owners: ['owner'], name: 'Vibhuti' });
    for (const [uid, role] of Object.entries({ owner: 'OWNER', admin: 'ADMIN', manager: 'MANAGER', staff: 'STAFF' })) {
      await setDoc(doc(db, `${M}/members/${uid}`), { role, status: 'active' });
    }
    await setDoc(doc(db, `${M}/designs/d1`), { name: 'Green', updatedBy: 'owner' });
    await setDoc(doc(db, `${M}/designPrices/d1`), { prices: { L: 1 }, updatedBy: 'owner' });
    for (const [shop, buyer, status] of [['shopA', 'buyerA', 'active'], ['shopB', 'buyerB', 'removed']]) {
      await setDoc(doc(db, `companies/${shop}`), { kind: 'TRADER', owners: [buyer], createdBy: buyer, name: shop });
      await setDoc(doc(db, `companies/${shop}/members/${buyer}`), { role: 'OWNER', status: 'active' });
      await setDoc(doc(db, `users/${buyer}`), { company: shop });
      await setDoc(doc(db, `${M}/buyers/${shop}`), { name: shop, status });
    }
    await setDoc(doc(db, `${M}/shopCatalogue/d1`), { name: 'Green', visibleTo: ['shopA'], allBuyers: false });
    await setDoc(doc(db, `${M}/shopCatalogue/d2`), { name: 'Red', visibleTo: ['shopB'], allBuyers: false });
  });
});

const as = (uid, token = {}) => env.authenticatedContext(uid, token).firestore();
const phone = (n) => ({ phone_number: n });
const buyerInvite = (extra = {}) => ({
  kind: 'buyer', cid: 'main', buyerShopName: 'Sharma Garments', supplierName: 'Vibhuti', role: 'OWNER',
  invitedBy: 'owner', invitedByName: 'Owner', expiresAt: future(), ...extra,
});
const seedInvite = (key, data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), `invites/${key}`), data));

// The batch a buyer's app sends when accepting (Membership.acceptBuyerInvite).
function joinBatch(db, uid, key, shop, name = 'Sharma Garments') {
  const b = writeBatch(db);
  b.set(doc(db, `companies/${shop}`), { name, kind: 'TRADER', createdBy: uid, owners: [uid], inviteKey: key, createdAt: serverTimestamp() });
  b.set(doc(db, `companies/${shop}/members/${uid}`), { role: 'OWNER', status: 'active', displayName: 'x' });
  b.set(doc(db, `${M}/buyers/${shop}`), { name, status: 'active', inviteKey: key, joinedBy: uid });
  b.set(doc(db, `companies/${shop}/suppliers/main`), { name: 'Vibhuti' });
  b.set(doc(db, `users/${uid}`), { company: shop });
  b.delete(doc(db, `invites/${key}`));
  return b.commit();
}

describe('inviting a buyer shop', () => {
  test('Owner and Admin invite a shop; Manager and Staff cannot', async () => {
    await assertSucceeds(setDoc(doc(as('owner'), 'invites/phone:+911'), buyerInvite()));
    await assertSucceeds(setDoc(doc(as('admin'), 'invites/phone:+912'), buyerInvite({ invitedBy: 'admin' })));
    await assertFails(setDoc(doc(as('manager'), 'invites/phone:+913'), buyerInvite({ invitedBy: 'manager' })));
    await assertFails(setDoc(doc(as('staff'), 'invites/phone:+914'), buyerInvite({ invitedBy: 'staff' })));
  });

  test('a shop name is required', async () => {
    await assertFails(setDoc(doc(as('owner'), 'invites/phone:+911'), buyerInvite({ buyerShopName: '' })));
  });

  test('the invited phone founds its shop and joins in one batch', async () => {
    await seedInvite('phone:+919', buyerInvite());
    await assertSucceeds(joinBatch(as('newbie', phone('+919')), 'newbie', 'phone:+919', 'shopNew'));
  });

  test('another phone cannot use the invite', async () => {
    await seedInvite('phone:+919', buyerInvite());
    await assertFails(joinBatch(as('thief', phone('+918')), 'thief', 'phone:+919', 'shopX'));
  });

  test('one invite founds one shop, even within one batch', async () => {
    await seedInvite('phone:+919', buyerInvite());
    const db = as('newbie', phone('+919'));
    const b = writeBatch(db);
    for (const shop of ['shopOne', 'shopTwo']) {
      b.set(doc(db, `companies/${shop}`), { name: 'Sharma Garments', kind: 'TRADER', createdBy: 'newbie', owners: ['newbie'], inviteKey: 'phone:+919' });
      b.set(doc(db, `companies/${shop}/members/newbie`), { role: 'OWNER', status: 'active' });
      b.set(doc(db, `${M}/buyers/${shop}`), { name: 'Sharma Garments', status: 'active', inviteKey: 'phone:+919' });
    }
    b.set(doc(db, 'users/newbie'), { company: 'shopOne' });
    b.delete(doc(db, 'invites/phone:+919'));
    await assertFails(b.commit());
  });

  test('a buyer invite from a removed Admin, or one with a long life, is worthless', async () => {
    await assertFails(setDoc(doc(as('owner'), 'invites/phone:+911'), buyerInvite({ expiresAt: Timestamp.fromMillis(Date.now() + 30 * 864e5) })));
    await seedInvite('phone:+919', buyerInvite({ invitedBy: 'admin' }));
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), `${M}/members/admin`), { role: 'ADMIN', status: 'removed' }));
    await assertFails(joinBatch(as('newbie', phone('+919')), 'newbie', 'phone:+919', 'shopNew'));
  });

  test('the shop name must be the invited one', async () => {
    await seedInvite('phone:+919', buyerInvite());
    await assertFails(joinBatch(as('newbie', phone('+919')), 'newbie', 'phone:+919', 'shopNew', 'Someone Else'));
  });

  test('nobody founds a shop without a buyer invite', async () => {
    await seedInvite('phone:+919', { role: 'STAFF', invitedBy: 'owner', expiresAt: future() });
    await assertFails(joinBatch(as('newbie', phone('+919')), 'newbie', 'phone:+919', 'shopNew'));
  });

  test('a buyer invite cannot be used to join the main company as staff', async () => {
    await seedInvite('phone:+919', buyerInvite());
    const db = as('newbie', phone('+919'));
    const b = writeBatch(db);
    b.set(doc(db, `${M}/members/newbie`), { role: 'OWNER', status: 'active', inviteKey: 'phone:+919' });
    b.delete(doc(db, 'invites/phone:+919'));
    await assertFails(b.commit());
  });

  test('users/{uid} only ever names a shop being founded by that person', async () => {
    await assertFails(setDoc(doc(as('buyerC'), 'users/buyerC'), { company: 'shopA' }));
    await assertFails(updateDoc(doc(as('buyerA'), 'users/buyerA'), { company: 'main' }));
  });
});

describe('what a buyer sees', () => {
  const visibleToA = (db) => getDocs(query(collection(db, `${M}/shopCatalogue`), where('visibleTo', 'array-contains', 'shopA')));

  test('a buyer lists exactly the designs shown to their shop', async () => {
    const snap = await assertSucceeds(visibleToA(as('buyerA')));
    assert.deepEqual(snap.docs.map((d) => d.id), ['d1']);
  });

  test('a buyer cannot read a design shown only to another shop, or list everything', async () => {
    await assertFails(getDoc(doc(as('buyerA'), `${M}/shopCatalogue/d2`)));
    await assertFails(getDocs(collection(as('buyerA'), `${M}/shopCatalogue`)));
  });

  test('a buyer never reads designs, prices or people', async () => {
    const db = as('buyerA');
    await assertFails(getDoc(doc(db, `${M}/designs/d1`)));
    await assertFails(getDoc(doc(db, `${M}/designPrices/d1`)));
    await assertFails(getDoc(doc(db, `${M}/members/owner`)));
  });

  test('a removed shop sees nothing', async () => {
    await assertFails(getDoc(doc(as('buyerB'), `${M}/shopCatalogue/d2`)));
  });

  test('a buyer reads their own link, not another shop\'s', async () => {
    await assertSucceeds(getDoc(doc(as('buyerA'), `${M}/buyers/shopA`)));
    await assertFails(getDoc(doc(as('buyerA'), `${M}/buyers/shopB`)));
  });
});

describe('choosing who sees what', () => {
  const copy = (extra = {}) => ({ name: 'Green', category: 'Salwar Kameez', sizes: ['L'], photos: [], allBuyers: false, visibleTo: ['shopA'], updatedBy: 'owner', ...extra });

  test('Owner, Admin and Manager change the shop catalogue; Staff and buyers cannot', async () => {
    await assertSucceeds(setDoc(doc(as('owner'), `${M}/shopCatalogue/d3`), copy()));
    await assertSucceeds(setDoc(doc(as('manager'), `${M}/shopCatalogue/d4`), copy({ updatedBy: 'manager' })));
    await assertFails(setDoc(doc(as('staff'), `${M}/shopCatalogue/d5`), copy({ updatedBy: 'staff' })));
    await assertFails(setDoc(doc(as('buyerA'), `${M}/shopCatalogue/d6`), copy({ updatedBy: 'buyerA' })));
  });

  test('a copy can never carry a price, stock or karigars', async () => {
    await assertFails(setDoc(doc(as('owner'), `${M}/shopCatalogue/d3`), copy({ prices: { L: 100 } })));
    await assertFails(setDoc(doc(as('owner'), `${M}/shopCatalogue/d3`), copy({ stock: { L: 4 } })));
    await assertFails(setDoc(doc(as('owner'), `${M}/shopCatalogue/d3`), copy({ karigars: ['Salim'] })));
  });

  test('only Owner and Admin remove a buyer shop', async () => {
    await assertFails(updateDoc(doc(as('manager'), `${M}/buyers/shopA`), { status: 'removed', changedBy: 'manager', changedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(doc(as('owner'), `${M}/buyers/shopA`), { status: 'removed', changedBy: 'owner', changedAt: serverTimestamp() }));
  });
});
