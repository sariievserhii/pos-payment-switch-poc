# POS Payment Switch PoC — ISO 8583, reversals, idempotency

A small **card-present payment switch**: POS terminals send sales, the switch forwards them to the
issuer (bank) as **ISO 8583** messages over one persistent TCP connection, and handles the hard
parts of real payments — **unknown outcomes, reversals, duplicates and reconciliation**.

Spring Boot 4 · Java 21 · virtual threads · [jPOS](https://jpos.org) (ISO 8583) · JPA/H2 · JUnit 5 + Awaitility

```
 POS terminal ──REST──► ┌──────────── Payment switch ────────────┐ ──ISO 8583 / TCP──► Issuer (bank)
 (tap card,             │ 1. INSERT PENDING (unique terminal+STAN)│   0200 / 0210        simulator
  STAN 000001)          │ 2. send 0200, wait for 0210 by STAN     │   0400 / 0410        (approves,
                        │ 3. APPROVED / DECLINED                  │                      declines, slow,
                        │    or timeout → REVERSAL_PENDING (91)   │                      out-of-order)
                        │ 4. ReversalJob: 0400 until 0410/00      │
                        └─────────────────────────────────────────┘
```

## Where to start reading

The core is three classes (~400 lines); everything else supports them or is the demo bank.

1. `switching/PaymentSwitchService`: the sale flow (insert PENDING → call the bank → record the result).
2. `switching/IssuerConnection`: one TCP socket, out-of-order responses matched by STAN.
3. `switching/ReversalJob`: what happens when the outcome is unknown.

`simulator/` is test scaffolding: a fake bank in the same JVM, so the whole flow runs with no external systems.

## What it demonstrates

| Concept | Where |
|---|---|
| **ISO 8583** messages: MTI, bitmap, fields 2/3/4/7/11/37/38/39/41/49/90; amounts in minor units, ISO 4217 numeric currency | `iso/IsoSpec`, `switching/IsoMessageFactory` |
| **One socket, many requests**: responses arrive out of order and are matched to waiting callers by **STAN** (field 11) | `switching/IssuerConnection` |
| **Unknown ≠ failed**: on timeout the till declines (91) but the bank may have approved → `REVERSAL_PENDING` | `switching/PaymentSwitchService` |
| **Store-and-forward reversals** (0400) retried until acknowledged; the issuer treats them idempotently | `switching/ReversalJob` |
| **Crash recovery**: a sale left PENDING (switch died after sending 0200) is treated as unknown after `switch.pending-recovery-after` and reversed; a late result never overwrites it | `ReversalJob.recoverAbandonedSales` |
| **Late responses** after the timeout are logged and ignored — the reversal settles them | `IssuerConnection.readLoop` |
| **Idempotency**: unique (terminal id, terminal STAN) in the DB → concurrent duplicates hit the bank once; retries return the stored result; same STAN + different amount → 409 | `Transaction`, `PaymentSwitchService` |
| **No DB transaction during network I/O**: insert PENDING → commit → call bank → update | `PaymentSwitchService` |
| **References saved before the call**: our STAN and RRN are stored in the PENDING row | `Transaction.pending` |
| **PCI DSS basics**: PAN never stored or logged (masked 476173******0010), reversals need no PAN, Luhn validation | `iso/Pans` |
| **Reconciliation**: switch vs bank by RRN — shows the mismatch while a reversal is pending, balanced after | `simulator/ReconciliationService` |

## Test cards (simulated issuer)

All pass the Luhn check.

| PAN | Result |
|---|---|
| `4761739001010010` | approved `00` |
| `4761739001010002` | declined `05` do not honour |
| `4761739001040009` | bank approves, but the answer arrives **after** the switch's 1 s timeout |
| any card, amount > 1000.00 | declined `51` insufficient funds |

## Run it

```bash
./mvnw spring-boot:run          # switch on :8080, bank simulator on :8583 (same JVM)
```

Swagger UI: <http://localhost:8080/swagger-ui.html> (OpenAPI spec at `/v3/api-docs`). The sale request is
pre-filled with an approved test card. Or use curl:

```bash
S=http://localhost:8080/api/v1/terminals/ATH00001/sales
# approved
curl -s -XPOST $S -H 'Content-Type: application/json' -d '{"stan":"000001","pan":"4761739001010010","amount":12.50,"currency":"EUR"}'
# terminal retries the same STAN -> same answer, "duplicate":true, no second charge
curl -s -XPOST $S -H 'Content-Type: application/json' -d '{"stan":"000001","pan":"4761739001010010","amount":12.50,"currency":"EUR"}'
# bank too slow -> REVERSAL_PENDING (91); a few seconds later REVERSED
curl -s -XPOST $S -H 'Content-Type: application/json' -d '{"stan":"000003","pan":"4761739001040009","amount":42.00,"currency":"EUR"}'
# switch vs bank
curl -s localhost:8080/api/v1/reconciliation
curl -s localhost:8080/api/v1/issuer/ledger
curl -s localhost:8080/api/v1/transactions
```

Log of the timeout scenario:

```
Sale terminal=ATH00001 stan=000003 rrn=634510000004: No response for STAN 000004 within PT1S - outcome UNKNOWN, scheduling reversal
Reversal for RRN 634510000004: hold released
Reversed rrn=634510000004 terminal=ATH00001 amount=4200 after 1 attempt(s)
Late response 0210 STAN=000004 RRN=634510000004 RC=00 - caller already timed out, ignored
```

## Tests

```bash
./mvnw test
```

- `IsoMessageFactoryTest` — 0200/0400 survive pack → unpack; RRN format; reversal carries no PAN but field 90.
- `PaymentSwitchIntegrationTest` — over a real TCP socket to the simulator:
  approve · decline 51/05 · timeout → reversal → bank hold released · retry returns stored result ·
  **10 concurrent duplicates → 1 bank authorization** · same STAN different amount → 409 ·
  **40 concurrent sales, out-of-order responses, each matched to the right caller** · validation 400s.

## Deliberately simplified

- Terminals speak REST here; real ones send ISO 8583 (or a vendor protocol) and EMV data (field 55, ARQC).
- One issuer link; production switches keep several links per bank, with failover, sign-on and echo tests (0800).
- The reversal job assumes one instance — with several, claim rows with `SELECT … FOR UPDATE SKIP LOCKED`.
- No HSM / PIN translation, no capture and settlement batches, no clearing file — reconciliation reads the simulator's ledger directly.
- H2 in memory.
- A retry with the same STAN counts as the same sale if masked PAN, amount and currency match; a production switch would use a keyed hash (HMAC) of the full PAN.
- The switch's STAN counter lives in memory, so a restart reuses STANs (and so RRNs) within the hour; production keeps it in a DB sequence.
