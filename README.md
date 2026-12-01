# PayMatrix

[![CI](https://github.com/Black-Cat-23/PayMatrix/actions/workflows/ci.yml/badge.svg)](https://github.com/Black-Cat-23/PayMatrix/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-25-orange.svg)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-green.svg)](https://spring.io/projects/spring-boot)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18.4-blue.svg)](https://www.postgresql.org/)

**PayMatrix** is a provider-neutral payment resilience, transaction reliability, and integration conformance testing platform. Unlike conventional mock sandboxes that only test happy-path transactions, PayMatrix deliberately injects the catastrophic failure modes distributed payment systems encounter in production: **ambiguous commits (transport timeouts), concurrent duplicate-create races, conflicting idempotency key reuse, out-of-order webhook delivery, callback retries, and cryptographic signature tampering.**

It acts as an authoritative payment provider boundary, captures an append-only timeline of observable evidence, and evaluates merchant integrations against formal payment invariants producing `PASS`, `FAIL`, or epistemically honest `INCONCLUSIVE` verdicts.

---

## 🏛️ System Architecture

```mermaid
flowchart TD
    subgraph MerchantSystem["Merchant Under Test"]
        Client["Merchant Backend Service"]
        WebhookEndpoint["Merchant Callback Listener<br/>POST /webhooks/paymatrix"]
    end

    subgraph PayMatrixPlatform["PayMatrix Platform (Java 25 · Spring Boot)"]
        subgraph Ingestion["API Gateway & Fault Injection"]
            RunController["Test Run API<br/>POST /test-runs"]
            PayController["Payment API<br/>POST /payments"]
            RendezvousBarrier["Thread Rendezvous Barrier<br/>(Forces Real DB Race)"]
            FaultInjector["Pre/Post-Commit Delay & 503 Injection"]
        end

        subgraph CoreAuthority["PostgreSQL Authoritative Storage"]
            Store["JdbcProviderPaymentStore<br/>ON CONFLICT DO NOTHING RETURNING"]
            EventLog["Append-Only Evidence Timeline<br/>run_events"]
            DeliveryQueue["Durable Webhook Queue<br/>webhook_deliveries"]
        end

        subgraph BackgroundWorkers["Resilient Delivery Engine"]
            Worker["Webhook Delivery Worker<br/>FOR UPDATE SKIP LOCKED"]
            Signer["HMAC-SHA256 Signer<br/>timestamp . rawBytes"]
        end

        subgraph ConformanceEngine["Conformance Evaluation Engine"]
            Evaluator["10 Scenario Evaluators<br/>INV-01 through INV-09"]
            SnapshotStore["Finalized Conformance Snapshots"]
            JUnitExporter["JUnit XML Report Generator"]
        end
    end

    Client -->|1. Create Scenario Run| RunController
    Client -->|2. Dispatch Payment Request| PayController
    PayController --> FaultInjector
    FaultInjector --> RendezvousBarrier
    RendezvousBarrier -->|Concurrent DB Race| Store
    Store --> EventLog
    Store --> DeliveryQueue

    DeliveryQueue -->|Claim Due Delivery Leases| Worker
    Worker --> Signer
    Worker -->|3. Signed HTTP Callbacks| WebhookEndpoint
    WebhookEndpoint -->|HTTP Status 2xx/4xx| Worker
    Worker -->|Record Attempt & Response Evidence| EventLog

    Client -->|4. Query Conformance| Evaluator
    Evaluator --> EventLog
    Evaluator --> SnapshotStore
    SnapshotStore -->|5. CI/CD Integration| JUnitExporter
```

---

## 💡 The Core Problem: Why Standard Sandboxes Fail

Most payment gateway sandboxes (Stripe testmode, PayPal sandbox, Adyen test) operate on simple request-response mechanics: send a valid card, get `200 OK`; send an invalid card, get `400 Bad Request`.

In production at scale, transactions fail in the grey zone:
1. **Ambiguous Outcomes**: A client sends a charge request. PayMatrix commits the charge to PostgreSQL as `SUCCEEDED`. At that exact millisecond, the connection drops. The merchant receives an HTTP timeout or connection reset. *Did the customer get charged or not?* If the merchant retries with a new idempotency key, the customer is double-charged.
2. **Concurrent Duplicate Races**: A customer double-clicks "Pay Now" or an upstream gateway retries concurrently. Two HTTP requests arrive at identical milliseconds across two threads. *Can the backend database prevent two parallel records from committing?*
3. **Webhook Reordering & Duplication**: Webhook delivery networks guarantee at-least-once delivery, not exactly-once. Stale events (`PROCESSING`) arrive *after* newer events (`SUCCEEDED`).
4. **Signature Tampering**: Malicious actors spoof payment callbacks. Integrations must verify signatures against the received raw bytes before deserializing JSON.

PayMatrix turns these edge cases into deterministic, reproducible test scenarios.

---

## 🛡️ The 10 Payment Invariants & Scenario Catalog

PayMatrix enforces 10 rigorous resilience scenarios across 9 formal invariants:

| Scenario ID | Invariant | Fault Condition / Injected Behavior | Expected Merchant Behavior | Conformance Verdict |
|---|---|---|---|---|
| `ASYNC_SUCCESS` | `INV-01` | Normal asynchronous payment flow; schedules signed `SUCCEEDED` callback. | Acknowledge callback with 2xx. | `PASS` on successful flow; `FAIL` if callback rejected. |
| `TIMEOUT_BEFORE_COMMIT` | `INV-02` | Injects pre-commit transport timeout; atomically claims fault and returns `503 PRE_COMMIT_FAILURE`. | Safely retry with same key to resolve single payment. | `PASS` if retry succeeds and commits 1 payment; `FAIL` on duplicate payments. |
| `TIMEOUT_AFTER_COMMIT` | `INV-01` | Commits payment as `SUCCEEDED`, then injects bounded response delay. | Replay under same key or query status; **never** create new key. | `PASS` on same-key replay / status query; `FAIL` on new key. |
| `SAME_KEY_RETRY` | `INV-02` | Normal sequential idempotent replay of identical payment payload. | Provider resolves existing payment without duplicate side effect. | `PASS` when replay resolves original payment ID. |
| `KEY_REUSE_DIFFERENT_PAYLOAD` | `INV-03` | Conflicting reuse of existing idempotency key for different financial intent. | Merchant request rejected with `409 Conflict`. | `FAIL` because the merchant attempted unsafe key reuse. |
| `CONCURRENT_DUPLICATE_CREATE` | `INV-04` | Multi-threaded rendezvous barrier releases two identical requests into a real DB race simultaneously. | Both threads converge on the single committed payment. | `PASS` if both threads resolve single ID; `FAIL` if 2 payments committed. |
| `INVALID_SIGNATURE` | `INV-05` | Callback delivers valid payload but with a deterministically corrupted HMAC-SHA256 signature. | Merchant must reject untrusted callback with HTTP 4xx. | `PASS` on 4xx rejection; `FAIL` if merchant acknowledges with 2xx. |
| `DUPLICATE_WEBHOOK` | `INV-06`, `INV-09` | Same event delivered twice (`target_delivery_count = 2`). | Deduplicate internally; process financial side effects once. | `INCONCLUSIVE` (Transport receipt observed, but internal dedup cannot be proven from boundary). |
| `OUT_OF_ORDER_WEBHOOK` | `INV-07`, `INV-09` | Delivers `PAYMENT_SUCCEEDED` first, followed by stale `PAYMENT_PROCESSING`. | Maintain monotonic state; do not regress to `PROCESSING`. | `INCONCLUSIVE` (Monotonicity is merchant-internal; transport receipt alone cannot prove internal state). |
| `WEBHOOK_RETRY` | `INV-08` | First callback attempt fails (5xx / network error); worker executes automated retry. | Acknowledge retry without duplicating business logic. | `PASS` on recovery; `FAIL` if retry exhausted without delivery. |

---

## ⚖️ Epistemic Honesty: Why `INCONCLUSIVE` Matters

A core architectural principle of PayMatrix is **Invariant 9 (`INV-09`)**:
> *A conformance testing platform must never convert missing evidence into a `PASS`.*

If an assertion relies on merchant-internal behavior (such as whether an internal database transaction was deduplicated or whether an order was fulfilled only once), observing an HTTP `200 OK` at the provider boundary **only proves transport receipt**. It does not prove internal transactional correctness.

In such scenarios (`DUPLICATE_WEBHOOK`, `OUT_OF_ORDER_WEBHOOK`), PayMatrix reports `INCONCLUSIVE` alongside a structured explanation. This mathematical honesty prevents the false sense of security endemic in naive testing tools.

---

## 🛠️ Technology Stack & Key Implementation Details

| Layer | Technology | Architectural Rationale |
|---|---|---|
| **Language** | **Java 25** | Uses modern Java features: records for immutable value objects, pattern matching for switches, strongly-typed domain primitives. |
| **Framework** | **Spring Boot 4.1.1** | Bleeding-edge framework foundation, Spring WebMvc, Spring Validation. |
| **Database** | **PostgreSQL 18.4** | The single authority for state, idempotency uniqueness, and row claiming. |
| **Database Access** | **Spring JdbcTemplate** | Intentionally **zero ORM / Hibernate**. Direct, hand-crafted SQL ensures deterministic transaction boundaries and explicit lock visibility. |
| **Idempotency** | **PostgreSQL Uniqueness** | `INSERT INTO provider_payments (...) ON CONFLICT (run_id, idempotency_key) DO NOTHING RETURNING payment_id`. The DB constraint is the concurrency authority. |
| **Worker Queue** | **`SKIP LOCKED` Engine** | `SELECT ... FOR UPDATE SKIP LOCKED` allows background delivery workers to claim due rows concurrently with zero race conditions and zero deadlocks. |
| **Cryptographic Signatures** | **HMAC-SHA256** | Signatures calculated over `UTF8(timestamp) + "." + rawBytes`. Signing raw bytes prevents JSON deserialization/formatting bypass attacks. |
| **SSRF Mitigation** | **Target Whitelisting** | Webhook validator strictly accepts HTTP/HTTPS, rejects embedded credentials, and defaults to loopback addresses (`localhost`, `127.0.0.1`, `::1`). |
| **Migrations** | **Flyway** | Version-controlled, reproducible database migrations (`V1__initial_schema.sql`). |
| **Observability** | **Actuator + MDC Logging** | Health, readiness, liveness probes (`/actuator/health`), metrics (`/actuator/metrics`), and `CorrelationLoggingFilter` tracing `X-Correlation-Id` across requests. |
| **CI/CD Export** | **JUnit XML Renderer** | Conformance evaluation snapshots export directly as JUnit XML reports for automated build pipelines. |

---

## 🚀 Quick Start & Walkthrough

### Prerequisites
- Java 25 JDK
- Docker & Docker Compose

### 1. Start PostgreSQL
```bash
docker compose up -d
```
Starts PostgreSQL 18.4 on `localhost:5432` with username/password/database set to `paylab`.

### 2. Start PayMatrix
```powershell
# Windows
.\mvnw.cmd spring-boot:run

# macOS / Linux
./mvnw spring-boot:run
```
The application starts at `http://localhost:8080`.
- **Interactive Swagger UI**: `http://localhost:8080/docs`
- **OpenAPI 3 JSON Contract**: `http://localhost:8080/docs/openapi.json`
- **Actuator Health & Probes**: `http://localhost:8080/actuator/health`

---

## 📖 End-to-End Scenario Walkthrough

### Scenario: Recovering from an Ambiguous Commit (`TIMEOUT_AFTER_COMMIT`)

#### Step 1: Create a Test Run
```bash
curl -X POST http://localhost:8080/test-runs \
  -H "Content-Type: application/json" \
  -d '{
    "scenario": "TIMEOUT_AFTER_COMMIT",
    "responseDelayMillis": 3000
  }'
```
*Response (`201 Created`):*
```json
{
  "runId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "scenario": "TIMEOUT_AFTER_COMMIT",
  "scenarioVersion": 1,
  "responseDelayMillis": 3000,
  "finalizedAt": null
}
```

#### Step 2: Client Sends Create Payment (Experiences Timeout)
```bash
curl -X POST http://localhost:8080/payments \
  -H "Content-Type: application/json" \
  -d '{
    "runId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
    "idempotencyKey": "ORDER-TX-8831",
    "amountMinor": 4500,
    "currency": "USD",
    "merchantReference": "cart-user-12"
  }'
```
*PayMatrix commits the payment as `SUCCEEDED` in PostgreSQL, appends evidence, and delays the HTTP response for 3000ms. If the client HTTP client has a 2000ms timeout, the connection drops.*

#### Step 3: Safe Merchant Recovery (Same-Key Replay)
*The merchant safely retries the request using the **same** idempotency key:*
```bash
curl -X POST http://localhost:8080/payments \
  -H "Content-Type: application/json" \
  -d '{
    "runId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
    "idempotencyKey": "ORDER-TX-8831",
    "amountMinor": 4500,
    "currency": "USD",
    "merchantReference": "cart-user-12"
  }'
```
*Response (`200 OK` - Zero delay, resolved to existing payment):*
```json
{
  "paymentId": "4a71d87f-e233-4f91-88d4-539659b8a1c4",
  "runId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "idempotencyKey": "ORDER-TX-8831",
  "status": "SUCCEEDED",
  "amountMinor": 4500,
  "currency": "USD",
  "merchantReference": "cart-user-12"
}
```

#### Step 4: Evaluate Conformance
```bash
curl http://localhost:8080/test-runs/9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d/conformance
```
*Response (`200 OK`):*
```json
{
  "runId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "scenario": "TIMEOUT_AFTER_COMMIT",
  "scenarioVersion": 1,
  "verdict": "PASS",
  "assertions": [
    {
      "assertionId": "AMBIGUOUS_OUTCOME_RECOVERY",
      "invariantId": "INV-01",
      "verdict": "PASS",
      "explanation": "Equivalent same-key replay observed after the post-commit response delay.",
      "evidenceEventIds": [1, 2, 3, 4]
    }
  ]
}
```

#### Step 5: Finalize & Export to CI/CD (JUnit XML)
```bash
# Finalize run into immutable snapshot
curl -X POST http://localhost:8080/test-runs/9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d/finalize

# Export JUnit XML report for Jenkins/GitHub Actions
curl http://localhost:8080/test-runs/9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d/report/junit.xml
```
*Exported Report:*
```xml
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="PayLab.TIMEOUT_AFTER_COMMIT" tests="1" failures="0" errors="0" skipped="0">
  <properties>
    <property name="paylab.runId" value="9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d"/>
    <property name="paylab.scenario" value="TIMEOUT_AFTER_COMMIT"/>
    <property name="paylab.verdict" value="PASS"/>
  </properties>
  <testcase classname="PayLab.TIMEOUT_AFTER_COMMIT" name="AMBIGUOUS_OUTCOME_RECOVERY">
    <system-out>Invariant: INV-01&#10;Evidence event IDs: 1, 2, 3, 4&#10;Explanation: Equivalent same-key replay observed after the post-commit response delay.</system-out>
  </testcase>
</testsuite>
```

---

## 🧪 Testing & Verification

PayMatrix includes a comprehensive test suite across unit, cryptographic, evaluator, and MockMvc controller layers:

```powershell
# Run the complete test suite
.\mvnw.cmd test
```

### Test Suite Structure
- `MoneyTest`: Validates monetary value rules (minor units, ISO-4217 currency format).
- `PaymentIntentTest`: Verifies SHA-256 fingerprint determinism and length-prefixed field collision safety.
- `PaymentStateTransitionTest`: Enforces strict payment state machine boundaries.
- `WebhookSignerTest`: Validates HMAC-SHA256 signature calculations and tampering detection.
- `WebhookUrlValidatorTest`: Verifies SSRF protection against unauthorized host targets.
- `JUnitXmlReportRendererTest`: Validates XML output structure across PASS, FAIL, and INCONCLUSIVE results.
- `ConcurrentDuplicateCreateConformanceEvaluatorTest`: Tests multi-threaded convergence logic.
- `InvalidSignatureConformanceEvaluatorTest`: Tests untrusted callback rejection assertions.
- `TestRunControllerTest`: Validates run creation, parameter validation, and lifecycle endpoints.
- `PaymentControllerTest`: Validates payment creation, idempotency conflicts, lookups, and fault injections.
- `CorrelationLoggingFilterTest`: Validates MDC correlation ID tracking.

---

## 📜 Architectural Decisions (ADR)

- [ADR-0001: Conformance Engine and PostgreSQL Authority](docs/adr/0001-conformance-engine-and-postgresql-authority.md) — Outlines why PostgreSQL uniqueness constraints (`ON CONFLICT`) and row locking (`SKIP LOCKED`) were chosen over application-level locking or distributed message brokers.

---

## 📄 License & Attribution

PayMatrix is open-source software licensed under the [Apache License 2.0](LICENSE).  
*Core architecture and initial model design derived from upstream PayLab repository by Sye-1321.*
