# Protected Marketplace: Build Plan

Written 2026-12-27. Nothing in this plan has been built yet.

## 1. The idea

A marketplace for used phones and laptops in Sri Lanka. The buyer pays through the platform, and the seller is paid only after the buyer has received the item and had time to check it. Buyer and seller talk in the app, and that chat is the evidence if they disagree.

**Problem it solves:** buyers are asked for advance payments and never receive the item. Sellers ship and never get paid.

**It is a success when** a stranger can open the live site, buy an item with a sandbox card, chat with the seller and see the money released, and when each attack in section 9 fails.

> **Sandbox money only.** Payment service providers in Sri Lanka need a Central Bank licence. I found no clear rule on whether holding buyers' money like this falls under it. Get an answer from the Central Bank or a lawyer before taking one real rupee.

## 2. Choices made for you

Change any of these before the phase that uses it.

| Topic | Default | Why | Needed by |
|---|---|---|---|
| Accounts | One account can both buy and sell | Most people do both | Phase 1 |
| Commission | 5% of the sale price | It must be higher than PayHere's fee, or every sale loses money. Check your PayHere rate. | Phase 2 |
| Time to pay | 30 minutes, then the item is listed again | Stops buyers blocking items | Phase 2 |
| Time to ship | 3 days, then automatic refund | Protects the buyer | Phase 2 |
| Time to inspect | 3 days after delivery, then automatic release | Protects the seller | Phase 2 |
| Currency | LKR only | Keeps the ledger simple | Phase 2 |
| AWS setup | Low-cost demo | See section 8 | Phase 4 |

**Left out of version 1:** real money, real identity documents, courier integration, bidding, mobile app, other currencies.

## 3. What we reuse

| Existing code | New job |
|---|---|
| Row locking in [OrderService](../backend/src/main/java/com/devops/store/order/OrderService.java) | Only one buyer can reserve an item |
| [CheckoutIdempotency](../backend/src/main/java/com/devops/store/order/CheckoutIdempotency.java) | A double click creates one deal |
| Status rules in [OrderStatus](../backend/src/main/java/com/devops/store/order/OrderStatus.java) | Pattern for the deal states |
| [AdminAuditService](../backend/src/main/java/com/devops/store/admin/AdminAuditService.java) | Records moderator and payout decisions |
| Search and paging in [CatalogService](../backend/src/main/java/com/devops/store/catalog/CatalogService.java) | Listing search |
| Correlation IDs, metrics, pipeline gates | Unchanged |

New packages sit beside the current ones: `listing`, `seller`, `deal`, `ledger`, `payment`, `chat`, `dispute`, `payout`. The old `cart`, `order` and `catalog` code stays until the end of Phase 2 and is then removed, so the app works at every step.

## 4. How a deal works

```mermaid
stateDiagram-v2
    [*] --> RESERVED: buyer clicks Buy
    RESERVED --> EXPIRED: not paid in 30 min
    RESERVED --> FUNDED: payment confirmed
    FUNDED --> SHIPPED: seller adds tracking
    FUNDED --> REFUND_PENDING: not shipped in 3 days, or cancelled
    SHIPPED --> DELIVERED: buyer confirms
    SHIPPED --> DISPUTED: buyer reports a problem, seller says it arrived, or 14 days pass
    DELIVERED --> COMPLETED: buyer accepts, or 3 days pass
    DELIVERED --> DISPUTED: buyer reports a problem
    DISPUTED --> COMPLETED: moderator sides with seller, or buyer accepts
    DISPUTED --> REFUND_PENDING: moderator sides with buyer
    REFUND_PENDING --> REFUNDED: refund confirmed
    EXPIRED --> [*]
    COMPLETED --> [*]
    REFUNDED --> [*]
```

### Awkward cases to handle from the start

| Case | What happens |
|---|---|
| Payment arrives after the reservation expired | Refund it automatically. The item may already be sold to someone else. |
| Buyer pays twice for one deal | Keep the first payment, refund the second |
| Paid amount or currency is wrong | Do not fund the deal. Send it to manual review. |
| Shipped, but nobody ever confirms delivery | After 14 days it goes to a moderator. Never release money without proof. |
| Buyer disputes at the moment the timer releases the money | Lock the deal row. Whichever commits first wins, and the other gets a 409. |
| Chargeback after the seller was paid | Record the loss and block the seller's next payouts for review |

## 5. The ledger

The ledger is the only source of truth for money. Deal status says what should happen, and the ledger shows what did.

**Rules**
1. Every transaction has at least two entries, and debits equal credits.
2. Entries are never updated or deleted. Mistakes are fixed with a reversing transaction.
3. Each transaction has a unique business key, such as `deal:42:release`, so a retry cannot post twice.
4. The ledger entry and the deal status change commit in the same database transaction.

**Example: LKR 100,000 item, 5% commission, assuming PayHere charges 3,000**

| Event | Debit | Credit |
|---|---|---|
| Payment confirmed | Due from PayHere 100,000 | Held for buyer 100,000 |
| Money released | Held for buyer 100,000 | Owed to seller 95,000 and commission 5,000 |
| PayHere settles | Bank 97,000 and gateway fees 3,000 | Due from PayHere 100,000 |
| Seller paid | Owed to seller 95,000 | Bank 95,000 |
| Refund, instead of release | Held for buyer 100,000 | Due from PayHere 100,000 |
| Chargeback after release | Chargeback loss 100,000 | Due from PayHere 100,000 |

After the first four rows, the platform has 2,000 in the bank: 5,000 commission minus 3,000 in fees.

**Protecting it:** use two database users. Flyway runs as `store_migrator`. The app runs as `store_app`, which can only `SELECT` and `INSERT` on the ledger tables.

## 6. Payments and banking

### Taking a payment with PayHere

```mermaid
sequenceDiagram
    Buyer->>Backend: Pay for deal
    Backend-->>Buyer: Signed form fields
    Buyer->>PayHere: Hosted payment page
    PayHere->>Backend: Callback to notify_url
    Backend->>Backend: Check signature and store event
    Backend->>PayHere: Look up payment by order_id
    PayHere-->>Backend: Status and amount
    Backend->>Backend: Fund deal and post to ledger
```

Facts from PayHere's [Checkout](https://support.payhere.lk/api-&-mobile-sdk/checkout-api), [Refund](https://support.payhere.lk/api-&-mobile-sdk/refund-api) and [Retrieval](https://support.payhere.lk/api-&-mobile-sdk/retrieval-api) docs, and what we do about each:

| Fact | What we do |
|---|---|
| The callback is form data, not JSON, and needs a public address | `POST /api/v1/webhooks/payhere` accepts form data. Local tests send callbacks signed by our own test code. |
| Status codes: 2 paid, 0 pending, -1 cancelled, -2 failed, -3 chargeback | Handle all five |
| The signature uses MD5, which is a weak algorithm | Check it, then also confirm the payment through the Retrieval API before funding |
| The docs do not say whether failed callbacks are retried | A job checks unpaid deals through the Retrieval API every few minutes |
| `order_id` is not unique on PayHere's side | Send a new unique reference for each payment attempt |
| The callback can include the card holder's name and a masked card number | Do not store or log them |
| Live refunds need your domain and IP approved | Only matters if you go live |

**Rules for calling outside services**
- Never call PayHere or a bank inside a database transaction. Save the job to an `outbox` table in the same transaction, then let a worker send it.
- If a refund call times out, look up the payment status before trying again. Otherwise you could refund twice.
- Workers pick jobs with `FOR UPDATE SKIP LOCKED`, so two servers never take the same one.

### Paying the seller

Apps rarely connect to a core banking system directly. They call a bank or payment provider's API, and that provider talks to the core system. The code follows the same shape:

- The app depends on a small `BankTransferPort` interface with `send` and `getStatus`.
- The first version is a fake bank that can succeed, fail, time out and answer late.
- The second version is [Apache Fineract](https://fineract.apache.org/), an open-source core banking system, running locally in Docker.

**Try Fineract briefly before relying on it.** I could not confirm its account transfer endpoint from the pages checked. Its README recommends PostgreSQL and says its images are not production-ready. Keep it off the public internet, because it ships with a default login. If it takes too much effort, the fake bank still shows the same design.

**Reconciliation:** a daily job compares the ledger with PayHere and the bank. Any difference raises an alert and is never corrected automatically.

## 7. Live chat

- **Sending uses normal REST**, so existing login, validation and rate limits apply. **WebSocket only delivers** new messages to the screen. This leaves far less to secure.
- One conversation per listing and buyer. It starts before purchase and carries on into the deal.
- The browser cannot set an `Authorization` header on a WebSocket, so the token goes in the first STOMP `CONNECT` message, never in the URL.
- Check that the user belongs to the conversation on **every** subscribe, not only at connect.
- Messages cannot be edited or deleted. After a reconnect, the client asks REST for everything since its last message ID.
- With more than one server, Redis passes messages between them.
- Show a warning when a message contains a phone number, bank account or outside link. Scams start by moving the chat elsewhere.
- Send a heartbeat every 25 seconds. AWS load balancers [support WebSocket](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-listeners.html) but close idle connections [after 60 seconds by default](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/edit-load-balancer-attributes.html).

## 8. AWS (low-cost demo)

| Part | Choice |
|---|---|
| Infrastructure code | Terraform in the `aws-3tier-infra` repository |
| App | ECS Fargate, one frontend and one backend task |
| Entry point | One load balancer with HTTPS. `/api/*` and `/ws` go to the backend, everything else to the frontend. |
| Database | RDS MySQL 8.4 in private subnets, one zone |
| Network | App tasks in public subnets, accepting traffic only from the load balancer. This avoids paying for a NAT gateway. |
| Secrets | Secrets Manager, injected by ECS |
| Pipeline login | GitLab OIDC, limited to `main`. No AWS keys stored in GitLab. |

A production version would use private subnets, two zones and at least two backend tasks.

**Pipeline:** the existing gates, then push the scanned image to ECR, deploy to staging, run smoke tests, wait for manual approval, then deploy to production. Push the exact image that was scanned and deploy it by digest. Turn on the ECS circuit breaker with rollback.

**Settings that will catch you out**
- Pipeline jobs default to `interruptible: true`. Deploy jobs need `interruptible: false`, or a newer commit can cancel a half-finished deploy.
- The `prod` profile turns user seeding off, so no admin exists. Create the first one with a one-off task.
- The `prod` profile trusts load balancer addresses in `10.20.1.x` and `10.20.2.x` only. Use those subnets or set `TRUSTED_PROXY_REGEX`.
- Set `BACKEND_UPSTREAM=http://127.0.0.1:9` on the frontend task, an address where nothing listens. The load balancer does the routing, and the default name `backend` does not exist in ECS. Do not use port 8080: Nginx listens there itself and would call itself in a loop.
- Set `CACHE_TYPE=none` until chat brings Redis in Phase 5.
- Set the ECS stop timeout to at least 30 seconds, because the app takes up to 20 to shut down cleanly.

Create a budget alert before anything else, and run `terraform destroy` when you are not using it.

## 9. Security

### What to build

| Area | Control | Phase |
|---|---|---|
| Access | Every deal, chat and payout query filters by the logged-in user. Tests try another user's IDs. | Every phase |
| Login | Rate limits, 15-minute access tokens, rotating refresh tokens in an `HttpOnly` cookie | 4, before going public |
| CSRF | The refresh cookie needs CSRF protection. Update [the CSRF audit](SECURITY_AUDIT_CSRF.md), which assumes there are no cookies. | 4 |
| Two-factor login | Required for moderators, admins and sellers receiving payouts | 6 |
| Bank details | Encrypted, last 4 digits shown, password asked again to change, 48-hour payout hold after a change | 6 |
| Large payouts | One admin requests, a different admin approves | 6 |
| Audit log | Money decisions kept beyond today's 90-day clean-up | 6 |
| Browser | Content Security Policy header | 4 |
| Pipeline | OWASP ZAP scan against staging | 7 |

### Attacks to try yourself

Write up each one with a screenshot. This is your best evidence of security skill.

1. Send a fake "payment successful" callback.
2. Replay a real callback ten times at once.
3. Change the price in the browser before paying.
4. Open, or subscribe to, someone else's chat.
5. Confirm delivery on a deal that is not yours.
6. Click Buy from two accounts at the same moment.
7. Dispute at the moment of automatic release.
8. Change bank details with a stolen session, then request a payout.
9. Put a script in a listing title or chat message.
10. Guess passwords quickly from one address.

### What to learn

| Skill | Use it for |
|---|---|
| PortSwigger Web Security Academy (free) | Access control, XSS and race condition labs. Start here. |
| OWASP API Security Top 10 | Checklist for every new endpoint |
| OWASP ASVS | Login and session requirements |
| STRIDE threat modelling | One page per phase: what could go wrong, and what stops it |
| Burp Suite Community and OWASP ZAP | Running the attacks above |
| AWS IAM, CloudTrail and GuardDuty | Limiting access and spotting misuse |

Attack only your own local or staging copy.

## 10. Build order

Each phase ends with something you can show.

### Phase 0: Clean start
- Commit the current bug fixes, then merge this branch to `main`.
- **Done when** the `main` pipeline is green.

### Phase 1: Listings and sellers
- `V5` migration: seller profiles, listings and listing photos.
- Create, edit, search and pause listings. Condition, storage, battery health and IMEI fields.
- Check the IMEI format, block duplicates among active listings, and never show the full number publicly.
- Sellers apply and an admin approves. Use made-up details, not real ID documents.
- **Done when** a second user can find an approved seller's listing, and nobody else can edit it.

### Phase 2: Deals and ledger
- `V6` migration: deals, deal history, ledger accounts, transactions and entries.
- All states and timers from section 4, using a fake payment provider.
- Moderator role and a simple dispute decision screen.
- Remove the old cart, order and product code.
- **Done when** 20 buyers racing for one item produce one deal, every timer is tested with a fake clock, and the ledger balances after every test.

### Phase 3: PayHere sandbox
- `V7` migration: payments, payment events and outbox.
- Checkout, callback, payment lookup, refunds and the unpaid-deal checker.
- **Done when** forged, repeated, late and wrong-amount callbacks all behave as sections 4 and 6 say.

### Phase 4: Go live on AWS
- First the login, CSRF and Content Security Policy work from section 9.
- Then Terraform, the deploy stages and a domain with HTTPS.
- **Done when** a sandbox payment works on the public site, and a deliberately broken release rolls back by itself.

### Phase 5: Live chat
- `V8` migration: conversations and messages. Add Redis on AWS.
- Moderators can read a conversation only while its deal is in dispute, and each view is audited.
- **Done when** chat works across two backend servers, survives a reconnect without losing messages, and rejects outsiders.

### Phase 6: Payouts
- `V9` migration: bank accounts, payouts and reconciliation results.
- Fake bank first, then the Fineract trial. Two-factor login, payout hold and two-person approval.
- **Done when** a bank timeout never pays a seller twice, and a deliberate mismatch shows up in the daily check.

### Phase 7: Prove it
- Run all ten attacks, add the ZAP scan, and fix what you find.
- Rewrite the README around the product: live link, architecture diagram, ledger example, attack write-ups and monthly cost.
- **Done when** someone who has never seen the project understands it from the README alone.

**If time is short, stop after Phase 4.** That is already a live, tested payment system. Chat is the best next addition.

## 11. Needed from you

| Item | By |
|---|---|
| PayHere sandbox account (you create it and keep the secret out of Git) | Phase 3 |
| AWS account, region and monthly budget | Phase 4 |
| Domain name | Phase 4 |
| Final commission and time limits | Phase 2 |
