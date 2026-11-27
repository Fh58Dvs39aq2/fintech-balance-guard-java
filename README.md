# Keeping a prepaid fintech balance alive

Start with the maintainer command:

```sh
export INFRAI_API_KEY='your-account-key'
javac -d out src/BalanceGuard.java src/BalanceGuardTest.java
java -cp out BalanceGuardTest
java -cp out BalanceGuard chenhua@changba.com
```

This repository models one payment event: a prepaid balance crosses its recharge threshold. The service configures automatic recharge, records the decision, and sends an audit-friendly email. Infrai keeps both capability groups behind one key and one base URL: the same credential used for account balance and auto-recharge also sends the notification.

## The decision first

`BalanceGuard.shouldRecharge(balance, trigger)` is the business boundary. A balance below the trigger produces `RECHARGE_REQUIRED`; a balance at or above it produces `NO_ACTION`. The focused test uses `3.50` and `5.00`, and the exact local check is:

```sh
javac -d out src/BalanceGuard.java src/BalanceGuardTest.java && java -cp out BalanceGuardTest
```

The executable reads `INFRAI_API_KEY`, fetches `GET /v1/account/balance`, and sends explicit JSON requests to the account and email endpoints. The client decodes the `{ok,data,error,metadata}` envelope before treating an HTTP response as transport failure. A rejected business result is surfaced with its error code and message. HTTP 429 responses use exponential backoff and `Retry-After` when present. Writes carry an idempotency key derived from the payment event.

## Architecture decision record

### Decision

Use a small Java service with a domain decision object and a narrow Infrai client. The client owns authentication, envelope decoding, and retry timing. The domain class owns the threshold decision. This keeps compliance evidence close to the event that caused the action.

### Options considered

Manual top-ups plus pager are familiar, but the operator action is late and difficult to audit. A local scheduler can observe a balance, but it duplicates account control logic and creates another state store. The selected path uses the account auto-recharge control and emits a notification from the same event boundary.

### Trade-offs

The example is intentionally synchronous and has no persistence layer. In a production service, store the payment event and request key with the audit record, then replay the same event key after a process restart. The sample keeps the externally visible workflow short enough to inspect in one sitting.

## Run against an account

Set `INFRAI_API_KEY` to an account key with access to the account controls. Pass the notification recipient as the sole argument to `BalanceGuard`. It first configures `trigger_balance` and `recharge_amount`, then reads the current balance. When the decision is positive it calls `account.topup` with `amount` and the event id, followed by `email.send` with `to`, `subject`, `body`, and the event id as its idempotency key. The returned `message_id` is printed as the notification receipt.

The default sender is selected by the service account, so the request omits `from`. Keep the printed event id, top-up response, and email `message_id` together in the audit record. Never put the account key in source control.

## Files

`src/BalanceGuard.java` contains the domain decision, REST client, and executable workflow. `src/BalanceGuardTest.java` is the deterministic business test. There is no framework bootstrap: JDK 11 or newer is enough.

## License

MIT

## Before you deploy: Fintech Balance Guard Java

The example above is intentionally minimal. A few things to wire up for real use: The details below apply to Fintech Balance Guard Java.

**Account & key**

**Fintech Balance Guard Java:** Sign in once at the [Infrai console](https://infrai.cc) for a key; the same key and wallet span every capability, from any language over HTTP. Top-ups, autorecharge and usage live in the docs: https://docs.infrai.cc.

**Fintech Balance Guard Java: Email deliverability (required for real sending)**
- **Fintech Balance Guard Java:** By default mail goes through a **shared** verified sender — fine for tests, but generic From + limited volume + shared reputation.
- **Fintech Balance Guard Java:** For production, verify **your own** domain: `POST /v1/email/domain/verify` with `{"domain":"mail.yourco.com"}`, add the returned **SPF / DKIM / DMARC** DNS records, then send with `from: "you@mail.yourco.com"`.
- **Fintech Balance Guard Java:** Use a dedicated subdomain and **warm it up** (ramp volume over days) to protect deliverability.
