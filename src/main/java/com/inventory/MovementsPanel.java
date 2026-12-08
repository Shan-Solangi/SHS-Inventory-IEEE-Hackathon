package com.inventory;

/** Read-only, append-only stock ledger (stock = sum of movements). */
class MovementsPanel extends Page {
    MovementsPanel() {
        super("Stock Ledger", "Append-only record of every stock change. Stock = sum of movements");
        actions(when("export:view", Theme.secondary("Export PDF", () -> Ui.exportPdf(this, table, "stock_movements", "Stock Movements"))),
            when("export:view", Theme.secondary("Export CSV", () -> Ui.exportCsv(this, table, "stock_movements"))));
        table.putClientProperty("signed", true);
        tableBody("Movements");
    }

    @Override
    public void refresh() {
        load("SELECT m.id, m.movement_date AS date, p.sku, p.name AS product, m.movement_type AS type, m.quantity,"
            + " m.reference_type, m.reference_id, m.notes, m.created_at FROM stock_movements m JOIN products p ON p.id=m.product_id"
            + " WHERE m.owner_id=? ORDER BY m.id DESC", Session.ownerId);
    }
}
