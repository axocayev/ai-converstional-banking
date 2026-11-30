# Domain events

Publishers use the durable topic exchange `minibank.domain.events`. Version 1 envelopes contain `eventId`, `eventType`, `schemaVersion`, `aggregateId`, `occurredAt`, `correlationId`, and an explicitly selected `payload`. Payloads exclude credentials, customer contact information and account details. Supported types are CardOrdered, CardIssued, TransferCompleted, LoanApproved, LoanDisbursed and DepositOpened.

Card and transfer records are serialized into their transactional outboxes. Loan approval and confirmed disbursement enqueue records in the same local transaction as the state change. Deposit activation already records an outbox row in its local transaction; its publisher adapts the stored record to the common envelope. Publishers require broker confirmation and retain failed rows with bounded exponential backoff. A crash after broker acceptance can produce a duplicate. The financial ledger is authoritative; consumers never invoke posting APIs.

The demo notification consumer runs in card-service and uses the durable `minibank.demo.notifications` queue. Its database inbox has a unique event ID and commits before listener acknowledgment. Restarted consumers ignore committed IDs. Notification logs contain only event type, event ID and correlation ID. Logs are a best-effort projection of the durable inbox, so a process crash can repeat a log line. Three listener attempts precede rejection to `minibank.demo.notifications.dlq` through `minibank.domain.events.dead`. Investigate malformed contracts before replaying dead letters. Preserve the original event ID during replay.

Pending outbox rows remain retryable during broker outages. Monitor unpublished row age and attempt counts; restore broker connectivity before replaying manually. Do not delete an unpublished row to clear an alert. Never replay an event as a financial command.

Verification still required: full application build and migration validation, broker outage and restart integration tests, shared audit coverage and metrics instrumentation. This document does not claim those checks have passed.
