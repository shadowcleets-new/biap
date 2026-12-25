// Seeds the LOCAL emulators (ports of ../firebase.json) with a supplier, one buyer shop and
// three shared designs, for trying ordering on two Android emulators. Test values only.
//   firebase emulators:start --only auth,firestore,storage --project biap-67a71   (repo root)
//   node seed-ordering.mjs
// On each Android emulator create files/use_emulators in the debug app, then sign in by email.
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { readFileSync } from 'node:fs';
import { doc, setDoc, serverTimestamp } from 'firebase/firestore';

const PROJECT = 'biap-67a71';
export const PASSWORD = 'local-test-only-1';

async function account(email, displayName) {
  const post = async (verb, body) =>
    (await fetch(`http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:${verb}?key=fake`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
    })).json();
  const made = await post('signUp', { email, password: PASSWORD, displayName });
  if (!made.localId) throw new Error(`${email}: ${JSON.stringify(made.error)}`);
  return made.localId;
}

const owner = await account('owner@test.example', 'Test Owner');
const buyer = await account('buyer@test.example', 'Test Buyer');

const env = await initializeTestEnvironment({
  projectId: PROJECT,
  firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8080 },
});
await env.withSecurityRulesDisabled(async (ctx) => {
  const db = ctx.firestore();
  const put = (path, data) => setDoc(doc(db, path), data);
  const now = Date.now();
  const M = 'companies/main';
  await put('company/main', { owners: [owner], claimedBy: owner, name: 'Test Workshop', movedTo: M });
  await put(M, { owners: [owner], name: 'Test Workshop' });
  await put(`${M}/members/${owner}`, { role: 'OWNER', status: 'active', displayName: 'Test Owner' });
  const sizes = ['M', 'L', 'XL'];
  for (const [id, name] of [['d1', 'Green Anarkali'], ['d2', 'Blue Straight'], ['d3', 'Rose Kurti']]) {
    await put(`${M}/designs/${id}`, {
      id, name, category: 'Kurti', sizes, stock: { M: 10, L: 10, XL: 10 }, createdAt: now, updatedAt: now, updatedBy: owner,
    });
    await put(`${M}/designPrices/${id}`, { prices: { M: 50000, L: 50000, XL: 55000 }, updatedAt: now, updatedBy: owner });
    for (const size of sizes) {
      await put(`${M}/batches/${id}-${size}`, {
        id: `${id}-${size}`, designId: id, size, number: 1, quantity: 10, remaining: 10, createdAt: now, updatedAt: now, updatedBy: owner,
      });
    }
    await put(`${M}/shopCatalogue/${id}`, {
      name, category: 'Kurti', sizes, photos: [], allBuyers: true, visibleTo: ['shopA'], updatedAt: serverTimestamp(), updatedBy: owner,
    });
  }
  await put('companies/shopA', { name: 'Sharma Garments', kind: 'TRADER', owners: [buyer], createdBy: buyer });
  await put(`companies/shopA/members/${buyer}`, { role: 'OWNER', status: 'active', displayName: 'Test Buyer' });
  await put(`users/${buyer}`, { company: 'shopA' });
  await put('companies/shopA/suppliers/main', { name: 'Test Workshop' });
  await put(`${M}/buyers/shopA`, { name: 'Sharma Garments', status: 'active' });
});
await env.cleanup();
console.log('seeded');
