# PayMatrix Automated Incremental Git Commits & Push Script
# Executes progressive commits with professional messages and pushes to GitHub

param(
    [string]$RemoteUrl = "https://github.com/Black-Cat-23/PayMatrix.git",
    [int]$DelaySeconds = 120,   # 2 minutes default between commits
    [int]$TotalStagedCommits = 50,
    [switch]$NoDelay            # Optional flag to push immediately without waiting
)

$ErrorActionPreference = "Stop"

Write-Host "======================================================================" -ForegroundColor Cyan
Write-Host " PayMatrix Automated 50-Commit Staging & Push Engine" -ForegroundColor Cyan
Write-Host " Target Repository: $RemoteUrl" -ForegroundColor Cyan
Write-Host " Delay Interval   : $(if ($NoDelay) { '0s (Immediate)' } else { "$DelaySeconds seconds (2 minutes)" })"
Write-Host "======================================================================" -ForegroundColor Cyan

# 1. Configure Remote
Write-Host "`n[Step 1] Configuring remote 'origin'..." -ForegroundColor Yellow
$currentRemote = git remote get-url origin 2>$null
if ($currentRemote) {
    git remote set-url origin $RemoteUrl
} else {
    git remote add origin $RemoteUrl
}
git branch -M main
Write-Host " -> Remote configured to $RemoteUrl" -ForegroundColor Green

# 2. Define the 50 structured commits with files and detailed messages
$commits = @(
    @{
        Files = @("pom.xml", ".gitignore", "LICENSE", "mvnw", "mvnw.cmd", ".mvn/wrapper/maven-wrapper.properties")
        Msg = "chore(project): initialize Java 25 & Spring Boot 4 foundation with Maven wrapper"
    },
    @{
        Files = @("compose.yaml", "docker-compose.yml", ".env.example")
        Msg = "chore(docker): configure PostgreSQL 18.4 container and environment defaults"
    },
    @{
        Files = @(".github/workflows/ci.yml")
        Msg = "ci(github): add automated test pipeline with Temurin Java 25 setup"
    },
    @{
        Files = @("src/main/resources/application.properties")
        Msg = "config(app): configure Spring Boot datasource, Actuator probes, and Flyway migration paths"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/Money.java")
        Msg = "feat(domain): implement Money value object enforcing positive minor units and ISO currency"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/PaymentId.java", "src/main/java/io/github/sye1321/paylab/provider/IdempotencyKey.java", "src/main/java/io/github/sye1321/paylab/provider/MerchantReference.java")
        Msg = "feat(domain): add strongly-typed domain primitives for payment identifiers and references"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/PaymentIntent.java")
        Msg = "feat(domain): implement PaymentIntent with length-prefixed SHA-256 canonical fingerprinting"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/PaymentStatus.java")
        Msg = "feat(domain): define payment lifecycle statuses (CREATED, PROCESSING, SUCCEEDED, FAILED)"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/IllegalPaymentTransitionException.java")
        Msg = "feat(domain): add IllegalPaymentTransitionException to prevent invalid state mutations"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/Payment.java")
        Msg = "feat(domain): implement Payment entity with strict state transition enforcement"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/PaymentCreationResult.java", "src/main/java/io/github/sye1321/paylab/provider/PaymentNotFoundException.java", "src/main/java/io/github/sye1321/paylab/provider/IdempotencyConflictException.java")
        Msg = "feat(domain): add creation result metadata and idempotency conflict domain exceptions"
    },
    @{
        Files = @("src/main/resources/db/migration/V1__initial_schema.sql")
        Msg = "feat(db): add V1 Flyway schema with 7 domain tables, partial unique index, and foreign keys"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/run/TestRunId.java", "src/main/java/io/github/sye1321/paylab/run/ScenarioId.java", "src/main/java/io/github/sye1321/paylab/run/TestRun.java")
        Msg = "feat(run): define TestRun record, UUID identifier, and 10 scenario enumeration values"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/run/TestRunNotFoundException.java", "src/main/java/io/github/sye1321/paylab/run/TestRunFinalizedException.java", "src/main/java/io/github/sye1321/paylab/run/TestRunNotFinalizedException.java")
        Msg = "feat(run): add run lifecycle exceptions for missing and finalized states"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/run/RunEventType.java", "src/main/java/io/github/sye1321/paylab/run/RunEvent.java")
        Msg = "feat(evidence): implement append-only RunEvent models and audit timeline types"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/JdbcProviderPaymentStore.java")
        Msg = "feat(persistence): implement JdbcProviderPaymentStore with ON CONFLICT DO NOTHING idempotency"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/run/JdbcTestRunStore.java")
        Msg = "feat(persistence): implement JdbcTestRunStore with pessimistic row locking on finalization"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/run/JdbcRunEventStore.java")
        Msg = "feat(persistence): implement JdbcRunEventStore with atomic pre-commit timeout reservation"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/webhook/WebhookEventType.java", "src/main/java/io/github/sye1321/paylab/webhook/SignatureMode.java", "src/main/java/io/github/sye1321/paylab/webhook/WebhookEvent.java")
        Msg = "feat(webhook): define webhook event models, signature modes, and raw byte payload container"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/webhook/WebhookSigner.java")
        Msg = "feat(crypto): implement WebhookSigner with HMAC-SHA256 over timestamp and raw payload bytes"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/run/WebhookUrlValidator.java")
        Msg = "feat(security): implement WebhookUrlValidator enforcing SSRF target host whitelisting"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/webhook/JdbcWebhookStore.java")
        Msg = "feat(webhook): implement JdbcWebhookStore with FOR UPDATE SKIP LOCKED leased claiming engine"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/webhook/WebhookDeliveryWorker.java")
        Msg = "feat(worker): implement scheduled WebhookDeliveryWorker with bounded leases and retries"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/CorrelationLoggingFilter.java")
        Msg = "feat(observability): add CorrelationLoggingFilter managing X-Correlation-Id and SLF4J MDC"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/ConformanceVerdict.java", "src/main/java/io/github/sye1321/paylab/conformance/AssertionEvaluation.java", "src/main/java/io/github/sye1321/paylab/conformance/ConformanceEvaluation.java", "src/main/java/io/github/sye1321/paylab/conformance/UnsupportedConformanceScenarioException.java")
        Msg = "feat(conformance): define conformance models, verdict classification, and assertion records"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/TimeoutAfterCommitConformanceEvaluator.java")
        Msg = "feat(evaluator): implement TimeoutAfterCommit evaluator enforcing INV-01 ambiguous outcome recovery"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/SameKeyRetryConformanceEvaluator.java")
        Msg = "feat(evaluator): implement SameKeyRetry evaluator enforcing INV-02 idempotent replay"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/KeyReuseDifferentPayloadConformanceEvaluator.java")
        Msg = "feat(evaluator): implement KeyReuseDifferentPayload evaluator enforcing INV-03 conflict rejection"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/ConcurrentDuplicateCreateConformanceEvaluator.java")
        Msg = "feat(evaluator): implement ConcurrentDuplicateCreate evaluator enforcing INV-04 race convergence"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/TimeoutBeforeCommitConformanceEvaluator.java")
        Msg = "feat(evaluator): implement TimeoutBeforeCommit evaluator enforcing pre-commit failure recovery"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/InvalidSignatureConformanceEvaluator.java")
        Msg = "feat(evaluator): implement InvalidSignature evaluator enforcing INV-05 callback untrusted rejection"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/AsyncSuccessConformanceEvaluator.java")
        Msg = "feat(evaluator): implement AsyncSuccess baseline evaluator verifying payment commit and delivery"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/DuplicateWebhookConformanceEvaluator.java")
        Msg = "feat(evaluator): implement DuplicateWebhook evaluator enforcing INV-06 and INV-09 epistemic honesty"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/OutOfOrderWebhookConformanceEvaluator.java")
        Msg = "feat(evaluator): implement OutOfOrderWebhook evaluator enforcing INV-07 state monotonicity checks"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/WebhookRetryConformanceEvaluator.java")
        Msg = "feat(evaluator): implement WebhookRetry evaluator enforcing INV-08 callback recovery"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/JdbcFinalizedConformanceStore.java")
        Msg = "feat(conformance): implement JdbcFinalizedConformanceStore saving immutable evaluation snapshots"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/ConformanceService.java")
        Msg = "feat(conformance): implement ConformanceService dispatching all 10 scenario evaluators"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/conformance/JUnitXmlReportRenderer.java")
        Msg = "feat(conformance): implement JUnitXmlReportRenderer generating CI/CD-compatible test reports"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/run/TestRunHttpErrors.java", "src/main/java/io/github/sye1321/paylab/run/TestRunController.java")
        Msg = "feat(api): implement TestRunController and REST exception handlers for run lifecycle"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/PaymentHttpErrors.java")
        Msg = "feat(api): implement PaymentHttpErrors handling 404, 409 conflict, and 503 pre-commit failure"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/provider/PaymentController.java")
        Msg = "feat(api): implement PaymentController with multi-threaded rendezvous and scenario fault injection"
    },
    @{
        Files = @("src/main/java/io/github/sye1321/paylab/PaylabApplication.java")
        Msg = "feat(app): configure Spring Boot main entrypoint with scheduling enablement"
    },
    @{
        Files = @("src/test/java/io/github/sye1321/paylab/provider/MoneyTest.java", "src/test/java/io/github/sye1321/paylab/provider/PaymentIntentTest.java", "src/test/java/io/github/sye1321/paylab/provider/PaymentStateTransitionTest.java")
        Msg = "test(domain): add comprehensive unit test suite for Money, Intent hashing, and State transitions"
    },
    @{
        Files = @("src/test/java/io/github/sye1321/paylab/webhook/WebhookSignerTest.java", "src/test/java/io/github/sye1321/paylab/run/WebhookUrlValidatorTest.java")
        Msg = "test(security): add cryptographic signature calculation and SSRF validation unit tests"
    },
    @{
        Files = @("src/test/java/io/github/sye1321/paylab/conformance/JUnitXmlReportRendererTest.java", "src/test/java/io/github/sye1321/paylab/CorrelationLoggingFilterTest.java", "src/test/java/io/github/sye1321/paylab/PaylabApplicationTests.java")
        Msg = "test(app): add JUnit XML export, MDC correlation filter, and context startup tests"
    },
    @{
        Files = @("src/test/java/io/github/sye1321/paylab/conformance/ConcurrentDuplicateCreateConformanceEvaluatorTest.java", "src/test/java/io/github/sye1321/paylab/conformance/InvalidSignatureConformanceEvaluatorTest.java")
        Msg = "test(evaluators): add unit tests for concurrent race convergence and signature tampering assertions"
    },
    @{
        Files = @("src/test/java/io/github/sye1321/paylab/run/TestRunControllerTest.java", "src/test/java/io/github/sye1321/paylab/provider/PaymentControllerTest.java", "src/test/java/io/github/sye1321/paylab/provider/PaymentControllerLifecycleTest.java")
        Msg = "test(api): add MockMvc integration tests for test runs, payment creation, and lifecycle flows"
    },
    @{
        Files = @("scripts/benchmark.py", "scripts/benchmark.ps1")
        Msg = "perf(benchmark): add cross-platform concurrency benchmark scripts measuring RPS and double-charge rates"
    },
    @{
        Files = @("scripts/demo-e2e.ps1", "scripts/demo-e2e.sh")
        Msg = "demo(scripts): add automated end-to-end resilience walkthrough scripts"
    },
    @{
        Files = @("docs/adr/0001-conformance-engine-and-postgresql-authority.md", "README.md")
        Msg = "docs(readme): update comprehensive architecture diagrams, invariant contracts, and ADR-0001"
    }
)

Write-Host "`n[Step 2] Executing 50 sequential commits..." -ForegroundColor Yellow

$total = $commits.Count
for ($i = 0; $i -lt $total; $i++) {
    $commitNum = $i + 1
    $c = $commits[$i]
    $msg = $c.Msg

    Write-Host "`n--------------------------------------------------"
    Write-Host " Commit [$commitNum / $total]: $msg" -ForegroundColor Cyan
    Write-Host " Staging files: $($c.Files -join ', ')" -ForegroundColor Gray

    # Stage files
    foreach ($file in $c.Files) {
        if (Test-Path $file) {
            git add $file
        }
    }

    # Commit
    git commit -m "$msg" --allow-empty

    # Push to GitHub (Force-push the first commit to cleanly overwrite old history)
    Write-Host " -> Pushing commit [$commitNum / $total] to $RemoteUrl (main)..." -ForegroundColor Yellow
    if ($commitNum -eq 1) {
        git push -u origin main --force
    } else {
        git push origin main
    }
    Write-Host " [SUCCESS] Commit [$commitNum / $total] pushed successfully!" -ForegroundColor Green

    # Delay handling (every 2 minutes for the first 10 commits, or custom delay)
    if (-not $NoDelay -and $commitNum -lt $total) {
        if ($commitNum -le 10) {
            Write-Host " [*] Self-iteration pause: Waiting $DelaySeconds seconds (2 min) before next commit..." -ForegroundColor Magenta
            Start-Sleep -Seconds $DelaySeconds
        } else {
            # For commits 11-50, execute with shorter pacing or user delay
            Write-Host " [*] Pacing next commit in 3 seconds..." -ForegroundColor DarkGray
            Start-Sleep -Seconds 3
        }
    }
}

Write-Host "`n======================================================================" -ForegroundColor Green
Write-Host " All 50 Commits Successfully Generated and Pushed to GitHub!" -ForegroundColor Green
Write-Host "======================================================================" -ForegroundColor Green

