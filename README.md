# Bond Pricing Engine

Yubi Engineering Campus Challenge – Problem 1. Java 21, Spring Boot 3.3.5.

Takes a bond's terms, a settlement date and one quote (yield, clean price, dirty price or z-spread) and
returns price, accrued interest, yield, duration, convexity, DV01 and z-spread.

## Run

Needs Docker only.

```
make run        # Linux / macOS
.\run.ps1       # Windows
```

Prices `sample/bonds.csv`, runs a 100,000-bond stress test and benchmark, and writes `out/results.csv`
and `out/benchmark.json`.

```
make serve      # or .\run.ps1 serve  -> UI at http://localhost:8080, API docs at /swagger-ui.html
make test       # or .\run.ps1 test   -> all tests inside Docker
```

To price your own file:

```
docker run --rm -v "$PWD/data:/data" -v "$PWD/out:/app/out" yubi-bond-engine:1.0.0 evaluate --bonds /data/bonds.csv --curve /data/curve.csv
```

The column format is the header of `sample/bonds.csv`.

## How it works

1. Validate the term sheet and quote.
2. Generate coupon dates backward from maturity, then adjust payment dates for weekends and holidays.
3. Find the current coupon period and compute accrued interest.
4. Discount the remaining cash flows: `dirty = Σ CF / (1 + y/f)^t`.
5. If the quote is a price or spread, solve for the yield (Newton's method with a bisection fallback).
6. Compute duration, convexity and DV01; with a zero curve, also the z-spread.

## Structure

```
src/main/java/com/yubi/bondengine/
  core/    day counts, calendars, schedules, pricer (plain Java, no Spring)
  batch/   parallel batch pricing
  eval/    CSV loader, evaluation run, benchmark
  api/     REST API, H2 database, error handling
tests/java/   unit, invariant, edge-case and API tests
sample/       example bonds, zero curve, holidays
```

## References

- Microsoft Excel documentation for `PRICE`, `YIELD`, `DURATION`, `MDURATION`: worked examples used as test values.
- ISDA 2006 Definitions, Section 4.16: day-count conventions.
- ICMA Primary Market Handbook, Rule 251: ACT/ACT ICMA accrual.
- F. J. Fabozzi, *Bond Markets, Analysis and Strategies*: bond pricing and duration formulas.
