# marketplace-split-settlement

[Português](#português) | [English](#english)

---

## Português

Sistema full-stack de **divisão de pagamentos (split) e liquidação em lote para marketplace** em **Java 21 + Spring Boot 3.5 + Angular 21 + PostgreSQL 16 + Flyway + Apache Kafka (Transactional Outbox)**, com **ledger em partida dobrada em centavos inteiros**, **estorno parcial proporcional**, **idempotência obrigatória** e **Docker Compose**.

### Arquitetura e Funcionalidades

- **`backend/` (Spring Boot 3.5 + JPA + Flyway + Spring Kafka + Springdoc OpenAPI):**
  - **Divisão exata em centavos inteiros (`SplitCalculator`):** usa `BigInteger` e comissão em *basis points* (`0..5000`), sem `float`/`double`. Invariante contábil garantida: `platformFeeCents + sellerNetCents == grossAmountCents`.
  - **Ledger em partida dobrada (`ledger_entries`):** cada pedido, estorno parcial ou lote de repasse grava lançamentos balanceados (`SUM(DEBIT) == SUM(CREDIT)` por `transactionRef`) entre `BUYER_CLEARING`, `PLATFORM_REVENUE`, `SELLER_PAYABLE:<sellerCode>` e `BANK_SETTLEMENT_OUTBOUND`.
  - **Estorno parcial proporcional concorrente (`POST /api/v1/orders/{orderCode}/refunds`):** adquire `PESSIMISTIC_WRITE` no pedido e no vendedor, impede *over-refund* sob concorrência (validado com 6 threads disputando o saldo restante) e zera o arredondamento no último centavo estornado.
  - **Liquidação e repasse em lote (`POST /api/v1/settlements/batches`):** bloqueia vendedores elegíveis em ordem determinística de `id` (evitando deadlock), gera `settlement_batches` + `settlement_payouts`, lança partida dobrada e grava evento no outbox.
  - **Idempotência obrigatória:** todas as rotas financeiras (`POST /orders`, `/refunds`, `/settlements/batches`) exigem `Idempotency-Key` com hash `SHA-256` (replay `200`, conflito de payload `409`).
  - **Kafka com Transactional Outbox (`OutboxRelayService`):** eventos gravados na mesma transação do banco e entregues ao tópico `marketplace.settlement.events` via `TransactionTemplate` (validado offline com `@EmbeddedKafka` e no Docker Compose com Kafka KRaft 3.8 + `kafka-init`), com recuperação de `DEAD_LETTER` via `POST /api/v1/outbox/requeue-dead-letters`.
  - **Segurança:** filtro *default-deny* por caminho normalizado (`X-API-Key`, >= 16 chars sem `<...>`), Jackson estrito e `ProblemDetail` RFC 7807.
- **`frontend/` (Angular 21 standalone + Signals + Nginx):**
  - Painel operacional com KPIs, gestão de vendedores, captura de pedidos com prévia de split, execução de repasses em lote, visualização do ledger de partida dobrada e fila do outbox Kafka.

### Como rodar os testes (PowerShell 5.1)

**Backend (H2 + EmbeddedKafka, sem Docker):**
```powershell
Set-Location backend
.\mvnw.cmd -B clean verify
```

**Frontend (Vitest + build de produção Angular):**
```powershell
Set-Location frontend
npm ci
npm test
npm run build
```

### Como subir com Docker Compose (PowerShell 5.1)

1. Copie `.env.example` para `.env` e defina `POSTGRES_PASSWORD` e `API_KEY` (>= 16 chars, sem `<...>`).
2. Suba a stack (PostgreSQL 16 + Kafka 3.8 + Backend + Angular/Nginx):
```powershell
docker compose up -d --build
```
- UI + proxy `/api` e `/actuator/health` (vinculado a `127.0.0.1`): `http://127.0.0.1:4295`

### Limitações conhecidas

- A liquidação opera em moeda única `USD` para manter os saldos dos vendedores homogêneos sem taxa de câmbio.
- Um estorno efetuado após o repasse em lote pode deixar o saldo disponível do vendedor negativo (dívida compensada em vendas futuras).
- O repasse bancário (`BANK_SETTLEMENT_OUTBOUND`) é simulado no ledger e publicado no Kafka sem integração com PSP pago.

---

## English

Full-stack **Marketplace Payment Split & Batch Settlement** platform in **Java 21 + Spring Boot 3.5 + Angular 21 + PostgreSQL 16 + Flyway + Apache Kafka (Transactional Outbox)**, featuring an **integer-cents double-entry ledger**, **proportional partial refunds**, **mandatory idempotency**, and **Docker Compose**.

### Architecture & Features

- **`backend/` (Spring Boot 3.5 + JPA + Flyway + Spring Kafka + Springdoc OpenAPI):**
  - **Exact integer-cents split (`SplitCalculator`):** `BigInteger` basis-point commission math (`0..5000`), zero floating-point drift.
  - **Double-entry ledger (`ledger_entries`):** every order capture, partial refund, and settlement batch posts balanced debits and credits (`SUM(DEBIT) == SUM(CREDIT)`).
  - **Concurrent partial refunds:** `PESSIMISTIC_WRITE` locks prevent over-refunds under concurrent requests and reconcile exact remaining cents on final refund.
  - **Batch settlements:** locks eligible sellers in deterministic ID order, zeros payable balances, posts double-entry payouts, and writes outbox events atomically.
  - **Kafka Transactional Outbox:** `OutboxRelayService` publishes persisted events to `marketplace.settlement.events` (verified offline with `@EmbeddedKafka` and live in Compose with Kafka KRaft 3.8).
  - **Security:** default-deny normalized-path `X-API-Key` filter, strict Jackson config, RFC 7807 `ProblemDetail`.
- **`frontend/` (Angular 21 standalone + Signals + Nginx):**
  - Operational dashboard for sellers, split orders, settlement batches, double-entry ledger, and Kafka outbox queue.

### Running Tests

```bash
cd backend && ./mvnw -B clean verify
cd ../frontend && npm ci && npm test && npm run build
```

### Running with Docker Compose

1. Copy `.env.example` to `.env` and set `POSTGRES_PASSWORD` and `API_KEY` (>= 16 chars, no `<...>`).
2. Start the full stack:
```bash
docker compose up -d --build
```
- Web UI + `/api` & `/actuator/health` proxy (loopback): `http://127.0.0.1:4295`

### Known Limitations

- Settlement operates in a single currency (`USD`) to keep seller balances consistent without FX conversion.
- Outbound bank payouts are modeled in the ledger and emitted to Kafka without paid PSP calls.
