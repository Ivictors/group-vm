# Product, requirements, and acceptance criteria

## Goal and users
Operate an own-store ecommerce business for physical products. The first MVP proves a complete simple purchase journey; sourcing and pricing intelligence follow after commerce is validated. Users: guest buyer, catalog/inventory and order operators, and administrator. A buyer account is not required.

## Commerce MVP
RF01 An admin creates and activates products with a SKU, traceable price, and attributes needed for shipping quotes. The implemented catalog contract is defined in [catalog-v1.yaml](../services/catalog-service/openapi/catalog-v1.yaml).

RF02 Inventory exposes authenticated availability to commerce and atomically reserves all requested items with a configurable 30-minute TTL, idempotency, and concurrency protection. Commerce combines inventory availability with catalog ACTIVE status before showing a public boolean; it never exposes exact stock. Adding or keeping products in the cart does not reserve inventory. The contract is [inventory-v1.yaml](../services/inventory-service/openapi/inventory-v1.yaml).

RF03 Idempotent checkout accepts multiple products and quantities. After explicit confirmation of current items, prices, and shipping, it creates an order with monetary and delivery snapshots in `PENDING_RESERVATION`. Inventory either reserves all items atomically or holds none. Only a complete reservation permits `PENDING_PAYMENT` and payment. An unavailable item is identified and blocks payment; the buyer may remove items and confirm a new attempt, without an implicit retry. An inconclusive network result is reconciled before payment.

RF04 Payment uses a sandbox PSP and hosted checkout; an authenticated webhook confirms or rejects payment. The authorized total includes items and the chosen shipping option. A browser redirect does not confirm payment.

RF05 A confirmed order consumes reservations exactly once; failure or expiration releases them. Partial failures must be identifiable and reconcilable.

RF06 An admin views orders and transitions and records dispatch and a tracking code. A guest views order status without an account using a temporary code sent to the order email address for each access.

RF07 The collector imports data from an authorized or fictional source and normalizes products and prices. This is deferred until after the commerce MVP.

RF08 Intelligence calculates price references, risk, and margin; it does not buy or publish products automatically. This is deferred until after the commerce MVP.

RF09 The gateway exposes only the necessary public endpoints and protects administrative endpoints; each service also enforces authorization. Public guest flows do not require login.

RF10 Angular provides a storefront, product details, cart, guest identification, shipping, checkout, order lookup, and a minimal admin view for catalog, CEP coverage, orders, fulfillment, and after-sales requests. The E2E journey must be demonstrable through the UI and APIs.

RF11 The guest cart is stored on the server and can be resumed in the same browser for seven days without activity; cart activity resets this period. It accepts multiple products and quantities. It does not guarantee prices or availability. After a completed order, purchased items leave the cart; a failed checkout preserves items for correction.

RF12 Before reservation, price or availability changes since an item was added to the cart are shown and require explicit confirmation. Unavailable quantities must be adjusted; changed values are not silently accepted.

RF13 The store configures supported CEP ranges. A guest provides a name, email, phone number, and address. The initial `commerce-service` owns the order snapshot; a separate customer service is deferred.

RF14 The initial `commerce-service` obtains quotes from configured shipping providers through adapters. If the first fails or does not serve the CEP, it may try the second according to the approved shipping contract. The buyer chooses an option after seeing its price and delivery time; confirmation is blocked without a valid quote. A separate shipping service is deferred.

RF15 The initial `commerce-service` uses a notification adapter to deliver the temporary lookup code by email. Requesting or verifying the code must not reveal whether an email address has orders; attempts and sends are rate limited. A separate notification service is deferred.

RF16 From the order, the buyer requests cancellation or a return; an admin reviews the request and records a decision and history. The request does not automatically cancel the order or issue a refund. Eligibility, deadlines, and refund execution must be defined before processing real orders.

## Catalog MVP contract
An administrator creates a product in `DRAFT`, publishes a valid draft as `ACTIVE`, and may archive a draft or active product without deleting it. Archived products cannot be edited or reactivated in the first MVP. Only active products appear in public catalog reads; administrative reads include every state.

SKU and name are trimmed and nonblank. SKU is immutable, unique regardless of case across all states, and remains reserved after archival. Price is positive BRL with exactly two decimal places. Every new product requires positive whole-number grams and positive length, width, and height in centimeters. Existing products with unknown shipping data remain visible to administrators without fabricated values. Existing unarchived products become `DRAFT`; existing archived products remain `ARCHIVED`. Incomplete drafts cannot be activated. Public products always have complete shipping data. There are no variants or categories in this first contract.

Price changes are audited using the validated administrator token subject as actor. Existing products without an audit trail keep their current price without a fabricated historical actor. The [OpenAPI contract](../services/catalog-service/openapi/catalog-v1.yaml) specifies the HTTP shape.

## Outside the MVP
Optional login and reusable buyer profiles, AI, Telegram, multiple payment providers, automatic publication of third-party listings, advanced administration, and multi-region high availability. Minimal transactional email belongs to the MVP; campaigns and additional notifications come later.

## Commerce E2E acceptance
- Cart: multiple items and quantities, resumed in the same browser within seven days of activity and expired after seven days without activity; adding items does not change reservations.
- Updates: price, availability, or shipping changes are shown and reconfirmed before reservation; an unavailable quantity blocks the attempt until corrected.
- Shipping: a CEP outside supported ranges is rejected; failure or lack of service from the first provider triggers the second; the buyer chooses a price and delivery time; checkout cannot be confirmed without a valid quote; an expired quote is refreshed and reconfirmed.
- Success: a multi-item order starts in `PENDING_RESERVATION`; all items are reserved; it moves to `PENDING_PAYMENT`; a valid webhook confirms sandbox payment; the order and inventory are confirmed exactly once.
- Reservation failure: if an item fails, no item is held, payment does not start, the unavailable item is identified, the buyer can return to the product, and a new attempt occurs only after buyer confirmation. Inconclusive responses are reconciled before payment.
- Payment failure: refusal or expiration cancels/expires the order and releases reservations; webhook/event replay does not duplicate charges or inventory deductions.
- Concurrency: simultaneous purchases do not make inventory negative or allow payment without a valid complete reservation.
- Access and fulfillment: a guest looks up an order after receiving and verifying a temporary email code; another guest cannot access those data; an admin records dispatch and tracking.
- After-sales: the buyer requests cancellation or a return from the order; an admin records the review and decision without an automatic refund.
- Frontend: the buyer completes the storefront, cart, shipping, checkout, and order lookup journey in Angular; an authorized operator uses the minimal admin view.

## Deferred intelligence acceptance
An authorized source produces normalized and deduplicated data, a calculated opportunity, and an administrative lookup; an unauthorized source does not run. Intelligence does not automatically change the catalog, prices, inventory, or orders. These checks are outside the first commerce MVP.

## Nonfunctional requirements
Versioned API; decimal monetary values; financial and inventory idempotency; observability and health checks; data isolation; minimization, protection, and retention of personal data; no versioned secrets; limits on code attempts; failure monitoring; backup and recovery before production. An implemented MVP does not authorize real orders: complete operation, availability after inactivity, restoration, security, monitoring, and rollback must be demonstrated within an approved budget. See `docs/DEPLOYMENT_PLAN.md`.

## Open decisions for contracts and operations
The catalog HTTP format is specified by issue #35 and the inventory contract by issue #63. The reservation TTL defaults to 30 minutes and is configurable; the idempotency record survives 24 hours after a final result. Implementation issues will define quote TTL, shipping providers, code limits and validity, personal-data retention, email failures, and cancellation/return/refund policy. These details must not weaken the requirement for a complete reservation before payment or authorize a charge without confirmed shipping.

## Metrics
Completed orders; webhook errors; checkout duration; expired reservations and compensations; inventory inconsistencies; quote availability and discrepancies; code delivery; after-sales requests; collection throughput/errors; accuracy of market references; operating cost per service.
