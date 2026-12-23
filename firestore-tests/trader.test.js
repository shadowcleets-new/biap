// A buyer shop is its own company: it cannot reach into the manufacturer's, the
// manufacturer's staff cannot reach into it, and it has no workshop.
import { test, before, beforeEach, after } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import {
  doc, getDoc, setDoc, updateDoc, deleteDoc, writeBatch, arrayUnion, serverTimestamp, Timestamp,
  collection, query, where, getDocs,
} from 'firebase/firestore';

let env;
const M = 'companies/main';
const S = 'companies/shopA';
const future = () => Timestamp.fromMillis(Date.now() + 7 * 864e5);

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-biap-trader',
    firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8180 },
  });
});
after(async () => { await env.cleanup(); });

beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'company/main'), { owners: ['owner'], movedTo: M });
    await setDoc(doc(db, M), { owners: ['owner'], name: 'Maker' });
    await setDoc(doc(db, `${M}/members/owner`), { role: 'OWNER', status: 'active' });
    await setDoc(doc(db, S), { owners: ['trader'], name: 'Shop', kind: 'TRADER' });
    await setDoc(doc(db, `${S}/members/trader`), { role: 'OWNER', status: 'active' });
    await setDoc(doc(db, 'users/trader'), { company: 'shopA' });
  });
});

const owner = () => env.authenticatedContext('owner').firestore();
const trader = () => env.authenticatedContext('trader', { phone_number: '+910000000001' }).firestore();
const staff = (phone) => env.authenticatedContext('newbie', { phone_number: phone }).firestore();
const invite = (data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'invites/phone:+911234500000'), data));
const staffInvite = (role) => ({ role, invitedBy: 'owner', expiresAt: future() });

function join(db, company, role) {
  const b = writeBatch(db);
  b.set(doc(db, `${company}/members/newbie`), { role, status: 'active', inviteKey: 'phone:+911234500000' });
  if (role === 'OWNER') b.update(doc(db, company), { owners: arrayUnion('newbie') });
  b.delete(doc(db, 'invites/phone:+911234500000'));
  return b.commit();
}

test('a staff invite joins the manufacturer and never a shop', async () => {
  for (const role of ['ADMIN', 'OWNER']) {
    await invite(staffInvite(role));
    await assertFails(join(staff('+911234500000'), S, role));
  }
  await invite(staffInvite('ADMIN'));
  await assertSucceeds(join(staff('+911234500000'), M, 'ADMIN'));
});

test('a shop cannot write or overwrite anything in invites', async () => {
  const buyer = { kind: 'buyer', cid: 'shopA', role: 'OWNER', invitedBy: 'trader', expiresAt: future(), buyerShopName: 'X' };
  await assertFails(setDoc(doc(trader(), 'invites/phone:+919999900000'), buyer));
  await invite(staffInvite('STAFF'));
  await assertFails(setDoc(doc(trader(), 'invites/phone:+911234500000'), buyer));
});

test('a shop has no workshop or batch costs', async () => {
  for (const path of ['batchCosts/b', 'designWorkshop/d', 'karigars/k', 'jobWork/j', 'workshop/current']) {
    await assertFails(setDoc(doc(trader(), `${S}/${path}`), { updatedBy: 'trader' }));
    await assertFails(getDoc(doc(trader(), `${S}/${path}`)));
  }
  await assertFails(setDoc(doc(trader(), `${S}/history/h`), { kind: 'workshop', by: 'trader' }));
});

test('a shop keeps its own designs, stock, orders, prices and history', async () => {
  for (const path of ['designs/d', 'batches/b', 'orders/o', 'designPrices/d', 'orderPrices/o', 'catalogue/c']) {
    await assertSucceeds(setDoc(doc(trader(), `${S}/${path}`), { updatedBy: 'trader', updatedAt: serverTimestamp() }));
  }
  await assertSucceeds(setDoc(doc(trader(), `${S}/history/h`), { kind: 'stock', by: 'trader' }));
});

test('neither side can read the other', async () => {
  await assertFails(getDoc(doc(trader(), `${M}/designs/d`)));
  await assertFails(getDoc(doc(owner(), `${S}/designs/d`)));
});

test('the manufacturer keeps its workshop', async () => {
  await assertSucceeds(setDoc(doc(owner(), `${M}/karigars/k`), { updatedBy: 'owner' }));
});

test('a shop Owner renames the shop and sets its sizes, and the manufacturer cannot', async () => {
  await assertSucceeds(setDoc(doc(trader(), S), { name: 'New name' }, { merge: true }));
  await assertSucceeds(setDoc(doc(trader(), `${S}/settings/sizes`), { sizes: ['M'] }));
  await assertFails(setDoc(doc(owner(), S), { name: 'Taken' }, { merge: true }));
  await assertFails(setDoc(doc(owner(), `${S}/settings/sizes`), { sizes: ['L'] }));
});

// #region Shop employees: shopInvites, joining, and users.blocked

const S2 = 'companies/shopB';
const KEY = 'phone:+911234500000';
const newbie = () => staff('+911234500000');
// Shop people sign in by phone; an invite carries its sender's verified number.
const PHONES = { trader: '+910000000001', adm: '+910000000002', hand: '+910000000003', other: '+910000000004', owner: '+910000000005' };
const as = (uid) => env.authenticatedContext(uid, { phone_number: PHONES[uid] }).firestore();
const shopInvite = (extra = {}) => ({
  cid: 'shopA', key: KEY, companyName: 'Shop', role: 'STAFF', invitedBy: 'trader', invitedByName: 'T',
  invitedByContact: PHONES[extra.invitedBy ?? 'trader'],
  invitedAt: serverTimestamp(), expiresAt: future(), ...extra,
});
const A = `shopInvites/shopA_${KEY}`;
const B = `shopInvites/shopB_${KEY}`;
const theirInvite = () => shopInvite({ cid: 'shopB', companyName: 'Other', invitedBy: 'other' });
const mine = (db) => getDocs(query(collection(db, 'shopInvites'), where('key', '==', KEY)));
const seed = (path, data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), path), data));
const seedShopB = async () => {
  await seed(S2, { owners: ['other'], name: 'Other', kind: 'TRADER' });
  await seed(`${S2}/members/other`, { role: 'OWNER', status: 'active' });
  await seed('users/other', { company: 'shopB' });
};

// The batch the app sends when a shop employee joins (Membership.acceptInvite).
function joinShop(db, shop, role, { users = shop, extra = {}, from = shop } = {}) {
  const b = writeBatch(db);
  b.set(doc(db, `companies/${shop}/members/newbie`), { role, status: 'active', inviteKey: KEY, ...extra });
  if (users) b.set(doc(db, 'users/newbie'), { company: users });
  b.delete(doc(db, `shopInvites/${from}_${KEY}`));
  return b.commit();
}

// The batch the app sends for a shop's pause, removal or restore (AccessLevelStore).
function setStatus(db, uid, status, blocked, role = 'STAFF') {
  const b = writeBatch(db);
  b.update(doc(db, `${S}/members/${uid}`), { role, status, changedBy: db.who, changedAt: serverTimestamp() });
  if (blocked !== undefined) b.update(doc(db, `users/${uid}`), { blocked });
  return b.commit();
}
const manager = (uid) => Object.assign(as(uid), { who: uid });

test('each non-Owner role is invited to a shop and joins it', async () => {
  for (const role of ['ADMIN', 'MANAGER', 'ACCOUNTANT', 'STAFF', 'VIEWER']) {
    await env.withSecurityRulesDisabled(async (ctx) => {
      await deleteDoc(doc(ctx.firestore(), `${S}/members/newbie`));
      await deleteDoc(doc(ctx.firestore(), 'users/newbie'));
    });
    await assertSucceeds(setDoc(doc(trader(), A), shopInvite({ role })));
    await assertSucceeds(mine(newbie()));
    await assertSucceeds(joinShop(newbie(), 'shopA', role));
    await assertSucceeds(getDoc(doc(newbie(), `${S}/designs/d`)));
  }
});

test('a person may look for shop invites when there are none, but only their own', async () => {
  await assertSucceeds(mine(newbie()));
  await assertFails(mine(staff('+919999999999')));
});

test('a shop invite cannot name the Owner, the manufacturer, a false name, sender or long life', async () => {
  const write = (data) => setDoc(doc(trader(), A), data);
  await assertFails(write(shopInvite({ role: 'OWNER' })));
  await assertFails(write(shopInvite({ cid: 'main', companyName: 'Maker' })));
  await assertFails(write(shopInvite({ companyName: 'Maker' })));
  await assertFails(write(shopInvite({ replaces: 'trader' })));
  await assertFails(write(shopInvite({ invitedByContact: '+919999999999' })));
  await assertFails(write(shopInvite({ expiresAt: Timestamp.fromMillis(Date.now() + 30 * 864e5) })));
  await assertFails(setDoc(doc(trader(), B), shopInvite()));
});

test('a shop Admin invites below Admin; Staff cannot invite', async () => {
  await seed(`${S}/members/adm`, { role: 'ADMIN', status: 'active' });
  await seed(`${S}/members/hand`, { role: 'STAFF', status: 'active' });
  await assertFails(setDoc(doc(as('hand'), A), shopInvite({ invitedBy: 'hand' })));
  await assertFails(setDoc(doc(as('adm'), A), shopInvite({ invitedBy: 'adm', role: 'ADMIN' })));
  await assertSucceeds(setDoc(doc(as('adm'), A), shopInvite({ invitedBy: 'adm' })));
});

test('nobody outside a shop reads, lists, overwrites or withdraws its invites', async () => {
  await seedShopB();
  await seed(A, shopInvite());
  for (const db of [as('owner'), as('other')]) {
    await assertFails(getDoc(doc(db, A)));
    await assertFails(getDocs(query(collection(db, 'shopInvites'), where('cid', '==', 'shopA'))));
    await assertFails(getDocs(collection(db, 'shopInvites')));
    await assertFails(deleteDoc(doc(db, A)));
  }
  await assertFails(setDoc(doc(as('other'), A), theirInvite()));
  await assertFails(setDoc(doc(as('owner'), A), shopInvite({ invitedBy: 'owner' })));
  await assertSucceeds(getDocs(query(collection(trader(), 'shopInvites'), where('cid', '==', 'shopA'))));
  await assertSucceeds(deleteDoc(doc(trader(), A)));
});

test('one shop cannot hold a number against another, and the person may decline', async () => {
  await seedShopB();
  await assertSucceeds(setDoc(doc(trader(), A), shopInvite()));
  await assertSucceeds(setDoc(doc(as('other'), B), theirInvite()));
  await assertSucceeds(deleteDoc(doc(newbie(), A)));
  await assertSucceeds(joinShop(newbie(), 'shopB', 'STAFF'));
});

test('an expired shop invite no longer joins', async () => {
  await seed(A, shopInvite({ expiresAt: Timestamp.fromMillis(Date.now() - 1000) }));
  await assertFails(joinShop(newbie(), 'shopA', 'STAFF'));
});

test('a removed, paused or demoted sender takes their invites with them', async () => {
  await seed(A, shopInvite({ invitedBy: 'adm' }));
  for (const [role, status] of [['ADMIN', 'removed'], ['ADMIN', 'suspended'], ['STAFF', 'active']]) {
    await seed(`${S}/members/adm`, { role, status });
    await assertFails(joinShop(newbie(), 'shopA', 'STAFF'));
  }
  await seed(`${S}/members/adm`, { role: 'ADMIN', status: 'active' });
  await assertSucceeds(joinShop(newbie(), 'shopA', 'STAFF'));
});

test('a shop invite joins only its own shop, at its role, with the users record', async () => {
  await seedShopB();
  await seed(A, shopInvite());
  await assertFails(joinShop(newbie(), 'shopB', 'STAFF', { from: 'shopA' }));
  await assertFails(joinShop(newbie(), 'main', 'STAFF', { users: null, from: 'shopA' }));
  await assertFails(joinShop(newbie(), 'shopA', 'STAFF', { users: 'shopB' }));
  await assertFails(joinShop(newbie(), 'shopA', 'STAFF', { users: null }));
  await assertFails(joinShop(newbie(), 'shopA', 'ADMIN'));
  await assertFails(joinShop(newbie(), 'shopA', 'STAFF', { extra: { replaces: 'trader' } }));
  await assertFails(setDoc(doc(newbie(), 'users/newbie'), { company: 'shopA' }));
  await assertFails(joinShop(staff('+919999999999'), 'shopA', 'STAFF'));
  await assertSucceeds(joinShop(newbie(), 'shopA', 'STAFF'));
});

test('a manufacturer invite still cannot join a shop, nor can an active login move shops', async () => {
  await seedShopB();
  await invite(staffInvite('STAFF'));
  await assertFails(join(newbie(), S, 'STAFF'));
  await seed(A, shopInvite());
  await seed('users/newbie', { company: 'shopB' });
  for (const status of ['active', 'suspended']) {
    await seed(`${S2}/members/newbie`, { role: 'STAFF', status });
    await assertFails(joinShop(newbie(), 'shopA', 'STAFF'));
  }
});

test('a removed person joins another shop, or the manufacturer', async () => {
  await seedShopB();
  await seed(`${S2}/members/newbie`, { role: 'STAFF', status: 'removed' });
  await seed('users/newbie', { company: 'shopB', blocked: true });
  await assertFails(deleteDoc(doc(newbie(), 'users/newbie')));
  await seed(A, shopInvite());
  await assertSucceeds(joinShop(newbie(), 'shopA', 'STAFF'));

  await env.withSecurityRulesDisabled((ctx) => deleteDoc(doc(ctx.firestore(), `${S}/members/newbie`)));
  await seed('users/newbie', { company: 'shopB', blocked: true });
  await invite(staffInvite('STAFF'));
  const db = newbie();
  const b = writeBatch(db);
  b.set(doc(db, `${M}/members/newbie`), { role: 'STAFF', status: 'active', inviteKey: KEY });
  b.delete(doc(db, `invites/${KEY}`));
  b.delete(doc(db, 'users/newbie'));
  await assertSucceeds(b.commit());
});

test('a shop employee may leave, staying blocked until they join elsewhere; its Owner may not', async () => {
  await seedShopB();
  await seed(`${S}/members/newbie`, { role: 'STAFF', status: 'suspended' });
  await seed('users/newbie', { company: 'shopA', blocked: true });
  const leave = (db, uid, role, blocked = true) => {
    const b = writeBatch(db);
    b.update(doc(db, `${S}/members/${uid}`), { role, status: 'removed', changedBy: uid, changedAt: serverTimestamp() });
    b.update(doc(db, `users/${uid}`), { blocked });
    return b.commit();
  };
  await assertFails(leave(trader(), 'trader', 'OWNER'));
  await assertFails(leave(newbie(), 'newbie', 'STAFF', false));
  await assertSucceeds(leave(newbie(), 'newbie', 'STAFF'));
  await assertFails(updateDoc(doc(newbie(), 'users/newbie'), { blocked: false }));
  await seed(B, theirInvite());
  await assertSucceeds(joinShop(newbie(), 'shopB', 'STAFF'));
});

test('a shop renames itself on the manufacturer\'s list, only to its own name', async () => {
  await seed(`${M}/buyers/shopA`, { name: 'Shop', status: 'active' });
  await assertFails(updateDoc(doc(trader(), `${M}/buyers/shopA`), { name: 'Meera' }));
  await assertFails(updateDoc(doc(trader(), `${M}/buyers/shopA`), { status: 'removed' }));
  const db = trader();
  const b = writeBatch(db);
  b.update(doc(db, S), { name: 'Meera' });
  b.update(doc(db, `${M}/buyers/shopA`), { name: 'Meera' });
  await assertSucceeds(b.commit());
});

test('pause, removal and restore must carry users.blocked with them', async () => {
  await seed(`${S}/members/hand`, { role: 'STAFF', status: 'active' });
  await seed('users/hand', { company: 'shopA' });
  for (const status of ['suspended', 'removed']) {
    await assertFails(setStatus(manager('trader'), 'hand', status));
    await assertFails(setStatus(manager('trader'), 'hand', status, false));
    await assertSucceeds(setStatus(manager('trader'), 'hand', status, true));
    await assertFails(setStatus(manager('trader'), 'hand', 'active'));
    await assertSucceeds(setStatus(manager('trader'), 'hand', 'active', false));
  }
});

test('an Admin cannot block the Owner, and nobody outside the shop can block anyone', async () => {
  await seedShopB();
  await seed(`${S}/members/adm`, { role: 'ADMIN', status: 'active' });
  await seed('users/adm', { company: 'shopA' });
  await assertFails(updateDoc(doc(as('adm'), 'users/trader'), { blocked: true }));
  await assertFails(setStatus(manager('adm'), 'trader', 'suspended', true, 'OWNER'));
  await assertFails(updateDoc(doc(as('other'), 'users/adm'), { blocked: false }));
  await assertFails(updateDoc(doc(owner(), 'users/adm'), { blocked: false }));
  await assertFails(updateDoc(doc(as('adm'), 'users/adm'), { blocked: false }));
  await assertFails(updateDoc(doc(trader(), 'users/adm'), { company: 'shopB' }));
});

test('a shop cannot appoint a second Owner', async () => {
  await seed(`${S}/members/hand`, { role: 'STAFF', status: 'active' });
  const db = trader();
  const b = writeBatch(db);
  b.update(doc(db, `${S}/members/hand`), { role: 'OWNER', status: 'active', changedBy: 'trader', changedAt: serverTimestamp() });
  b.update(doc(db, S), { owners: arrayUnion('hand') });
  await assertFails(b.commit());
});
// #endregion
