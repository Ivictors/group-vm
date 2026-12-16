CREATE TABLE inventory_stock (
    product_id UUID PRIMARY KEY,
    initial_quantity BIGINT NOT NULL CHECK (initial_quantity >= 0),
    on_hand BIGINT NOT NULL CHECK (on_hand >= 0),
    reserved BIGINT NOT NULL CHECK (reserved >= 0 AND reserved <= on_hand),
    version BIGINT NOT NULL CHECK (version >= 0)
);

CREATE TABLE stock_movements (
    id UUID PRIMARY KEY,
    product_id UUID NOT NULL REFERENCES inventory_stock(product_id),
    type VARCHAR(20) NOT NULL CHECK (type IN ('INITIAL', 'ADJUSTMENT', 'RESERVE', 'RELEASE', 'EXPIRE', 'CONSUME')),
    quantity BIGINT NOT NULL,
    actor TEXT NOT NULL CHECK (length(trim(actor)) > 0),
    reason VARCHAR(500),
    reservation_id UUID,
    occurred_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_movement_quantity CHECK ((type = 'INITIAL' AND quantity >= 0)
        OR (type = 'ADJUSTMENT' AND quantity <> 0 AND reason IS NOT NULL AND length(trim(reason)) > 0)
        OR (type NOT IN ('INITIAL', 'ADJUSTMENT') AND quantity > 0)),
    CONSTRAINT ck_movement_reservation CHECK
        ((type IN ('INITIAL', 'ADJUSTMENT') AND reservation_id IS NULL)
        OR (type NOT IN ('INITIAL', 'ADJUSTMENT') AND reservation_id IS NOT NULL))
);
CREATE INDEX ix_stock_movements_product_time ON stock_movements(product_id, occurred_at DESC, id DESC);

CREATE FUNCTION prevent_stock_movement_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'stock movements are append-only';
END;
$$;
CREATE TRIGGER trg_stock_movement_append_only
    BEFORE UPDATE OR DELETE ON stock_movements
    FOR EACH ROW EXECUTE FUNCTION prevent_stock_movement_mutation();
CREATE TRIGGER trg_stock_movement_no_truncate
    BEFORE TRUNCATE ON stock_movements
    FOR EACH STATEMENT EXECUTE FUNCTION prevent_stock_movement_mutation();

CREATE TABLE adjustment_records (
    idempotency_key UUID NOT NULL,
    actor TEXT NOT NULL CHECK (length(trim(actor)) > 0),
    product_id UUID NOT NULL REFERENCES inventory_stock(product_id),
    delta BIGINT NOT NULL CHECK (delta <> 0),
    reason VARCHAR(500) NOT NULL CHECK (length(trim(reason)) > 0),
    result_initial_quantity BIGINT NOT NULL CHECK (result_initial_quantity >= 0),
    result_on_hand BIGINT NOT NULL CHECK (result_on_hand >= 0),
    result_reserved BIGINT NOT NULL CHECK (result_reserved >= 0 AND result_reserved <= result_on_hand),
    result_version BIGINT NOT NULL CHECK (result_version >= 0),
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (actor, idempotency_key)
);
CREATE INDEX ix_adjustment_records_expiry ON adjustment_records(expires_at);
