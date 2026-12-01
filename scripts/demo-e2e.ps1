Param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$Scenario = "TIMEOUT_AFTER_COMMIT"
)

Write-Host "======================================================================" -ForegroundColor Cyan
Write-Host " PayMatrix End-to-End Payment Resilience Demo: $Scenario" -ForegroundColor Cyan
Write-Host "======================================================================" -ForegroundColor Cyan

# 1. Create a Test Run
Write-Host "`n[Step 1] Initializing Test Run for scenario '$Scenario'..." -ForegroundColor Yellow
$createRunBody = @{
    scenario = $Scenario
    responseDelayMillis = 2000
} | ConvertTo-Json

try {
    $run = Invoke-RestMethod -Uri "$BaseUrl/test-runs" -Method Post -ContentType "application/json" -Body $createRunBody
    $runId = $run.runId
    Write-Host " -> Test Run Created: $runId (Scenario: $($run.scenario))" -ForegroundColor Green
} catch {
    Write-Host " -> Error connecting to PayMatrix at $BaseUrl. Is the server running?" -ForegroundColor Red
    Write-Host $_
    exit 1
}

# 2. Dispatch Initial Payment
$idemKey = "ORDER-DEMO-$([guid]::NewGuid().ToString().Substring(0,8))"
Write-Host "`n[Step 2] Sending initial payment request (Idempotency Key: $idemKey)..." -ForegroundColor Yellow
$payBody = @{
    runId = $runId
    idempotencyKey = $idemKey
    amountMinor = 4999
    currency = "USD"
    merchantReference = "demo-cart-ref"
} | ConvertTo-Json

$sw = [System.Diagnostics.Stopwatch]::StartNew()
try {
    $payment = Invoke-RestMethod -Uri "$BaseUrl/payments" -Method Post -ContentType "application/json" -Body $payBody
    $sw.Stop()
    Write-Host " -> Payment Committed in $($sw.ElapsedMilliseconds)ms! ID: $($payment.paymentId), Status: $($payment.status)" -ForegroundColor Green
} catch {
    $sw.Stop()
    Write-Host " -> Payment call encountered timeout / delay as expected by scenario." -ForegroundColor Magenta
}

# 3. Safe Replay under Same Idempotency Key
Write-Host "`n[Step 3] Executing safe same-key replay to resolve original payment..." -ForegroundColor Yellow
$sw.Restart()
$replay = Invoke-RestMethod -Uri "$BaseUrl/payments" -Method Post -ContentType "application/json" -Body $payBody
$sw.Stop()
Write-Host " -> Replay Resolved in $($sw.ElapsedMilliseconds)ms! ID: $($replay.paymentId), Status: $($replay.status)" -ForegroundColor Green

# 4. Check Conformance
Write-Host "`n[Step 4] Evaluating conformance against formal invariants..." -ForegroundColor Yellow
$conformance = Invoke-RestMethod -Uri "$BaseUrl/test-runs/$runId/conformance" -Method Get
Write-Host " -> Conformance Verdict: $($conformance.verdict)" -ForegroundColor $(if ($conformance.verdict -eq "PASS") { "Green" } else { "Yellow" })
foreach ($a in $conformance.assertions) {
    Write-Host "    * Assertion: $($a.assertionId) (Invariant: $($a.invariantId)) -> $($a.verdict)" -ForegroundColor Gray
    Write-Host "      Explanation: $($a.explanation)" -ForegroundColor Gray
}

# 5. Finalize Snapshot and Export JUnit XML
Write-Host "`n[Step 5] Finalizing run snapshot and exporting JUnit XML..." -ForegroundColor Yellow
$finalized = Invoke-RestMethod -Uri "$BaseUrl/test-runs/$runId/finalize" -Method Post -ContentType "application/json" -Body "{}"
$xml = Invoke-RestMethod -Uri "$BaseUrl/test-runs/$runId/report/junit.xml" -Method Get

Write-Host " -> Run Finalized at: $($finalized.finalizedAt)" -ForegroundColor Green
Write-Host " -> JUnit XML Report Preview:" -ForegroundColor Cyan
Write-Host $xml.Substring(0, [Math]::Min(300, $xml.Length)) "..." -ForegroundColor DarkGray

Write-Host "`n======================================================================" -ForegroundColor Cyan
Write-Host " Demo Completed Successfully!" -ForegroundColor Green
Write-Host "======================================================================" -ForegroundColor Cyan

