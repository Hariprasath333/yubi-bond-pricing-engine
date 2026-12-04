# Problem 1 – High-Precision Bond Pricing Engine

**Candidate Name:** Hariprasath M
**Institution & Roll:** VIT-AP | 23BCE8999
**GitHub:** https://github.com/Hariprasath333/yubi-bond-pricing-engine
**Commit SHA:** see submission form (`git rev-parse HEAD` of the submitted commit)

## 1. Problem Definition
Given a bond's terms, a settlement date and one quote (yield, clean/dirty price or z-spread), compute price,
accrued, yield and risk deterministically to institutional precision. Real term sheets include odd stubs,
holidays, month-ends, ex-coupon periods, step-ups and amortization.

## 2. Solution Approach
**Use case:** A bond marketplace reprices thousands of listed bonds on every quote refresh, and each price must
be reproducible and explainable. A pure-Java library sits behind a CLI and a Spring Boot REST service.
**Trade-offs:** doubles over BigDecimal (about 100× faster; error measured, not assumed); StrictMath over Math
(bit-reproducible across CPUs); JdbcTemplate over JPA (explicit SQL); H2 for zero-setup review, with a
PostgreSQL-compatible schema.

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
At 10× load, the bottlenecks are single-JVM CPU, per-instance caches, synchronous H2 audit writes and large JSON
batches. Remediation: stateless replicas; **Kafka partitioned by bond id** (per-bond ordering, hot cache per
consumer); a shared **Redis schedule cache** keyed by a term-sheet hash; **PostgreSQL** with a partitioned audit
table and batched asynchronous inserts; NDJSON streaming for batches. The core needs no change.

## 8. AI Assistance Audit Log
AI drafted code and tests; these defects were caught:
- **(a)** The AI's simple-interest final-period formula assumed y > −f. For a long final stub (t > 1), the
  solver's lower bracket became negative, and 95 of 100,000 random bonds failed to solve. The stress test found
  it, and the fix applies simple interest only when t ≤ 1 (the SIFMA rule).
  Regression test: `EdgeCaseTest.longFinalStubRegression`.
- **(b)** A PRECEDING roll could put a payment on or before settlement while its accrual period was still open.
  The buyer still received the cash, and z-spread could not bracket. Fix: the payment is treated as paid to the
  seller (ex-coupon), and the request is rejected if it is the final redemption.
- **(c)** Two AI-written tests were wrong. One assumed a 30/360 US February-end period prices at par; the other
  read zero-coupon duration from the first flow instead of the redemption. Both were corrected with the engine
  unchanged.
- **Performance:** precomputing curve discount factors once per request halved latency.
