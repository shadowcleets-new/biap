# Buyers and companies - design

**Date:** 2026-12-04 (revised the same day: per-buyer catalogues, traders as suppliers)
**Status:** approved in conversation, awaiting written review
**Branch:** `feature/buyers-and-companies`

## In plain English

The app is opening to customers. Each customer shop (a trader or wholesaler) gets an
invited login. **You choose which designs each buyer sees.** With 50 designs and 5
buyers, one buyer might see 10 designs and another all 50.

- Buyers send order requests, and prices are agreed on a call.
- You accept a request, then mark it **dispatched**. The designs and quantities you
  sent then appear in the buyer's own inventory.
- Traders also add designs they buy from other suppliers, so they build up one
  complete inventory.
- Traders become suppliers to their own buyers. They enter their own prices, choose
  whether their buyers see those prices, and pick which designs each of their
  buyers sees, just as you do.
- Traders never see karigars or a workshop.

## Decisions (from the owner, 2026-12-04)

| # | Question | Decision |
|---|---|---|
| 1 | What a buyer does | Browse the catalogue and place orders |
| 2 | Your prices shown to your buyers | Never; negotiated by phone |
| 3 | How buyers join | Invitation only, as staff are invited today |
| 4 | Which designs a buyer sees | Chosen per design and per buyer: nobody, all my buyers, or chosen buyers only. Archived designs never show |
| 5 | Stock shown to buyers | None |
| 6 | Order flow | Request, then the supplier edits and Accepts or Declines, then **Dispatched** |
| 7 | Foundation | Multi-company now |
| 8 | A buyer is | A shop (a company) with one or more logins |
| 9 | When ordered designs become the buyer's stock | When the supplier marks the order dispatched, with the dispatched quantities |
| 10 | A trader's prices | The trader enters them. Each trader has a switch for whether their buyers see them |
| 11 | What a trader shows | The same per-buyer choice as you have, over all their designs (bought on the app or added by hand) |

## Scope

**This spec designs both steps.** They're built in stages (section 10): step 1
(stages 1 to 4) is released first, and step 2 (stages 5 and 6) follows.

**Out (later):**
- prices for your own buyers
- returns tracking
- payments and balances
- self-signup
- push notifications (counts on screen instead)
- several shipments for one order (one dispatch per order for now)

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
companies/{cid}/shopCatalogue/{designId}  what buyers can see (section 4)
companies/{cid}/requests/{rid}          order requests (section 5)
userCompanies/{uid}                     { companies: { cid: role } }: which companies a
                                        login belongs to
invites/{key}                           as today, plus cid, and for a buyer invite
                                        buyerShopName and kind = "buyer"
```

- **`kind`**: `MANUFACTURER` (your company: everything on) or `TRADER` (every buyer
  shop).
  - A TRADER never has the workshop: karigars, jobWork, designWorkshop, workshop and
    batchCosts. The app hides it and the rules refuse it.
  - A TRADER has everything else: designs, stock, orders, prices, and its own Buyers
    screen.
- **Where a design came from:** a design has an optional `source`:
  `{ supplierCid, supplierName, supplierDesignId }`.
  - It is set when the design arrived through a dispatch (section 6).
  - Designs a trader adds by hand, for example from suppliers not on the app, have
    no `source`.
- **Prices:** the existing `designPrices` (per company). A trader's prices are their
  own, entered by them. Your prices are never copied to them.
- **Show prices to buyers:** a new company setting, `settings/sharing.showPricesToBuyers`.
  It is off by default, and your company keeps it off (decision 2).
- **Roles:** unchanged (`AccessLevel`). The person who accepts a shop's first invite
  becomes that shop's OWNER and can invite their own people.
- **Local database (Room/SQLCipher):** holds the selected company's data, as today.
  Switching company re-syncs.
- **Photos (Firebase Storage):** they live under `companies/{cid}/...`. A buyer can
  read a supplier's photo only for a design that is in that supplier's
  `shopCatalogue` and visible to that buyer.

## 2. Joining as a buyer

1. On the **Buyers** screen, the supplier (Owner/Admin) taps **Invite a shop** and
   enters the shop name plus the buyer's phone number or email. This writes
   `invites/{phone:...|email:...}` with `kind = "buyer"`, `cid`, `buyerShopName`, and
   a 7-day expiry, as for staff invites.
2. The buyer signs in by phone or Google, as staff do. `Membership.findInvite` finds
   the invite.
3. Accepting it, in one batch:
   - creates `companies/{newCid}` (kind TRADER, named from the invite) with the
     buyer as its OWNER
   - writes the `buyers/{newCid}` link under the supplier
   - writes `userCompanies/{uid}`
   - deletes the invite
4. **A login that already owns a shop**, invited by a second supplier, links that
   **existing** shop. One shop can have many suppliers, and a supplier can have many
   buyers.
5. **Removing** a shop sets its link to `removed`. The catalogue and new requests
   are refused at once, and past requests stay readable to both sides.

## 3. Company switcher

`userCompanies/{uid}` lists a login's companies. With one company the app opens
straight into it, so no current user sees a change. With more than one, a switcher
sits at the top of the main screen, and the last choice is remembered on the phone.

## 4. Who sees which design

**The supplier's controls** work the same for you and for any trader:

- **On each design:** "Who can see this", with three choices:
  - **Nobody** (the default for new designs)
  - **All my buyers**: this includes buyers added later
  - **Chosen buyers**: tick buyers from the list
- **On each buyer** in the Buyers screen: "Designs this buyer sees" opens the
  catalogue with tick boxes, plus **Select all** and **Clear**. This edits the same
  data from the other direction, which is quicker when setting up a new buyer.
- **Showing counts:** each design shows "Seen by 3 buyers", and each buyer shows
  "Sees 12 designs".

**How it's stored.** Firestore rules allow or refuse whole documents, not fields, so
buyers never read `designs`. Instead the app keeps a buyer-safe copy:

```
companies/{cid}/shopCatalogue/{designId}
  name, designNumber, photos (refs), sizes, public attributes, updatedAt,
  allBuyers: Boolean, visibleTo: [buyerCid ...],
  price (only when this company's showPricesToBuyers is on; else absent)
```

- The copy exists while the design is visible to someone, and is not archived or
  deleted. It's removed when the design goes back to "Nobody", is archived, or is
  deleted.
- One function, `ShopCatalogue.sync(design, visibility, priceShown)`, writes it. It's
  called from every save of a design, its price, its visibility, or the price
  setting.
- **Unit test:** only the allowed fields can ever appear in the copy.
- **Rule:** a buyer may read a copy when `allBuyers == true` or their `buyerCid` is
  in `visibleTo`, and their link is active.
- **The buyer's app runs two queries:** `allBuyers == true` and
  `visibleTo array-contains myCid`. Each one matches the rule, so the rules allow
  it.
- **Limit:** one copy holds up to about 20,000 buyer ids, which is plenty. Past
  that, the change would be to per-buyer copies.
- **Removing a buyer** also takes their id out of every `visibleTo`, as a tidy-up.
  The link check already blocks them.

**The buyer's screens:**
- **Catalogue:** a grid of what this supplier shows them, with search. A shop with
  several suppliers picks the supplier first.
- **Design page:** photos, sizes, and the price if that supplier shows prices. Pick a
  quantity per size, then **Add to basket**.
- **Basket**, then **Send request**, with an optional note.
- **My orders**, showing Sent / Accepted / Declined / Dispatched.

## 5. Order requests

`companies/{supplierCid}/requests/{rid}`:

```
buyerCid, buyerShopName, createdBy (uid), createdAt,
lines: [{ designId, size, quantity }], note,
status: SENT | ACCEPTED | DECLINED | DISPATCHED,
confirmedLines, orderId          (set on accept)
dispatchedLines, dispatchedAt    (set on dispatch)
importedAt                       (set by the buyer's app, section 6)
decidedBy, decidedAt, updatedAt
```

- **The buyer** creates a request with status SENT. It may only contain designs
  visible to them: the rules check each line against `shopCatalogue`. The buyer can
  read their own shop's requests and can **withdraw** a SENT one, which turns it to
  DECLINED with `withdrawn = true`.
- **The supplier** has **Order requests** on the main screen, with a count of new
  ones. They can change quantities or remove lines, then:
  - **Accept:** calls the existing `DataRepository.placeOrder(lines)`, which reduces
    stock, writes history, and syncs as today. The order carries `fromRequest = rid`.
    Then the request becomes ACCEPTED, with `confirmedLines` and `orderId`.
    - The order is local and the request is in Firestore, so the two can't be
      written in one batch.
    - If the app stops in between, reopening the request finds the order by
      `fromRequest` and finishes the accept. The order is never created twice.
  - **Decline:** with an optional reason.
- **Dispatch:** from the accepted request (or its order), the supplier taps **Mark
  dispatched**.
  - The dispatched quantities start as the confirmed ones and can be lowered, for
    example if one size ran short.
  - The request becomes DISPATCHED with `dispatchedLines`.
  - Anything not dispatched stays in the order. Stock was already reduced on Accept,
    so it isn't reduced again.
- Requests are never deleted.

## 6. Dispatched designs become the buyer's inventory

The supplier can't write into the buyer's company; the rules keep every company
separate. So **the buyer's app does the import** when it sees a DISPATCHED request
without `importedAt`:

1. For each dispatched design, it finds the buyer's own design whose `source` is
   this supplier and design.
   - **If none exists:** it creates one from the supplier's `shopCatalogue` copy
     (name, design number, sizes and photos, with the photos copied into the
     buyer's storage), plus `source`. Visibility starts as **Nobody** and there is
     no price; the trader sets their own.
   - **If one exists:** it reuses it. A reorder adds stock to the same design and
     never creates a duplicate.
2. It adds the dispatched quantities to that design's stock, size by size, through
   the normal stock path, and records history: "Received from <supplier>, order
   <n>".
3. It sets `importedAt` on the request. The import is keyed by request id, so a retry
   after a crash can never double the stock.
4. The trader sees a banner: "12 pieces received from <supplier>: set your prices".
   It opens the list of new designs that have no price yet.

**Mismatch handling:**
- **A design the supplier has since hidden from this buyer:** the import still works,
  because the request carries name and sizes as a fallback. Photos are copied only
  if they're still readable.
- **A size the trader's design doesn't have:** it is added to that design.

## 7. Traders as suppliers

A trader uses exactly the same supplier screens as you (sections 2, 4 and 5), over
their whole inventory: designs bought on the app plus designs added by hand.
Differences:

- **No workshop anywhere:** no karigars, job work or batch costs.
- **Prices:** they enter their own, and the **Show prices to my buyers** switch is
  under Settings, then Sharing. When it's on, their `shopCatalogue` copies carry the
  price.
- **Their own buyers:**
  - They invite their own buyers the same way.
  - Their buyers see only what the trader picks, never you or your catalogue.
  - The `source` of a design is never shown to the trader's buyers.

## 8. Security rules

`firestore.rules` is rewritten around `companies/{cid}`:

- **Membership helpers:** `memberOf(cid)` and `roleIn(cid)` replace today's
  `active()` and role helpers. Every existing rule keeps its meaning inside its
  company.
- **`isBuyerOf(supplierCid, buyerCid)`:** the caller is an active member of
  `buyerCid`, and `companies/{supplierCid}/buyers/{buyerCid}` is active. The buyer's
  app always passes its own `buyerCid`.
- **What a buyer can reach:** only the `shopCatalogue` copies visible to them, and
  their own `requests`.
- **What a buyer can write:** create a request using only visible designs; withdraw
  their own SENT request; set `importedAt` on their own DISPATCHED request.
- **Price stays out unless shared:** `shopCatalogue.price` is allowed only when the
  company's `showPricesToBuyers` is true.
- **TRADER companies** can never create workshop documents.
- **Tests:**
  - The existing 48 rule tests are carried over to the company paths.
  - New tests:
    - a buyer can't read designs, prices, or other buyers' requests
    - a buyer can't read a design shown only to another buyer
    - a removed buyer is refused
    - a buyer can't order a design that isn't visible to them
    - a buyer can't accept or dispatch their own request
    - a trader's buyer can't read the trader's supplier
    - a price isn't readable when sharing is off
    - company A's staff can't read company B

## 9. Moving the existing data (one time)

This is the riskiest part, so it's built to be reversible and rehearsed first.

1. **Backup:** a phone backup plus a full Firestore export, kept on this computer.
2. **The move** copies `company/main` and every top-level collection to
   `companies/{ownerCid}/...`, plus `members` and `userCompanies`.
   - It runs from the Owner's app after the update, behind a confirmation screen.
   - It can be re-run safely, and a finished move is marked on the company.
   - Photos are copied, not moved.
3. **The old data stays,** read-only under the new rules. It's deleted only after the
   owner confirms, as a separate step with its own confirmation.
4. **Rehearsal:** on the Firestore emulator, seeded from a copy of the real data,
   with counts checked for designs, orders, history and photos.
5. **Older app versions** see the moved flag, stop syncing, and show "Please update
   the app".

## 10. Build stages (each tested and released on its own)

**Step 1:**
1. **Companies:** paths, rules, the switcher, and the data move (rehearsed, then run).
   The app behaves exactly as today.
   *Stage 1 as planned (docs/superpowers/plans/2026-12-04-stage1-companies.md):*
   - the switcher and `userCompanies` come with stage 3
   - photos stay in `media/` until stage 2
   - the frozen old layout replaces the Firestore export as the backup
   - team phones must be updated before the move
2. *Stages 2 and 3 were built together (docs/superpowers/plans/2026-12-05-stage2-3-buyers.md).* The differences from this spec:
   - Owner, Admin and Manager choose what buyers see.
   - `users/{uid}.company` instead of `userCompanies`, with no switcher.
   - Photos shown to buyers are copied to `shop/main/`, because live Storage rules may read only 2 records per check.
   - A read-only buyer catalogue arrives early, in stage 3.
   - A shop adding its own people, and a second supplier, wait for stage 6.
2. **Visibility:** "Who can see this" on each design, "Designs this buyer sees", the
   `shopCatalogue` sync, and the storage rules.
3. **Buyers:** invites, joining, and the Buyers screen.
4. **Ordering:** the buyer catalogue, basket and requests, the supplier's inbox, and
   Accept into orders.

**Step 2:**

5. **Dispatch and receive:** Mark dispatched, the buyer's import into inventory, and
   the "set your prices" banner.
6. **Traders as suppliers:** the trader edition (no workshop), the price-sharing
   switch, and traders inviting their own buyers. This reuses the stage 2 to 4
   screens.

## 11. Error and empty states

- **A removed buyer:** "This supplier's catalogue is no longer shared with you."
- **A buyer who's been shown nothing:** "Nothing to show yet."
  - The supplier's buyer row shows "Sees 0 designs" with a **Choose designs** button.
- **Offline:**
  - The catalogue is cached and a banner shows.
  - Send request waits for the network and is never silently lost.
  - The basket survives restarts.
  - A dispatched import runs the next time the trader's app is online.
- **An expired invite:** "This invitation has expired. Ask your supplier to send a
  new one."
- **A design in the basket that has since been hidden:** it's flagged in the basket
  and can't be sent.

## 12. Testing

- **Unit tests:**
  - the `shopCatalogue` field allow-list, including price only when sharing is on
  - visibility (all, chosen, nobody, archived)
  - request to order conversion
  - the dispatch import: create, reuse on reorder, never double on retry
  - the idempotent data move
- **Rule tests:** section 8.
- **Emulator only** (never the owner's phone) for instrumented tests. Walk-throughs:
  - two buyers who see different designs
  - invite, request, accept, dispatch, import
  - a trader sets prices, shares them, and invites their own buyer, who sees only the
    trader's picks
  - a removed buyer
  - an offline basket
- **Phone installs** only after a backup, and the data move only after the owner
  approves.

## 13. Later (recorded, not designed)

- Prices for your own buyers (price groups were the recommended shape).
- Returns tracking for traders: returns from their buyers, and stock coming back.
- Several shipments for one order.
- Notifications for new requests, decisions and dispatches.
- Payments and balances between companies.
