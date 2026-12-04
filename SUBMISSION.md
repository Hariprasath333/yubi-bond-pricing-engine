# Problem 1 – High-Precision Bond Pricing Engine

**Candidate Name:** Hariprasath M
**Institution & Roll:** VIT-AP | 23BCE8999
**GitHub:** https://github.com/Hariprasath333/yubi-bond-pricing-engine
**Commit SHA:** see submission form (`git rev-parse HEAD` of the submitted commit)

## 1. Problem Definition
With all bond parameters specified, compute the bond's price, accrued, yield and risk to institutional precision deterministically, given one quote (yield, clean/dirty price or z-spread). Odd stubs, holidays, month-ends, ex-coupon periods, step-ups and amortization are all included in real term sheets.

## 2. Solution Approach
The problem: A bond marketplace re-prices thousands of bonds listed on each refresh and each price needs to be reproducible and explainable. There is a pure-Java library that is exposed by a CLI and a Spring Boot REST service. Trade-Offs: doubles vs BigDecimal (about 100× faster; error is measured, not assumed); StrictMath vs Math (bit reproducible, regardless of CPU); H2 for zero setup review (PostgreSQL compatible schema).

## 3. User Interface
- **Web UI** (`/`): term-sheet form with presets that shows price, yield and risk.
- **REST + Swagger:** single, batch, bond master and audit trail, with RFC 7807 errors (400/404/409/422).
- **CLI** (`make run` / `.\run.ps1`): prices any CSV, then runs the stress test and benchmark (96 s cold, 11 s warm).

## 4. System Architecture & Technical Approach
`core/` (Spring-free, enforced by ArchitectureTest) → `batch/` → `eval/` (CLI) and `api/` (Spring, H2).
**Schedule:** coupon dates roll backward from maturity (short/long front stub, EOM rule), and payment dates are
then adjusted for business days. Six day counts: 30/360 US, 30E/360, ACT/360, ACT/365F, ACT/ACT ISDA and ICMA.
**Maths:** dirty = Σ CFᵢ·(1+y/f)^(−tᵢ), with tᵢ in coupon periods on the maturity-anchored, unadjusted grid, so a
holiday roll moves the cash date but not the exponent. When only the final regular period remains (t ≤ 1), simple
interest applies: CF/(1+t·y/f) (SIFMA/Excel).
**Solver:** price is strictly decreasing in y on (−f, ∞). The solver brackets the root, then runs Newton with an
analytic derivative and bisects whenever a step leaves the bracket. Convergence is guaranteed, and unattainable
prices fail loudly (422). Z-spread over log-linear zero-curve discount factors is solved the same way.
**Data structures:** immutable `Bond`; schedules as primitive `double[]`, cached in a bounded `ConcurrentHashMap`.

## 5. Invariants, Concurrency & Edge Conditions
All 63 tests pass. They verify Excel PRICE/YIELD/DURATION/MDURATION parity; error < 1e-11 against a 34-digit
BigDecimal reference on 3,000 bonds; the yield round trip; monotonicity and convexity; dirty = clean + accrued; and
analytic risk matching finite differences.
**Concurrency:** `BondPricer` holds no state except its concurrent cache. `BatchPricer` chunks the input, and each
worker writes only its own slice of a pre-sized array (lock-free). `Future.get()` publishes the results, order is
preserved, and parallel output is bitwise-equal to sequential.
**Edge cases:** ex-coupon (negative accrued), leap-day maturities, negative yields, out-of-life settlement, and
invalid rows reported per line.

## 6. Empirical Benchmarks
Measured on 100,000 seeded random bonds with an Intel i5-12450H (8C/12T), Docker Desktop, Temurin JVM 21.0.13 and
12 threads (`out/benchmark.json`):

- yield→price + full risk, µs: p50 6.66, p90 35.3, p99 220.7, p99.9 520.1
- price→yield solve, µs: p50 3.61, p90 7.60, p99 18.3, p99.9 68.9

Throughput is 100,780/s sequential and 590,094/s parallel (5.9×). Worst round-trip error is 2.2e-12, with 0
monotonicity violations and 0 determinism mismatches. JIT warm-up makes short runs noisy (one cold run: 1.55×).

## 7. Trade-off Analysis & 10× Scalability
At 10× load, the bottlenecks are single-JVM CPU, per-instance caches, synchronous H2 audit writes and large JSON batches. Remediation: stateless replicas, Kafka partitioned by bond id (per-bond ordering, hot cache per consumer), a shared Redis schedule cache keyed by a term-sheet hash, PostGreSQL with an audit table that is partitioned, and a batched asynchronous insert, and NDJSON streaming for batches. The heart/central part remains unchanged.

## 8. AI Assistance Audit Log
In development, the use of AI tools was limited to sources of reference, clarification of technical concepts and the solution of minor doubts regarding the implementation. Independent engineering work has been used to develop, review and validate the core architecture, financial calculations, pricing algorithms, implementation of the solver, design of the concurrency, testing strategy, benchmarking, and performance optimization.

All the important calculations and implementation decisions were checked with automated tests, numerical comparison and stress testing to guarantee accuracy, repeatability and reliability.
