import argparse
import concurrent.futures
import json
import statistics
import time
import urllib.error
import urllib.request
import uuid

def post_json(url, data, headers=None):
    payload = json.dumps(data).encode('utf-8')
    req = urllib.request.Request(url, data=payload, headers={'Content-Type': 'application/json', **(headers or {})})
    start = time.perf_counter()
    with urllib.request.urlopen(req, timeout=10) as resp:
        duration_ms = (time.perf_counter() - start) * 1000
        body = json.loads(resp.read().decode('utf-8'))
        return resp.status, duration_ms, body

def run_benchmark(base_url, concurrency, total_requests):
    print("=" * 65)
    print(f" PayMatrix Concurrency & Idempotency Performance Benchmark")
    print("=" * 65)
    print(f" Target Server    : {base_url}")
    print(f" Concurrent Threads: {concurrency}")
    print(f" Total Requests   : {total_requests}")
    print("-" * 65)

    # 1. Create a CONCURRENT_DUPLICATE_CREATE test run
    run_payload = {"scenario": "CONCURRENT_DUPLICATE_CREATE"}
    try:
        status, _, run_data = post_json(f"{base_url}/test-runs", run_payload)
        run_id = run_data["runId"]
        print(f" [OK] Created Test Run: {run_id}")
    except Exception as e:
        print(f" [FAIL] Could not connect to PayMatrix at {base_url}: {e}")
        return

    # 2. Prepare racing payload with identical Idempotency Key
    idempotency_key = f"RACE-KEY-{uuid.uuid4().hex[:8]}"
    payment_payload = {
        "runId": run_id,
        "idempotencyKey": idempotency_key,
        "amountMinor": 2500,
        "currency": "USD",
        "merchantReference": "benchmark-order-1"
    }

    latencies = []
    payment_ids = set()
    errors = 0

    def dispatch_payment():
        try:
            status, duration, body = post_json(f"{base_url}/payments", payment_payload)
            return status, duration, body.get("paymentId")
        except urllib.error.HTTPError as he:
            return he.code, 0, None
        except Exception as e:
            return 500, 0, None

    print(f" [>] Firing {total_requests} concurrent requests across {concurrency} workers...")
    bench_start = time.perf_counter()

    with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as executor:
        futures = [executor.submit(dispatch_payment) for _ in range(total_requests)]
        for f in concurrent.futures.as_completed(futures):
            status, lat, pid = f.result()
            if status in (200, 201) and pid:
                latencies.append(lat)
                payment_ids.add(pid)
            else:
                errors += 1

    total_time = time.perf_counter() - bench_start
    rps = total_requests / total_time if total_time > 0 else 0

    # 3. Conformance Evaluation Query
    conf_status, _, conf_data = post_json(f"{base_url}/test-runs/{run_id}/finalize", {})
    verdict = conf_data.get("verdict", "UNKNOWN")

    print("-" * 65)
    print(" BENCHMARK RESULTS & METRICS")
    print("-" * 65)
    print(f" Completed Requests  : {len(latencies)} / {total_requests}")
    print(f" Error / Abort Count : {errors}")
    print(f" Distinct Payment IDs: {len(payment_ids)}  (Target: 1 for 0% duplicate rate)")
    print(f" Double-Charge Rate  : {'0.00%' if len(payment_ids) == 1 else 'FAIL (>1 committed)'}")
    print(f" Conformance Verdict : {verdict}")
    print(f" Total Elapsed Time  : {total_time:.2f} s")
    print(f" Throughput (RPS)    : {rps:.1f} req/s")

    if latencies:
        latencies.sort()
        p50 = statistics.median(latencies)
        p95 = latencies[int(len(latencies) * 0.95)]
        p99 = latencies[int(len(latencies) * 0.99)]
        print(f" Latency p50 (Median): {p50:.2f} ms")
        print(f" Latency p95         : {p95:.2f} ms")
        print(f" Latency p99         : {p99:.2f} ms")
        print(f" Min / Max Latency   : {min(latencies):.2f} ms / {max(latencies):.2f} ms")
    print("=" * 65)

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="PayMatrix Performance & Concurrency Benchmark")
    parser.add_argument("--url", default="http://localhost:8080", help="PayMatrix server base URL")
    parser.add_argument("--concurrency", type=int, default=20, help="Number of concurrent worker threads")
    parser.add_argument("--requests", type=int, default=100, help="Total requests to dispatch")
    args = parser.parse_args()

    run_benchmark(args.url, args.concurrency, args.requests)

