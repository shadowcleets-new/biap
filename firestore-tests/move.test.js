// The move from the top-level layout to companies/main (stage 1 of buyers-and-companies).
// Run with the rest: npm test

import { test, before, beforeEach, after, describe } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, writeBatch, serverTimestamp, Timestamp } from 'firebase/firestore';

let env;
before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-biap-move',
    firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8180 },
  });
});
after(async () => { await env.cleanup(); });

beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'company/main'), { owners: ['owner'], claimedBy: 'owner', name: 'BIAP' });
    await setDoc(doc(db, 'members/owner'), { role: 'OWNER', status: 'active' });
    await setDoc(doc(db, 'members/staff'), { role: 'STAFF', status: 'active' });
    await setDoc(doc(db, 'designs/d1'), { name: 'Green', updatedBy: 'owner' });
  });
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const startMove = (db) => updateDoc(doc(db, 'company/main'), { moving: true });
const finish = (db) => {
  const b = writeBatch(db);
  b.update(doc(db, 'company/main'), { moving: false, movedTo: 'companies/main', movedAt: serverTimestamp() });
  b.update(doc(db, 'companies/main'), { movedAt: serverTimestamp() });
  return b.commit();
};
const copy = async (db) => {
  await setDoc(doc(db, 'companies/main'), { owners: ['owner'], claimedBy: 'owner', name: 'BIAP' });
  await setDoc(doc(db, 'companies/main/members/owner'), { role: 'OWNER', status: 'active' });
  await setDoc(doc(db, 'companies/main/members/staff'), { role: 'STAFF', status: 'active' });
  await setDoc(doc(db, 'companies/main/designs/d1'), { name: 'Green', updatedBy: 'owner' });
};

describe('the move', () => {
  test('only the Owner may start it', async () => {
    await assertFails(startMove(as('staff')));
    await assertSucceeds(startMove(as('owner')));
  });

  test('while copying, the old layout cannot change', async () => {
    await startMove(as('owner'));
    await assertFails(setDoc(doc(as('staff'), 'designs/d1'), { name: 'X', updatedBy: 'staff' }));
    await assertSucceeds(getDoc(doc(as('staff'), 'designs/d1')));
  });

  test('the Owner can stop a move, and the old layout works again', async () => {
    await startMove(as('owner'));
    await assertSucceeds(updateDoc(doc(as('owner'), 'company/main'), { moving: false }));
    await assertSucceeds(setDoc(doc(as('staff'), 'designs/d1'), { name: 'X', updatedBy: 'staff' }));
  });

  test('only the Owner copies into companies/main, and only before it is moved', async () => {
    await startMove(as('owner'));
    await assertFails(setDoc(doc(as('staff'), 'companies/main/designs/d2'), { name: 'Y', updatedBy: 'staff' }));
    await assertSucceeds(copy(as('owner')));
    await finish(as('owner'));
    await assertFails(setDoc(doc(as('owner'), 'companies/main/designs/d3'), { name: 'raw copy' }));
  });

  test('after the move the old layout is read-only and the new one works', async () => {
    const owner = as('owner');
    await startMove(owner);
    await copy(owner);
    await assertSucceeds(finish(owner));
    const staff = as('staff');
    await assertFails(setDoc(doc(staff, 'designs/d1'), { name: 'X', updatedBy: 'staff' }));
    await assertSucceeds(getDoc(doc(staff, 'designs/d1')));
    await assertSucceeds(setDoc(doc(staff, 'companies/main/designs/d1'), { name: 'X', updatedBy: 'staff' }));
    await assertFails(getDoc(doc(as('stranger'), 'companies/main/designs/d1')));
  });

  test('it can only point at companies/main, and cannot be undone from the app', async () => {
    const owner = as('owner');
    await assertFails(updateDoc(doc(owner, 'company/main'), { movedTo: 'companies/other' }));
    await startMove(owner);
    await copy(owner);
    await finish(owner);
    await assertFails(updateDoc(doc(owner, 'company/main'), { movedTo: null }));
  });

  test('no invites while copying', async () => {
    await startMove(as('owner'));
    await assertFails(setDoc(doc(as('owner'), 'invites/phone:+911234567890'), {
      role: 'STAFF', invitedBy: 'owner', expiresAt: Timestamp.fromMillis(Date.now() + 864e5),
    }));
  });
});
