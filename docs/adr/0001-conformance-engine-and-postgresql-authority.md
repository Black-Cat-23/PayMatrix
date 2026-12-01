# 1. Complete Conformance Engine and PostgreSQL Authority

Date: 2026-11-11

## Status

Accepted

## Context

The initial PayLab prototype provided domain models, database stores, durable webhook workers, and three conformance evaluators (`TIMEOUT_AFTER_COMMIT`, `SAME_KEY_RETRY`, `KEY_REUSE_DIFFERENT_PAYLOAD`). Seven scenarios were defined in the catalog but lacked REST API endpoints for payment operations, fault injection, and automated conformance evaluation. Furthermore, database migrations were missing, preventing automated deployment.

## Decision

1. **Flyway Migration Strategy**: Defined `V1__initial_schema.sql` covering all seven core tables (`test_runs`, `provider_payments`, `run_events`, `webhook_events`, `webhook_deliveries`, `webhook_delivery_attempts`, `finalized_conformance_results`, `finalized_conformance_assertions`), including partial unique indexes for one-shot fault claims.
2. **REST API Implementation**: Implemented `PaymentController` with full scenario fault injection (pre-commit timeout, response delay, webhook scheduling, and thread rendezvous for concurrent duplicate creation) mapped under `/payments`.
3. **Comprehensive Conformance Evaluator Coverage**: Built evaluators for all 10 catalog scenarios:
   - `TIMEOUT_AFTER_COMMIT` (INV-01)
   - `SAME_KEY_RETRY` (INV-02)
   - `KEY_REUSE_DIFFERENT_PAYLOAD` (INV-03)
   - `CONCURRENT_DUPLICATE_CREATE` (INV-04)
   - `TIMEOUT_BEFORE_COMMIT` (INV-02)
   - `INVALID_SIGNATURE` (INV-05)
   - `ASYNC_SUCCESS` (INV-01)
   - `DUPLICATE_WEBHOOK` (INV-06, INV-09)
   - `OUT_OF_ORDER_WEBHOOK` (INV-07, INV-09)
   - `WEBHOOK_RETRY` (INV-08)
4. **Epistemic Honesty (INV-09)**: Invariants requiring merchant-internal observation (e.g. internal deduplication or monotonic state transitions) intentionally yield `INCONCLUSIVE` from transport-layer HTTP acknowledgements, ensuring false confidence is never fabricated.

## Consequences

- All 10 scenarios in PayMatrix are fully executable, evaluable, finalizable, and exportable to JUnit XML.
- Database initialization is 100% reproducible on any clean PostgreSQL instance.
- The project provides full unit and integration test suites validating domain, security, API, and conformance behavior.

