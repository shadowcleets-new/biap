# Buyers and companies - design

**Date:** 2026-12-04 · **Status:** approved in conversation, awaiting written review
**Branch:** `feature/buyers-and-companies`

## In plain English

The app is opening to customers. Each customer shop gets a login. It can see the
designs you choose to show it and send you order requests; prices are agreed on a
call. Every business becomes its own **company** in the app, linked by "A supplies
B". Later (step 2) a customer shop can become a supplier with its own buyers without
any rebuild. Its app is a trader's version: its own designs and returns, never
karigars or a workshop.

## Decisions (from the owner, 2026-12-04)

| # | Question | Decision |
|---|---|---|
| 1 | What a buyer does | Browse the catalogue and place orders |
| 2 | Prices for buyers | None shown; negotiated by phone. Prices stay on the supplier's side only |
| 3 | How buyers join | Invitation only, the same way staff are invited today |
| 4 | Which designs buyers see | Only designs the supplier ticks "Show to buyers" (archived ones never show) |
| 5 | Stock shown to buyers | None |
| 6 | Order flow | A buyer's order arrives as a request; the supplier edits quantities, then Accepts (it becomes a normal order and stock goes down) or Declines |
| 7 | Foundation | Multi-company now, so step 2 needs no rebuild |
| 8 | A buyer is | A shop (a company) with one or more logins |

## Scope

**In:** companies, supplier-buyer links, buyer invites, the "Show to buyers" switch,
the buyer catalogue, the basket and order requests, My orders for buyers, the request
inbox for suppliers, a company switcher, and a one-time move of existing data into
the owner's company.

**Out (later):** prices for buyers; step 2 (shops with their own designs and buyers,
the trader edition, returns tracking); payments and balances; self-signup; push
notifications for requests (the inbox shows a count instead).

## 1. Data model (Firestore)

Today every collection is top-level and belongs to one implicit company
(`company/main`, `members/{uid}`, `designs/{id}` ...). After this change:

```
companies/{cid}                         name, kind, createdAt, createdBy
companies/{cid}/members/{uid}           role, status, displayName   (as today's members)
companies/{cid}/...                     every existing collection, unchanged in shape:
                                        designs, batches, orders, catalogue, settings,
                                        designPrices, batchCosts, orderPrices,
                                        designWorkshop, karigars, jobWork, workshop,
                                        history, audit
companies/{cid}/buyers/{buyerCid}       link: buyer shop name, status (active | removed),
                                        addedBy, addedAt
companies/{cid}/shopCatalogue/{designId}  the buyer-safe copy (section 4)
companies/{cid}/requests/{rid}          order requests (section 5)
userCompanies/{uid}                     { companies: { cid: role } }: which companies a
                                        login belongs to (written with the membership)
invites/{key}                           as today, plus: cid, and for a buyer invite
                                        buyerShopName and kind = "buyer"
```

- **`kind`**: `MANUFACTURER` (the owner's company: everything on) or `SHOP` (a buyer).
  In step 2 a SHOP gets `supplies = true` and its trader features. The workshop
  (karigars, jobWork, designWorkshop, workshop, batchCosts) is never offered to a SHOP.
- **Roles:** unchanged (`AccessLevel`). In a SHOP company, the person who accepts the
  first invite becomes its OWNER and can invite their own people as STAFF.
- **Local database (Room/SQLCipher):** holds the selected company's data, as today.
  Switching company re-syncs. The buyer's phone keeps no catalogue data locally
  beyond the photo cache.
- **Photos (Firebase Storage):** design photos move under `companies/{cid}/...`.
  Storage rules let a buyer read a photo only when its design is in the
  `shopCatalogue` of a supplier that has the buyer as an active link.

## 2. Joining as a buyer

1. On the new **Buyers** screen, the supplier (Owner/Admin) taps **Invite a shop**
   and enters the shop name plus the buyer's phone number or email. This writes
   `invites/{phone:...|email:...}` with `kind = "buyer"`, `cid`, `buyerShopName`, and
   an expiry (the same 7 days as staff invites).
2. The buyer installs the app and signs in by phone or Google, as staff do today.
   `Membership.findInvite` finds the invite.
3. Accepting it, in one batch: creates `companies/{newCid}` (kind SHOP, named from the
   invite), the buyer as its OWNER, the `buyers/{newCid}` link under the supplier,
   and `userCompanies/{uid}`. Then it deletes the invite.
4. **Removing** a shop sets the link to `removed`. From that moment the rules refuse
   its reads of the catalogue and its new requests. Its past requests stay readable
   to both sides.
5. If a login already belongs to a SHOP company and is invited by a second supplier,
   accepting links the **existing** shop instead of making a new one.

## 3. Company switcher

`userCompanies/{uid}` lists the companies a login belongs to. With one company the app
opens straight into it (every current user sees no change). With more than one, a
switcher sits at the top of the main screen. The last choice is remembered on the
phone.

## 4. What buyers see: the shop catalogue

Firestore rules allow or refuse whole documents, not fields, so buyers never read
`designs`. Instead:

- Each design gets a **Show to buyers** switch (catalogue editors only).
- When it is on and the design is not archived or deleted, the app writes
  `companies/{cid}/shopCatalogue/{designId}` with **only**: name, design number,
  photos (refs), sizes offered, category/attributes the supplier marks as public,
  and `updatedAt`. No prices, stock, karigar, costs or history.
- Turning the switch off, archiving or deleting the design removes the copy.
  Editing the name, photos or sizes rewrites it. One function does this
  (`ShopCatalogue.sync(design)`), called from the same save paths as `designs`.
  A unit test proves no other field can leak.
- **The buyer's screens:**
  - **Catalogue:** a grid of the supplier's shop catalogue, with search by name or
    number. A shop with several suppliers picks the supplier first.
  - **Design page:** photos and sizes, plus a quantity per size, then **Add to basket**.
  - **Basket**, then **Send request**, with an optional note.
  - **My orders**, showing Sent / Accepted / Declined. An accepted order shows the
    quantities the supplier confirmed.

## 5. Order requests

`companies/{supplierCid}/requests/{rid}`:

```
buyerCid, buyerShopName, createdBy (uid), createdAt,
lines: [{ designId, size, quantity }], note,
status: SENT | ACCEPTED | DECLINED,
confirmedLines (set on accept), orderId (set on accept), decidedBy, decidedAt, updatedAt
```

- **The buyer** creates a request with status SENT. Only designs in the shop
  catalogue are allowed; the rules check each designId exists there.
  - A buyer can read requests whose `buyerCid` is their own shop.
  - A buyer may **withdraw** a SENT request, which turns it to DECLINED with
    `withdrawn = true`.
- **The supplier** (catalogue editors) sees **Order requests** on the main screen,
  with a count of new ones. Opening a request lets them change quantities or remove
  lines.
  - **Accept** calls the existing `DataRepository.placeOrder(lines)`: stock goes down,
    history is written, and it syncs as every order does today. The new order carries
    `fromRequest = rid`. Then the request is set to ACCEPTED, with `confirmedLines` and
    `orderId`. The order is local and the request is in Firestore, so the two can't be
    written in one batch. If the app stops in between, reopening the request finds the
    order by `fromRequest` and finishes the accept, so the order is never placed twice.
  - **Decline** takes an optional reason.
- Requests are never deleted, the same as orders.

## 6. Security rules

`firestore.rules` is rewritten around `companies/{cid}`:

- `memberOf(cid)` / `roleIn(cid)` replace today's `active()` / role helpers.
  Every existing rule keeps its meaning inside its company.
- `isBuyerOf(supplierCid)`: the caller is an active member of some `buyerCid` whose
  link `companies/{supplierCid}/buyers/{buyerCid}` is active. The rules can't search,
  so the buyer's app always passes its `buyerCid`. Each rule checks
  `exists(.../buyers/$(buyerCid))` and the caller's membership of `buyerCid`.
- Buyers can read only `shopCatalogue` and their own `requests`. Every other path
  is refused.
- A SHOP company can never create workshop documents.
- **Tests:** the existing 48 rule tests are carried over to the company paths. New
  tests cover:
  - a buyer cannot read designs, prices or other buyers' requests
  - a removed buyer is refused
  - a buyer cannot order a design that isn't shown
  - a buyer cannot accept their own request
  - a staff member of company A cannot read company B

## 7. Moving the existing data (one time)

This is the riskiest part, so it is built to be reversible and is rehearsed first.

1. **Backup:** a phone backup (as before every install) plus a full Firestore
   export, kept on this computer.
2. **The move** copies `company/main` and every top-level collection to
   `companies/{ownerCid}/...`, plus `members` to `companies/{ownerCid}/members` and
   `userCompanies`.
   - It runs from the Owner's app after the update, behind a confirmation screen.
   - It is idempotent: it can be re-run safely, and a finished move is marked on
     `companies/{ownerCid}`.
   - Photos in Storage are copied, not moved.
3. **The old data stays.** The new rules make the old top-level paths read-only. They
   are deleted only after the owner confirms everything looks right, as a separate
   step with its own confirmation.
4. **Rehearsal:** the move runs against the Firestore emulator, seeded from a copy of
   the real data, and the result is checked count by count (designs, orders,
   history, photos) before any real run.
5. **Staff phones:** an older app version refuses to sync when it sees the moved
   flag, and shows "Please update the app". Nothing is written to the old paths
   after the move.

## 8. Error and empty states

- **Buyer whose link was removed:** "This supplier's catalogue is no longer shared
  with you."
- **No designs shown yet:**
  - the buyer sees "Nothing to show yet".
  - the supplier's Buyers screen notes "0 designs are shown to buyers" and links to
    the catalogue.
- **Offline:** the buyer sees a cached catalogue with a banner. Send request waits
  for the network, so it is never silently lost, and the basket survives app restarts.
- **Expired invite:** "This invitation has expired. Ask your supplier to send a new
  one."
- **A design withdrawn while in a basket:** it is flagged in the basket and can't be
  sent.

## 9. Build stages (each one tested and released on its own)

1. **Companies:** the new paths, rules and switcher, plus the data move rehearsed and
   then run. No buyer features yet, and the app behaves exactly as today.
2. **Shop catalogue:** the Show to buyers switch, the `shopCatalogue` sync, and the
   storage rules.
3. **Buyers:** buyer invites, joining, and the Buyers screen.
4. **Ordering:** the buyer catalogue, basket and requests, the supplier's request
   inbox, and Accept into orders.

## 10. Testing

- Unit tests:
  - the `shopCatalogue` field allow-list
  - request to order conversion (stock and history)
  - the idempotent data move
- Rule tests: section 6.
- Emulator only (never the owner's phone) for instrumented tests. Three walk-throughs:
  - invite a shop, accept, browse, request, accept
  - remove a shop
  - offline basket
- Phone install only after a backup, and the data move only after the owner
  approves.

## 11. Later (recorded, not designed)

- **Prices for buyers:** price groups were the recommended shape.
- **Step 2, a shop becomes a supplier:**
  - `supplies = true` on its company, with its own designs, Buyers screen and
    shop catalogue
  - designs bought from you can be copied into its catalogue
  - no workshop
  - returns tracking
- Notifications for new requests and decisions.
