# High-Precision Bond Pricing Engine

Yubi Engineering Campus Challenge, Problem 1. Java 21 and Spring Boot 3.3.5.

Given a bond term sheet, a settlement date and **one** market quote (yield, clean price, dirty price, or
z-spread over a zero curve), the engine returns clean/dirty price, accrued interest, yield to maturity,
Macaulay/modified duration, convexity, DV01, price-yield elasticity, z-spread and effective duration.
It reproduces Excel `PRICE`, `YIELD`, `DURATION` and `MDURATION` to 8+ significant digits, and it agrees
with a 34-digit `BigDecimal` reference to within 1e-11 per 100 face.

## One-command run

Docker is the only requirement. You do not need a local JDK or Maven.

```bash
make run            # Linux / macOS
```
```powershell
.\run.ps1           # Windows
```

This builds the image, prices `sample/bonds.csv`, then runs a stress test and benchmark on 100,000 seeded
random bonds. Results go to `./out/results.csv` and `./out/benchmark.json`. Measured time on a 12-thread
laptop: **96 s from a cold Docker cache** (image pulls, Maven download, compile) and **11 s warm**.

| Command | What it does |
|---|---|
| `make run` / `.\run.ps1` | Evaluate the sample data, plus stress test and benchmark → `out/` |
| `make serve` / `.\run.ps1 serve` | REST API, web UI and Swagger on http://localhost:8080 |
| `make test` / `.\run.ps1 test` | Full `mvn verify` (63 tests) inside Docker (`docker build --target test`) |
| `make local-test` | Same suite with a local JDK 21 and Maven 3.9 |

### Your own (out-of-sample) data

```bash
make run ARGS="--bonds /app/out/my_bonds.csv"          # put my_bonds.csv in ./out first
# or mount any folder:
docker run --rm -v "$PWD/data:/data" -v "$PWD/out:/app/out" yubi-bond-engine:1.0.0 \
    evaluate --bonds /data/bonds.csv --curve /data/curve.csv --holidays /data/holidays.csv
```

Evaluator options: `--bonds F --curve F --holidays F --out DIR --n N` (stress-test size, default 100000)
`--threads T --seed S`.

## CSV input format

**`bonds.csv`** has one bond and one quote per row, with header names as shown (columns can be in any order).
Fields are plain comma-separated values; quoting is not supported. Rows that fail validation are reported in
`results.csv` with status `INVALID` and are never silently dropped.

| Column | Required | Values |
|---|---|---|
| `id` | yes | free text |
| `issue_date`, `maturity_date`, `settlement_date` | yes | ISO `YYYY-MM-DD` |
| `coupon_rate` | yes | decimal: `0.0725` = 7.25% |
| `frequency` | yes | `1`, `2`, `4`, `12` |
| `day_count` | yes | `THIRTY_360_US`, `THIRTY_E_360`, `ACT_360`, `ACT_365F`, `ACT_ACT_ISDA`, `ACT_ACT_ICMA` |
| `quote_type` | yes | `YIELD` (decimal), `CLEAN_PRICE` / `DIRTY_PRICE` (per 100), `Z_SPREAD` (bp over `curve.csv`) |
| `quote_value` | yes | number |
| `payment_convention` | no (`FOLLOWING`) | `UNADJUSTED`, `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING`, `MODIFIED_PRECEDING` |
| `calendar` | no (`WEEKENDS_ONLY`) | `NONE`, `WEEKENDS_ONLY`, `HOLIDAYS` (weekends + `holidays.csv`) |
| `eom` | no (`true`) | end-of-month rule, `true`/`false` |
| `stub` | no (`SHORT_FIRST`) | `SHORT_FIRST`, `LONG_FIRST` (the irregular period is at the front; dates roll back from maturity) |
| `face` | no (`100`) | face value |
| `ex_coupon_days` | no (`0`) | 0–31 |
| `yield_convention` | no (`COMPOUNDED`) | `COMPOUNDED`, `SIMPLE_IN_FINAL_PERIOD` (Excel/SIFMA) |
| `coupon_steps` | no | `date:rate` pairs separated by `|`, e.g. `2027-04-01:0.085` |
| `amortization` | no | `date:amount` pairs separated by `|` in face units, e.g. `2026-07-15:20|2027-01-15:20` |

**`curve.csv`**: `tenor_years,zero_rate` gives continuously-compounded zero rates (decimal) by ACT/365F
tenor. Interpolation is linear in r·t (log-linear discount factors, piecewise-flat forwards), and the
curve is flat beyond the end pillars. **`holidays.csv`**: `date,description`.

## Architecture

```
                     ┌──────────────────────────── Spring Boot (api/) ───────────────────────────┐
 HTTP / web UI ───►  │ PricingController ─► PricingService ─► BondRepository (JdbcTemplate, H2)   │
 Swagger             │   @Valid DTOs        DTO→domain          bond master + price_audit       │
                     │ ApiExceptionHandler: RFC 7807 → 400 / 404 / 409 / 422                      │
                     └───────────────┬─────────────────────────────┬──────────────────────────────┘
                                     │                             │
 CLI `evaluate` ─► eval/ (CsvLoader, Evaluator, SyntheticBonds) ─► batch/BatchPricer (fixed pool,
                                     │                             │  chunked, lock-free, ordered)
                                     ▼                             ▼
                ┌──────────────── core/ (pure Java, no Spring, no I/O) ────────────────┐
                │ instrument  Bond (immutable, validated), Frequency, steps, amortization │
                │ calendar    BusinessCalendar, BusinessDayConvention                     │
                │ daycount    DayCount (6 conventions)                                    │
                │ schedule    ScheduleGenerator → CouponGrid anchored on maturity, stubs  │
                │ pricing     BondPricer → cash flows → MonotoneSolver (Newton+bisection) │
                │             ZeroCurve, z-spread, risk; schedule cache (ConcurrentHashMap)│
                └──────────────────────────────────────────────────────────────────────────┘
```

`ArchitectureTest` fails the build if anything in `core/` imports Spring, Jakarta, `api`, `batch` or `eval`.

## Execution flow (one pricing call)

1. **Validate.** Bean Validation on the DTO (HTTP), then domain validation in `Bond.builder().build()`.
   Bad input returns 400, or an `INVALID` row in the CSV results.
2. **Schedule.** `ScheduleGenerator` rolls coupon dates backward from maturity (stub at the front, EOM
   rule, step-ups, amortization), then adjusts payment dates with the calendar and convention. The result
   is cached per bond.
3. **Locate settlement.** Find the current coupon period, compute accrued interest (negative when
   ex-coupon), and drop flows already paid to the seller.
4. **Cash flows.** For each remaining flow, record the amount, the fractional number of coupon periods `t`
   on the maturity-anchored grid (used for yield discounting), and ACT/365F years to the payment date
   (used for curve discounting).
5. **Solve.** `dirty(y) = Σ CF·(1+y/f)^-t` (or simple interest when only the final regular period is left).
   Quotes other than yield are inverted with a safeguarded Newton solver. A price no yield can reach
   returns 422.
6. **Risk.** Analytic durations, convexity and DV01. If a curve is supplied, also z-spread and effective
   duration. The curve discount factors are computed once per request.

## REST API

Start the API with `make serve`. The web UI is at http://localhost:8080 and Swagger at `/swagger-ui.html`.

```bash
# Price a bond (the Excel PRICE parity example) -> cleanPrice 94.63436162...
curl -s -X POST localhost:8080/api/v1/price -H 'Content-Type: application/json' -d '{
  "bond": {"id":"EXCEL","issueDate":"2007-11-15","maturityDate":"2017-11-15","couponRate":0.0575,
           "frequency":2,"dayCount":"THIRTY_360_US","paymentConvention":"UNADJUSTED","endOfMonth":false,
           "yieldConvention":"SIMPLE_IN_FINAL_PERIOD"},
  "settlementDate": "2008-02-15",
  "quote": {"type": "YIELD", "value": 0.065}}'

# Z-spread quote: add a curve
#   "quote": {"type":"Z_SPREAD","value":85},
#   "curve": {"pillars":[{"tenorYears":1,"zeroRate":0.059},{"tenorYears":5,"zeroRate":0.066}]}

# Batch (up to 100k). A bad item is reported in place; the rest still price.
curl -s -X POST localhost:8080/api/v1/price/batch -H 'Content-Type: application/json' \
     -d '{"requests":[ <PriceRequest>, <PriceRequest> ]}'

# Bond master: register (201, 409 on duplicate id), read (404 if unknown), price (audited), audit trail
curl -s -X POST localhost:8080/api/v1/bonds -H 'Content-Type: application/json' -d '{"id":"GSEC-34", ...}'
curl -s localhost:8080/api/v1/bonds/GSEC-34
curl -s -X POST localhost:8080/api/v1/bonds/GSEC-34/price -H 'Content-Type: application/json' \
     -d '{"settlementDate":"2026-12-07","quote":{"type":"CLEAN_PRICE","value":101.5}}'
curl -s localhost:8080/api/v1/bonds/GSEC-34/audit
curl -s "localhost:8080/api/v1/bonds?maturingBefore=2030-01-01"
curl -s localhost:8080/api/v1/conventions
```

Errors are RFC 7807 `application/problem+json` responses: **400** for invalid input or malformed JSON,
**404** for an unknown bond, **409** for a duplicate id, and **422** for a valid request that cannot be
priced (e.g. an unattainable price).

## Tests (63)

| Suite | What it proves |
|---|---|
| `ExcelParityTest` | Excel PRICE/YIELD/DURATION/MDURATION worked examples, Fabozzi textbook value |
| `NumericalParityTest` | double engine vs `BigDecimal` DECIMAL128 on 3,000 bonds: error < 1e-11; bit-identical reruns |
| `PricingInvariantTest` | round trip, monotone and convex in yield, dirty = clean + accrued, analytic risk = finite differences |
| `DayCountTest`, `CalendarTest`, `ScheduleTest` | conventions, ISDA examples, stubs, EOM, leap years |
| `EdgeCaseTest` | ex-coupon, PRECEDING roll, negative yields, unattainable prices, long-final-stub regression |
| `CurvePricingTest`, `BatchPricerTest`, `EvaluatorTest` | z-spread, parallel = sequential, end-to-end CSV run |
| `ApiIntegrationTest` | Spring + H2 + MockMvc: parity over HTTP, 400/404/409/422, batch errors, audit trail |
| `ArchitectureTest` | `core/` stays framework-free |

## Project layout

```
pom.xml                      Spring Boot 3.3.5 parent (pins all versions), enforcer: Java 21, no SNAPSHOTs
Dockerfile                   build → test → runtime (eclipse-temurin:21-jre, non-root user)
Makefile, run.ps1            one-command run/serve/test for Linux/macOS and Windows
sample/                      bonds.csv (17 rows incl. edge cases + 2 invalid), curve.csv, holidays.csv
src/main/java/com/yubi/bondengine/
  BondEngineApplication      `evaluate` → CLI (no Spring), otherwise → REST service
  core/                      pricing library (see Architecture)
  batch/BatchPricer          parallel, order-preserving, per-item error isolation
  eval/                      CsvLoader, Evaluator (run + stress + benchmark), SyntheticBonds (seeded generator)
  api/                       EngineConfig, dto/, service/, persistence/, web/
src/main/resources/          application.yml, schema.sql, static/index.html (web UI)
tests/java/                  JUnit 5 suites (pom: <testSourceDirectory>tests/java</testSourceDirectory>)
out/                         generated: results.csv, benchmark.json (git-ignored)
```
