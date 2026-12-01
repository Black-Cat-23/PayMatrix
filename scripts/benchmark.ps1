Param(
    [string]$BaseUrl = "http://localhost:8080",
    [int]$Concurrency = 20,
    [int]$Requests = 100
)

Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host " PayMatrix Concurrency & Idempotency Performance Benchmark (PS) " -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host " Target Server     : $BaseUrl"
Write-Host " Concurrent Threads: $Concurrency"
Write-Host " Total Requests    : $Requests"
Write-Host "-----------------------------------------------------------------"

# 1. Create a Test Run
$runBody = @{ scenario = "CONCURRENT_DUPLICATE_CREATE" } | ConvertTo-Json
try {
    $runResp = Invoke-RestMethod -Uri "$BaseUrl/test-runs" -Method Post -ContentType "application/json" -Body $runBody -TimeoutSec 10
    $runId = $runResp.runId
    Write-Host " [OK] Created Test Run: $runId" -ForegroundColor Green
} catch {
    Write-Host " [FAIL] Could not connect to PayMatrix at $BaseUrl: $_" -ForegroundColor Red
    exit 1
}

# 2. Prepare racing payload with identical Idempotency Key
$key = "RACE-KEY-$([guid]::NewGuid().ToString().Substring(0,8))"
$payBody = @{
    runId = $runId
    idempotencyKey = $key
    amountMinor = 2500
    currency = "USD"
    merchantReference = "benchmark-order-ps"
} | ConvertTo-Json

Write-Host " [>] Firing $Requests concurrent requests across $Concurrency workers..." -ForegroundColor Yellow
$sw = [System.Diagnostics.Stopwatch]::StartNew()

$pool = [RunspaceFactory]::CreateRunspacePool(1, $Concurrency)
$pool.Open()

$tasks = New-Object System.Collections.ArrayList

1..$Requests | ForEach-Object {
    $ps = [PowerShell]::Create().AddScript({
        param($url, $body)
        $s = [System.Diagnostics.Stopwatch]::StartNew()
        try {
            $resp = Invoke-RestMethod -Uri "$url/payments" -Method Post -ContentType "application/json" -Body $body -TimeoutSec 10
            $s.Stop()
            return @{ Status = 200; Latency = $s.Elapsed.TotalMilliseconds; PaymentId = $resp.paymentId }
        } catch {
            $s.Stop()
            return @{ Status = 500; Latency = $s.Elapsed.TotalMilliseconds; PaymentId = $null }
        }
    }).AddArgument($BaseUrl).AddArgument($payBody)

    $ps.RunspacePool = $pool
    $asyncResult = $ps.BeginInvoke()
    [void]$tasks.Add(@{ Pipe = $ps; Async = $asyncResult })
}

$latencies = New-Object System.Collections.ArrayList
$paymentIds = New-Object System.Collections.Generic.HashSet[string]
$errors = 0

foreach ($t in $tasks) {
    $res = $t.Pipe.EndInvoke($t.Async)
    $t.Pipe.Dispose()
    if ($res.Status -eq 200 -and $res.PaymentId) {
        [void]$latencies.Add($res.Latency)
        [void]$paymentIds.Add($res.PaymentId)
    } else {
        $errors++
    }
}
$pool.Close()
$pool.Dispose()

$sw.Stop()
$totalSec = $sw.Elapsed.TotalSeconds
$rps = if ($totalSec -gt 0) { $Requests / $totalSec } else { 0 }

# 3. Finalize run and check conformance
try {
    $finalResp = Invoke-RestMethod -Uri "$BaseUrl/test-runs/$runId/finalize" -Method Post -ContentType "application/json" -Body "{}"
    $verdict = $finalResp.verdict
} catch {
    $verdict = "UNKNOWN"
}

Write-Host "-----------------------------------------------------------------"
Write-Host " BENCHMARK RESULTS & METRICS" -ForegroundColor Cyan
Write-Host "-----------------------------------------------------------------"
Write-Host " Completed Requests  : $($latencies.Count) / $Requests"
Write-Host " Error / Abort Count : $errors"
Write-Host " Distinct Payment IDs: $($paymentIds.Count)  (Target: 1 for 0% duplicate rate)"
if ($paymentIds.Count -eq 1) {
    Write-Host " Double-Charge Rate  : 0.00% (Guaranteed Idempotent)" -ForegroundColor Green
} else {
    Write-Host " Double-Charge Rate  : FAIL (>1 committed)" -ForegroundColor Red
}
Write-Host " Conformance Verdict : $verdict" -ForegroundColor Yellow
Write-Host (" Throughput (RPS)    : {0:N1} req/s" -f $rps)

if ($latencies.Count -gt 0) {
    $sorted = $latencies | Sort-Object
    $p50 = $sorted[[int]($sorted.Count * 0.50)]
    $p95 = $sorted[[int]($sorted.Count * 0.95)]
    $p99 = $sorted[[int]($sorted.Count * 0.99)]
    Write-Host (" Latency p50 (Median): {0:N2} ms" -f $p50)
    Write-Host (" Latency p95         : {0:N2} ms" -f $p95)
    Write-Host (" Latency p99         : {0:N2} ms" -f $p99)
}
Write-Host "=================================================================" -ForegroundColor Cyan

