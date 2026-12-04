# Stages 2 + 3 - Who sees what, and inviting buyer shops: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Owner can invite a buyer shop and choose, per design and per buyer, which designs it sees. The buyer signs in and browses exactly those designs: photos, name, category and sizes. A buyer never sees prices, stock, karigars or any other design.

**Architecture:**
- **Buyer shops:** a buyer shop is a company of its own (`companies/{shop}`, kind `TRADER`). It is created by the buyer's own app when they accept a buyer invite, in one rule-checked batch. That same batch links it to the supplier at `companies/main/buyers/{shop}` and writes `users/{uid}.company`.
- **The buyer-safe copy:** the supplier's app keeps a copy of each design it shows, at `companies/main/shopCatalogue/{designId}`. The copy holds name, category, sizes, photo keys, `allBuyers` and `visibleTo` (a list of buyer shop ids). Its photos are copied into Storage under `shop/main/{designId}/`.
- **Keeping the copy in step:** one pure function, `ShopPlan.reconcile`, decides every change to these copies. It runs when designs, copies or buyers change, so renames, archiving and buyer removals reach them on their own.
- **What a buyer can read:** only copies whose `visibleTo` contains their shop, and only those photos. The rules enforce this.

**Tech Stack:** Kotlin, Compose with Material3 Expressive, Firestore and Storage security rules, Node `@firebase/rules-unit-testing`, Coil.

**Spec:** `docs/superpowers/specs/2026-12-04-buyers-and-companies-design.md`, sections 1, 2, 4, 8 and 11.
**Builds on:** stage 1 (`CompanyRoot`, the `companies/{cid}` rules).
**Release needs:** the Owner must have run the company move first. Every buyer feature is hidden until then.

---

## Deliberate differences from the spec

| Spec says | This plan does | Why |
|---|---|---|
| Who changes visibility: catalogue editors | Owner, Admin and Manager (`canShare`) | Choosing who outside the company sees a design is sharing. Staff can't share the catalogue today. |
| `userCompanies/{uid}` with a company switcher | `users/{uid}.company` names a person's buyer shop; no switcher | One login belongs to one company until stage 6. Staff of the main company have no `users` document. |
| Photos company-scoped under `companies/{cid}` | The photos a buyer may see are *copied* to `shop/main/{designId}/` | Production Storage rules may read **only 2 Firestore documents per check** (the emulator doesn't enforce this; see firebase-tools#11167). A copy at its own path is checked with exactly 2: `users/{uid}` and the copy itself. |
| The buyer's catalogue is in stage 4 | A **read-only** buyer catalogue is in stage 3 | Without it, nobody can see what a buyer sees. Basket and order requests stay in stage 4. |
| A shop's owner adds their own people | Deferred to stage 6 | One login per shop until then. |
| A second supplier links an existing shop | Deferred to stage 6 | Only the main company can be a supplier before traders become suppliers. |

**A known limit, written into the rules:** Storage can't afford a third lookup to check that a buyer's link is still active. Removing a buyer therefore **also removes their shop from every `visibleTo`**, in the same step (Task 6). Firestore rules do check the link on top of that.

---

## File structure

| File | Status | Responsibility |
|---|---|---|
| `firestore.rules` | Modify | Buyer invites, founding a shop, `users`, `buyers`, `suppliers`, `shopCatalogue`. |
| `storage.rules` | Modify | `shop/{cid}/{designId}/{file}`: buyers read, sharers add and delete. |
| `firestore-tests/buyers.test.js` | Create | Rule tests for everything above. |
| `firestore-tests/storage.test.js` | Modify | Photo tests for buyers. |
| `firestore-tests/package.json` | Modify | Run `buyers.test.js`. |
| `app/.../data/company/CompanyRoot.kt` | Modify | A shop's prefix from `users/{uid}`, and `isShop`. |
| `app/.../data/company/ShopPlan.kt` | Create | Pure logic: entries, visibility, reconcile, per-buyer choices. |
| `app/.../data/company/ShopCatalogue.kt` | Create | Live copies, the buyer list, writes, photo copies, reconcile loop, removing a buyer. |
| `app/.../data/company/Membership.kt` | Modify | `Invite` gains kind, cid, shop and supplier names; `acceptBuyerInvite`. |
| `app/.../data/InviteStore.kt` | Modify | `inviteBuyer`, the invite kind, the buyer message. |
| `app/.../data/DefaultDataRepository.kt` | Modify | Start and stop `ShopCatalogue` for sharers; `CompanyRoot.follow(uid)`. |
| `app/.../ui/buyers/WhoCanSeeSheet.kt` | Create | The "Who can see this" sheet on a design. |
| `app/.../ui/buyers/BuyersScreen.kt` | Create | Inviting shops, the buyer list, removing, "Designs this buyer sees". |
| `app/.../ui/buyer/BuyerHomeScreen.kt` | Create | What a buyer sees: the supplier's catalogue, a design's page, and the empty and removed states. |
| `app/.../ui/design/DesignDetailScreen.kt` | Modify | A "Buyers" button next to Share and QR labels. |
| `app/.../ui/profile/AccessManagementScreen.kt` and `AccessManagementViewModel.kt` | Modify | A "Buyers" card; staff invites only in the staff list. |
| `app/.../ui/auth/CompanyGate.kt` | Modify | Buyer invite text and accept; a shop member lands on `BuyerHomeScreen`. |
| `app/.../NavigationKeys.kt`, `Navigation.kt` | Modify | The `Buyers` key and entry. |
| `app/src/test/.../data/company/ShopPlanTest.kt`, `CompanyRootTest.kt` | Create / Modify | Unit tests. |
| `docs/feature-map/map.yaml`, `CHANGELOG.md`, the spec | Modify | Records. |

`app/...` means `app/src/main/java/com/sc/biap/`.

**Environment:**
- Git Bash in `C:\Users\acer\projects\biap`, with `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`.
- For the rule tests, also `export PATH="$JAVA_HOME/bin:$PATH"`.
- Instrumented tests and walk-throughs run on `emulator-5554` only.

---

### Task 1: Firestore rules for buyers

**Files:** Modify `firestore.rules`; create `firestore-tests/buyers.test.js`; modify `firestore-tests/package.json`.

- [ ] **Step 1: Write the failing tests.** Create `firestore-tests/buyers.test.js`:

```js
// Buyer shops and the shop catalogue (stages 2 and 3 of buyers-and-companies).
import { test, before, beforeEach, after, describe } from 'node:test';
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
```

Add `import assert from 'node:assert/strict';` as the second import line.

In `firestore-tests/package.json`, put `buyers.test.js` into the first `node --test` list, after `move.test.js`.

- [ ] **Step 2: Run them and see them fail**

Run: `cd firestore-tests && npm test`
Expected: the new `buyers.test.js` tests fail and every older test still passes.

- [ ] **Step 3: Add the rules.** All of the following goes in `firestore.rules`.

**(a) Inside `function acceptingInvite()` and `function acceptingInviteIn(cid)`.** Add this line after `return`:

```
        invite.get('kind', 'staff') == 'staff' &&
```

The result reads `return invite.get('kind', 'staff') == 'staff' && ...`.

**(b) In `match /invites/{key}`.** Add `&& request.resource.data.get('kind', 'staff') == 'staff'` to the existing `allow create, update`. Then add a second rule after it:

```
      // A buyer invite: a shop is invited to see the designs this company chooses for it.
      allow create, update: if moved()
        && !midMove()
        && request.resource.data.kind == 'buyer'
        && managesPeopleIn(request.resource.data.cid)
        && request.resource.data.invitedBy == request.auth.uid
        && request.resource.data.expiresAt > request.time
        && request.resource.data.buyerShopName is string
        && request.resource.data.buyerShopName.size() > 0;
```

**(c) Helpers.** Put these before `match /companies/{cid} {`:

```
    // #region Buyer shops and the shop catalogue (stages 2 and 3)

    // Sharing outside the company is for Owner, Admin and Manager - as the app's canShare.
    function sharesIn(cid) { return roleOf(cid, ['OWNER', 'ADMIN', 'MANAGER']); }

    function userDoc(uid) {
      return /databases/$(database)/documents/users/$(uid);
    }

    // The buyer shop the asker belongs to (users/{uid}.company), or '' for none.
    function myShop() {
      return exists(userDoc(request.auth.uid)) ? get(userDoc(request.auth.uid)).data.company : '';
    }

    function linkIn(cid, shop) {
      return /databases/$(database)/documents/companies/$(cid)/buyers/$(shop);
    }

    // An active member of a shop that cid still has as an active buyer.
    function buyerOf(cid, shop) {
      return shop != ''
        && activeIn(shop)
        && exists(linkIn(cid, shop))
        && get(linkIn(cid, shop)).data.status == 'active';
    }

    // A buyer invite addressed to the asker, unexpired, and used up in this same batch.
    function buyerInviteUsed(key) {
      let invite = get(invitePath(key)).data;
      return inviteKeyIsMine(key)
        && exists(invitePath(key))
        && invite.get('kind', 'staff') == 'buyer'
        && invite.expiresAt > request.time
        && !existsAfter(invitePath(key));
    }

    // Creating a new buyer shop, in the same batch that founds it.
    function foundingShop(shop) {
      return signedIn()
        && !exists(companyIn(shop))
        && getAfter(companyIn(shop)).data.createdBy == request.auth.uid;
    }

    // users/{uid}: which buyer shop a login belongs to. Written once, when founding it.
    match /users/{uid} {
      allow read: if signedIn() && request.auth.uid == uid;
      allow create: if signedIn()
        && request.auth.uid == uid
        && request.resource.data.keys().hasOnly(['company'])
        && foundingShop(request.resource.data.company);
      allow update, delete: if false;
    }

    // #endregion
```

**(d) Inside `match /companies/{cid} {`.** After `allow create, update: if copying(cid);`, add the founding rule:

```
      // Founding a buyer shop: only by accepting a buyer invite.
      allow create: if signedIn()
        && cid != 'main'
        && request.resource.data.kind == 'TRADER'
        && request.resource.data.createdBy == request.auth.uid
        && request.resource.data.owners == [request.auth.uid]
        && buyerInviteUsed(request.resource.data.inviteKey);
```

**(e) Inside `match /companies/{cid}/members/{uid}`.** After its existing `allow create`, add:

```
        // The founder of a buyer shop is its Owner.
        allow create: if signedIn()
          && request.auth.uid == uid
          && request.resource.data.status == 'active'
          && request.resource.data.role == 'OWNER'
          && foundingShop(cid);
```

**(f) Three new match blocks inside `match /companies/{cid} {`,** after `match /audit/{id} {...}`:

```
      // The shops this company supplies. Created by the shop's founder as they join.
      match /buyers/{shop} {
        allow read: if managesPeopleIn(cid) || sharesIn(cid) || (signedIn() && activeIn(shop));
        allow create: if foundingShop(shop)
          && request.resource.data.status == 'active'
          && buyerInviteUsed(request.resource.data.inviteKey)
          && get(invitePath(request.resource.data.inviteKey)).data.cid == cid
          && request.resource.data.name == get(invitePath(request.resource.data.inviteKey)).data.buyerShopName;
        allow update: if managesPeopleIn(cid)
          && changed().hasOnly(['status', 'changedBy', 'changedAt'])
          && request.resource.data.changedBy == request.auth.uid
          && request.resource.data.status in ['active', 'removed'];
        allow delete: if false;
      }

      // A buyer shop's suppliers, written by its founder in the joining batch.
      match /suppliers/{supplier} {
        allow read: if activeIn(cid);
        allow create: if foundingShop(cid) && getAfter(linkIn(supplier, cid)).data.status == 'active';
        allow update, delete: if false;
      }

      // The buyer-safe copy of each design this company shows to buyers. Never a price,
      // stock or karigar: only the fields below exist. A buyer's list query must ask
      // where('visibleTo', 'array-contains', <their shop>).
      match /shopCatalogue/{designId} {
        allow read: if sharesIn(cid)
          || (buyerOf(cid, myShop()) && resource.data.visibleTo.hasAny([myShop()]));
        allow create, update: if sharesIn(cid)
          && stampedByMe()
          && request.resource.data.keys().hasOnly(['name', 'category', 'sizes', 'photos', 'allBuyers', 'visibleTo', 'updatedAt', 'updatedBy']);
        allow delete: if sharesIn(cid);
      }
```

- [ ] **Step 4: Run all rule tests**

Run: `cd firestore-tests && npm test`
Expected: all pass, in both layouts.

**If only the list test fails** ("a buyer lists exactly the designs shown to their shop"), the rule engine could not prove `hasAny([myShop()])` from the query. Change both the rule and the query to use a map:
- The copy stores `shown: { <shop>: true }` instead of `visibleTo`.
- The rule checks `resource.data.shown[myShop()] == true`.
- The query is `where('shown.' + shop, '==', true)`.

Keep the `visibleTo` name everywhere else in this plan, and record the change in the CHANGELOG.

- [ ] **Step 5: Commit**

```bash
git add firestore.rules firestore-tests
git commit -m "feat(rules): buyer invites, founding a shop, buyers, suppliers, shop catalogue"
```

---

### Task 2: Storage rules for buyer photos

**Files:** Modify `storage.rules` and `firestore-tests/storage.test.js`.

- [ ] **Step 1: Failing tests.** Append to `firestore-tests/storage.test.js`:

```js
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
```

- [ ] **Step 2: Run them and see them fail**

Run: `cd firestore-tests && npm test`
Expected: the 2 new tests fail.

- [ ] **Step 3: Add the rules.** In `storage.rules`, add the following before `match /{allPaths=**}`:

```
    // Photos of designs shown to buyers: shop/<cid>/<designId>/<file>, copied there by
    // the supplier's app. LIMIT: production allows only 2 Firestore documents per rules
    // evaluation (the emulator does not enforce it, firebase-tools#11167). The read below
    // uses exactly two - users/{uid} and the design's shopCatalogue copy. Keep it so. A
    // removed buyer is also taken out of every visibleTo, so the missing link check is safe.
    match /shop/{cid}/{designId}/{file} {
      allow read: if request.auth != null
        && firestore.get(/databases/(default)/documents/companies/$(cid)/shopCatalogue/$(designId)).data.visibleTo
             .hasAny([firestore.get(/databases/(default)/documents/users/$(request.auth.uid)).data.company]);

      allow create: if sharerOf(cid)
        && resource == null
        && request.resource.size < 25 * 1024 * 1024
        && request.resource.contentType.matches('image/.*');
      allow update: if false;
      allow delete: if sharerOf(cid);
    }

    // Owner, Admin or Manager of cid. One Firestore document.
    function sharerOf(cid) {
      let m = /databases/(default)/documents/companies/$(cid)/members/$(request.auth.uid);
      return request.auth != null
        && firestore.exists(m)
        && firestore.get(m).data.status == 'active'
        && firestore.get(m).data.role in ['OWNER', 'ADMIN', 'MANAGER'];
    }
```

- [ ] **Step 4: Run the tests**

Run: `cd firestore-tests && npm test`
Expected: all pass.

- [ ] **Step 5: Commit**

```bash
git add storage.rules firestore-tests/storage.test.js
git commit -m "feat(rules): buyers read photos of designs shown to their shop"
```

---

### Task 3: CompanyRoot knows a buyer's shop

**Files:** Modify `app/.../data/company/CompanyRoot.kt`, `app/.../data/DefaultDataRepository.kt` (the `CompanyRoot.follow` line) and `app/src/test/.../CompanyRootTest.kt`.

- [ ] **Step 1: Failing test.** Add to `CompanyRootTest`:

```kotlin
    @Test fun aBuyerShopIsItsOwnCompany() {
        assertEquals("companies/s1/", CompanyRoot.prefixFor("companies/main", "s1"))
        assertEquals("companies/s1", CompanyRoot.companyDoc("companies/s1/"))
        assertEquals("companies/main/", CompanyRoot.prefixFor("companies/main", null))
    }
```

- [ ] **Step 2: Run it**

Run: `./gradlew :app:testDebugUnitTest --tests "com.sc.biap.data.company.CompanyRootTest" -q`
Expected: compilation FAIL, because `prefixFor` doesn't take two arguments yet.

- [ ] **Step 3: Implement.** In `CompanyRoot.kt`:
- Replace `prefixFor`.
- Replace `listener` and `follow` with the code below.
- Add `isShop` next to `prefix`.

```kotlin
    private val _isShop = MutableStateFlow(false)

    /** True when the signed-in person belongs to a buyer shop rather than the main company. */
    val isShop: StateFlow<Boolean> = _isShop.asStateFlow()

    private var listeners = listOf<ListenerRegistration>()
    private var movedTo: String? = null
    private var shop: String? = null
    private var movedKnown = false
    private var shopKnown = false

    /**
     * Follows, live, where this person's company lives: users/{uid}.company names a buyer
     * shop (stage 3); otherwise company/main.movedTo says whether the main company has moved.
     */
    @Synchronized
    fun follow(uid: String?) {
        listeners.forEach { it.remove() }
        listeners = emptyList()
        movedTo = null
        shop = null
        movedKnown = false
        shopKnown = false
        if (uid == null) {
            _prefix.value = null
            _isShop.value = false
            return
        }
        val db = FirebaseFirestore.getInstance()
        listeners = listOf(
            db.document(LEGACY_COMPANY).addSnapshotListener { snap, error ->
                if (error != null) {
                    Log.w("CompanyRoot", "company/main unreadable: ${error.message}")
                    return@addSnapshotListener
                }
                movedTo = snap?.getString("movedTo")
                movedKnown = true
                publish()
            },
            db.document("users/$uid").addSnapshotListener { snap, error ->
                if (error != null) {
                    Log.w("CompanyRoot", "users/$uid unreadable: ${error.message}")
                    return@addSnapshotListener
                }
                shop = snap?.getString("company")
                shopKnown = true
                publish()
            }
        )
    }

    // Only once both have answered: a buyer must never be shown the main company first.
    private fun publish() {
        if (!movedKnown || !shopKnown) return
        _isShop.value = !shop.isNullOrBlank()
        _prefix.value = prefixFor(movedTo, shop)
    }

    fun prefixFor(movedTo: String?, shop: String? = null): String = when {
        !shop.isNullOrBlank() -> "companies/$shop/"
        movedTo.isNullOrBlank() -> ""
        else -> "$movedTo/"
    }
```

In `DefaultDataRepository.kt`, change `CompanyRoot.follow(signedIn = user != null)` to `CompanyRoot.follow(user?.uid)`.

- [ ] **Step 4: Run the tests and build**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug spotlessCheck -q`
Expected: no output.

- [ ] **Step 5: Commit**

```bash
git add app/src
git commit -m "feat(company): CompanyRoot follows users/{uid} so a buyer opens their own shop"
```

---

### Task 4: ShopPlan (pure logic for the buyer-safe copies)

**Files:** Create `app/.../data/company/ShopPlan.kt` and `app/src/test/.../data/company/ShopPlanTest.kt`.

- [ ] **Step 1: Failing tests**

```kotlin
package com.sc.biap.data.company

import com.sc.biap.data.Design
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopPlanTest {
    private fun design(id: String, name: String = "Green", archived: Boolean = false) = Design(
        id = id, name = name, category = "Salwar Kameez", imageRef = "img_${id}_1.enc",
        sizeInventories = listOf(SizeInventory("L", 4, 99_500), SizeInventory("XL", 2, 99_500)),
        archivedAt = if (archived) 1L else 0L
    )

    private val all = setOf("a", "b")

    @Test fun aCopyCarriesOnlyWhatBuyersMaySee() {
        val e = ShopPlan.entryFor(design("d1"), Visibility(allBuyers = true, chosen = emptySet()), all)
        assertEquals(setOf("name", "category", "sizes", "photos", "allBuyers", "visibleTo"), e.toMap().keys)
        assertEquals(listOf("L", "XL"), e.sizes)
        assertEquals(listOf("a", "b"), e.visibleTo)
        assertEquals(listOf("img_d1_1.enc"), e.photos)
    }

    @Test fun nobodyRemovesTheCopy() {
        assertEquals(ShopChange.Delete("d1"), ShopPlan.set(design("d1"), Visibility.NOBODY, all))
    }

    @Test fun chosenBuyersOnlyIncludeActiveOnes() {
        val c = ShopPlan.set(design("d1"), Visibility(false, setOf("a", "gone")), all) as ShopChange.Put
        assertEquals(listOf("a"), c.entry.visibleTo)
    }

    @Test fun reconcileFollowsRenamesArchivingAndBuyers() {
        val current = mapOf(
            "d1" to ShopPlan.entryFor(design("d1"), Visibility(true, emptySet()), setOf("a")),
            "d2" to ShopPlan.entryFor(design("d2"), Visibility(false, setOf("b")), all),
            "d3" to ShopPlan.entryFor(design("d3"), Visibility(false, setOf("a")), all)
        )
        val changes = ShopPlan.reconcile(
            designs = listOf(design("d1"), design("d2", name = "Red"), design("d3", archived = true)),
            current = current,
            activeBuyers = all
        )
        // d1: "All my buyers" gains the new buyer b. d2: renamed. d3: archived, so removed.
        assertEquals(listOf("a", "b"), (changes.first { it.designId == "d1" } as ShopChange.Put).entry.visibleTo)
        assertEquals("Red", (changes.first { it.designId == "d2" } as ShopChange.Put).entry.name)
        assertEquals(ShopChange.Delete("d3"), changes.first { it.designId == "d3" })
    }

    @Test fun aRemovedBuyerLeavesEveryCopyAndAnOnlyBuyerCopyGoes() {
        val current = mapOf("d1" to ShopPlan.entryFor(design("d1"), Visibility(false, setOf("b")), all))
        assertEquals(listOf(ShopChange.Delete("d1")), ShopPlan.reconcile(listOf(design("d1")), current, setOf("a")))
    }

    @Test fun nothingChangesWhenAllIsInStep() {
        val current = mapOf("d1" to ShopPlan.entryFor(design("d1"), Visibility(false, setOf("a")), all))
        assertTrue(ShopPlan.reconcile(listOf(design("d1")), current, all).isEmpty())
    }

    @Test fun choosingForOneBuyerAddsAndRemovesOnlyThem() {
        val current = mapOf("d1" to ShopPlan.entryFor(design("d1"), Visibility(true, emptySet()), all))
        val changes = ShopPlan.forBuyer("b", shown = setOf("d2"), designs = listOf(design("d1"), design("d2")), current = current, activeBuyers = all)
        // d1 was "All my buyers": it becomes an explicit list without b. d2 is newly shown to b.
        assertEquals(listOf("a"), (changes.first { it.designId == "d1" } as ShopChange.Put).entry.visibleTo)
        assertEquals(false, (changes.first { it.designId == "d1" } as ShopChange.Put).entry.allBuyers)
        assertEquals(listOf("b"), (changes.first { it.designId == "d2" } as ShopChange.Put).entry.visibleTo)
    }
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `./gradlew :app:testDebugUnitTest --tests "com.sc.biap.data.company.ShopPlanTest" -q`
Expected: compilation FAIL, "Unresolved reference: ShopPlan".

- [ ] **Step 3: Implement**

```kotlin
/**
 * @file ShopPlan.kt
 * @description Pure rules for the buyer-safe copy of a design (companies/main/shopCatalogue).
 *   A copy holds ONLY name, category, sizes, photo keys and who may see it - never a price,
 *   stock, karigar or history. visibleTo always lists the active buyer shops that may see it
 *   ("All my buyers" is expanded), because Storage rules can only afford to check that list.
 */
package com.sc.biap.data.company

import com.sc.biap.data.Design

/** Who may see a design. Nobody, every buyer (now and later), or the [chosen] shops. */
data class Visibility(val allBuyers: Boolean, val chosen: Set<String>) {
    val isNobody: Boolean get() = !allBuyers && chosen.isEmpty()

    companion object {
        val NOBODY = Visibility(false, emptySet())
    }
}

data class ShopEntry(
    val name: String,
    val category: String,
    val sizes: List<String>,
    val photos: List<String>,
    val allBuyers: Boolean,
    val visibleTo: List<String>
) {
    val visibility: Visibility get() = Visibility(allBuyers, if (allBuyers) emptySet() else visibleTo.toSet())

    /** The record's fields, exactly the ones firestore.rules allows (plus updatedAt/updatedBy on write). */
    fun toMap(): Map<String, Any> = mapOf(
        "name" to name,
        "category" to category,
        "sizes" to sizes,
        "photos" to photos,
        "allBuyers" to allBuyers,
        "visibleTo" to visibleTo
    )
}

sealed interface ShopChange {
    val designId: String

    data class Put(override val designId: String, val entry: ShopEntry) : ShopChange
    data class Delete(override val designId: String) : ShopChange
}

object ShopPlan {
    fun photoKeys(d: Design): List<String> = d.photos.mapNotNull { it.ref?.takeIf(String::isNotBlank) }

    fun entryFor(d: Design, v: Visibility, activeBuyers: Set<String>) = ShopEntry(
        name = d.name,
        category = d.category,
        sizes = d.sizeInventories.map { it.size },
        photos = photoKeys(d),
        allBuyers = v.allBuyers,
        visibleTo = (if (v.allBuyers) activeBuyers else v.chosen intersect activeBuyers).sorted()
    )

    /** Setting a design's visibility from its page. */
    fun set(d: Design, v: Visibility, activeBuyers: Set<String>): ShopChange = if (v.isNobody || d.isArchived) {
        ShopChange.Delete(d.id)
    } else {
        ShopChange.Put(d.id, entryFor(d, v, activeBuyers))
    }

    /** What must change so every copy matches its design, and the buyers who are still active. */
    fun reconcile(designs: List<Design>, current: Map<String, ShopEntry>, activeBuyers: Set<String>): List<ShopChange> {
        val byId = designs.associateBy { it.id }
        return current.mapNotNull { (id, e) ->
            val d = byId[id] ?: return@mapNotNull ShopChange.Delete(id)
            val want = set(d, e.visibility.let { v -> if (v.allBuyers) v else Visibility(false, v.chosen intersect activeBuyers) }, activeBuyers)
            if (want is ShopChange.Put && want.entry == e) null else want
        }
    }

    /** "Designs this buyer sees": shows [shown] to [buyer] and hides every other design from them. */
    fun forBuyer(
        buyer: String,
        shown: Set<String>,
        designs: List<Design>,
        current: Map<String, ShopEntry>,
        activeBuyers: Set<String>
    ): List<ShopChange> = designs.filter { !it.isArchived }.mapNotNull { d ->
        val e = current[d.id]
        val wantIn = d.id in shown
        if ((buyer in e?.visibleTo.orEmpty()) == wantIn) return@mapNotNull null
        // Choosing for one buyer turns "All my buyers" into an explicit list.
        val before = if (e?.allBuyers == true) activeBuyers else e?.visibleTo.orEmpty().toSet()
        set(d, Visibility(false, if (wantIn) before + buyer else before - buyer), activeBuyers)
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :app:testDebugUnitTest --tests "com.sc.biap.data.company.ShopPlanTest" spotlessCheck -q`
Expected: no output (PASS).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/sc/biap/data/company/ShopPlan.kt app/src/test/java/com/sc/biap/data/company/ShopPlanTest.kt
git commit -m "feat(buyers): ShopPlan - buyer-safe copies, visibility, reconcile"
```

---

### Task 5: Invites for buyer shops, and accepting them

**Files:** Modify `app/.../data/InviteStore.kt`, `app/.../data/company/Membership.kt` and `app/.../ui/profile/AccessManagementViewModel.kt`.

- [ ] **Step 1: InviteStore.**

In `InviteStore.Invite`, add the fields `val kind: String = "staff",` and `val buyerShopName: String? = null`.

In `pending()`, add to the `Invite(...)` mapping:

```kotlin
                        kind = it.getString("kind") ?: "staff",
                        buyerShopName = it.getString("buyerShopName")
```

Then add these functions:

```kotlin
    /** A buyer shop's invite text. */
    fun buyerMessageFor(invite: Invite, supplier: String): String = "${invite.invitedByName} has invited ${invite.buyerShopName} " +
        "to see $supplier's catalogue on BIAP. Install the app and sign in " +
        (if (invite.isEmail) "with Google using ${invite.contact}" else "with this phone number") +
        " within $DAYS_VALID days to accept."

    /** Invite a buyer shop to see the designs chosen for it. Null on success, else a reason. */
    suspend fun inviteBuyer(key: String, shopName: String, supplierName: String): String? = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: return@withContext "You are not signed in."
        if (shopName.isBlank()) return@withContext "Type the shop's name."
        try {
            invites.document(key).set(
                mapOf(
                    "kind" to "buyer",
                    "cid" to com.sc.biap.data.company.CompanyRoot.CID,
                    "buyerShopName" to shopName.trim(),
                    "supplierName" to supplierName,
                    "role" to AccessLevel.OWNER.name,
                    "invitedBy" to user.uid,
                    "invitedByName" to nameOf(user),
                    "invitedAt" to FieldValue.serverTimestamp(),
                    "expiresAt" to Timestamp(Date(System.currentTimeMillis() + DAYS_VALID * 86_400_000L))
                )
            ).await()
            com.sc.biap.data.company.Audit.log("Invited the shop ${shopName.trim()} (${key.substringAfter(':')}) as a buyer")
            null
        } catch (e: Exception) {
            Log.w(TAG, "could not create buyer invite: ${e.message}")
            "The server refused that invite. ${e.localizedMessage.orEmpty()}".trim()
        }
    }
```

- [ ] **Step 2: The staff list shows staff invites only.** In `AccessManagementViewModel.kt`, find the call to `InviteStore.pending()`:

Run: `grep -n "InviteStore.pending()" app/src/main/java/com/sc/biap/ui/profile/AccessManagementViewModel.kt`

Change that expression to `InviteStore.pending().filter { it.kind == "staff" }`.

- [ ] **Step 3: Membership.** Replace `data class Invite(...)` in `Membership.kt` with:

```kotlin
/** An invite waiting for the signed-in person. A buyer invite founds their shop. */
data class Invite(
    val key: String,
    val role: AccessLevel,
    val replaces: String?,
    val invitedByName: String,
    val kind: String = "staff",
    val cid: String? = null,
    val buyerShopName: String? = null,
    val supplierName: String? = null
) {
    val isBuyer: Boolean get() = kind == "buyer"
}
```

In `findInvite`, add the following to the `Invite(...)` it returns:

```kotlin
                invitedByName = snap.getString("invitedByName").orEmpty(),
                kind = snap.getString("kind") ?: "staff",
                cid = snap.getString("cid"),
                buyerShopName = snap.getString("buyerShopName"),
                supplierName = snap.getString("supplierName")
```

Then add, after `acceptInvite`:

```kotlin
    /**
     * Accept a buyer invite: found this person's shop and link it to the supplier, in one
     * batch that firestore.rules checks against the invite. users/{uid} then points
     * CompanyRoot at the shop, and the app opens the buyer's view.
     */
    suspend fun acceptBuyerInvite(invite: Invite): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return "You are not signed in."
        val supplier = invite.cid
        val shopName = invite.buyerShopName
        if (supplier == null || shopName.isNullOrBlank()) return "That invite is incomplete. Ask for a new one."
        return try {
            val shop = db.collection("companies").document().id
            val now = FieldValue.serverTimestamp()
            db.batch().apply {
                set(
                    db.document("companies/$shop"),
                    mapOf("name" to shopName, "kind" to "TRADER", "createdBy" to user.uid, "createdAt" to now, "owners" to listOf(user.uid), "inviteKey" to invite.key)
                )
                set(
                    db.document("companies/$shop/members/${user.uid}"),
                    identity(user) + mapOf("role" to AccessLevel.OWNER.name, "status" to STATUS_ACTIVE, "joinedVia" to "buyer-invite")
                )
                set(
                    db.document("companies/$supplier/buyers/$shop"),
                    mapOf("name" to shopName, "status" to "active", "inviteKey" to invite.key, "joinedBy" to user.uid, "joinedAt" to now)
                )
                set(db.document("companies/$shop/suppliers/$supplier"), mapOf("name" to invite.supplierName.orEmpty(), "since" to now))
                set(db.document("users/${user.uid}"), mapOf("company" to shop))
                delete(db.document("invites/${invite.key}"))
            }.commit().await()
            null
        } catch (e: Exception) {
            Log.w(TAG, "buyer accept failed: ${e.message}")
            "That invite could not be used. It may have expired - ask for a new one."
        }
    }
```

- [ ] **Step 4: Build**

Run: `./gradlew :app:assembleDebug :app:testDebugUnitTest spotlessCheck -q`
Expected: no output.

- [ ] **Step 5: Commit**

```bash
git add app/src
git commit -m "feat(buyers): buyer invites, and accepting one founds the shop"
```

---

### Task 6: ShopCatalogue (live copies, buyers, photos)

**Files:** Create `app/.../data/company/ShopCatalogue.kt`; modify `app/.../data/DefaultDataRepository.kt` (`followCompany`).

- [ ] **Step 1: Implement**

```kotlin
/**
 * @file ShopCatalogue.kt
 * @description The supplier side of buyers: the buyer-safe copies (companies/main/shopCatalogue),
 *   the buyer shops (companies/main/buyers), and their photos (Storage shop/main/<design>/).
 *   Runs on the phones of Owner, Admin and Manager once the company has moved. ShopPlan
 *   decides every change; this file only reads and writes. Writes are idempotent, so
 *   several phones running it at once is harmless.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. ACTIONS
 * 4. WRITING
 */
package com.sc.biap.data.company

// #region 1. Imports
import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.storageMetadata
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.Design
import com.sc.biap.util.DriveImageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
// #endregion

object ShopCatalogue {
    // #region 2. State
    data class Buyer(val cid: String, val name: String, val active: Boolean)

    private const val TAG = "ShopCatalogue"
    private val root = CompanyRoot.MOVED_TO
    private val db get() = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writing = Mutex()

    private val _entries = MutableStateFlow<Map<String, ShopEntry>>(emptyMap())
    val entries: StateFlow<Map<String, ShopEntry>> = _entries.asStateFlow()

    private val _buyers = MutableStateFlow<List<Buyer>>(emptyList())
    val buyers: StateFlow<List<Buyer>> = _buyers.asStateFlow()

    private var listeners = listOf<ListenerRegistration>()
    private var job: Job? = null

    fun activeBuyers(): Set<String> = _buyers.value.filter { it.active }.map { it.cid }.toSet()

    @OptIn(FlowPreview::class)
    @Synchronized
    fun start(context: Context) {
        if (listeners.isNotEmpty()) return
        listeners = listOf(
            db.collection("$root/shopCatalogue").addSnapshotListener { s, e ->
                if (e != null) Log.w(TAG, "copies: ${e.message}")
                if (s != null) _entries.value = s.documents.associate { it.id to entryOf(it) }
            },
            db.collection("$root/buyers").addSnapshotListener { s, e ->
                if (e != null) Log.w(TAG, "buyers: ${e.message}")
                if (s != null) {
                    _buyers.value = s.documents
                        .map { Buyer(it.id, it.getString("name").orEmpty(), it.getString("status") == "active") }
                        .sortedBy { it.name.lowercase() }
                }
            }
        )
        val repo = DefaultDataRepository.getInstance(context)
        // Renames, archiving and buyer changes reach the copies on their own.
        job = scope.launch {
            combine(repo.biData, _entries, _buyers) { data, current, _ -> data.designs to current }
                .debounce(2_000)
                .collect { (designs, current) -> write(context, ShopPlan.reconcile(designs, current, activeBuyers()), current) }
        }
    }

    @Synchronized
    fun stop() {
        listeners.forEach { it.remove() }
        listeners = emptyList()
        job?.cancel()
        job = null
        _entries.value = emptyMap()
        _buyers.value = emptyList()
    }
    // #endregion

    // #region 3. Actions

    /** "Who can see this" on a design. Null on success, else a reason to show. */
    suspend fun setVisibility(context: Context, design: Design, v: Visibility): String? = attempt {
        write(context, listOf(ShopPlan.set(design, v, activeBuyers())), _entries.value)
    }

    /** "Designs this buyer sees". Null on success, else a reason to show. */
    suspend fun setBuyerDesigns(context: Context, buyer: String, shown: Set<String>, designs: List<Design>): String? = attempt {
        write(context, ShopPlan.forBuyer(buyer, shown, designs, _entries.value, activeBuyers()), _entries.value)
    }

    /**
     * Stop sharing with a shop: its link becomes "removed", and it is taken out of every
     * copy straight away. The Storage rules rely on that second part.
     */
    suspend fun removeBuyer(context: Context, buyer: Buyer): String? = attempt {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("not signed in")
        db.document("$root/buyers/${buyer.cid}")
            .update(mapOf("status" to "removed", "changedBy" to uid, "changedAt" to FieldValue.serverTimestamp())).await()
        val designs = DefaultDataRepository.getInstance(context).biData.value.designs
        write(context, ShopPlan.reconcile(designs, _entries.value, activeBuyers() - buyer.cid), _entries.value)
        Audit.log("Stopped sharing the catalogue with ${buyer.name}")
    }

    private suspend fun attempt(block: suspend () -> Unit): String? = try {
        block()
        null
    } catch (e: Exception) {
        Log.w(TAG, "refused: ${e.message}")
        "That did not go through. Check the internet and try again."
    }
    // #endregion

    // #region 4. Writing
    private suspend fun write(context: Context, changes: List<ShopChange>, current: Map<String, ShopEntry>) = writing.withLock {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@withLock
        for (c in changes) {
            val before = current[c.designId]?.photos.orEmpty()
            when (c) {
                is ShopChange.Put -> {
                    // Photos first: a buyer must never see a copy whose photo is not there yet.
                    (c.entry.photos - before.toSet()).forEach { copyPhoto(context, c.designId, it) }
                    db.document("$root/shopCatalogue/${c.designId}")
                        .set(c.entry.toMap() + mapOf("updatedAt" to FieldValue.serverTimestamp(), "updatedBy" to uid)).await()
                    (before - c.entry.photos.toSet()).forEach { deletePhoto(c.designId, it) }
                }

                is ShopChange.Delete -> {
                    db.document("$root/shopCatalogue/${c.designId}").delete().await()
                    before.forEach { deletePhoto(c.designId, it) }
                }
            }
        }
    }

    private fun photoRef(designId: String, key: String) = FirebaseStorage.getInstance().reference.child("shop/${CompanyRoot.CID}/$designId/$key")

    // Write-once: an existing copy is refused by the rules, and that counts as done.
    private suspend fun copyPhoto(context: Context, designId: String, key: String) {
        val file = DriveImageStore.ensureLocal(context, key) ?: run {
            Log.w(TAG, "no local copy of $key to share")
            return
        }
        runCatching { photoRef(designId, key).putFile(Uri.fromFile(file), storageMetadata { contentType = "image/jpeg" }).await() }
            .onFailure { Log.i(TAG, "$key not copied (may already be there): ${it.message}") }
    }

    private suspend fun deletePhoto(designId: String, key: String) {
        runCatching { photoRef(designId, key).delete().await() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun entryOf(d: DocumentSnapshot) = ShopEntry(
        name = d.getString("name").orEmpty(),
        category = d.getString("category").orEmpty(),
        sizes = (d.get("sizes") as? List<String>).orEmpty(),
        photos = (d.get("photos") as? List<String>).orEmpty(),
        allBuyers = d.getBoolean("allBuyers") == true,
        visibleTo = (d.get("visibleTo") as? List<String>).orEmpty()
    )
    // #endregion
}
```

- [ ] **Step 2: Start it for sharers.** In `DefaultDataRepository.followCompany()`, inside the `collect` block, after the `if (... isActive) CompanySync.start(context, m) else { ... }` statement, add:

```kotlin
                // Stages 2 and 3: the buyer-safe copies, kept by Owner, Admin and Manager of the
                // main company once it has moved.
                val sharing = ready && m is com.sc.biap.data.company.MemberState.Member && m.isActive &&
                    m.role.canShare && com.sc.biap.data.company.CompanyRoot.prefix.value == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/"
                if (sharing) com.sc.biap.data.company.ShopCatalogue.start(context) else com.sc.biap.data.company.ShopCatalogue.stop()
```

The `combine` here already includes `CompanyRoot.prefix` (from stage 1), so this runs again when the move finishes.

- [ ] **Step 3: Build**

Run: `./gradlew :app:assembleDebug :app:testDebugUnitTest spotlessCheck -q`
Expected: no output.

- [ ] **Step 4: Commit**

```bash
git add app/src
git commit -m "feat(buyers): ShopCatalogue keeps buyer-safe copies and their photos in step"
```

---

### Task 7: The supplier's screens

**Files:**
- Create `app/.../ui/buyers/WhoCanSeeSheet.kt` and `app/.../ui/buyers/BuyersScreen.kt`.
- Modify `DesignDetailScreen.kt`, `AccessManagementScreen.kt`, `NavigationKeys.kt` and `Navigation.kt`.

- [ ] **Step 0: UI consistency.**
  1. Run `ui-consistency:finding-patterns` on `ui/profile` and `ui/design`. These are new screens and a new sheet.
  2. Follow the checklist it writes. As found in stage 1:
     - `Card(shape = AtelierShapes.CornerLarge, colors = cardColors(surface))`
     - buttons with `shapes = ButtonDefaults.shapes()`
     - `TopAppBar` titles in `titleLargeStrong`
     - `LoadingIndicator` while waiting
  3. Run `ui-consistency:verifying` afterwards.
  4. The code below follows those patterns. Where the skills find a different house pattern, the house pattern wins.

- [ ] **Step 1: WhoCanSeeSheet.kt**

```kotlin
/**
 * @file WhoCanSeeSheet.kt
 * @description "Who can see this" for one design: Nobody, All my buyers, or chosen buyers.
 *   Only Owner, Admin and Manager reach it. Buyers only ever get the name, category, sizes
 *   and photos.
 */
package com.sc.biap.ui.buyers

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import com.sc.biap.data.Design
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.data.company.Visibility
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodyMediumStrong
import kotlinx.coroutines.launch
// #endregion

private enum class Choice(val label: String) { NOBODY("Nobody"), ALL("All my buyers"), CHOSEN("Chosen buyers") }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WhoCanSeeSheet(design: Design, current: Visibility, buyers: List<ShopCatalogue.Buyer>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choice by remember { mutableStateOf(if (current.allBuyers) Choice.ALL else if (current.chosen.isEmpty()) Choice.NOBODY else Choice.CHOSEN) }
    var chosen by remember { mutableStateOf(current.chosen) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val active = buyers.filter { it.active }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            Text("Who can see this", style = MaterialTheme.typography.titleMedium)
            Text(
                "Buyers see the name, category, sizes and photos. Never prices, stock or karigars.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Choice.entries.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = choice == c, role = Role.RadioButton, onClick = { choice = c }),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = choice == c, onClick = null)
                    Text(c.label, style = MaterialTheme.typography.bodyMediumStrong)
                }
            }
            if (choice == Choice.CHOSEN) {
                if (active.isEmpty()) {
                    Text("You have no buyers yet. Invite a shop from Team Access, then Buyers.", style = MaterialTheme.typography.bodySmall)
                }
                active.forEach { b ->
                    Row(
                        Modifier.fillMaxWidth().padding(start = AtelierSpacing.Base)
                            .toggleable(value = b.cid in chosen, role = Role.Checkbox, onValueChange = { on -> chosen = if (on) chosen + b.cid else chosen - b.cid }),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = b.cid in chosen, onCheckedChange = null)
                        Text(b.name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(
                shapes = ButtonDefaults.shapes(),
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    busy = true
                    val v = when (choice) {
                        Choice.NOBODY -> Visibility.NOBODY
                        Choice.ALL -> Visibility(true, emptySet())
                        Choice.CHOSEN -> Visibility(false, chosen)
                    }
                    scope.launch {
                        error = ShopCatalogue.setVisibility(context, design, v).orEmpty()
                        busy = false
                        if (error.isEmpty()) onDismiss()
                    }
                }
            ) { Text(if (busy) "Saving..." else "Save") }
        }
    }
}
```

- [ ] **Step 2: The "Buyers" button on a design.** In `DesignDetailScreen.kt`'s `TitleCategoryCard`:
  1. Add the parameters `buyersLabel: String? = null, onBuyers: () -> Unit = {}`.
  2. Inside the `if (com.sc.biap.ui.canShare())` row, after the QR labels button, add:

```kotlin
                    if (buyersLabel != null) {
                        FilledTonalButton(onClick = onBuyers, shapes = ButtonDefaults.shapes()) {
                            Icon(Icons.Default.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(buyersLabel)
                        }
                    }
```

  3. Import `androidx.compose.material.icons.filled.Groups`.
  4. Where `TitleCategoryCard(` is called (about line 555), add the state above that call:

```kotlin
    val shopEntries by com.sc.biap.data.company.ShopCatalogue.entries.collectAsStateWithLifecycle()
    val shopBuyers by com.sc.biap.data.company.ShopCatalogue.buyers.collectAsStateWithLifecycle()
    val companyPrefix by com.sc.biap.data.company.CompanyRoot.prefix.collectAsStateWithLifecycle()
    var showWhoCanSee by remember { mutableStateOf(false) }
```

  5. Pass these arguments in the call:

```kotlin
                        buyersLabel = if (companyPrefix == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/") {
                            when (val n = shopEntries[design.id]?.visibleTo?.size ?: 0) {
                                0 -> "Buyers"
                                else -> "Seen by $n"
                            }
                        } else {
                            null
                        },
                        onBuyers = { showWhoCanSee = true },
```

  6. Next to the other dialogs in the same composable, add:

```kotlin
    if (showWhoCanSee) {
        com.sc.biap.ui.buyers.WhoCanSeeSheet(
            design = design,
            current = shopEntries[design.id]?.visibility ?: com.sc.biap.data.company.Visibility.NOBODY,
            buyers = shopBuyers,
            onDismiss = { showWhoCanSee = false }
        )
    }
```

  `design` is the name of the displayed design in that scope. If it's named differently there, use that name.

- [ ] **Step 3: BuyersScreen.kt**

```kotlin
/**
 * @file BuyersScreen.kt
 * @description Owner and Admin: the shops this company supplies. Invite a shop, choose the
 *   designs each one sees, stop sharing with one. Buyers never see prices or stock.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. SCREEN
 * 3. PIECES
 */
package com.sc.biap.ui.buyers

// #region 1. Imports
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.InviteStore
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.data.company.ShopCatalogue
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodyMediumStrong
import com.sc.biap.theme.titleLargeStrong
import kotlinx.coroutines.launch
// #endregion

// #region 2. Screen
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BuyersScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val buyers by ShopCatalogue.buyers.collectAsStateWithLifecycle()
    val entries by ShopCatalogue.entries.collectAsStateWithLifecycle()
    val data by DefaultDataRepository.getInstance(context).biData.collectAsStateWithLifecycle()
    var invites by remember { mutableStateOf(emptyList<InviteStore.Invite>()) }
    var inviting by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<ShopCatalogue.Buyer?>(null) }
    var removing by remember { mutableStateOf<ShopCatalogue.Buyer?>(null) }
    var message by remember { mutableStateOf("") }
    suspend fun refreshInvites() {
        invites = InviteStore.pending().filter { it.kind == "buyer" }
    }
    LaunchedEffect(Unit) { refreshInvites() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Buyers", style = MaterialTheme.typography.titleLargeStrong) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { inviting = true },
                icon = { Icon(Icons.Default.AddBusiness, contentDescription = null) },
                text = { Text("Invite a shop") }
            )
        },
        modifier = modifier
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            item {
                Text(
                    "Each shop sees only the designs you choose for it: name, category, sizes and photos. Never prices, stock or karigars.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (message.isNotEmpty()) item { Text(message, color = MaterialTheme.colorScheme.error) }
            if (buyers.isEmpty() && invites.isEmpty()) {
                item { Text("No buyers yet. Tap Invite a shop to add your first one.", style = MaterialTheme.typography.bodyMedium) }
            }
            items(buyers, key = { it.cid }) { b ->
                val sees = entries.values.count { b.cid in it.visibleTo }
                BuyerRow(
                    buyer = b,
                    sees = sees,
                    onChoose = { choosing = b },
                    onRemove = { removing = b }
                )
            }
            if (invites.isNotEmpty()) {
                item { Text("Waiting to join", style = MaterialTheme.typography.bodyMediumStrong) }
                items(invites, key = { it.key }) { inv ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${inv.buyerShopName} · ${inv.contact}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                            scope.launch {
                                message = InviteStore.revoke(inv.key).orEmpty()
                                refreshInvites()
                            }
                        }) { Text("Withdraw") }
                    }
                }
            }
        }
    }

    if (inviting) {
        InviteShopDialog(
            onDismiss = { inviting = false },
            onInvited = { text ->
                inviting = false
                scope.launch { refreshInvites() }
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send the invite"))
            }
        )
    }
    choosing?.let { b ->
        ChooseDesignsSheet(
            buyer = b,
            designs = data.designs.filter { !it.isArchived },
            shownNow = entries.filterValues { b.cid in it.visibleTo }.keys,
            onDismiss = { choosing = null }
        )
    }
    removing?.let { b ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Stop sharing with ${b.name}?") },
            text = { Text("They can no longer see any of your designs, straight away. You can invite them again later.") },
            confirmButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                    removing = null
                    scope.launch { message = ShopCatalogue.removeBuyer(context, b).orEmpty() }
                }) { Text("Stop sharing") }
            },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { removing = null }) { Text("Cancel") } }
        )
    }
}
// #endregion

// #region 3. Pieces
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BuyerRow(buyer: ShopCatalogue.Buyer, sees: Int, onChoose: () -> Unit, onRemove: () -> Unit) {
    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            Text(buyer.name, style = MaterialTheme.typography.bodyMediumStrong)
            Text(
                if (buyer.active) "Sees $sees design${if (sees == 1) "" else "s"}" else "Not sharing any more",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (buyer.active) {
                Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                    Button(shapes = ButtonDefaults.shapes(), onClick = onChoose) { Text("Choose designs") }
                    OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = onRemove) { Text("Stop sharing") }
                }
            }
        }
    }
}

@Composable
private fun InviteShopDialog(onDismiss: () -> Unit, onInvited: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val shop = rememberTextFieldState()
    val contact = rememberTextFieldState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite a shop") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                OutlinedTextField(state = shop, label = { Text("Shop name") })
                OutlinedTextField(state = contact, label = { Text("Buyer's phone or Google email") })
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = {
                val key = InviteStore.keyFor(contact.text.toString())
                if (key == null) {
                    error = "Type a phone number or an email address."
                    return@TextButton
                }
                busy = true
                scope.launch {
                    val supplier = runCatching {
                        com.google.firebase.firestore.FirebaseFirestore.getInstance().document(CompanyRoot.MOVED_TO).get().await().getString("name")
                    }.getOrNull() ?: "us"
                    error = InviteStore.inviteBuyer(key, shop.text.toString(), supplier).orEmpty()
                    busy = false
                    if (error.isEmpty()) {
                        val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.displayName?.takeIf { it.isNotBlank() } ?: supplier
                        val invite = InviteStore.Invite(key, com.sc.biap.data.AccessLevel.OWNER, me, kind = "buyer", buyerShopName = shop.text.toString().trim())
                        onInvited(InviteStore.buyerMessageFor(invite, supplier))
                    }
                }
            }) { Text(if (busy) "Inviting..." else "Invite") }
        },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChooseDesignsSheet(buyer: ShopCatalogue.Buyer, designs: List<com.sc.biap.data.Design>, shownNow: Set<String>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(shownNow) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            Text("Designs ${buyer.name} sees", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { shown = designs.map { it.id }.toSet() }) { Text("Select all") }
                OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { shown = emptySet() }) { Text("Clear") }
            }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(designs, key = { it.id }) { d ->
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(value = d.id in shown, role = Role.Checkbox, onValueChange = { on -> shown = if (on) shown + d.id else shown - d.id }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                    ) {
                        Checkbox(checked = d.id in shown, onCheckedChange = null)
                        com.sc.biap.ui.main.DesignThumbnail(d, 40.dp)
                        Text(d.name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(shapes = ButtonDefaults.shapes(), enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                busy = true
                scope.launch {
                    error = ShopCatalogue.setBuyerDesigns(context, buyer.cid, shown, designs).orEmpty()
                    busy = false
                    if (error.isEmpty()) onDismiss()
                }
            }) { Text(if (busy) "Saving..." else "Save (${shown.size})") }
        }
    }
}
// #endregion
```

Add the imports `kotlinx.coroutines.tasks.await` and `androidx.compose.ui.unit.dp`. The `OutlinedTextField(state = ...)` overload needs `ExperimentalMaterial3Api`; if the project's existing invite dialog uses a different field component, use the same one it does.

- [ ] **Step 4: Navigation and the Team Access card.**
- In `NavigationKeys.kt`, add `@Serializable data object Buyers : NavKey`.
- In `Navigation.kt`:
  - Add `onBuyers = { backStack.add(Buyers) },` to the `AccessManagementScreen(...)` call.
  - Add this entry:

```kotlin
                entry<Buyers> {
                    com.sc.biap.ui.buyers.BuyersScreen(
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.safeDrawingPadding()
                    )
                }
```

- In `AccessManagementScreen.kt`:
  - Add the parameter `onBuyers: () -> Unit = {},`.
  - After the Company move `if` block, add a card with the same styling, shown when `companyPrefix == CompanyRoot.MOVED_TO + "/"`:

```kotlin
                    if (companyPrefix == com.sc.biap.data.company.CompanyRoot.MOVED_TO + "/") {
                        item {
                            Card(
                                onClick = onBuyers,
                                shape = AtelierShapes.CornerLarge,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(AtelierSpacing.Base)) {
                                    Text("Buyers", style = MaterialTheme.typography.bodyMediumStrong)
                                    Text(
                                        "Invite shops and choose which designs each one sees.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
```

- [ ] **Step 5: Build and check**

```bash
./gradlew spotlessApply -q && ./gradlew :app:assembleDebug :app:testDebugUnitTest spotlessCheck -q
python tools/stylecheck.py
```

Expected: no Gradle output, and `stylecheck: 0 problem(s)`.

- [ ] **Step 6: Commit**

```bash
git add app/src
git commit -m "feat(buyers): Buyers screen, who-can-see sheet, designs-per-buyer"
```

---

### Task 8: What a buyer sees

**Files:** Create `app/.../ui/buyer/BuyerHomeScreen.kt`; modify `app/.../ui/auth/CompanyGate.kt`.

- [ ] **Step 0: UI consistency.** Run `ui-consistency:finding-patterns` on `ui/main` (the catalogue list) and `ui/design`. The buyer's grid should look like a sibling of the catalogue: same card shape, same type roles. Run `ui-consistency:verifying` after this task.

- [ ] **Step 1: BuyerHomeScreen.kt**

```kotlin
/**
 * @file BuyerHomeScreen.kt
 * @description What a buyer shop sees (stage 3): its supplier's catalogue - only the designs
 *   chosen for it, with photos, name, category and sizes. No prices, no stock. Read-only;
 *   the basket and order requests come in stage 4.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. SCREEN
 * 4. PIECES
 */
package com.sc.biap.ui.buyer

// #region 1. Imports
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.storage.FirebaseStorage
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.bodyMediumStrong
import com.sc.biap.theme.titleLargeStrong
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
// #endregion

// #region 2. State
data class ShownDesign(val id: String, val name: String, val category: String, val sizes: List<String>, val photos: List<String>)

private sealed interface Shelf {
    data object Loading : Shelf
    data object NoSupplier : Shelf
    data class Removed(val supplier: String) : Shelf
    data class Ready(val supplierCid: String, val supplier: String, val designs: List<ShownDesign>) : Shelf
}

/** The buyer's shelf, followed live: supplier, link status, and the designs shown to this shop. */
@Composable
private fun rememberShelf(shop: String): Shelf {
    var supplier by remember { mutableStateOf<Pair<String, String>?>(null) }
    var supplierKnown by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf<Boolean?>(null) }
    var designs by remember { mutableStateOf<List<ShownDesign>?>(null) }
    val db = FirebaseFirestore.getInstance()

    DisposableEffect(shop) {
        // ponytail: the first supplier only - a shop has exactly one until stage 6.
        val l = db.collection("companies/$shop/suppliers").addSnapshotListener { s, _ ->
            supplier = s?.documents?.firstOrNull()?.let { it.id to it.getString("name").orEmpty() }
            supplierKnown = s != null
        }
        onDispose { l.remove() }
    }
    DisposableEffect(supplier?.first) {
        val cid = supplier?.first
        val ls = mutableListOf<ListenerRegistration>()
        if (cid != null) {
            ls += db.document("companies/$cid/buyers/$shop").addSnapshotListener { s, _ ->
                active = s?.getString("status") == "active"
            }
            ls += db.collection("companies/$cid/shopCatalogue").whereArrayContains("visibleTo", shop)
                .addSnapshotListener { s, _ ->
                    designs = s?.documents?.map {
                        @Suppress("UNCHECKED_CAST")
                        ShownDesign(
                            id = it.id,
                            name = it.getString("name").orEmpty(),
                            category = it.getString("category").orEmpty(),
                            sizes = (it.get("sizes") as? List<String>).orEmpty(),
                            photos = (it.get("photos") as? List<String>).orEmpty()
                        )
                    }?.sortedBy { it.name.lowercase() } ?: designs
                }
        }
        onDispose { ls.forEach { it.remove() } }
    }
    val s = supplier
    return when {
        !supplierKnown -> Shelf.Loading
        s == null -> Shelf.NoSupplier
        active == false -> Shelf.Removed(s.second)
        active == null || designs == null -> Shelf.Loading
        else -> Shelf.Ready(s.first, s.second, designs.orEmpty())
    }
}

/** A shared photo as a local file, downloaded once per phone. */
@Composable
private fun shopPhoto(supplier: String, designId: String, key: String?): File? {
    val context = LocalContext.current
    return produceState<File?>(null, supplier, designId, key) {
        if (key == null) return@produceState
        value = withContext(Dispatchers.IO) {
            val file = File(context.cacheDir, "shop/$supplier/$designId/$key")
            if (file.length() > 0) return@withContext file
            file.parentFile?.mkdirs()
            runCatching {
                FirebaseStorage.getInstance().reference.child("shop/$supplier/$designId/$key").getFile(file).await()
                file
            }.getOrNull()
        }
    }.value
}
// #endregion

// #region 3. Screen
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BuyerHomeScreen() {
    val prefix by CompanyRoot.prefix.collectAsStateWithLifecycle()
    val shop = prefix.orEmpty().removePrefix("companies/").removeSuffix("/")
    val shelf = rememberShelf(shop)
    var open by remember { mutableStateOf<ShownDesign?>(null) }
    BackHandler(enabled = open != null) { open = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            open != null -> open!!.name
                            shelf is Shelf.Ready -> shelf.supplier
                            else -> "Catalogue"
                        },
                        style = MaterialTheme.typography.titleLargeStrong
                    )
                },
                navigationIcon = {
                    if (open != null) IconButton(onClick = { open = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { FirebaseAuth.getInstance().signOut() }) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = shelf) {
                Shelf.Loading -> LoadingIndicator(Modifier.align(Alignment.Center))
                Shelf.NoSupplier -> Message("You are not linked to a supplier yet.")
                is Shelf.Removed -> Message("${s.supplier}'s catalogue is no longer shared with you.")
                is Shelf.Ready -> when {
                    open != null -> DesignPage(s.supplierCid, open!!)
                    s.designs.isEmpty() -> Message("Nothing to show yet. ${s.supplier} hasn't chosen any designs for you.")
                    else -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(160.dp),
                        contentPadding = PaddingValues(AtelierSpacing.Base),
                        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy),
                        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
                    ) {
                        items(s.designs, key = { it.id }) { d -> DesignCard(s.supplierCid, d) { open = d } }
                    }
                }
            }
        }
    }
}
// #endregion

// #region 4. Pieces
@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(AtelierSpacing.Base), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DesignCard(supplier: String, d: ShownDesign, onOpen: () -> Unit) {
    Card(
        shape = AtelierShapes.CornerLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)
    ) {
        Photo(supplier, d.id, d.photos.firstOrNull(), d.name, Modifier.fillMaxWidth().aspectRatio(3f / 4f))
        Column(Modifier.padding(AtelierSpacing.Compact)) {
            Text(d.name, style = MaterialTheme.typography.bodyMediumStrong, maxLines = 2)
            Text(d.category, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DesignPage(supplier: String, d: ShownDesign) {
    val pager = rememberPagerState { d.photos.size.coerceAtLeast(1) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
        HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(3f / 4f)) { i ->
            Photo(supplier, d.id, d.photos.getOrNull(i), d.name, Modifier.fillMaxSize())
        }
        Text(d.name, style = MaterialTheme.typography.headlineSmall)
        if (d.category.isNotBlank()) Text(d.category, style = MaterialTheme.typography.bodyMedium)
        Text("Sizes: " + d.sizes.joinToString(" · ").ifBlank { "-" }, style = MaterialTheme.typography.bodyMedium)
        Text("Call your supplier for prices and to order.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Photo(supplier: String, designId: String, key: String?, name: String, modifier: Modifier) {
    val file = shopPhoto(supplier, designId, key)
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            key == null -> Text("No photo", style = MaterialTheme.typography.bodySmall)
            file == null -> LoadingIndicator()
            else -> AsyncImage(model = file, contentDescription = name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
// #endregion
```

Check which Coil package the project imports for `AsyncImage`:

Run: `grep -rh "import coil.*AsyncImage" app/src/main | head -1`

Use that exact import line.

- [ ] **Step 2: CompanyGate.**

(1) In the `Member` branch, replace

```kotlin
        is MemberState.Member -> if (s.isActive) {
            androidx.compose.runtime.CompositionLocalProvider(com.sc.biap.ui.LocalRole provides s.role) { content() }
```

with

```kotlin
        is MemberState.Member -> if (s.isActive) {
            val isShop by com.sc.biap.data.company.CompanyRoot.isShop.collectAsStateWithLifecycle()
            androidx.compose.runtime.CompositionLocalProvider(com.sc.biap.ui.LocalRole provides s.role) {
                // A buyer shop sees its supplier's catalogue, never the workshop app.
                if (isShop) com.sc.biap.ui.buyer.BuyerHomeScreen() else content()
            }
```

(2) In `JoinInvite`:
- Make the button label `if (invite.isBuyer) "Join as ${invite.buyerShopName}" else "Join as ${invite.role.label}"`.
- Make the action call `if (invite.isBuyer) Membership.acceptBuyerInvite(invite) else Membership.acceptInvite(invite)`.
- Where the screen says who invited them, use this text for buyer invites:

```kotlin
"${invite.invitedByName} has invited ${invite.buyerShopName} to see ${invite.supplierName}'s catalogue. You will see the designs they choose for you."
```

Run `sed -n '115,175p' app/src/main/java/com/sc/biap/ui/auth/CompanyGate.kt` to find the `supporting =` text, and branch it the same way.

- [ ] **Step 3: Build and check**

```bash
./gradlew spotlessApply -q && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug spotlessCheck -q
python tools/stylecheck.py
```

Expected: clean.

- [ ] **Step 4: Commit**

```bash
git add app/src
git commit -m "feat(buyers): the buyer's catalogue, and joining through a buyer invite"
```

---

### Task 9: Feature map

**Files:** `docs/feature-map/map.yaml`

- [ ] **Step 1: Add the nodes.** Run `python tools/featuremap.py impact cloud.companies` first and note what it lists. Then add after `cloud.companies`:

```yaml
  cloud.shopCatalogue:
    kind: cloud
    name: 'companies/main/shopCatalogue - buyer-safe copy per shown design (name, category, sizes, photos, visibleTo); never prices or stock'
    code: ["firestore.rules::match /shopCatalogue/{designId}", "app/src/main/java/com/sc/biap/data/company/ShopPlan.kt::object ShopPlan"]
    links: {gated_by: [perm.canShare]}
  cloud.buyers:
    kind: cloud
    name: 'companies/main/buyers + companies/<shop>/suppliers + users/{uid} - buyer shops and their link'
    code: ["firestore.rules::match /buyers/{shop}", "firestore.rules::match /users/{uid}"]
    links: {gated_by: [perm.managesPeople]}
  sync.shopCatalogue:
    kind: job
    name: 'ShopCatalogue - keeps buyer copies and their photos (Storage shop/main/) in step with designs and buyers'
    code: ["app/src/main/java/com/sc/biap/data/company/ShopCatalogue.kt::object ShopCatalogue"]
    links: {reads: [val.design.name, val.design.photos, val.archived, cloud.buyers], writes: [cloud.shopCatalogue]}
```

After `screen.moveCompany`, add:

```yaml
  screen.buyers:
    kind: screen
    name: 'Buyers - invite a shop, designs each shop sees, stop sharing'
    code: ["app/src/main/java/com/sc/biap/ui/buyers/BuyersScreen.kt::fun BuyersScreen"]
    links: {reads: [cloud.buyers, cloud.shopCatalogue, cloud.invites], writes: [cloud.invites, cloud.buyers, cloud.shopCatalogue], gated_by: [perm.managesPeople]}
  screen.whoCanSee:
    kind: screen
    name: 'Who can see this (design) - Nobody / All my buyers / chosen buyers'
    code: ["app/src/main/java/com/sc/biap/ui/buyers/WhoCanSeeSheet.kt::fun WhoCanSeeSheet"]
    links: {sits_on: [screen.designDetail], writes: [cloud.shopCatalogue], gated_by: [perm.canShare]}
  screen.buyerHome:
    kind: screen
    name: 'Buyer view - the supplier designs chosen for this shop; photos, name, category, sizes; no prices or stock'
    code: ["app/src/main/java/com/sc/biap/ui/buyer/BuyerHomeScreen.kt::fun BuyerHomeScreen"]
    links: {reads: [cloud.shopCatalogue, cloud.buyers]}
```

Then add `screen.buyers` to `screen.teamAccess`'s `opens`.

If `val.design.name`, `val.design.photos` or `val.archived` have other ids in the map, use the ids `grep -n "^  val\." docs/feature-map/map.yaml` shows.

- [ ] **Step 2: Check and regenerate**

Run: `python tools/featuremap.py check && python tools/featuremap.py html`
Expected: "Feature map OK".

- [ ] **Step 3: Commit**

```bash
git add docs/feature-map
git commit -m "docs(feature-map): buyers, shop catalogue, buyer view"
```

---

### Task 10: Walk-through on the emulator (local Firebase, never the live project)

- [ ] **Step 1: Set up**

1. Start the local Firebase services: `cd firestore-tests && npx firebase emulators:start --config ../firebase.json --only firestore,auth,storage --project demo-biap`, in the background.
2. Start and boot the Android emulator.
3. Install the debug APK and run `touch files/use_emulators` inside the app's folder (as in stage 1).
4. Create three test accounts in the Auth emulator: `owner@biap.test`, `buyer-a@biap.test` and `buyer-b@biap.test`.
5. Run `node seed-legacy.mjs <ownerUid> biap-67a71`.
6. Sign in as the owner, run the Company move, and Finish.

- [ ] **Step 2: Owner side**

1. Team Access shows a **Buyers** card. Open it.
2. Invite "Shop A" (`buyer-a@biap.test`) and "Shop B" (`buyer-b@biap.test`). Each shows under "Waiting to join".
3. On Design 1, use **Buyers**, then **All my buyers**, then Save.
4. On Design 2, use **Buyers**, then **Chosen buyers**. No buyers can be chosen yet, so check the "no buyers yet" note shows.

- [ ] **Step 3: Buyer A joins**

1. Sign out, then sign in as `buyer-a@biap.test`.
2. The invite screen says "Owner has invited Shop A to see Test company's catalogue". Tap **Join as Shop A**.
3. The buyer view opens with **Design 1 only**, including its photo.
4. Take a screenshot.

- [ ] **Step 4: Per-buyer choice**

1. Sign in as the owner. Buyers shows Shop A with "Sees 1 design".
2. Use **Choose designs** for Shop A: tick Design 2 and Design 3, untick Design 1, then Save.
3. Sign in as Buyer A. The view now shows Designs 2 and 3, not Design 1.
4. With Buyer A's ID token, check against the REST API that `companies/main/shopCatalogue/d1` returns 403, and `.../d2` returns 200. To get the token, use `accounts:signInWithPassword` as in stage 1.

- [ ] **Step 5: Stop sharing**

1. As the owner, use **Stop sharing** on Shop A.
2. Sign in as Buyer A. The view says "Test company's catalogue is no longer shared with you."
3. Using the REST API, check that `companies/main/shopCatalogue/d2` no longer lists `shopA` in `visibleTo`.

- [ ] **Step 6: Clean up.** Stop both emulators and keep the screenshots in the scratchpad.

---

### Task 11: Record, review and release

- [ ] **Step 1: Spec.** Under section 10, stages 2 and 3, add the "Deliberate differences" table from the top of this plan, in short form.

- [ ] **Step 2: CHANGELOG.** Add an entry in the house format, with:
  - a plain-English summary
  - files
  - rule test counts
  - the walk-through results
  - the Storage two-document limit and how the design respects it

- [ ] **Step 3: Final checks**

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug spotlessCheck -q
cd firestore-tests && npm test && cd ..
python tools/featuremap.py check && python tools/stylecheck.py
```

Expected: all clean.

- [ ] **Step 4: Ask the owner before pushing and opening the PR.**

- [ ] **Step 5: Release, in order, each step only after the owner's yes**
1. The Company move is finished (stage 1).
2. Merge, then deploy the rules: `npx firebase deploy --only firestore:rules,storage --project biap-67a71`.
3. **Production photo check.** The emulator does not enforce the 2-document limit, so check it once on the live project:
   - With the owner's yes, invite one test buyer account, show it one design, and confirm on that phone that the photo loads.
   - Then **Stop sharing** with it.
4. Back up the owner's phone, then install.
