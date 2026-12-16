CREATE TABLE sellers (
    id BIGSERIAL PRIMARY KEY,
    seller_code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    commission_bps INT NOT NULL,
    available_balance_cents BIGINT NOT NULL DEFAULT 0,
    total_settled_cents BIGINT NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE marketplace_orders (
    id BIGSERIAL PRIMARY KEY,
    order_code VARCHAR(64) NOT NULL UNIQUE,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    buyer_id VARCHAR(64) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    total_gross_cents BIGINT NOT NULL,
    total_platform_fee_cents BIGINT NOT NULL,
    total_seller_net_cents BIGINT NOT NULL,
    total_refunded_cents BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE order_split_items (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES marketplace_orders(id) ON DELETE CASCADE,
    seller_id BIGINT NOT NULL REFERENCES sellers(id),
    seller_code VARCHAR(64) NOT NULL,
    description VARCHAR(240) NOT NULL,
    commission_bps INT NOT NULL,
    gross_amount_cents BIGINT NOT NULL,
    platform_fee_cents BIGINT NOT NULL,
    seller_net_cents BIGINT NOT NULL,
    refunded_gross_cents BIGINT NOT NULL DEFAULT 0,
    refunded_platform_fee_cents BIGINT NOT NULL DEFAULT 0,
    refunded_seller_net_cents BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_split_items_order ON order_split_items(order_id);

CREATE TABLE order_refunds (
    id BIGSERIAL PRIMARY KEY,
    refund_code VARCHAR(64) NOT NULL UNIQUE,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    order_id BIGINT NOT NULL REFERENCES marketplace_orders(id),
    order_item_id BIGINT NOT NULL REFERENCES order_split_items(id),
    seller_code VARCHAR(64) NOT NULL,
    refund_gross_cents BIGINT NOT NULL,
    refund_platform_fee_cents BIGINT NOT NULL,
    refund_seller_net_cents BIGINT NOT NULL,
    reason VARCHAR(300) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE settlement_batches (
    id BIGSERIAL PRIMARY KEY,
    batch_code VARCHAR(64) NOT NULL UNIQUE,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    total_payout_cents BIGINT NOT NULL,
    seller_count INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE settlement_payouts (
    id BIGSERIAL PRIMARY KEY,
    batch_id BIGINT NOT NULL REFERENCES settlement_batches(id) ON DELETE CASCADE,
    seller_id BIGINT NOT NULL REFERENCES sellers(id),
    seller_code VARCHAR(64) NOT NULL,
    payout_amount_cents BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_settlement_payouts_batch ON settlement_payouts(batch_id);

CREATE TABLE ledger_entries (
    id BIGSERIAL PRIMARY KEY,
    transaction_ref VARCHAR(64) NOT NULL,
    account_code VARCHAR(128) NOT NULL,
    entry_type VARCHAR(16) NOT NULL,
    amount_cents BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    description VARCHAR(300) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_ledger_tx ON ledger_entries(transaction_ref);
CREATE INDEX idx_ledger_account ON ledger_entries(account_code, created_at DESC);

CREATE TABLE outbox_events (
    id BIGSERIAL PRIMARY KEY,
    event_id VARCHAR(64) NOT NULL UNIQUE,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload_json TEXT NOT NULL,
    status VARCHAR(32) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    last_error VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_outbox_status ON outbox_events(status, created_at ASC);
