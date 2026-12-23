package com.groupvm.inventory.infra;

import com.groupvm.inventory.application.AdjustmentRecord;
import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.domain.StockMovement;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

@Repository
public class StockRepository {
    private final JdbcTemplate jdbc;

    public StockRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insertStockIfAbsent(Stock stock) {
        return jdbc.update("""
                INSERT INTO inventory_stock (product_id, initial_quantity, on_hand, reserved, version)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (product_id) DO NOTHING
                """, stock.productId(), stock.initialQuantity(), stock.onHand(), stock.reserved(), stock.version()) == 1;
    }

    public Optional<Stock> find(UUID productId) {
        return jdbc.query("SELECT * FROM inventory_stock WHERE product_id = ?", StockRepository::stock, productId)
                .stream().findFirst();
    }

    public Optional<Stock> findForUpdate(UUID productId) {
        return jdbc.query("SELECT * FROM inventory_stock WHERE product_id = ? FOR UPDATE",
                StockRepository::stock, productId).stream().findFirst();
    }

    public void lockAdjustmentKey(UUID key, String actor) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", Object.class,
                actor + ":" + key);
    }

    public void update(Stock stock, long expectedVersion) {
        int rows = jdbc.update("""
                UPDATE inventory_stock SET on_hand = ?, reserved = ?, version = ?
                WHERE product_id = ? AND version = ?
                """, stock.onHand(), stock.reserved(), stock.version(), stock.productId(), expectedVersion);
        if (rows != 1) throw new IllegalStateException("Stock version changed during update");
    }

    public void insertMovement(StockMovement movement) {
        jdbc.update("""
                INSERT INTO stock_movements (id, product_id, type, quantity, actor, reason, reservation_id, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, movement.id(), movement.productId(), movement.type().name(), movement.quantity(),
                movement.actor(), movement.reason(), movement.reservationId(), Timestamp.from(movement.occurredAt()));
    }

    public List<StockMovement> movements(UUID productId, int page, int size) {
        return jdbc.query("""
                SELECT id, product_id, type, quantity, actor, reason, reservation_id, occurred_at
                FROM stock_movements WHERE product_id = ?
                ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?
                """, (rs, row) -> new StockMovement(rs.getObject("id", UUID.class),
                rs.getObject("product_id", UUID.class), StockMovement.Type.valueOf(rs.getString("type")),
                rs.getLong("quantity"), rs.getString("actor"), rs.getString("reason"),
                rs.getObject("reservation_id", UUID.class), rs.getTimestamp("occurred_at").toInstant()),
                productId, size, (long) page * size);
    }

    public long movementCount(UUID productId) {
        return jdbc.queryForObject("SELECT count(*) FROM stock_movements WHERE product_id = ?", Long.class, productId);
    }

    public Optional<AdjustmentRecord> findAdjustment(UUID key, String actor) {
        return jdbc.query("SELECT * FROM adjustment_records WHERE idempotency_key = ? AND actor = ?", (rs, row) ->
                new AdjustmentRecord(key, actor, rs.getObject("product_id", UUID.class), rs.getLong("delta"),
                        rs.getString("reason"), new Stock(rs.getObject("product_id", UUID.class),
                        rs.getLong("result_initial_quantity"), rs.getLong("result_on_hand"),
                        rs.getLong("result_reserved"), rs.getLong("result_version")),
                        rs.getTimestamp("expires_at").toInstant()), key, actor).stream().findFirst();
    }

    public void deleteAdjustment(UUID key, String actor) {
        jdbc.update("DELETE FROM adjustment_records WHERE idempotency_key = ? AND actor = ?", key, actor);
    }

    public void insertAdjustment(AdjustmentRecord record) {
        jdbc.update("""
                INSERT INTO adjustment_records (idempotency_key, actor, product_id, delta, reason,
                    result_initial_quantity, result_on_hand, result_reserved, result_version, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, record.key(), record.actor(), record.productId(), record.delta(), record.reason(),
                record.result().initialQuantity(), record.result().onHand(), record.result().reserved(),
                record.result().version(), Timestamp.from(record.expiresAt()));
    }

    private static Stock stock(ResultSet rs, int row) throws SQLException {
        return new Stock(rs.getObject("product_id", UUID.class), rs.getLong("initial_quantity"),
                rs.getLong("on_hand"), rs.getLong("reserved"), rs.getLong("version"));
    }
}
