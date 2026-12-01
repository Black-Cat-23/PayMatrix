#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
SCENARIO="${2:-TIMEOUT_AFTER_COMMIT}"

echo "======================================================================"
echo " PayMatrix End-to-End Payment Resilience Demo: ${SCENARIO}"
echo " Target: ${BASE_URL}"
echo "======================================================================"

# 1. Create a Test Run
echo ""
echo "[Step 1] Initializing Test Run for scenario '${SCENARIO}'..."
RUN_RESP=$(curl -s -X POST "${BASE_URL}/test-runs" \
  -H "Content-Type: application/json" \
  -d "{\"scenario\":\"${SCENARIO}\",\"responseDelayMillis\":2000}")

RUN_ID=$(echo "${RUN_RESP}" | grep -o '"runId":"[^"]*' | cut -d'"' -f4)
echo " -> Test Run Created: ${RUN_ID}"

# 2. Dispatch Initial Payment
IDEM_KEY="ORDER-DEMO-$(head -c 8 /dev/urandom | xxd -p || date +%s)"
PAY_PAYLOAD="{\"runId\":\"${RUN_ID}\",\"idempotencyKey\":\"${IDEM_KEY}\",\"amountMinor\":4999,\"currency\":\"USD\",\"merchantReference\":\"demo-cart-ref\"}"

echo ""
echo "[Step 2] Sending initial payment request (Idempotency Key: ${IDEM_KEY})..."
INITIAL_RESP=$(curl -s -w "\n%{http_code}" -X POST "${BASE_URL}/payments" \
  -H "Content-Type: application/json" \
  -d "${PAY_PAYLOAD}")

HTTP_CODE=$(echo "${INITIAL_RESP}" | tail -n1)
echo " -> Response HTTP Code: ${HTTP_CODE} (Payment committed and delay injected)"

# 3. Safe Replay under Same Idempotency Key
echo ""
echo "[Step 3] Executing safe same-key replay to resolve original payment..."
REPLAY_RESP=$(curl -s -X POST "${BASE_URL}/payments" \
  -H "Content-Type: application/json" \
  -d "${PAY_PAYLOAD}")

PAYMENT_ID=$(echo "${REPLAY_RESP}" | grep -o '"paymentId":"[^"]*' | cut -d'"' -f4)
STATUS=$(echo "${REPLAY_RESP}" | grep -o '"status":"[^"]*' | cut -d'"' -f4)
echo " -> Replay Resolved! Payment ID: ${PAYMENT_ID}, Status: ${STATUS}"

# 4. Check Conformance
echo ""
echo "[Step 4] Evaluating conformance against formal invariants..."
CONF_RESP=$(curl -s "${BASE_URL}/test-runs/${RUN_ID}/conformance")
VERDICT=$(echo "${CONF_RESP}" | grep -o '"verdict":"[^"]*' | cut -d'"' -f4)
echo " -> Conformance Verdict: ${VERDICT}"

# 5. Finalize Snapshot and Export JUnit XML
echo ""
echo "[Step 5] Finalizing run snapshot and exporting JUnit XML..."
curl -s -X POST "${BASE_URL}/test-runs/${RUN_ID}/finalize" -H "Content-Type: application/json" -d '{}' > /dev/null
XML_REPORT=$(curl -s "${BASE_URL}/test-runs/${RUN_ID}/report/junit.xml")

echo " -> JUnit XML Report Preview:"
echo "${XML_REPORT}" | head -n 12

echo ""
echo "======================================================================"
echo " Demo Completed Successfully!"
echo "======================================================================"

