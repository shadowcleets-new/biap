# Ordering - design (flow approved)

Replaces sections 5 and 6 of `2026-12-04-buyers-and-companies-design.md`, which were written
before the buyer screens, the bin and company sync existed. Checked against the code on main
(a75287a).

## In plain English

1. A buyer opens your designs, picks sizes and quantities, and sends a **request**.
2. You see it under **Orders**. You change quantities if needed, then **Accept** or **Decline**.
3. Accepting takes the pieces out of your stock and creates a normal order.
4. When the parcel leaves, you tap **Mark dispatched**.
5. The buyer taps **Receive**, and the pieces appear in their own stock.

Stock moves exactly twice: down for you on Accept, up for them on Receive.

## Who holds what

| Data | Where | Written by |
|---|---|---|
| Designs a buyer may see | `companies/main/shopCatalogue/{designId}` (exists today) | your phones |
| Requests | `companies/main/requests/{requestId}` (new) | buyer creates; you decide |
| Your order | existing `orders` + `orderPrices`, **order id = request id** | the Accept step |
| Buyer's received design | `companies/{shop}/designs/{designId}`, **same id as yours** | the Receive step |

The two shared ids mean no new fields on designs or orders, no database migration, and an old
app cannot strip anything. A repeat order finds the same design and adds to it.

## Request states

`SENT -> ACCEPTED -> DISPATCHED -> RECEIVED`, with `DECLINED` or `WITHDRAWN` from `SENT`, and
`CANCELLED` from `ACCEPTED`. Fields: buyer shop, lines (design, size, quantity, plus the name
as a fallback), note, confirmed lines, dispatched lines, who decided and when.

## The three steps that move stock

Each is **one all-or-nothing online transaction**, the pattern `BinRestoreOnline` already uses
to restore a cancelled order. Two phones tapping together: one wins, the other is told. No
half-finished state, and no double counting. Offline, the button says it needs a connection.

- **Accept:** check the request is still `SENT` and the server has the stock; write the order
  and its prices; lower stock and batches; set `ACCEPTED`.
- **Dispatch** (lower quantities allowed): pieces not sent go back to your stock and the order
  is reduced, in the same transaction.
- **Receive:** check it is `DISPATCHED`; create or update the buyer's designs and add stock;
  set `RECEIVED`. Photos are copied first; a photo that fails is retried later.

Cancelling an accepted order sets the request to `CANCELLED`. A dispatched order can no longer
be edited or cancelled; returns are a later feature.

## Permissions

- Buyer shop: Owner and Manager send and withdraw requests, and receive.
- Your side: Owner, Admin and Manager decide and dispatch.
- Rules: a buyer creates a `SENT` request for their own shop only, while their link is active,
  and can only withdraw it or (inside Receive) mark it received.
- Rules cannot check every line of a request, so Accept checks that each design is still shared
  with that buyer and shows you any that is not.

## Alerts

Decided 2026-12-25: a list inside the app, plus an Android notification through FCM. No card with
Google, so the sender is a free Cloudflare Worker (`notify/`), signed in to Google without a
downloadable key (workload identity pool `biap-notify`). It is live. Stage 1 onwards must:

- save each supplier phone's token in `companies/main/pushTokens/{id}` (field `token`), readable
  by linked buyers, and the buyer's in the request's `pushToken`;
- create the `orders` notification channel and ask for the notification permission;
- call the Worker after a request changes state.

## Build order (each tested and released on its own)

0. **Fix what ordering sits on** (found by reading the code, not yet reproduced):
   a new buyer does not get "All my buyers" designs until something else changes; a phone that
   has not finished syncing can delete a new share; a failed photo upload is never retried; a
   cut-off download is cached as good; offline looks like "no supplier"; cancel errors are
   silent; removing a buyer can half-finish.
1. Buyer: basket, send request, "My requests".
2. You: request list, Accept, Decline.
3. Dispatch.
4. Receive into the buyer's stock.
5. ~~Alerts~~ (the sender is done; the app side ships with stages 1 to 3).

## Known limits, not solved here

- Two offline phones selling the last piece can still leave stock at -1. Accept itself cannot.
- Buyers do not see prices (as today). A price switch can be added later.
- The app assumes one supplier (`main`). Traders supplying their own buyers is a later stage.

## Owner's decisions (2026-12-25)

1. Buyers see no prices, as today.
2. Pieces not dispatched go back into the supplier's stock.
3. Alerts: instant, without a card with Google (see Alerts).
4. The buyer-screen rework is set aside. Ordering adds only the screens it needs.
