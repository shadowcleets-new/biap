// Every role against every kind of data, on a local copy of Firestore.
// Run: npm test   (starts the Firestore emulator, runs this file, stops it)

import { test, before, beforeEach, after, describe } from 'node:test';
import { readFileSync } from 'node:fs';
import {
  initializeTestEnvironment, assertSucceeds, assertFails,
} from '@firebase/rules-unit-testing';
import {
  doc, getDoc, setDoc, updateDoc, deleteDoc, writeBatch, collection, query, where, getDocs,
  serverTimestamp, Timestamp,
} from 'firebase/firestore';

let env;
// LAYOUT=companies runs every test against companies/main/... (stage 1 of buyers-and-companies).
const R = process.env.LAYOUT === 'companies' ? 'companies/main/' : '';
const CO = R ? 'companies/main' : 'company/main';
// Claiming creates the old layout only; those tests run once.
const legacyOnly = R ? test.skip : test;
const future = () => Timestamp.fromMillis(Date.now() + 7 * 864e5);
const past = () => Timestamp.fromMillis(Date.now() - 1000);

const PEOPLE = {
  owner: 'OWNER', owner2: 'OWNER', admin: 'ADMIN', manager: 'MANAGER',
  accountant: 'ACCOUNTANT', staff: 'STAFF', viewer: 'VIEWER',
};

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-biap',
    firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8180 },
  });
});
after(async () => { await env.cleanup(); });

// A company with one person in each role, one suspended member, and a design with its
// sensitive parts.
async function seed() {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, CO), { owners: ['owner', 'owner2'], claimedBy: 'owner' });
    if (R) await setDoc(doc(db, 'company/main'), { owners: ['owner', 'owner2'], claimedBy: 'owner', movedTo: 'companies/main' });
    for (const [uid, role] of Object.entries(PEOPLE)) {
      await setDoc(doc(db, R + `members/${uid}`), { role, status: 'active', displayName: uid });
    }
    await setDoc(doc(db, R + 'members/suspended'), { role: 'STAFF', status: 'suspended', displayName: 'x' });
    await setDoc(doc(db, R + 'designs/d1'), { name: 'Green Patti', updatedBy: 'owner' });
    await setDoc(doc(db, R + 'designPrices/d1'), { prices: { L: 99500 }, updatedBy: 'owner' });
    await setDoc(doc(db, R + 'designWorkshop/d1'), { karigars: ['Salim'] });
    await setDoc(doc(db, R + 'karigars/k1'), { name: 'Salim' });
    await setDoc(doc(db, R + 'jobWork/j1'), { karigarId: 'k1' });
    await setDoc(doc(db, R + 'batchCosts/b1'), { price: 50000, updatedBy: 'owner' });
    await setDoc(doc(db, R + 'orderPrices/o1'), { total: 100, updatedBy: 'owner' });
    await setDoc(doc(db, R + 'history/h1'), { kind: 'stock', by: 'staff', designId: 'd1' });
    await setDoc(doc(db, R + 'history/h2'), { kind: 'price', by: 'owner', designId: 'd1' });
    await setDoc(doc(db, R + 'audit/a1'), { by: 'owner', what: 'x' });
  });
}
beforeEach(seed);

const as = (uid, token = {}) => env.authenticatedContext(uid, token).firestore();

// #region Claiming the company

describe('claiming the company', () => {
  legacyOnly('the first person to set up becomes Owner', async () => {
    await env.clearFirestore();
    const db = as('first');
    const b = writeBatch(db);
    b.set(doc(db, R + 'members/first'), { role: 'OWNER', status: 'active', displayName: 'Me' });
    b.set(doc(db, CO), { owners: ['first'], claimedBy: 'first' });
    await assertSucceeds(b.commit());
  });

  legacyOnly('nobody can claim it a second time', async () => {
    const db = as('stranger');
    const b = writeBatch(db);
    b.set(doc(db, R + 'members/stranger'), { role: 'OWNER', status: 'active' });
    b.set(doc(db, CO), { owners: ['stranger'], claimedBy: 'stranger' });
    await assertFails(b.commit());
  });

  legacyOnly('a claim cannot name someone else as Owner', async () => {
    await env.clearFirestore();
    const db = as('first');
    const b = writeBatch(db);
    b.set(doc(db, R + 'members/first'), { role: 'OWNER', status: 'active' });
    b.set(doc(db, CO), { owners: ['someoneElse'], claimedBy: 'first' });
    await assertFails(b.commit());
  });

  legacyOnly('a stranger may see that the company exists, and nothing else', async () => {
    const db = as('stranger');
    await assertSucceeds(getDoc(doc(db, CO)));
    await assertFails(getDoc(doc(db, R + 'catalogue/fields')));
  });

  test('custom detail names: editors change them, Accountant and Viewer only read', async () => {
    await assertSucceeds(setDoc(doc(as('staff'), R + 'catalogue/fields'), { fields: { Fabric: 1 } }));
    await assertSucceeds(getDoc(doc(as('viewer'), R + 'catalogue/fields')));
    await assertFails(setDoc(doc(as('accountant'), R + 'catalogue/fields'), { fields: {} }));
    await assertFails(setDoc(doc(as('viewer'), R + 'catalogue/fields'), { fields: {} }));
  });

  test('a stranger cannot join without an invite', async () => {
    const db = as('stranger', { phone_number: '+919999999999' });
    await assertFails(setDoc(doc(db, R + 'members/stranger'), { role: 'VIEWER', status: 'active' }));
    await assertFails(getDoc(doc(db, R + 'designs/d1')));
  });
});

// #endregion

// #region Invites and joining

describe('invites', () => {
  test('Owner may invite an Admin; an Admin may not', async () => {
    await assertSucceeds(setDoc(doc(as('owner'), 'invites/phone:+911111111111'),
      { role: 'ADMIN', invitedBy: 'owner', expiresAt: future() }));
    await assertFails(setDoc(doc(as('admin'), 'invites/phone:+911111111111'),
      { role: 'ADMIN', invitedBy: 'admin', expiresAt: future() }));
  });

  test('Admin may invite Staff; Staff and Accountant may not invite anyone', async () => {
    await assertSucceeds(setDoc(doc(as('admin'), 'invites/phone:+912222222222'),
      { role: 'STAFF', invitedBy: 'admin', expiresAt: future() }));
    await assertFails(setDoc(doc(as('staff'), 'invites/phone:+913333333333'),
      { role: 'VIEWER', invitedBy: 'staff', expiresAt: future() }));
    await assertFails(setDoc(doc(as('accountant'), 'invites/phone:+913333333333'),
      { role: 'VIEWER', invitedBy: 'accountant', expiresAt: future() }));
  });

  async function invite(key, role, extra = {}) {
    await env.withSecurityRulesDisabled(async (ctx) =>
      setDoc(doc(ctx.firestore(), `invites/${key}`), { role, invitedBy: 'owner', expiresAt: future(), ...extra }));
  }

  function join(db, uid, key, role, extra = {}) {
    const b = writeBatch(db);
    b.set(doc(db, R + `members/${uid}`), { role, status: 'active', inviteKey: key, displayName: uid, ...extra });
    b.delete(doc(db, `invites/${key}`));
    return b;
  }

  test('the invited phone number joins at exactly the invited role', async () => {
    await invite('phone:+914444444444', 'STAFF');
    const db = as('newStaff', { phone_number: '+914444444444' });
    await assertSucceeds(join(db, 'newStaff', 'phone:+914444444444', 'STAFF').commit());
    await assertSucceeds(getDoc(doc(db, R + 'designs/d1')));
    await assertFails(getDoc(doc(db, R + 'designPrices/d1')));
  });

  test('a different phone number cannot use the invite', async () => {
    await invite('phone:+914444444444', 'STAFF');
    const db = as('thief', { phone_number: '+915555555555' });
    await assertFails(join(db, 'thief', 'phone:+914444444444', 'STAFF').commit());
  });

  test('the invitee cannot raise their own role', async () => {
    await invite('phone:+914444444444', 'STAFF');
    const db = as('newStaff', { phone_number: '+914444444444' });
    await assertFails(join(db, 'newStaff', 'phone:+914444444444', 'ADMIN').commit());
  });

  test('the invite must be used up while joining', async () => {
    await invite('phone:+914444444444', 'STAFF');
    const db = as('newStaff', { phone_number: '+914444444444' });
    await assertFails(setDoc(doc(db, R + 'members/newStaff'),
      { role: 'STAFF', status: 'active', inviteKey: 'phone:+914444444444' }));
  });

  test('an expired invite does not work', async () => {
    await invite('phone:+914444444444', 'STAFF', { expiresAt: past() });
    const db = as('newStaff', { phone_number: '+914444444444' });
    await assertFails(join(db, 'newStaff', 'phone:+914444444444', 'STAFF').commit());
  });

  test('a Google invite needs the verified email', async () => {
    await invite('email:dad@gmail.com', 'ACCOUNTANT');
    await assertFails(join(as('fake', { email: 'dad@gmail.com', email_verified: false }),
      'fake', 'email:dad@gmail.com', 'ACCOUNTANT').commit());
    await assertSucceeds(join(as('dad', { email: 'dad@gmail.com', email_verified: true }),
      'dad', 'email:dad@gmail.com', 'ACCOUNTANT').commit());
  });

  test('re-invite: a person with a new number comes back as the same person', async () => {
    await invite('phone:+916666666666', 'STAFF', { replaces: 'staff' });
    const db = as('staffNew', { phone_number: '+916666666666' });
    const b = join(db, 'staffNew', 'phone:+916666666666', 'STAFF', { replaces: 'staff' });
    b.update(doc(db, R + 'members/staff'), { status: 'replaced', replacedBy: 'staffNew' });
    await assertSucceeds(b.commit());
  });

  test('re-invite of an Owner swaps them on the Owners list', async () => {
    await invite('phone:+917777777777', 'OWNER', { replaces: 'owner2' });
    const db = as('owner2New', { phone_number: '+917777777777' });
    const b = join(db, 'owner2New', 'phone:+917777777777', 'OWNER', { replaces: 'owner2' });
    b.update(doc(db, R + 'members/owner2'), { status: 'replaced', replacedBy: 'owner2New' });
    b.update(doc(db, CO), { owners: ['owner', 'owner2New'] });
    await assertSucceeds(b.commit());
  });

  test('nobody can retire someone else\'s account without a re-invite naming it', async () => {
    await invite('phone:+914444444444', 'STAFF');
    const db = as('newStaff', { phone_number: '+914444444444' });
    const b = join(db, 'newStaff', 'phone:+914444444444', 'STAFF');
    b.update(doc(db, R + 'members/admin'), { status: 'replaced', replacedBy: 'newStaff' });
    await assertFails(b.commit());
  });
});

// #endregion

// #region Roles

describe('changing roles', () => {
  const change = (actor, uid, role, status = 'active') =>
    updateDoc(doc(as(actor), R + `members/${uid}`), { role, status, changedBy: actor, changedAt: serverTimestamp() });

  test('nobody changes their own role, not even an Owner', async () => {
    await assertFails(change('owner', 'owner', 'ADMIN'));
    await assertFails(change('staff', 'staff', 'ADMIN'));
  });

  test('Admin promotes Staff to Manager but not to Admin', async () => {
    await assertSucceeds(change('admin', 'staff', 'MANAGER'));
    await assertFails(change('admin', 'viewer', 'ADMIN'));
  });

  test('Admin cannot touch an Owner or another Admin', async () => {
    await assertFails(change('admin', 'owner', 'STAFF'));
    await seed();
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), R + 'members/admin2'), { role: 'ADMIN', status: 'active' }));
    await assertFails(change('admin', 'admin2', 'STAFF'));
  });

  test('Manager, Accountant and Staff cannot change anyone', async () => {
    await assertFails(change('manager', 'staff', 'VIEWER'));
    await assertFails(change('accountant', 'staff', 'VIEWER'));
    await assertFails(change('staff', 'viewer', 'STAFF'));
  });

  test('Owner makes someone an Owner only together with the Owners list', async () => {
    await assertFails(change('owner', 'admin', 'OWNER'));
    const db = as('owner');
    const b = writeBatch(db);
    b.update(doc(db, R + 'members/admin'), { role: 'OWNER', status: 'active', changedBy: 'owner', changedAt: serverTimestamp() });
    b.update(doc(db, CO), { owners: ['owner', 'owner2', 'admin'] });
    await assertSucceeds(b.commit());
  });

  test('Owner steps another Owner down, which leaves the Owners list with one', async () => {
    const db = as('owner');
    const b = writeBatch(db);
    b.update(doc(db, R + 'members/owner2'), { role: 'ADMIN', status: 'active', changedBy: 'owner', changedAt: serverTimestamp() });
    b.update(doc(db, CO), { owners: ['owner'] });
    await assertSucceeds(b.commit());
  });

  test('suspending an Owner must also take them off the Owners list', async () => {
    await assertFails(change('owner', 'owner2', 'OWNER', 'suspended'));
  });

  test('the Owners list can never be emptied', async () => {
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), CO), { owners: ['owner'], claimedBy: 'owner' }));
    await assertFails(updateDoc(doc(as('owner'), CO), { owners: [] }));
  });

  test('a suspended person is shut out of everything', async () => {
    await assertSucceeds(change('admin', 'staff', 'STAFF', 'suspended'));
    await assertFails(getDoc(doc(as('staff'), R + 'designs/d1')));
    await assertFails(getDoc(doc(as('suspended'), R + 'designs/d1')));
  });

  test('people may read their own record; only Owner and Admin read everyone', async () => {
    await assertSucceeds(getDoc(doc(as('staff'), R + 'members/staff')));
    await assertFails(getDoc(doc(as('staff'), R + 'members/owner')));
    await assertFails(getDocs(collection(as('manager'), R + 'members')));
    await assertSucceeds(getDocs(collection(as('admin'), R + 'members')));
  });

  test('records are never deleted', async () => {
    await assertFails(deleteDoc(doc(as('owner'), R + 'members/staff')));
  });
});

// #endregion

// #region What each role sees

describe('catalogue, prices and workshop', () => {
  const read = (uid, path) => getDoc(doc(as(uid), R + path));

  test('every active member sees the catalogue; strangers do not', async () => {
    for (const uid of Object.keys(PEOPLE)) await assertSucceeds(read(uid, 'designs/d1'));
    await assertFails(read('stranger', 'designs/d1'));
  });

  test('prices: Owner, Admin, Manager, Accountant only', async () => {
    for (const uid of ['owner', 'admin', 'manager', 'accountant']) {
      await assertSucceeds(read(uid, 'designPrices/d1'));
      await assertSucceeds(read(uid, 'batchCosts/b1'));
      await assertSucceeds(read(uid, 'orderPrices/o1'));
    }
    for (const uid of ['staff', 'viewer']) {
      await assertFails(read(uid, 'designPrices/d1'));
      await assertFails(read(uid, 'batchCosts/b1'));
      await assertFails(read(uid, 'orderPrices/o1'));
    }
  });

  test('karigars and their work: Owner, Admin, Manager only', async () => {
    for (const uid of ['owner', 'admin', 'manager']) {
      await assertSucceeds(read(uid, 'karigars/k1'));
      await assertSucceeds(read(uid, 'jobWork/j1'));
      await assertSucceeds(read(uid, 'designWorkshop/d1'));
    }
    for (const uid of ['accountant', 'staff', 'viewer']) {
      await assertFails(read(uid, 'karigars/k1'));
      await assertFails(read(uid, 'jobWork/j1'));
      await assertFails(read(uid, 'designWorkshop/d1'));
    }
  });

  test('Staff change designs, stock and orders, but not prices', async () => {
    const db = as('staff');
    await assertSucceeds(setDoc(doc(db, R + 'designs/d2'), { name: 'New', updatedBy: 'staff' }));
    await assertSucceeds(setDoc(doc(db, R + 'batches/b2'), { size: 'L', quantity: 5, updatedBy: 'staff' }));
    await assertSucceeds(setDoc(doc(db, R + 'orders/o2'), { lines: [], updatedBy: 'staff' }));
    await assertFails(setDoc(doc(db, R + 'designPrices/d2'), { prices: { L: 1 }, updatedBy: 'staff' }));
    await assertFails(setDoc(doc(db, R + 'orderPrices/o2'), { total: 1, updatedBy: 'staff' }));
  });

  test('Accountant only looks at the catalogue but works with prices', async () => {
    const db = as('accountant');
    await assertFails(setDoc(doc(db, R + 'designs/d1'), { name: 'Changed', updatedBy: 'accountant' }));
    await assertFails(setDoc(doc(db, R + 'orders/o3'), { lines: [], updatedBy: 'accountant' }));
    await assertSucceeds(setDoc(doc(db, R + 'designPrices/d1'), { prices: { L: 105000 }, updatedBy: 'accountant' }));
  });

  test('Viewer changes nothing', async () => {
    const db = as('viewer');
    await assertFails(setDoc(doc(db, R + 'designs/d1'), { name: 'x', updatedBy: 'viewer' }));
    await assertFails(setDoc(doc(db, R + 'batches/b9'), { updatedBy: 'viewer' }));
  });

  test('a change cannot be filed under someone else\'s name', async () => {
    await assertFails(setDoc(doc(as('staff'), R + 'designs/d1'), { name: 'x', updatedBy: 'owner' }));
  });

  test('nothing is deleted outright', async () => {
    await assertFails(deleteDoc(doc(as('owner'), R + 'designs/d1')));
    await assertFails(deleteDoc(doc(as('owner'), R + 'orders/o1')));
  });

  test('business settings: everyone reads, only Owner and Admin change them', async () => {
    await assertSucceeds(read('staff', 'settings/sizes'));
    await assertFails(setDoc(doc(as('staff'), R + 'settings/sizes'), { sizes: ['L'] }));
    await assertFails(setDoc(doc(as('manager'), R + 'settings/sizes'), { sizes: ['L'] }));
    await assertSucceeds(setDoc(doc(as('admin'), R + 'settings/sizes'), { sizes: ['L'] }));
  });
});

// #endregion

// #region History and the activity log

describe('history and activity log', () => {
  test('Staff see stock history but not price history', async () => {
    const db = as('staff');
    await assertSucceeds(getDoc(doc(db, R + 'history/h1')));
    await assertFails(getDoc(doc(db, R + 'history/h2')));
    await assertSucceeds(getDocs(query(collection(db, R + 'history'), where('kind', '==', 'stock'))));
    await assertFails(getDocs(collection(db, R + 'history')));
  });

  test('Staff cannot write a price history entry', async () => {
    await assertFails(setDoc(doc(as('staff'), R + 'history/h9'), { kind: 'price', by: 'staff' }));
    await assertSucceeds(setDoc(doc(as('staff'), R + 'history/h9'), { kind: 'stock', by: 'staff' }));
  });

  test('anyone active adds to the activity log under their own name only', async () => {
    await assertSucceeds(setDoc(doc(as('staff'), R + 'audit/a2'), { by: 'staff', at: serverTimestamp(), what: 'sold 2' }));
    await assertFails(setDoc(doc(as('staff'), R + 'audit/a3'), { by: 'owner', at: serverTimestamp(), what: 'x' }));
  });

  test('only Owner and Admin read the activity log, and nobody edits or deletes it', async () => {
    await assertFails(getDoc(doc(as('staff'), R + 'audit/a1')));
    await assertFails(getDoc(doc(as('manager'), R + 'audit/a1')));
    await assertSucceeds(getDoc(doc(as('admin'), R + 'audit/a1')));
    await assertFails(updateDoc(doc(as('owner'), R + 'audit/a1'), { what: 'rewritten' }));
    await assertFails(deleteDoc(doc(as('owner'), R + 'audit/a1')));
  });
});

// #endregion
