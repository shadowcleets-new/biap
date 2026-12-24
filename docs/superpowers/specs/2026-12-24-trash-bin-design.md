# Bin (30-day trash) - design

Date: 2026-12-24. Status: steps 1-8 are built, except discarded old offline data; see
"Corrections made while building" at the end. The design below was checked by reading the code. Checked by reading the code on branch
`fix/signin-spinner` (base c5d3146). Nothing was run. Paths are under
`app/src/main/java/com/sc/biap/`; line numbers may drift.

## 1. Owner's decisions (final)

- The bin covers everything deletable.
- Anything in it can be restored for 30 days, then it is deleted permanently.
- Delete forever, Empty bin and the automatic purge are for Owner and Admin only. Anyone who
  can edit may move to the bin and restore.
- Restoring a design does not re-share it with buyers.
- Designs deleted before this update whose details are still in the company appear in the bin
  with a fresh 30 days.

## 2. What can be deleted today

| Thing | How it is removed now | In the bin? |
|---|---|---|
| Design (also "Delete copy") | rows removed, tombstone (`DesignDao.deleteDesignAndInventories`) | Yes |
| Cancelled order | row removed, stock returned, tombstone (`DesignDao.cancelOrder`) | Yes |
| Removed karigar (also the one folded away by Merge) | row removed, tombstone | Yes |
| Removed activity (also unassigns karigars) | row removed, tombstone | Yes |
| Removed photo of a design | dropped on Save | Yes |
| Removed size of a design (with stock and price) | dropped on Save | Yes |
| Removed attribute value of a design | dropped on Save | Yes |
| Removed house size (Workshop > Sizes) | list edit | Yes (name only) |
| "Discard" old offline data on this phone | guest database emptied | Yes, that phone only |
| Job work | cannot be deleted (`deleteJobWork` has no caller) | Nothing to do |
| Voice note or work photo | only from a form not yet saved | No entry, Undo instead |
| Custom detail name | no screen calls `removeGlobalCustomField` | Nothing to do |
| Team member, invite, buyer sharing | access changes, records kept | Out of scope |
| Caches, app update files, scanner reshots | not business data | Out of scope |

Voice notes and work photos: once a job is saved they cannot be removed. In the unsaved form,
replace the "Delete voice note?" dialog (`ui/components/MediaAttachments.kt`) with a snackbar
Undo (R39) and delete the file only when the form closes.

Not deletions, so not covered: renames, stock edits, "Reset stock to 0", lowering or removing
a line while editing an order, unassigning a karigar.

## 3. Fix this first: a sync bug that can double-count stock

`ThreeWay.push` (`data/company/ThreeWay.kt:115` and `:132`) sends each counter as
`target - base`, and Firestore adds it to the company's current value. After a merge, `target`
already contains the other phone's change, so that change is added twice.

Example: base 5, this phone sold 2 (3), another phone sold 1 (4). The merge gives 2. The push
sends 2 - 5 = -3 onto 4, so the company gets 1.

The existing test checks the merge but not the push after it. Fix: compute the delta against
`remote`, not `base`, in both places (identical when only this phone changed). Add a
merge-then-push test. Read from the code, not reproduced. Restore depends on this fix. Older
installed apps keep the bug.

## 4. Data

### On the phone (Room 12 to 13)

- One new table, `bin_entries(id, type, itemId, parentId, payload, binnedAt, lastBinnedAt,
  restoredAt, purgedAt, serverAt, updatedAt)`, holds every entry, designs included. No existing
  table changes. A binned design keeps its row, sizes and batches; its entry alone says it is
  binned. Orders, karigars and activities leave their live table as today. No tombstone is
  written for a design until purge, and only an entry with `purgedAt` may strip anything.
- `BusinessIntelligenceData` gains `binned: List<Design>` and `bin: List<BinEntry>`, both
  defaulted. `designs` keeps meaning live designs only.

Each of these builds that object or rewrites the database field by field and must carry both,
or the bin is silently lost: the live flow (`DefaultDataRepository.kt` around :283),
`buildSnapshotFromDao`, `DesignDao.importData`, `SyncMerger.merge`, `CompanyDocs.fromDocs`.

### In the company

Older apps must never write these records, so each entry is its own new document:

| Document | Holds | Who can read (existing rules) |
|---|---|---|
| `catalogue/bin-<entryId>` | designs, orders, photos, sizes, attributes, house sizes | all members |
| `workshop/bin-<entryId>` | karigars, activities and their assignments | Owner, Admin, Manager |
| `designPrices/bin-<entryId>` | price of a removed size | price roles |
| `catalogue/clock` | server time check for the purge | all members |
| `catalogue/bin-since` | when the bin started, written once | all members |

Never put a price, karigar name or activity name in a `catalogue` document: Staff and Viewers
read that collection. Ids are worked out from the item, so two phones make one entry: `bin-<id>` for designs, orders
and karigars, `bin-activity-<name>`, and `bin-<designId>-<photo|size|attribute>-<key>`.
Fields: `type`, `itemId`, `parentId`, `binnedAt` (0 = restored), `lastBinnedAt`, `restoredAt`,
`updatedAt`, `serverAt`, `purgedAt`, plus payload.

No change to `firestore.rules` or `storage.rules`, so no rules deploy. Add emulator tests that
each role can and cannot write these documents in both layouts.

## 5. Sync

### Writing

- A binned design, order or karigar is still sent as its full record plus `deletedAt`, so older
  apps hide it and the details survive even if it never synced before. For designs,
  `deletedAt = max(binnedAt, updatedAt + 1)`. `orderPrices` and `designWorkshop` are still sent.
- A removed size stays out of `sizes`, but the new app does not delete its `stock.<size>` value.
  It carries the company's value through unchanged (needs the section 3 fix). An older app does
  delete it on its next sync, so the entry also keeps the last count seen, and restore must add
  that back when the company no longer has one. A count an older app deleted is never put back
  by sync, or the two would undo each other for ever.

### Reading (designs)

1. `purgedAt` set: deleted for good.
2. Else `binnedAt > 0`: binned, whatever `updatedAt` says, so a stale edit cannot un-bin it.
3. Else `deletedAt > updatedAt` and `deletedAt > restoredAt`, with a name: an older app's delete
   (or one from before this update). Put it in the bin and create the entry.
4. Else live. A `deletedAt` at or before `restoredAt` is a stale queued delete and is removed.

Karigars and orders follow the same four steps, using `deletedAt > restoredAt`.

### Designs deleted before this update

After upgrading, the local tombstone and the company record already agree, so a normal round
may see no change and never rebuild the phone. The round must compare the company's deleted
designs with the local bin and force `applyLocally` when they differ.

`serverAt` is stamped when a new app first sees the entry, which gives the fresh 30 days.

Other kinds removed before `bin-since` are not listed: the owner's decision names designs only.

### Older apps removing things after the update

- Designs, orders, karigars, activities: the tombstone arrives with no entry and a `deletedAt`
  after `bin-since`, so the new app creates one.
- Photos and sizes leave no tombstone. A new phone that sees the company record lose one,
  compared with its last agreed copy, creates the entry from that copy, with an id derived from
  design and part so two phones make one entry. If no new phone had synced the old
  state, there is nothing to recover from.

### Restore safety

- Restores that move no stock work offline and sync later.
- Restoring a cancelled order moves stock, so it is **online only**, in one Firestore
  transaction: check the entry is still binned, check every design is live, every size exists
  and has enough stock, remove `deletedAt`, subtract stock and batch `remaining` with
  increments, and mark the entry restored. Two phones cannot both succeed. The phone then
  receives the result through normal sync; it does not move stock itself. Refuse while this
  phone has unsent changes for those designs.
- The same applies to a size whose `stock.<size>` an older app deleted: the transaction adds the
  saved count back.

## 6. Restore, by type

| Item | Comes back | Does not come back | Refused when |
|---|---|---|---|
| Design (binned by new app) | name, category, sizes, stock, prices, photos, attributes, karigar names, batches, costs, history, archived state | buyer sharing | purged |
| Design (deleted by an older app or before the update) | the same, as the company last received them | edits never synced, photos never uploaded, stock returned by orders cancelled after the delete, buyer sharing | the company holds no name for it |
| Cancelled order | same lines, quantities, recorded prices, original date; stock and batches taken out again | exact batch split if an older app cancelled it (oldest first instead) | offline, not enough stock, a design is binned or purged, a size is gone |
| Karigar | name and activity assignments; designs and work already naming them are unchanged | design names rewritten by a Merge | same name is on the list again |
| Activity | name, and reassignment to karigars still on the list | assignments, if an older app removed it | never (an existing same name just closes the entry) |
| Photo | the photo, in its old position or last | the file, if it was never uploaded and this is not the phone that took it | design has 5 photos, or design binned |
| Size | size, stock (including later sales of it), price, batches | price if an older app overwrote it first: latest batch cost is not a selling price, so it returns as "no price" | size was added again, or design binned |
| Attribute value | the value | nothing | the attribute has a value again: ask before overwriting |
| House size | the size in the list | nothing | already there |
| Old offline data | the guest database, merged as "Add" does today (designs and custom details) | orders and workshop data in it (today's merge never copied them) | other phones |

A price restored by a role without prices is applied by the next price-role phone that syncs.
A part of a binned design shows "Restore the design first".

## 7. Purge

- **Clock.** The first online phone to see an entry without `serverAt` writes the server
  timestamp. Before purging, write and re-read `catalogue/clock` from the server. Purge only
  when server now minus `serverAt` is 30 days or more. A wrong phone clock cannot purge early.
- **Who and when.** An Owner or Admin phone, at start and after a live sync, online only.
  Delete forever and Empty bin use the same steps. The limit is enforced in the app only:
  the rules let any catalogue editor write these documents.
- **Claim.** A transaction sets `purgedAt` only if the entry is still binned. Each later step is
  safe to repeat.
- **Design:** strip the design record to `deletedAt`, empty its price and workshop records,
  confirm, delete photo files no other live or binned item uses, then delete the local row and
  write a `purged` tombstone. Its part entries are purged with it.
- **Order:** strip the record to `deletedAt`, empty `orderPrices`. No stock moves.
- **Karigar:** strip to `deletedAt`. **Activity:** the name stays as a tombstone key.
- **Photo:** delete the file if unused. **Size:** if it was not added again, remove
  `stock.<size>` and the price entry. **Attribute, house size:** clear the payload.
- **Old offline data:** delete the database file.

A restore made offline that arrives after a purge is lost: purge wins, and the app says so.

## 8. Protecting files and keeping binned things out

- Add binned photo keys to `referencedImageKeys`, so `pruneToLatest` does not delete them.
- Add `bin_entries` photo paths to `OrphanImageCleanupWorker`. It ages files by creation, not
  removal, so an old removed photo would go on the next run.
- A photo removed before its upload finishes: the upload hook must update the entry.
- Include binned data in: company sync, backup export and restore, the claimed-phone photo copy,
  the join safety backup, and `wipeCompanyData` (its "nothing to wipe" early return must count
  the bin).
- Exclude binned designs from stock views, search, export, buyers, pickers, widgets and counts.
  `placeOrder`, `sendOutForJobWork`, `startAlteration`, `addBatch` and `nudgeStock` must reject
  a binned or missing design.
- An order being edited keeps its lines for a binned design, marked "In bin", quantity down
  only. Orders and work show the binned design's name, or "Deleted design" after purge.
- Receiving work already out on a binned design still works; the pieces go to the kept row.
- Skip binned designs in "Tidy attribute spellings"; include them in karigar Merge and linking.
- Buyers: a sharing phone deletes any `shopCatalogue` copy whose `updatedAt` is older than the
  entry's `lastBinnedAt`, even after a restore. Otherwise a restore before that phone ran would
  leave it shared. Run reconcile when the last live design is binned
  (`ShopCatalogue.kt:103` skips an empty catalogue today).
- Duplicate check includes binned designs and offers Restore (R132-R134).

## 9. Screens (`.claude/rules/ui.md`)

- Design: "Move to bin", no dialog, snackbar "Moved to bin" with Undo (R125).
- Settings > Bin: one screen (R126), shared design row for designs (R17), segmented rows for the
  rest (R12), filter chips by kind (R45, R111), "Items are deleted forever after 30 days"
  (R127), days left and Restore per row, loading and empty states (R48, R49).
- Delete forever and Empty bin: `DangerDialog` naming count, photos and stock lost (R128).
  Disabled offline with a reason (R113).
- Karigar and activity removal: replace the confirm with Undo (R39). Merge keeps its confirm.
- Cancel order keeps its confirm, because it moves stock and undoing it needs the internet.
  This is a deliberate reading of R39. Body: "You can restore it from the bin for 30 days".
- Rows follow role: no workshop entries for roles without workshop, no prices per R59, no
  Restore for Viewer or Accountant.

## 10. Order of building

Each step builds, passes checks and can ship alone. No screen offers the bin until step 4.

1. Fix `ThreeWay.push`, with a test.
2. Room 13, model fields, the five carry-through places, migration test.
3. Bin documents, sync reading and writing, adoption of old deletes, older-app round tests.
4. Designs: Move to bin, Undo, Bin screen, Restore, exclusions, file protection, buyer
   withdrawal, duplicate sheet.
5. Purge: clock, claim, strip, files. Delete forever and Empty bin. Steps 4 and 5 release
   together.
6. Karigars and activities.
7. Cancelled orders (the online transaction), with emulator tests.
8. Removed photos, sizes, attributes, house sizes; old offline data; voice note Undo.
9. Two-phone test with the current release on one phone (emulators, never the owner's phone),
   then `docs/ui-audit.md`, `docs/feature-map/map.yaml` and the feature-map check.

Tests to include: old-app delete and restore round trips, two phones restoring one order, offline
sale of a removed size, older backup file against a bin and a purge, purge at 29 and 30 days,
shared photo keys kept, pre-update tombstones strip nothing.

## 11. What cannot be recovered, and why

- A design deleted before the company ever received it: the company holds only `deletedAt`.
- Changes on a phone that had not synced when an older app deleted the item.
- Photos never uploaded before an older app removed them: the local file is swept. Old Drive-only
  photos can be fetched only by the phone signed in to that Drive.
- Removed photos an older app pruned (more than 5 newer versions of that design's photos).
- Karigars, orders, activities, photos, sizes and attributes removed before this update. Some of
  the records survive in the company but are not listed (see open question 1).
- Activity assignments and removed-size prices lost to an older app, as in section 6.
- Stock from an older phone cancelling an order, or receiving work back, for a design it no
  longer has: that phone adds it to nothing. This happens today too.
- Stock already double-counted by the section 3 bug, or by two offline phones cancelling the
  same order (each queues its own return). The bin does not repair either.
- Buyer sharing lists, by decision.
- Anything purged. "Delete forever" still leaves change history, the activity log, batch records,
  old `.biap` backup files and Drive backups, because the rules forbid deleting the first three
  and the app does not rewrite backups.

## 12. Limits

- The purge can be later than 30 days: it needs an Owner or Admin to open the new app online.
- Until a sharing phone runs, buyers may still see a design that Staff binned.
- An older app still says "Delete forever" and removes its own copy at once.
- An older app editing a binned design offline may show it on old phones until a new phone syncs.
- Designs the owner deleted on purpose, including test ones, will reappear for 30 days.
- Older-app behaviour is reasoned from this code; the exact installed versions are unknown.

## 13. Open questions (defaults apply if unanswered)

1. Also list karigars, activities and cancelled orders removed before this update? Default: no.
2. Name the screen "Bin"? Default: yes.
3. Keep the confirm on Cancel order? Default: yes.

## 14. Corrections made while building

- Section 4: `designs.binnedAt`, `binUpdatedAt` and `deleted_designs.purged` were dropped. A
  design's entry needs `restoredAt`, `serverAt` and `purgedAt` anyway, and a flag on the design
  row would be cleared by any whole-row save made while the design was being binned elsewhere.
- Section 4: entry ids are derived, not random (the company's collections arrive separately, so
  a random id let a phone list the same removal twice). Removed house sizes have no type yet.
- Section 5: an older app deletes a removed size's `stock.<size>`; the claim that its sales keep
  counting holds only until it next syncs.
- Section 5: `serverAt` is written as a server timestamp when the entry is first sent.
- Found while building, and fixed: a sync round that stopped because something was saved
  meanwhile had already moved the agreed copy on, so the next round sent the old value over the
  other phone's change.
- Section 7: the claim and the stripping are one transaction, not a claim followed by steps,
  so nothing can stop half way. Only the photo files are a separate, repeatable step: every
  sweep lists the photo folder and removes what belongs only to purged designs.
- Section 7: `catalogue/clock` is left out of the sync round. The sweep runs at most hourly.
- Section 9: Delete forever is not greyed out offline; pressing it says to connect.
- Section 9: "Move to bin" is where "Delete forever" was (archived designs, and an unedited
  copy). After the move the design page stays open as "In the bin", with Undo and Restore.
- Sections 5 and 9: restoring a removed size is online only too, like an order. If an older
  app had deleted the count, two phones restoring offline would each add it back.
- Section 5: a phone must carry a removed size's company count for a restored entry as well,
  or one that hears of the restore before the size deletes the count.
- Section 5: a changed removed-size count is a reason to rewrite the phone, or restoring
  from a stale entry undoes another phone's sale.
- Section 3: when the company's counter is gone (purged, or an older app) and this phone
  changed it, the phone's value is sent, not the difference, which could be negative.
- Section 6: a role without prices restores a size without one; the first price-role phone
  that reads the restore writes the saved price.
- Section 7: a purge ends that stay only. An activity's name can be removed again later.
- Section 9: the unsaved form's voice note has its own snackbar host, since it sits in a sheet.
## 15. Changes from review

- Section 7: once the company holds an entry (`serverAt` set), restoring a design, photo,
  karigar or activity checks the server and so needs the internet. A restore queued offline
  could be beaten by a purge, which cannot be undone. An entry not yet sent still undoes
  offline. This replaces "restores that move no stock work offline" for those four.
- Sections 5 and 9: bin records are sent before the items, so another phone never sees a
  design restored ahead of its entry and stamps it deleted again.
- Section 4: a size or attribute removed again while the earlier removal is still binned gets
  its own entry (`...~<updatedAt>`). A purge of one keeps the size's count while another is
  binned. An activity keeps one entry and remembers every karigar it still owes.
- Section 6: a karigar and an activity can be restored in either order. An activity added
  again under the same name gets its old karigars back on restore.
- Section 8: buyer copies are compared with the entry's `serverAt`, not a phone's clock.
- Discarded offline data: the guest database is renamed, not emptied. It is listed in the bin
  on that phone, restored by the same merge as "Add" (the file is then kept), and deleted
  after 30 days by an Owner or Admin phone. The discard shows Undo instead of a confirm.
- Order edit: a binned design's lines show as "In bin" and can only go down. Workshop names
  binned designs, and says "Deleted design" after a purge.
- R39 exceptions: no Undo after restoring a cancelled order or a removed size (both move stock
  on the server) or discarded offline data (a merge cannot be taken apart).
- Rules (not deployed): only Owner and Admin may set `purgedAt`, and `bin-*` records cannot
  be deleted. Replaces "no change to firestore.rules" and section 7's "app only".

## 16. Older installed apps: update every phone first

An older app that saw a design deleted and then finds its record changed (restored and sold,
or pieces returned by a cancelled order while binned) merges and counts the stock change
twice (the section 3 bug). The data cannot prevent this without refusing all of an older
app's writes. Update every phone before the bin is used.
