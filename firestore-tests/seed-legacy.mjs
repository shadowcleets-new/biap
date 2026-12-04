// Seeds the Firestore emulator with an old-layout company for the move walk-through.
// Run (emulators already started): node seed-legacy.mjs <ownerUid> [projectId] [bucket] [photo.jpg]
// With a bucket and a JPEG, designs 1-3 get that photo (media/img_d<i>_photo.enc), for
// walk-throughs that need real photos (stage 2-3 buyers).
// The emulator keeps each project apart: pass the app's own project id (google-services.json)
// so the app sees the seed. Only the local emulator is touched, never the live project.
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { readFileSync } from 'node:fs';
import { doc, setDoc } from 'firebase/firestore';
import { ref, uploadBytes } from 'firebase/storage';

const owner = process.argv[2];
const bucket = process.argv[4];
const jpg = process.argv[5] ? new Uint8Array(readFileSync(process.argv[5])) : null;
if (!owner) throw new Error('usage: node seed-legacy.mjs <ownerUid>');
const env = await initializeTestEnvironment({
  projectId: process.argv[3] ?? 'demo-biap',
  firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8080 },
  storage: { rules: readFileSync('../storage.rules', 'utf8'), host: '127.0.0.1', port: 9199 },
});
await env.withSecurityRulesDisabled(async (ctx) => {
  const db = ctx.firestore();
  await setDoc(doc(db, 'company/main'), { owners: [owner], claimedBy: owner, name: 'Test company' });
  await setDoc(doc(db, `members/${owner}`), { role: 'OWNER', status: 'active', displayName: 'Owner' });
  for (let i = 1; i <= 30; i++) {
    const photo = bucket && jpg && i <= 3 ? `img_d${i}_photo.enc` : null;
    if (photo) await uploadBytes(ref(ctx.storage(`gs://${bucket}`), `media/${photo}`), jpg, { contentType: 'image/jpeg' });
    await setDoc(doc(db, `designs/d${i}`), {
      id: `d${i}`, name: `Design ${i}`, category: 'Salwar Kameez', sizes: ['L'], stock: { L: i },
      updatedAt: Date.now(), updatedBy: owner, ...(photo ? { imageRef: photo, imageUpdatedAt: Date.now() } : {}),
    });
    await setDoc(doc(db, `designPrices/d${i}`), { prices: { L: 1000 * i }, updatedAt: Date.now(), updatedBy: owner });
    await setDoc(doc(db, `history/h${i}`), { kind: i % 2 ? 'stock' : 'price', by: owner, designId: `d${i}` });
  }
});
console.log('seeded');
process.exit(0);
