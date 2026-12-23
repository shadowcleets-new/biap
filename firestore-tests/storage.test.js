// Company photos and voice notes, every role, on local copies of Firestore and Storage.

import { test, before, after, beforeEach } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, setDoc } from 'firebase/firestore';
import { ref, uploadBytes, getBytes, deleteObject, listAll } from 'firebase/storage';

let env;
const ROLES = { owner: 'OWNER', admin: 'ADMIN', manager: 'MANAGER', accountant: 'ACCOUNTANT', staff: 'STAFF', viewer: 'VIEWER' };
const jpg = new Uint8Array([0xff, 0xd8, 0xff, 0xd9]);

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-biap',
    firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8180 },
    storage: { rules: readFileSync('../storage.rules', 'utf8'), host: '127.0.0.1', port: 9299 },
  });
});
after(async () => { await env.cleanup(); });

beforeEach(async () => {
  await env.clearFirestore();
  await env.clearStorage();
  await env.withSecurityRulesDisabled(async (ctx) => {
    for (const [uid, role] of Object.entries(ROLES)) {
      await setDoc(doc(ctx.firestore(), `members/${uid}`), { role, status: 'active' });
    }
    await setDoc(doc(ctx.firestore(), 'members/suspended'), { role: 'STAFF', status: 'suspended' });
    await uploadBytes(ref(ctx.storage(), 'media/img_d1_1.enc'), jpg, { contentType: 'image/jpeg' });
    await uploadBytes(ref(ctx.storage(), 'media/img_job_j1_1.enc'), jpg, { contentType: 'image/jpeg' });
    await uploadBytes(ref(ctx.storage(), 'media/vn_j1_1.enc'), jpg, { contentType: 'audio/mp4' });
  });
});

const st = (uid) => env.authenticatedContext(uid).storage();

test('every active member sees design photos; strangers and suspended people do not', async () => {
  for (const uid of Object.keys(ROLES)) await assertSucceeds(getBytes(ref(st(uid), 'media/img_d1_1.enc')));
  await assertFails(getBytes(ref(st('stranger'), 'media/img_d1_1.enc')));
  await assertFails(getBytes(ref(st('suspended'), 'media/img_d1_1.enc')));
});

test('karigar work photos and voice notes: Owner, Admin, Manager only', async () => {
  for (const uid of ['owner', 'admin', 'manager']) {
    await assertSucceeds(getBytes(ref(st(uid), 'media/img_job_j1_1.enc')));
    await assertSucceeds(getBytes(ref(st(uid), 'media/vn_j1_1.enc')));
  }
  for (const uid of ['accountant', 'staff', 'viewer']) {
    await assertFails(getBytes(ref(st(uid), 'media/img_job_j1_1.enc')));
    await assertFails(getBytes(ref(st(uid), 'media/vn_j1_1.enc')));
  }
});

test('Staff add design photos; Accountant and Viewer do not', async () => {
  await assertSucceeds(uploadBytes(ref(st('staff'), 'media/img_d1_2.enc'), jpg, { contentType: 'image/jpeg' }));
  await assertFails(uploadBytes(ref(st('accountant'), 'media/img_d1_3.enc'), jpg, { contentType: 'image/jpeg' }));
  await assertFails(uploadBytes(ref(st('viewer'), 'media/img_d1_4.enc'), jpg, { contentType: 'image/jpeg' }));
  await assertFails(uploadBytes(ref(st('staff'), 'media/img_job_j1_2.enc'), jpg, { contentType: 'image/jpeg' }));
});

test('files are never overwritten, and only photos or audio are accepted', async () => {
  await assertFails(uploadBytes(ref(st('owner'), 'media/img_d1_1.enc'), jpg, { contentType: 'image/jpeg' }));
  await assertFails(uploadBytes(ref(st('owner'), 'media/img_d1_9.enc'), jpg, { contentType: 'application/pdf' }));
});

test('nothing outside media/ is allowed', async () => {
  await assertFails(uploadBytes(ref(st('owner'), 'designs/x.jpg'), jpg, { contentType: 'image/jpeg' }));
});

test('old versions are tidied by those who add them', async () => {
  await assertSucceeds(deleteObject(ref(st('staff'), 'media/img_d1_1.enc')));
  await env.withSecurityRulesDisabled((ctx) =>
    uploadBytes(ref(ctx.storage(), 'media/img_d1_1.enc'), jpg, { contentType: 'image/jpeg' }));
  await assertFails(deleteObject(ref(st('viewer'), 'media/img_d1_1.enc')));
});

test('those who add photos may list the folder to tidy old versions; others may not', async () => {
  await assertSucceeds(listAll(ref(st('staff'), 'media')));
  await assertFails(listAll(ref(st('viewer'), 'media')));
  await assertFails(listAll(ref(st('stranger'), 'media')));
});

test('after the move, membership is read from companies/main first', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'companies/main/members/newcomer'), { role: 'STAFF', status: 'active' });
    // Paused after the move: the old record still says active, the new one wins.
    await setDoc(doc(ctx.firestore(), 'companies/main/members/staff'), { role: 'STAFF', status: 'suspended' });
  });
  await assertSucceeds(getBytes(ref(st('newcomer'), 'media/img_d1_1.enc')));
  await assertFails(getBytes(ref(st('staff'), 'media/img_d1_1.enc')));
});

test('buyers read photos of designs shown to their shop, and nothing else', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'users/buyerA'), { company: 'shopA' });
    await setDoc(doc(db, 'companies/main/shopCatalogue/d1'), { visibleTo: ['shopA'] });
    await setDoc(doc(db, 'companies/main/shopCatalogue/d2'), { visibleTo: ['shopB'] });
    await uploadBytes(ref(ctx.storage(), 'shop/main/d1/img_d1_1.enc'), jpg, { contentType: 'image/jpeg' });
    await uploadBytes(ref(ctx.storage(), 'shop/main/d2/img_d2_1.enc'), jpg, { contentType: 'image/jpeg' });
  });
  await assertSucceeds(getBytes(ref(st('buyerA'), 'shop/main/d1/img_d1_1.enc')));
  await assertFails(getBytes(ref(st('buyerA'), 'shop/main/d2/img_d2_1.enc')));
  await assertFails(getBytes(ref(st('stranger'), 'shop/main/d1/img_d1_1.enc')));
  await assertFails(getBytes(ref(st('buyerA'), 'media/img_d1_1.enc')));
});

test('a paused or removed shop employee loses the supplier photos', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'users/hand'), { company: 'shopA', blocked: true });
    await setDoc(doc(db, 'users/back'), { company: 'shopA', blocked: false });
    await setDoc(doc(db, 'companies/main/shopCatalogue/d1'), { visibleTo: ['shopA'] });
    await uploadBytes(ref(ctx.storage(), 'shop/main/d1/img_d1_1.enc'), jpg, { contentType: 'image/jpeg' });
  });
  await assertFails(getBytes(ref(st('hand'), 'shop/main/d1/img_d1_1.enc')));
  await assertSucceeds(getBytes(ref(st('back'), 'shop/main/d1/img_d1_1.enc')));
});

test('Owner, Admin and Manager copy photos for buyers; Staff cannot', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    for (const [uid, role] of Object.entries(ROLES)) {
      await setDoc(doc(ctx.firestore(), `companies/main/members/${uid}`), { role, status: 'active' });
    }
  });
  await assertSucceeds(uploadBytes(ref(st('manager'), 'shop/main/d9/img_d9_1.enc'), jpg, { contentType: 'image/jpeg' }));
  await assertFails(uploadBytes(ref(st('staff'), 'shop/main/d9/img_d9_2.enc'), jpg, { contentType: 'image/jpeg' }));
  await assertSucceeds(deleteObject(ref(st('owner'), 'shop/main/d9/img_d9_1.enc')));
});

async function twoShops() {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    for (const [uid, role] of Object.entries(ROLES)) {
      await setDoc(doc(db, `companies/shopA/members/a-${uid}`), { role, status: 'active' });
    }
    await setDoc(doc(db, 'companies/shopA/members/a-paused'), { role: 'OWNER', status: 'suspended' });
    await setDoc(doc(db, 'companies/shopB/members/b-owner'), { role: 'OWNER', status: 'active' });
    await setDoc(doc(db, 'companies/main/members/owner'), { role: 'OWNER', status: 'active' });
    for (const cid of ['shopA', 'shopB', 'main']) {
      await uploadBytes(ref(ctx.storage(), `companies/${cid}/media/img_d1_1.enc`), jpg, { contentType: 'image/jpeg' });
    }
  });
}

test('a shop\'s members read its design photos; nobody else does', async () => {
  await twoShops();
  for (const uid of Object.keys(ROLES)) {
    await assertSucceeds(getBytes(ref(st(`a-${uid}`), 'companies/shopA/media/img_d1_1.enc')));
  }
  for (const uid of ['a-paused', 'b-owner', 'owner', 'stranger']) {
    await assertFails(getBytes(ref(st(uid), 'companies/shopA/media/img_d1_1.enc')));
  }
  await assertFails(getBytes(ref(st('a-owner'), 'companies/shopB/media/img_d1_1.enc')));
  await assertFails(getBytes(ref(st('a-owner'), 'media/img_d1_1.enc')));
  await assertFails(listAll(ref(st('a-owner'), 'media')));
});

test('a shop adds, lists and tidies only its own design photos', async () => {
  await twoShops();
  const put = (uid, path, contentType = 'image/jpeg') => uploadBytes(ref(st(uid), path), jpg, { contentType });
  await assertSucceeds(put('a-staff', 'companies/shopA/media/img_d2_1.enc'));
  await assertSucceeds(listAll(ref(st('a-staff'), 'companies/shopA/media')));
  await assertFails(listAll(ref(st('a-viewer'), 'companies/shopA/media')));
  await assertFails(listAll(ref(st('b-owner'), 'companies/shopA/media')));
  await assertFails(put('a-viewer', 'companies/shopA/media/img_d2_2.enc'));
  await assertFails(put('a-accountant', 'companies/shopA/media/img_d2_3.enc'));
  await assertFails(put('b-owner', 'companies/shopA/media/img_d2_4.enc'));
  await assertFails(put('owner', 'companies/shopA/media/img_d2_5.enc'));
  await assertFails(put('a-owner', 'media/img_d2_6.enc'));
  await assertFails(put('a-owner', 'companies/shopA/media/img_job_j1_1.enc'));
  await assertFails(put('a-owner', 'companies/shopA/media/vn_j1_1.enc', 'audio/mp4'));
  await assertFails(put('a-owner', 'companies/shopA/media/img_d2_7.enc', 'application/pdf'));
  await assertFails(put('a-owner', 'companies/shopA/media/img_d1_1.enc'));
  await assertFails(deleteObject(ref(st('b-owner'), 'companies/shopA/media/img_d1_1.enc')));
  await assertFails(deleteObject(ref(st('a-viewer'), 'companies/shopA/media/img_d1_1.enc')));
  await assertSucceeds(deleteObject(ref(st('a-staff'), 'companies/shopA/media/img_d1_1.enc')));
});

test('the main company is not reachable through the shop folders', async () => {
  await twoShops();
  await assertFails(getBytes(ref(st('owner'), 'companies/main/media/img_d1_1.enc')));
  await assertFails(listAll(ref(st('owner'), 'companies/main/media')));
  await assertFails(uploadBytes(ref(st('owner'), 'companies/main/media/img_d9_1.enc'), jpg, { contentType: 'image/jpeg' }));
});
