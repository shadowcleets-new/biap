// The published app version: readable by any active person, writable by no app.
import { test, before, beforeEach, after } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc } from 'firebase/firestore';

let env;
before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-biap-releases',
    firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8180 },
  });
});
after(async () => { await env.cleanup(); });

beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'releases/android'), { versionCode: 3 });
    await setDoc(doc(db, 'company/main'), { owners: ['owner'], movedTo: 'companies/main' });
    await setDoc(doc(db, 'companies/main/members/owner'), { role: 'OWNER', status: 'active' });
    await setDoc(doc(db, 'companies/main/members/gone'), { role: 'STAFF', status: 'suspended' });
    await setDoc(doc(db, 'companies/shopA/members/buyer'), { role: 'OWNER', status: 'active' });
    await setDoc(doc(db, 'users/buyer'), { company: 'shopA' });
  });
});

const release = (uid) => doc(uid ? env.authenticatedContext(uid).firestore() : env.unauthenticatedContext().firestore(), 'releases/android');

test('active staff and buyers can read the release', async () => {
  await assertSucceeds(getDoc(release('owner')));
  await assertSucceeds(getDoc(release('buyer')));
});

test('nobody else can', async () => {
  await assertFails(getDoc(release('gone')));
  await assertFails(getDoc(release('stranger')));
  await assertFails(getDoc(release(null)));
});

test('no app can publish a release, not even the owner', async () => {
  await assertFails(setDoc(release('owner'), { versionCode: 99 }));
});
