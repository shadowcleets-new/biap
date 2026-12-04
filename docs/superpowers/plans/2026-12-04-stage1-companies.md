# Stage 1 - Companies: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move the company's cloud records from the top level of Firestore to `companies/main/...` without losing a record. The app behaves exactly as today before and after the move.

**Architecture:**
- Every Firestore path in the app is already relative (`designs/x`, `members/uid`).
- A new `CompanyRoot` holds the prefix: `""` before the move and `"companies/main/"` after. It follows a `movedTo` field on the old `company/main` document live, so every phone switches the moment the move finishes.
- The Owner runs the move from Team Access in three steps:
  1. Freeze the old layout.
  2. Copy every collection, then count them on both sides.
  3. Finish, which points `company/main` at the new place.
- The old records are never touched and stay as a read-only backup.
- The security rules gain a full `companies/{cid}` copy of today's rules.

**Tech Stack:** Kotlin, Firestore (firebase-firestore, `count()` aggregates), Firestore and Storage security rules, the Node `@firebase/rules-unit-testing` suite, and Compose with Navigation3.

**Spec:** `docs/superpowers/specs/2026-12-04-buyers-and-companies-design.md`, sections 1, 3, 8 and 9.

---

## Deliberate differences from the spec (stage 1 only)

| Spec says | Stage 1 does | Why |
|---|---|---|
| Company switcher and `userCompanies` (section 3) | Deferred to stage 3 | Until buyers exist there is only one company, so a switcher has nothing to switch. Stage 3 adds both when the first buyer shop is created. |
| Photos under `companies/{cid}/...` | Photos stay in `media/` | Stage 1 has no buyers to protect them from. Stage 2 company-scopes them together with the buyer read rule. Only the storage *membership lookup* changes now (Task 3). |
| Full Firestore export before the move | The old layout is kept, frozen and read-only, plus a phone backup | The old records are a complete copy that the move never writes to. A Firestore export needs a Cloud Storage bucket and gcloud access, which the owner would have to set up. |
| Older app versions show "Please update" | Older versions can still read, but their changes are refused after the move | An installed old version can't learn a new message. **Every team phone must be updated before the Owner runs the move**, and the move screen says so. |
| (not covered) "Set up company" on a brand-new project | Still creates the old layout | Only an empty test project ever does this. Stage 3 changes company creation anyway, because every buyer shop is created by invite. |

---

## File structure

| File | Status | Responsibility |
|---|---|---|
| `app/src/main/java/com/sc/biap/data/company/CompanyRoot.kt` | Create | The current prefix, and path helpers. Follows `company/main.movedTo`. |
| `app/src/main/java/com/sc/biap/data/company/CompanyMove.kt` | Create | The move: freeze, copy, count, finish, stop. |
| `app/src/main/java/com/sc/biap/ui/profile/MoveCompanyScreen.kt` | Create | The Owner's move screen and its ViewModel. |
| `app/src/test/java/com/sc/biap/data/company/CompanyRootTest.kt` | Create | Path helper tests. |
| `app/src/test/java/com/sc/biap/data/company/CompanyMoveTest.kt` | Create | Count comparison tests. |
| `app/src/main/java/com/sc/biap/data/company/CompanySync.kt` | Modify | Listen, store and send under the prefix. Restart when it changes. |
| `app/src/main/java/com/sc/biap/data/company/Membership.kt` | Modify | Read and write members and the company document under the prefix. Re-follow on change. |
| `app/src/main/java/com/sc/biap/data/AccessLevelStore.kt` | Modify | Same, for members and the company document. |
| `app/src/main/java/com/sc/biap/data/company/Audit.kt` | Modify | `audit` under the prefix. |
| `app/src/main/java/com/sc/biap/data/DefaultDataRepository.kt` | Modify | Start `CompanyRoot` on sign-in. |
| `app/src/main/java/com/sc/biap/ui/profile/AccessManagementScreen.kt` | Modify | An Owner-only "Company move" card. |
| `app/src/main/java/com/sc/biap/NavigationKeys.kt`, `Navigation.kt` | Modify | The `MoveCompany` key and entry. |
| `firestore.rules` | Modify | Freeze helpers on the old layout, the `companies/{cid}` tree, and invites that work in both layouts. |
| `storage.rules` | Modify | Membership read from the new place first, then the old. |
| `firestore-tests/rules.test.js` | Modify | Run the whole suite against both layouts. |
| `firestore-tests/move.test.js` | Create | Rule tests for the move itself. |
| `firestore-tests/storage.test.js` | Modify | A member who exists only in the new layout can read photos. |
| `firestore-tests/package.json` | Modify | Run both layouts and the move tests. |
| `firestore-tests/seed-legacy.mjs` | Create | Seeds the emulator with an old-layout company, for the walk-through. |
| `docs/feature-map/map.yaml` | Modify | New nodes and links. |
| `CHANGELOG.md` | Modify | Entry. |

**Build and test environment:**
- Git Bash: `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`, from `C:\Users\acer\projects\biap`.
- Rule tests: `cd firestore-tests && npm test`. This needs the Firebase CLI on PATH (`npx firebase` works).
- **Never run instrumented tests on the owner's phone**; use the emulator `emulator-5554` only.

---

### Task 1: CompanyRoot (path prefix)

**Files:**
- Create: `app/src/main/java/com/sc/biap/data/company/CompanyRoot.kt`
- Test: `app/src/test/java/com/sc/biap/data/company/CompanyRootTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.sc.biap.data.company

import org.junit.Assert.assertEquals
import org.junit.Test

class CompanyRootTest {
    @Test fun beforeTheMoveEverythingIsTopLevel() {
        val p = CompanyRoot.prefixFor(null)
        assertEquals("", p)
        assertEquals("designs/d1", CompanyRoot.path("designs/d1", p))
        assertEquals("company/main", CompanyRoot.companyDoc(p))
        assertEquals("designs/d1", CompanyRoot.relative("designs/d1", p))
    }

    @Test fun afterTheMoveEverythingIsUnderTheCompany() {
        val p = CompanyRoot.prefixFor("companies/main")
        assertEquals("companies/main/", p)
        assertEquals("companies/main/members/u1", CompanyRoot.path("members/u1", p))
        assertEquals("companies/main", CompanyRoot.companyDoc(p))
        assertEquals("designs/d1", CompanyRoot.relative("companies/main/designs/d1", p))
    }

    @Test fun aBlankMovedToCountsAsNotMoved() {
        assertEquals("", CompanyRoot.prefixFor("  "))
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.sc.biap.data.company.CompanyRootTest" -q`
Expected: compilation FAIL, "Unresolved reference: CompanyRoot".

- [ ] **Step 3: Write the implementation**

```kotlin
/**
 * @file CompanyRoot.kt
 * @description Where the company's records live in Firestore: the original top-level
 *   layout, or companies/main/... once the Owner has moved it (stage 1 of
 *   buyers-and-companies). Every Firestore path in the app is relative ("designs/x",
 *   "members/uid") and goes through [path]. The old company/main document always exists
 *   and is readable by anyone signed in, so it carries the pointer: movedTo.
 */
package com.sc.biap.data.company

// #region Imports
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
// #endregion

object CompanyRoot {
    // ponytail: one company until stage 3 brings buyer shops and userCompanies.
    const val CID = "main"
    const val LEGACY_COMPANY = "company/main"
    const val MOVED_TO = "companies/$CID"

    private val _prefix = MutableStateFlow<String?>(null)

    /** "" before the move, "companies/main/" after, null while not yet known or signed out. */
    val prefix: StateFlow<String?> = _prefix.asStateFlow()

    private var listener: ListenerRegistration? = null

    /** Follows company/main.movedTo live, so every phone switches the moment the move finishes. */
    @Synchronized
    fun follow(signedIn: Boolean) {
        listener?.remove()
        listener = null
        if (!signedIn) {
            _prefix.value = null
            return
        }
        listener = FirebaseFirestore.getInstance().document(LEGACY_COMPANY).addSnapshotListener { snap, error ->
            if (error != null) {
                Log.w("CompanyRoot", "company/main unreadable: ${error.message}")
                return@addSnapshotListener
            }
            // A company that does not exist yet is the old layout: "Set up" creates it there.
            _prefix.value = prefixFor(snap?.getString("movedTo"))
        }
    }

    fun prefixFor(movedTo: String?): String = if (movedTo.isNullOrBlank()) "" else "$movedTo/"

    fun path(relative: String, prefix: String = _prefix.value.orEmpty()): String = prefix + relative

    fun relative(full: String, prefix: String = _prefix.value.orEmpty()): String = full.removePrefix(prefix)

    /** The company document: company/main before the move, companies/main after. */
    fun companyDoc(prefix: String = _prefix.value.orEmpty()): String =
        if (prefix.isEmpty()) LEGACY_COMPANY else prefix.removeSuffix("/")
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.sc.biap.data.company.CompanyRootTest" -q`
Expected: no output (PASS).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/sc/biap/data/company/CompanyRoot.kt app/src/test/java/com/sc/biap/data/company/CompanyRootTest.kt
git commit -m "feat(company): CompanyRoot - one prefix for every Firestore path"
```

---

### Task 2: Security rules - freeze, the companies tree, shared invites

**Files:**
- Modify: `firestore.rules`
- Modify: `firestore-tests/rules.test.js`
- Create: `firestore-tests/move.test.js`
- Modify: `firestore-tests/package.json`

- [ ] **Step 1: Make the existing suite run against either layout.** Run this one-off rewrite from `firestore-tests/`:

```bash
python - <<'EOF'
import re
p = 'rules.test.js'; s = open(p, encoding='utf-8').read()
colls = 'members|designs|designPrices|designWorkshop|karigars|jobWork|batchCosts|orderPrices|history|audit|batches|orders|catalogue|settings|workshop'
s = re.sub(r"(doc|collection)\((\w+), (['`])(" + colls + r")\b", r"\1(\2, R + \3\4", s)
s = s.replace("'company/main'", "CO")
s = s.replace("let env;", (
    "let env;\n"
    "// LAYOUT=companies runs every test against companies/main/... (stage 1 of buyers-and-companies).\n"
    "const R = process.env.LAYOUT === 'companies' ? 'companies/main/' : '';\n"
    "const CO = R ? 'companies/main' : 'company/main';\n"
    "// Claiming creates the old layout only; those tests run once.\n"
    "const legacyOnly = R ? test.skip : test;"), 1)
for name in ["the first person to set up becomes Owner", "nobody can claim it a second time",
             "a claim cannot name someone else as Owner", "a stranger may see that the company exists, and nothing else"]:
    s = s.replace(f"test('{name}'", f"legacyOnly('{name}'")
# In the new layout the old company/main exists only as the pointer.
s = s.replace("    await setDoc(doc(db, CO), { owners: ['owner', 'owner2'], claimedBy: 'owner' });",
              "    await setDoc(doc(db, CO), { owners: ['owner', 'owner2'], claimedBy: 'owner' });\n"
              "    if (R) await setDoc(doc(db, 'company/main'), { owners: ['owner', 'owner2'], claimedBy: 'owner', movedTo: 'companies/main' });")
open(p, 'w', encoding='utf-8', newline='\n').write(s)
EOF
grep -c "R + " rules.test.js
```

Expected: a count above 60. Then open the file and check that no `invites/` path got the prefix: invites stay top-level in both layouts.

- [ ] **Step 2: Run both layouts against today's rules to see the new layout fail**

In `firestore-tests/package.json`, replace the `test` script with:

```json
"test": "firebase emulators:exec --config firebase.json --only firestore,storage --project demo-biap \"node --test --test-concurrency=1 rules.test.js storage.test.js move.test.js && cross-env LAYOUT=companies node --test --test-concurrency=1 rules.test.js\""
```

Then:
- Run `npm i -D cross-env@7.0.3`.
- Create `firestore-tests/move.test.js` with the contents from Step 5.
- Run `npm test`.

Expected: the first run passes. The `LAYOUT=companies` run FAILS on most tests, because the rules know nothing about `companies/`.

- [ ] **Step 3: Freeze the old layout.** In `firestore.rules`, add these helpers after `stampedByMe()`:

```
    // #region The move (stage 1 of buyers-and-companies)
    //
    // company/main carries the move's state. While the Owner copies the company
    // ("moving"), and for good once it has moved ("movedTo"), nothing in this top-level
    // layout can change: it stays as the untouched backup of the company before the move.

    function legacyCompany() {
      return get(companyPath()).data;
    }

    function midMove() {
      return exists(companyPath()) && legacyCompany().get('moving', false) == true;
    }

    function moved() {
      return exists(companyPath()) && legacyCompany().get('movedTo', null) != null;
    }

    function frozen() {
      return midMove() || moved();
    }

    // #endregion
```

Then add `&& !frozen()` to **every** write rule of the old layout: `company/main` (both owner `update` rules), `members/{uid}` (`create` and all three `update`s), `designs`, `batches`, `orders`, `catalogue` (`write`), `settings` (`write`), `designPrices`, `batchCosts`, `orderPrices`, `designWorkshop`, `karigars`, `jobWork`, `workshop` (`write`), `history` (`create`), and `audit` (`create`). For example:

```
    match /designs/{id} {
      allow read: if active();
      allow create, update: if editsCatalogue() && stampedByMe() && !frozen();
      allow delete: if false;   // designs are deleted by tombstone (deletedAt), never removed
    }
```

For `designWorkshop`, `karigars` and `jobWork`, split `allow read, create, update: if seesWorkshop();` into:

```
      allow read: if seesWorkshop();
      allow create, update: if seesWorkshop() && !frozen();
```

Inside `match /company/main`, add the Owner's move rule:

```
      // The move: the Owner freezes this layout while copying, may thaw it again, and
      // finally points it at companies/main. Once moved, only the Firebase console can
      // undo it.
      allow update: if isOwner()
        && resource.data.get('movedTo', null) == null
        && changed().hasOnly(['moving', 'movedTo', 'movedAt'])
        && request.resource.data.get('movedTo', null) in [null, 'companies/main'];
```

- [ ] **Step 4: Add the companies tree and shared invites.**

Replace the whole `match /invites/{key} { ... }` block with:

```
    // Invites stay top-level in both layouts: they are filed by phone or email, before the
    // person belongs anywhere. Who may send one is read from whichever layout is live.
    function managesPeopleNow() {
      return (moved() && managesPeopleIn('main')) || (!moved() && managesPeople());
    }

    function canAssignNow(targetRole, newRole) {
      return (moved() && canAssignIn('main', targetRole, newRole))
        || (!moved() && canAssign(targetRole, newRole));
    }

    function memberRoleNow(uid) {
      return moved() ? get(memberIn('main', uid)).data.role : get(memberPath(uid)).data.role;
    }

    match /invites/{key} {
      allow read: if managesPeopleNow() || (signedIn() && inviteKeyIsMine(key));

      // An invite cannot be a way around canAssign: inviting someone to a role requires
      // being allowed to give that role. A "re-invite" (replaces) brings back an existing
      // person at their current role, so it also needs the right to manage them. Nothing
      // new while the company is being copied.
      allow create, update: if managesPeopleNow()
        && !midMove()
        && request.resource.data.invitedBy == request.auth.uid
        && canAssignNow('VIEWER', request.resource.data.role)
        && request.resource.data.expiresAt > request.time
        && (request.resource.data.get('replaces', null) == null
            || canAssignNow(memberRoleNow(request.resource.data.replaces), request.resource.data.role));

      // Withdrawn by a manager, or used up by the invitee as they join.
      allow delete: if managesPeopleNow() || (signedIn() && inviteKeyIsMine(key));
    }
```

Then, just before the closing `// Anything not listed above is refused.`, add the new tree:

```
    // #region The new layout: companies/{cid}/...
    //
    // Every rule here means exactly what the matching top-level rule means; only the place
    // the membership is read from changes. ponytail: two copies on purpose. The top-level
    // rules are deleted in the release after every phone has moved.

    function companyIn(cid) {
      return /databases/$(database)/documents/companies/$(cid);
    }

    function memberIn(cid, uid) {
      return /databases/$(database)/documents/companies/$(cid)/members/$(uid);
    }

    function meIn(cid) {
      return get(memberIn(cid, request.auth.uid)).data;
    }

    function activeIn(cid) {
      return signedIn() && exists(memberIn(cid, request.auth.uid)) && meIn(cid).status == 'active';
    }

    function roleOf(cid, roles) {
      return activeIn(cid) && meIn(cid).role in roles;
    }

    function isOwnerIn(cid)        { return roleOf(cid, ['OWNER']); }
    function managesPeopleIn(cid)  { return roleOf(cid, ['OWNER', 'ADMIN']); }
    function editsCatalogueIn(cid) { return roleOf(cid, ['OWNER', 'ADMIN', 'MANAGER', 'STAFF']); }
    function seesPricesIn(cid)     { return roleOf(cid, ['OWNER', 'ADMIN', 'MANAGER', 'ACCOUNTANT']); }
    function seesWorkshopIn(cid)   { return roleOf(cid, ['OWNER', 'ADMIN', 'MANAGER']); }

    function canAssignIn(cid, targetRole, newRole) {
      return knownRole(newRole)
        && (isOwnerIn(cid)
            || (activeIn(cid) && meIn(cid).role == 'ADMIN' && !topRole(targetRole) && !topRole(newRole)));
    }

    // While the move is under way, and only until it finishes, the Owner of the old layout
    // may read and write anything under companies/main. Nobody else uses it before then.
    function copying(cid) {
      return cid == 'main' && isOwner() && !moved();
    }

    function ownerAfterIn(cid, uid) {
      let m = getAfter(memberIn(cid, uid)).data;
      return m.role == 'OWNER' && m.status == 'active';
    }

    function ownersStepIn(cid, before, after) {
      return before == after
        || (after.size() == before.size() + 1
            && after.hasAll(before)
            && ownerAfterIn(cid, after.removeAll(before)[0]))
        || (after.size() == before.size() - 1
            && before.hasAll(after)
            && !ownerAfterIn(cid, before.removeAll(after)[0]));
    }

    function ownersAfterIn(cid) {
      return getAfter(companyIn(cid)).data.owners;
    }

    function joiningAsOwnerIn(cid, before, after) {
      let mine = getAfter(memberIn(cid, request.auth.uid)).data;
      let invite = get(invitePath(mine.inviteKey)).data;
      let replaced = mine.get('replaces', null);
      let expected = (replaced == null ? before : before.removeAll([replaced])).concat([request.auth.uid]);
      return !(request.auth.uid in before)
        && inviteKeyIsMine(mine.inviteKey)
        && invite.role == 'OWNER'
        && ownerAfterIn(cid, request.auth.uid)
        && after.size() == expected.size()
        && after.hasAll(expected);
    }

    function acceptingInviteIn(cid) {
      let key = myInviteKey();
      let invite = get(invitePath(key)).data;
      return moved()
        && inviteKeyIsMine(key)
        && exists(invitePath(key))
        && invite.expiresAt > request.time
        && request.resource.data.role == invite.role
        && request.resource.data.get('replaces', null) == invite.get('replaces', null)
        && !existsAfter(invitePath(key))
        && ((invite.role == 'OWNER') == (request.auth.uid in ownersAfterIn(cid)));
    }

    match /companies/{cid} {
      allow read: if activeIn(cid) || copying(cid);
      allow create, update: if copying(cid);

      allow update: if moved() && isOwnerIn(cid)
        && changed().hasOnly(['owners', 'name'])
        && request.resource.data.owners.size() > 0
        && ownersStepIn(cid, resource.data.owners, request.resource.data.owners);

      allow update: if moved() && signedIn()
        && changed().hasOnly(['owners'])
        && joiningAsOwnerIn(cid, resource.data.owners, request.resource.data.owners);

      // The copy itself.
      match /{collection}/{id} {
        allow read, create, update: if copying(cid);
      }

      match /members/{uid} {
        allow read: if signedIn() && (request.auth.uid == uid || managesPeopleIn(cid));

        allow create: if signedIn()
          && request.auth.uid == uid
          && request.resource.data.status == 'active'
          && acceptingInviteIn(cid);

        allow update: if signedIn()
          && request.auth.uid == uid
          && activeIn(cid)
          && changed().hasOnly(['displayName', 'contact']);

        allow update: if signedIn()
          && request.auth.uid != uid
          && changed().hasOnly(['role', 'status', 'changedBy', 'changedAt'])
          && request.resource.data.changedBy == request.auth.uid
          && request.resource.data.status in ['active', 'suspended', 'removed']
          && canAssignIn(cid, resource.data.role, request.resource.data.role)
          && ((request.resource.data.role == 'OWNER' && request.resource.data.status == 'active')
                == (uid in ownersAfterIn(cid)));

        allow update: if signedIn()
          && request.auth.uid != uid
          && changed().hasOnly(['status', 'replacedBy'])
          && request.resource.data.status == 'replaced'
          && request.resource.data.replacedBy == request.auth.uid
          && getAfter(memberIn(cid, request.auth.uid)).data.replaces == uid
          && !(uid in ownersAfterIn(cid));

        allow delete: if false;
      }

      match /designs/{id} {
        allow read: if activeIn(cid);
        allow create, update: if editsCatalogueIn(cid) && stampedByMe();
        allow delete: if false;
      }

      match /batches/{id} {
        allow read: if activeIn(cid);
        allow create, update: if editsCatalogueIn(cid) && stampedByMe();
        allow delete: if false;
      }

      match /orders/{id} {
        allow read: if activeIn(cid);
        allow create, update: if editsCatalogueIn(cid) && stampedByMe();
        allow delete: if false;
      }

      match /catalogue/{doc} {
        allow read: if activeIn(cid);
        allow write: if editsCatalogueIn(cid);
      }

      match /settings/{doc} {
        allow read: if activeIn(cid);
        allow write: if managesPeopleIn(cid);
      }

      match /designPrices/{id} {
        allow read: if seesPricesIn(cid);
        allow create, update: if seesPricesIn(cid) && stampedByMe();
        allow delete: if false;
      }

      match /batchCosts/{id} {
        allow read: if seesPricesIn(cid);
        allow create, update: if seesPricesIn(cid) && stampedByMe();
        allow delete: if false;
      }

      match /orderPrices/{id} {
        allow read: if seesPricesIn(cid);
        allow create, update: if seesPricesIn(cid) && stampedByMe();
        allow delete: if false;
      }

      match /designWorkshop/{id} {
        allow read, create, update: if seesWorkshopIn(cid);
        allow delete: if false;
      }

      match /karigars/{id} {
        allow read, create, update: if seesWorkshopIn(cid);
        allow delete: if false;
      }

      match /jobWork/{id} {
        allow read, create, update: if seesWorkshopIn(cid);
        allow delete: if false;
      }

      match /workshop/{doc} {
        allow read, write: if seesWorkshopIn(cid);
      }

      match /history/{id} {
        allow read: if (resource.data.kind == 'stock' && activeIn(cid))
          || (resource.data.kind == 'price' && seesPricesIn(cid))
          || (resource.data.kind == 'workshop' && seesWorkshopIn(cid));
        allow create: if activeIn(cid)
          && request.resource.data.by == request.auth.uid
          && ((request.resource.data.kind == 'stock' && editsCatalogueIn(cid))
              || (request.resource.data.kind == 'price' && seesPricesIn(cid))
              || (request.resource.data.kind == 'workshop' && seesWorkshopIn(cid)));
        allow update, delete: if false;
      }

      match /audit/{id} {
        allow read: if managesPeopleIn(cid);
        allow create: if activeIn(cid)
          && request.resource.data.by == request.auth.uid
          && request.resource.data.at == request.time;
        allow update, delete: if false;
      }
    }

    // #endregion
```

- [ ] **Step 5: The move tests.** Create `firestore-tests/move.test.js`:

```js
// The move from the top-level layout to companies/main (stage 1 of buyers-and-companies).
// Run with the rest: npm test

import { test, before, beforeEach, after, describe } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, writeBatch, serverTimestamp } from 'firebase/firestore';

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
    const inviteAt = Date.now() + 864e5;
    await assertFails(setDoc(doc(as('owner'), 'invites/phone:+911234567890'), {
      role: 'STAFF', invitedBy: 'owner', expiresAt: new Date(inviteAt),
    }));
  });
});
```

- [ ] **Step 6: Run all rule tests**

Run: `cd firestore-tests && npm test`
Expected: every test passes in both runs, with only the 4 claim tests skipped in the second.
- If a `companies` test fails, compare its rule with the top-level rule of the same name. The difference must only be `X()` changing to `XIn(cid)`.
- If `rules.test.js` still has a `company/main` that should be `CO`, fix the test, not the rule.

- [ ] **Step 7: Commit**

```bash
git add firestore.rules firestore-tests/rules.test.js firestore-tests/move.test.js firestore-tests/package.json firestore-tests/package-lock.json
git commit -m "feat(rules): companies/{cid} tree, freeze and move rules, invites in both layouts"
```

---

### Task 3: Storage rules read membership from either layout

**Files:**
- Modify: `storage.rules`
- Modify: `firestore-tests/storage.test.js`

- [ ] **Step 1: Write the failing test.** Read `firestore-tests/storage.test.js` to learn how it seeds members (`env.withSecurityRulesDisabled`) and uploads a file. Then add, inside its existing `describe` and following its upload helper:

```js
test('a member who exists only in companies/main can read company photos', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'companies/main/members/newcomer'), { role: 'STAFF', status: 'active' });
  });
  const storage = env.authenticatedContext('newcomer').storage();
  await assertSucceeds(getBytes(ref(storage, 'media/img_d1_1.jpg')));
});
```

Add the imports `setDoc` and `doc` from `firebase/firestore`, and `getBytes` and `ref` from `firebase/storage`, if they're missing. Upload `media/img_d1_1.jpg` in that test's setup the same way the file's existing read tests do.

- [ ] **Step 2: Run it to verify it fails**

Run: `cd firestore-tests && npm test`
Expected: the new test FAILS, because storage looks only at `members/{uid}`.

- [ ] **Step 3: Implement.** In `storage.rules`, replace `member()` and `roleIn()` with:

```
    // Membership lives in companies/main/members after the move, members/ before it.
    function newMember() {
      return /databases/(default)/documents/companies/main/members/$(request.auth.uid);
    }

    function oldMember() {
      return /databases/(default)/documents/members/$(request.auth.uid);
    }

    function member() {
      return firestore.exists(newMember()) ? firestore.get(newMember()).data : firestore.get(oldMember()).data;
    }

    function roleIn(roles) {
      return request.auth != null
        && (firestore.exists(newMember()) || firestore.exists(oldMember()))
        && member().status == 'active'
        && member().role in roles;
    }
```

Update the header comment's "Membership and role are read from Firestore (members/{uid})" to say "(companies/main/members/{uid}, or members/{uid} before the move)".

- [ ] **Step 4: Run all rule tests**

Run: `cd firestore-tests && npm test`
Expected: all pass.

- [ ] **Step 5: Commit**

```bash
git add storage.rules firestore-tests/storage.test.js
git commit -m "feat(rules): storage reads membership from companies/main first"
```

---

### Task 4: Route every Firestore path through CompanyRoot

**Files:**
- Modify: `app/src/main/java/com/sc/biap/data/company/CompanySync.kt` (lines 113-200, 346-352)
- Modify: `app/src/main/java/com/sc/biap/data/company/Membership.kt` (lines 72-215)
- Modify: `app/src/main/java/com/sc/biap/data/AccessLevelStore.kt` (lines 55, 65, 104, 113, 118)
- Modify: `app/src/main/java/com/sc/biap/data/company/Audit.kt` (lines 23, 38)
- Modify: `app/src/main/java/com/sc/biap/data/DefaultDataRepository.kt` (line 186)

- [ ] **Step 1: CompanySync.** Add a field after `private var member`:

```kotlin
    /** The prefix this sync was started under; a change of prefix restarts it. */
    private var root: String = ""
```

In `start(...)`:

```kotlin
    fun start(context: Context, m: MemberState.Member) {
        val p = CompanyRoot.prefix.value ?: return
        if (member == m && root == p && listeners.isNotEmpty()) return
        stop()
        appContext = context.applicationContext
        member = m
        root = p
        val caps = m.caps
        val repo = DefaultDataRepository.getInstance(context)

        listeners = buildList {
            for (collection in CompanyDocs.readable(caps)) add(listen(collection, db.collection(CompanyRoot.path(collection, p))))
            val kinds = buildList {
                add(HistoryKind.STOCK)
                if (caps.seePrices) add(HistoryKind.PRICE)
                if (caps.seeWorkshop) add(HistoryKind.WORKSHOP)
            }
            add(listen("history", db.collection(CompanyRoot.path("history", p)).whereIn("kind", kinds)))
        }
```

Leave the rest of `start` unchanged.
- In `onSnapshot`, replace both uses of `it.reference.path` with `CompanyRoot.relative(it.reference.path, root)`. Records stay keyed by relative paths, so the saved agreed versions (`$uid.base.json`) are valid in both layouts.
- In `send(...)`, change `val ref = db.document(path)` to `val ref = db.document(CompanyRoot.path(path, root))`.

- [ ] **Step 2: Membership.** Replace `follow(...)` with this version, which also re-follows when the prefix changes.

  Place the `init` block **below** the `scope`, `_state`, `listener` and `listening` properties. An `object` initialises top to bottom, so an `init` above `scope` would crash on first use.

```kotlin
    init {
        // The move switches every phone live: follow the membership at its new place.
        scope.launch { CompanyRoot.prefix.collect { follow(FirebaseAuth.getInstance().currentUser) } }
    }

    /** Follows the signed-in account's membership live: a suspension takes effect at once. */
    @Synchronized
    fun follow(user: FirebaseUser?) {
        val p = CompanyRoot.prefix.value
        val key = user?.let { "${it.uid}@$p" }
        if (key == listening) return
        listener?.remove()
        listener = null
        listening = key
        _state.value = MemberState.Unknown
        if (user == null || p == null) return
        listener = db.document(CompanyRoot.path("members/${user.uid}", p)).addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snap, error ->
```

The body of the listener is unchanged, except that its `if (listening == user.uid)` checks become `if (listening == key)`. Do the same in `refreshOutsider`: give it a `key` parameter, defaulted to `listening`, and compare against it.

Then, in this file, change only these path strings:
- `db.document("company/main")` in `refreshOutsider` → `db.document(CompanyRoot.LEGACY_COMPANY)`. It's the pointer, which always exists.
- `db.document("members/${user.uid}")` in `claimCompany` and `acceptInvite` → `db.document(CompanyRoot.path("members/${user.uid}"))`.
- `db.document("company/main")` in `claimCompany` and `acceptInvite` → `db.document(CompanyRoot.companyDoc())`.
- `db.document("members/${invite.replaces}")` → `db.document(CompanyRoot.path("members/${invite.replaces}"))`.
- `db.document("invites/...")` stays as it is: invites are top-level.

- [ ] **Step 3: AccessLevelStore and Audit.** In `AccessLevelStore.kt`:
- `"members/${user.uid}"` → `CompanyRoot.path("members/${user.uid}")`
- `db.collection("members")` → `db.collection(CompanyRoot.path("members"))`
- `"members/${member.uid}"` → `CompanyRoot.path("members/${member.uid}")`
- both `db.document("company/main")` → `db.document(CompanyRoot.companyDoc())`
- Add `import com.sc.biap.data.company.CompanyRoot`.

In `Audit.kt`, change both `collection("audit")` to `collection(CompanyRoot.path("audit"))`.

- [ ] **Step 4: Start CompanyRoot on sign-in.** In `DefaultDataRepository.kt` at line 186, replace

```kotlin
                com.sc.biap.data.company.Membership.follow(FirebaseAuth.getInstance().currentUser)
```

with

```kotlin
                val user = FirebaseAuth.getInstance().currentUser
                com.sc.biap.data.company.CompanyRoot.follow(signedIn = user != null)
                com.sc.biap.data.company.Membership.follow(user)
```

- [ ] **Step 5: Check that no path was missed**

Run: `grep -rn --include=*.kt -E '\.(collection|document)\("' app/src/main | grep -v CompanyRoot`
Expected: only `invites` lines (InviteStore and Membership.findInvite) and `CompanyRoot.kt`'s own `LEGACY_COMPANY` listener.

- [ ] **Step 6: Build and run the unit tests**

Run: `./gradlew :app:assembleDebug :app:testDebugUnitTest spotlessCheck -q`
Expected: no output.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/com/sc/biap/data
git commit -m "feat(company): every Firestore path goes through CompanyRoot"
```

---

### Task 5: CompanyMove

**Files:**
- Create: `app/src/main/java/com/sc/biap/data/company/CompanyMove.kt`
- Test: `app/src/test/java/com/sc/biap/data/company/CompanyMoveTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.sc.biap.data.company

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanyMoveTest {
    @Test fun finishesOnlyWhenEveryCollectionMatches() {
        val ok = listOf(CompanyMove.Count("designs", 50, 50), CompanyMove.Count("history", 900, 900))
        assertTrue(CompanyMove.allMatch(ok))
        assertFalse(CompanyMove.allMatch(ok + CompanyMove.Count("orders", 12, 11)))
    }

    @Test fun nothingCheckedIsNotAMatch() {
        assertFalse(CompanyMove.allMatch(emptyList()))
    }

    @Test fun copiesEveryCollectionTheSyncUses() {
        val synced = CompanyDocs.readable(Caps(true, true, true, true)).toSet() + "history"
        assertTrue(CompanyMove.COLLECTIONS.containsAll(synced))
        assertTrue(CompanyMove.COLLECTIONS.containsAll(listOf("members", "audit")))
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.sc.biap.data.company.CompanyMoveTest" -q`
Expected: compilation FAIL, "Unresolved reference: CompanyMove".

- [ ] **Step 3: Implement**

```kotlin
/**
 * @file CompanyMove.kt
 * @description The one-time move of the company from the top-level layout to
 *   companies/main (stage 1 of buyers-and-companies). The Owner runs it:
 *   1. freeze: company/main.moving = true (the rules then refuse every change to the old layout)
 *   2. copy:   every collection, record for record, then count both sides
 *   3. finish: company/main.movedTo = "companies/main" - every phone switches live
 *   The old layout is never written to: it stays as the backup. stop() thaws it.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. TYPES
 * 3. THE MOVE
 * 4. HELPERS
 */
package com.sc.biap.data.company

// #region 1. Imports
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
// #endregion

object CompanyMove {
    // #region 2. Types
    data class Count(val collection: String, val old: Int, val new: Int) {
        val ok get() = old == new
    }

    val COLLECTIONS = listOf(
        "members", "designs", "designPrices", "designWorkshop", "batches", "batchCosts",
        "orders", "orderPrices", "catalogue", "settings", "karigars", "jobWork", "workshop",
        "history", "audit"
    )

    /** Firestore allows 500 writes per batch. */
    private const val BATCH = 400
    private val KINDS = listOf(HistoryKind.STOCK, HistoryKind.PRICE, HistoryKind.WORKSHOP)
    private val db get() = FirebaseFirestore.getInstance()
    // #endregion

    // #region 3. The move

    /** True when the old layout is frozen by a move that has not finished. */
    suspend fun inProgress(): Boolean = withContext(Dispatchers.IO) {
        db.document(CompanyRoot.LEGACY_COMPANY).get(Source.SERVER).await().getBoolean("moving") == true
    }

    /** Freezes the old layout and copies everything. Safe to run again. [progress] gets (done, total). */
    suspend fun copy(progress: (Int, Int) -> Unit): List<Count> = withContext(Dispatchers.IO) {
        val legacy = db.document(CompanyRoot.LEGACY_COMPANY)
        legacy.update("moving", true).await()
        val company = legacy.get(Source.SERVER).await().data.orEmpty() - setOf("moving", "movedTo", "movedAt")
        db.document(CompanyRoot.MOVED_TO).set(company).await()
        COLLECTIONS.forEachIndexed { i, c ->
            progress(i, COLLECTIONS.size)
            val docs = source(c, "").get(Source.SERVER).await().documents
            for (part in docs.chunked(BATCH)) {
                val batch = db.batch()
                part.forEach { batch.set(db.document("${CompanyRoot.MOVED_TO}/$c/${it.id}"), it.data.orEmpty()) }
                batch.commit().await()
            }
        }
        progress(COLLECTIONS.size, COLLECTIONS.size)
        check()
    }

    /** Records per collection, old layout against new. */
    suspend fun check(): List<Count> = withContext(Dispatchers.IO) {
        COLLECTIONS.map { c -> Count(c, count(source(c, "")), count(source(c, "${CompanyRoot.MOVED_TO}/"))) }
    }

    /** Points every phone at companies/main. Call only when [allMatch] on a fresh [check]. */
    suspend fun finish(): Unit = withContext(Dispatchers.IO) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("not signed in")
        val batch = db.batch()
        batch.update(
            db.document(CompanyRoot.LEGACY_COMPANY),
            mapOf("moving" to false, "movedTo" to CompanyRoot.MOVED_TO, "movedAt" to FieldValue.serverTimestamp())
        )
        batch.update(db.document(CompanyRoot.MOVED_TO), "movedAt", FieldValue.serverTimestamp())
        batch.set(
            db.collection("${CompanyRoot.MOVED_TO}/audit").document(),
            mapOf("by" to uid, "byName" to "", "at" to FieldValue.serverTimestamp(), "what" to "Moved the company to the new layout")
        )
        batch.commit().await()
    }

    /** Gives up on the move: the old layout works again, the partial copy is left unused. */
    suspend fun stop(): Unit = withContext(Dispatchers.IO) {
        db.document(CompanyRoot.LEGACY_COMPANY).update("moving", false).await()
    }

    fun allMatch(counts: List<Count>) = counts.isNotEmpty() && counts.all { it.ok }
    // #endregion

    // #region 4. Helpers

    // A list query must ask only for the history kinds the rules let it see.
    private fun source(c: String, prefix: String): Query =
        db.collection(prefix + c).let { if (c == "history") it.whereIn("kind", KINDS) else it }

    private suspend fun count(q: Query) = q.count().get(AggregateSource.SERVER).await().count.toInt()
    // #endregion
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.sc.biap.data.company.CompanyMoveTest" -q`
Expected: no output (PASS). If `copiesEveryCollectionTheSyncUses` fails, add the missing collection to `COLLECTIONS`, **and** to the `colls` list in Task 2 Step 1, then re-run Task 2 Step 6.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/sc/biap/data/company/CompanyMove.kt app/src/test/java/com/sc/biap/data/company/CompanyMoveTest.kt
git commit -m "feat(company): CompanyMove - freeze, copy, count, finish, stop"
```

---

### Task 6: The Owner's move screen

**Files:**
- Create: `app/src/main/java/com/sc/biap/ui/profile/MoveCompanyScreen.kt`
- Modify: `app/src/main/java/com/sc/biap/NavigationKeys.kt` (after line 45)
- Modify: `app/src/main/java/com/sc/biap/Navigation.kt` (after the `entry<AccessManagement>` block, about line 270)
- Modify: `app/src/main/java/com/sc/biap/ui/profile/AccessManagementScreen.kt` (signature at line 85, list at line 243)

- [ ] **Step 0: UI consistency.** This is user-facing.
  1. Run the `ui-consistency:finding-patterns` skill on `ui/profile/`, then `ui-consistency:implementing` while writing the screen, and `ui-consistency:verifying` after it.
  2. Use the spacing, typography and button components that `AccessManagementScreen.kt` uses (`AtelierSpacing`, `MaterialTheme.typography`, `Button`/`OutlinedButton`, and the `Scaffold` with `TopAppBar` and a back arrow).
  3. Where the code below differs from what those skills find, the existing pattern wins.

- [ ] **Step 1: Navigation key.** In `NavigationKeys.kt`, after `AccessManagement`:

```kotlin
@Serializable data object MoveCompany : NavKey
```

- [ ] **Step 2: The screen and its ViewModel**

```kotlin
/**
 * @file MoveCompanyScreen.kt
 * @description Owner only: the one-time company move (stage 1 of buyers-and-companies).
 *   Explains it in plain words, copies with progress, shows old/new counts per collection,
 *   and only then offers Finish. Stop gives up and unfreezes the old layout.
 */
package com.sc.biap.ui.profile

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.company.CompanyMove
import com.sc.biap.ui.theme.AtelierSpacing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
// #endregion

// #region State
sealed interface MoveState {
    data object Loading : MoveState
    data class Ready(val interrupted: Boolean) : MoveState
    data class Copying(val done: Int, val total: Int) : MoveState
    data class Checked(val counts: List<CompanyMove.Count>) : MoveState
    data object Finishing : MoveState
    data object Done : MoveState
    data class Failed(val message: String) : MoveState
}

class MoveCompanyViewModel : ViewModel() {
    private val _state = MutableStateFlow<MoveState>(MoveState.Loading)
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = runCatching { MoveState.Ready(CompanyMove.inProgress()) }
                .getOrElse { MoveState.Failed("Could not reach the company. Check the internet and try again.") }
        }
    }

    fun copy() = viewModelScope.launch {
        _state.value = MoveState.Copying(0, CompanyMove.COLLECTIONS.size)
        _state.value = runCatching {
            MoveState.Checked(CompanyMove.copy { done, total -> _state.value = MoveState.Copying(done, total) })
        }.getOrElse { MoveState.Failed("The copy stopped part-way: ${it.message}. Nothing is lost. Try again.") }
    }

    fun finish() = viewModelScope.launch {
        _state.value = MoveState.Finishing
        _state.value = runCatching {
            val counts = CompanyMove.check()
            if (CompanyMove.allMatch(counts)) {
                CompanyMove.finish()
                MoveState.Done
            } else {
                MoveState.Checked(counts)
            }
        }.getOrElse { MoveState.Failed("Could not finish: ${it.message}. Try again.") }
    }

    fun stop() = viewModelScope.launch {
        _state.value = runCatching { CompanyMove.stop(); MoveState.Ready(interrupted = false) }
            .getOrElse { MoveState.Failed("Could not stop: ${it.message}. Try again.") }
    }
}
// #endregion

// #region Screen
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveCompanyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MoveCompanyViewModel = viewModel { MoveCompanyViewModel() }
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Company move") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(AtelierSpacing.Base).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            when (val s = state) {
                MoveState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())

                is MoveState.Ready -> {
                    Text(
                        "This prepares your company for buyer logins. Your records are copied to a new " +
                            "place, counted, and then used from there. Nothing is deleted: the old copy " +
                            "stays as a backup.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Before you start: update the app on every phone your team uses. After the move, " +
                            "phones on the old version can still look at the catalogue, but their changes " +
                            "will not be saved. While copying (about a minute), nobody can save changes.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    if (s.interrupted) {
                        Text("A move was started and not finished. Continue it, or stop to go back to normal.")
                        Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                            Button(onClick = { viewModel.copy() }) { Text("Continue") }
                            OutlinedButton(onClick = { viewModel.stop() }) { Text("Stop and go back") }
                        }
                    } else {
                        Button(onClick = { viewModel.copy() }) { Text("Start the move") }
                    }
                }

                is MoveState.Copying -> {
                    Text("Copying ${s.done} of ${s.total} parts. Keep the app open.")
                    LinearProgressIndicator(progress = { s.done / s.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                }

                is MoveState.Checked -> {
                    val ok = CompanyMove.allMatch(s.counts)
                    Text(if (ok) "Every record was copied. Check the numbers, then finish." else "Some records are missing from the copy. Try again.")
                    s.counts.forEach { c ->
                        Text(
                            "${c.collection}: ${c.old} → ${c.new}" + if (c.ok) "" else "  (different)",
                            color = if (c.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                        if (ok) Button(onClick = { viewModel.finish() }) { Text("Finish the move") }
                        else Button(onClick = { viewModel.copy() }) { Text("Try again") }
                        OutlinedButton(onClick = { viewModel.stop() }) { Text("Stop and go back") }
                    }
                }

                MoveState.Finishing -> LinearProgressIndicator(Modifier.fillMaxWidth())

                MoveState.Done -> {
                    Text("Done. Every phone now uses the new place. The old copy is kept, unchanged, as a backup.")
                    Button(onClick = onBack) { Text("Close") }
                }

                is MoveState.Failed -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                        Button(onClick = { viewModel.copy() }) { Text("Try again") }
                        OutlinedButton(onClick = { viewModel.stop() }) { Text("Stop and go back") }
                    }
                }
            }
        }
    }
}
// #endregion
```

- [ ] **Step 3: The navigation entry.** In `Navigation.kt`, after the `entry<AccessManagement>` block, add the entry. Also add `onMoveCompany` to the AccessManagement call:

```kotlin
                entry<AccessManagement> {
                    AccessManagementScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onMoveCompany = { backStack.add(MoveCompany) },
                        modifier = Modifier.safeDrawingPadding()
                    )
                }
                entry<MoveCompany> {
                    MoveCompanyScreen(
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.safeDrawingPadding()
                    )
                }
```

Add `import com.sc.biap.ui.profile.MoveCompanyScreen`. `MoveCompany` is in the same package as the other keys.

- [ ] **Step 4: The card on Team Access.** In `AccessManagementScreen.kt`:
- Add `onMoveCompany: () -> Unit = {},` after `onBack`.
- Add `val prefix by com.sc.biap.data.company.CompanyRoot.prefix.collectAsStateWithLifecycle()` next to `state`.
- Inside the `LazyColumn`, before the first `item {`:

```kotlin
                    if (state.myLevel == AccessLevel.OWNER && prefix == "") {
                        item {
                            OutlinedCard(onClick = onMoveCompany, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(AtelierSpacing.Base)) {
                                    Text("Company move", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "One step before buyer logins: move your records to their new place.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
```

Add any imports that are missing (`OutlinedCard`).

- [ ] **Step 5: Build**

Run: `./gradlew :app:assembleDebug :app:testDebugUnitTest spotlessCheck -q`
Expected: no output.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/sc/biap/ui/profile app/src/main/java/com/sc/biap/NavigationKeys.kt app/src/main/java/com/sc/biap/Navigation.kt
git commit -m "feat(company): Owner's move screen on Team Access"
```

---

### Task 7: Feature map

**Files:** `docs/feature-map/map.yaml`

- [ ] **Step 1: Check the impact**

Run: `python tools/featuremap.py impact app/src/main/java/com/sc/biap/data/company/CompanySync.kt`
Note every node it lists. None of them should change behaviour.

- [ ] **Step 2: Add the nodes.** After `cloud.company` (around line 113) add:

```yaml
  cloud.companies:
    kind: cloud
    name: 'companies/main/... - the company after the move; same records and rules as the top level'
    code: ["firestore.rules::match /companies/{cid}"]
    links: {gated_by: [perm.managesPeople, perm.editsCatalogue, perm.seesPrices, perm.seesWorkshop]}
  sync.companyRoot:
    kind: job
    name: 'Company root - which layout is live (company/main.movedTo); every Firestore path goes through it'
    code: ["app/src/main/java/com/sc/biap/data/company/CompanyRoot.kt::object CompanyRoot"]
    links: {reads: [cloud.company], feeds: [sync.engine, sync.membership]}
```

After `screen.teamAccess` add:

```yaml
  screen.moveCompany:
    kind: screen
    name: 'Company move (Owner) - freeze, copy, compare counts, finish; old layout kept as backup'
    code: ["app/src/main/java/com/sc/biap/ui/profile/MoveCompanyScreen.kt::fun MoveCompanyScreen", "app/src/main/java/com/sc/biap/data/company/CompanyMove.kt::object CompanyMove"]
    links: {reads: [cloud.company, cloud.companies], writes: [cloud.company, cloud.companies], gated_by: [perm.managesPeople]}
```

Add `screen.moveCompany` to `screen.teamAccess`'s `links.opens` (create the key if it's absent).

- [ ] **Step 3: Check and regenerate**

Run: `python tools/featuremap.py check && python tools/featuremap.py html`
Expected: "Feature map OK: 128 nodes ...".

- [ ] **Step 4: Commit**

```bash
git add docs/feature-map
git commit -m "docs(feature-map): company root, companies tree, move screen"
```

---

### Task 8: Walk-through on the emulator (Firebase emulators, never the live company)

**Files:**
- Create: `firestore-tests/seed-legacy.mjs`

- [ ] **Step 1: The seed script**

```js
// Seeds the Firestore emulator with an old-layout company for the move walk-through.
// Run (emulators already started): node seed-legacy.mjs <ownerUid>
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { readFileSync } from 'node:fs';
import { doc, setDoc } from 'firebase/firestore';

const owner = process.argv[2];
if (!owner) throw new Error('usage: node seed-legacy.mjs <ownerUid>');
const env = await initializeTestEnvironment({
  projectId: 'demo-biap',
  firestore: { rules: readFileSync('../firestore.rules', 'utf8'), host: '127.0.0.1', port: 8080 },
});
await env.withSecurityRulesDisabled(async (ctx) => {
  const db = ctx.firestore();
  await setDoc(doc(db, 'company/main'), { owners: [owner], claimedBy: owner, name: 'Test company' });
  await setDoc(doc(db, `members/${owner}`), { role: 'OWNER', status: 'active', displayName: 'Owner' });
  for (let i = 1; i <= 30; i++) {
    await setDoc(doc(db, `designs/d${i}`), { name: `Design ${i}`, updatedAt: Date.now(), updatedBy: owner, stock: { L: i } });
    await setDoc(doc(db, `designPrices/d${i}`), { prices: { L: 1000 * i }, updatedAt: Date.now(), updatedBy: owner });
    await setDoc(doc(db, `history/h${i}`), { kind: i % 2 ? 'stock' : 'price', by: owner, designId: `d${i}` });
  }
});
console.log('seeded');
process.exit(0);
```

- [ ] **Step 2: Run the walk-through**

1. Start the emulators. In Git Bash: `cd /c/Users/acer/projects/biap && npx firebase emulators:start --only firestore,auth,storage --project demo-biap`, in the background.
2. Start the Android emulator: `"$LOCALAPPDATA/Android/Sdk/emulator/emulator.exe" -avd Medium_Device_36.1 -no-snapshot-save -no-audio`.
3. Install the debug APK on it only:

   ```bash
   adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
   adb -s emulator-5554 shell run-as com.sc.biap touch files/use_emulators
   ```

4. Sign in with a phone number, for example +91 99999 00001. Read the code from `curl -s http://127.0.0.1:9099/emulator/v1/projects/demo-biap/verificationCodes`.
5. Get the uid from `curl -s -H "Authorization: Bearer owner" http://127.0.0.1:9099/emulator/v1/projects/demo-biap/accounts`, then run `cd firestore-tests && node seed-legacy.mjs <uid>`.
6. Restart the app. It must show 30 designs.
7. Open Team Access and check the **Company move** card is there.
8. Open it and tap **Start the move**. Every count must show `n → n`; history must show 30 → 30.
9. While the counts are on screen, try to edit a design in the app. The edit must not reach the server: its record stays unchanged in `curl -s http://127.0.0.1:8080/v1/projects/demo-biap/databases/(default)/documents/designs/d1`.
10. Tap **Finish the move**. The catalogue must still show 30 designs, and the card must disappear from Team Access.
11. Edit design 1's name in the app, then fetch `.../documents/companies/main/designs/d1`. It must show the new name. `.../documents/designs/d1` must still show the old name.
12. Take screenshots at steps 8 and 10 (`adb -s emulator-5554 exec-out screencap -p > step8.png`) and keep them in the scratchpad.

- [ ] **Step 3: Commit**

```bash
git add firestore-tests/seed-legacy.mjs
git commit -m "test(company): seed an old-layout company for the move walk-through"
```

---

### Task 9: Record, review and release

**Files:** `CHANGELOG.md`, the spec

- [ ] **Step 1: Bring the spec in line.** Add a short note under section 10, stage 1, of `docs/superpowers/specs/2026-12-04-buyers-and-companies-design.md`:

```markdown
   *Stage 1 as planned (docs/superpowers/plans/2026-12-04-stage1-companies.md):*
   - the switcher and `userCompanies` come with stage 3
   - photos stay in `media/` until stage 2
   - the frozen old layout replaces the Firestore export as the backup
   - team phones must be updated before the move
```

- [ ] **Step 2: CHANGELOG entry** (newest first, in the house format):
  - Plain English: what the move does and that nothing changes for users.
  - Files.
  - The rule tests, counted for both layouts.
  - The emulator walk-through results.

- [ ] **Step 3: Final checks**

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug spotlessCheck -q
cd firestore-tests && npm test
python tools/featuremap.py check
python tools/stylecheck.py
```

Expected: all of them clean.

- [ ] **Step 4: Ask the owner, then push and open the PR.** Ask in plain English, and continue only on a yes. The PR uses the repo's template, and the pull request body ends with the attribution lines.

- [ ] **Step 5: Release (owner-approved steps, in this order)**
1. **Owner's yes:** merge the PR, then deploy the rules (`npx firebase deploy --only firestore:rules,storage`).
   - The new rules change nothing until a move starts: every rule of the old layout passes as before while `moving` and `movedTo` are unset.
2. **Install everywhere:** back up the owner's phone and install the new app. The owner installs it on every team phone.
3. **Only when the owner says every phone is updated:** the owner opens Team Access → Company move → Start → checks the counts → Finish.
4. **Afterwards:** open the app on the owner's phone and check the catalogue, an edit, and Team Access.
   - The old layout is the backup. If anything is wrong, the owner can remove `movedTo` from `company/main` in the Firebase console, and every phone switches back.
   - Changes made after the move would then need copying back by hand, so check straight away.
