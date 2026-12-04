// Seeds the Firestore emulator with an old-layout company for the move walk-through.
// Run (emulators already started): node seed-legacy.mjs <ownerUid> [projectId]
// The emulator keeps each project apart: pass the app's own project id (google-services.json)
// so the app sees the seed. Only the local emulator is touched, never the live project.
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { readFileSync } from 'node:fs';
import { doc, setDoc } from 'firebase/firestore';

const owner = process.argv[2];
if (!owner) throw new Error('usage: node seed-legacy.mjs <ownerUid>');
const env = await initializeTestEnvironment({
  projectId: process.argv[3] ?? 'demo-biap',
  firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8080 },
});
await env.withSecurityRulesDisabled(async (ctx) => {
  const db = ctx.firestore();
  await setDoc(doc(db, 'company/main'), { owners: [owner], claimedBy: owner, name: 'Test company' });
  await setDoc(doc(db, `members/${owner}`), { role: 'OWNER', status: 'active', displayName: 'Owner' });
  for (let i = 1; i <= 30; i++) {
    await setDoc(doc(db, `designs/d${i}`), { id: `d${i}`, name: `Design ${i}`, category: 'Salwar Kameez', sizes: ['L'], stock: { L: i }, updatedAt: Date.now(), updatedBy: owner });
    await setDoc(doc(db, `designPrices/d${i}`), { prices: { L: 1000 * i }, updatedAt: Date.now(), updatedBy: owner });
    await setDoc(doc(db, `history/h${i}`), { kind: i % 2 ? 'stock' : 'price', by: owner, designId: `d${i}` });
  }
});
console.log('seeded');
process.exit(0);
