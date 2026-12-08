package com.inventory;

/** Direct purchases: purchases row + purchase_in movement in one transaction (replaces app/ui/purchases.py). */
class PurchasesPanel extends Page {
    PurchasesPanel() {
        super("Purchases", "Stock received from suppliers. Each purchase adds stock");
        actions(when("export:view", Theme.secondary("Export PDF", () -> Ui.exportPdf(this, table, "purchases", "Purchases"))),
            when("export:view", Theme.secondary("Export CSV", () -> Ui.exportCsv(this, table, "purchases"))),
            when("purchase:write", Theme.primary("+  Record purchase", this::record)));
        tableBody("Purchase history");
    }

    @Override
    public void refresh() {
        load("SELECT pu.id, pu.purchase_date AS date, p.sku, p.name AS product, s.name AS supplier, pu.quantity, pu.unit_price,"
            + " ROUND(pu.quantity*pu.unit_price,2) AS total, po.po_number, pu.reference_number, pu.notes"
            + " FROM purchases pu JOIN products p ON p.id=pu.product_id LEFT JOIN suppliers s ON s.id=pu.supplier_id"
            + " LEFT JOIN purchase_orders po ON po.id=pu.purchase_order_id WHERE pu.owner_id=? ORDER BY pu.purchase_date DESC, pu.id DESC",
            Session.ownerId);
    }

    private void record() {
        Session.require("purchase:write");
        Ui.Form f = new Ui.Form()
            .combo("Product", Ui.items(false, "SELECT id, sku || ' - ' || name FROM products WHERE owner_id=? AND is_active=1 ORDER BY name", Session.ownerId), null)
            .combo("Supplier", Ui.items(true, "SELECT id, name FROM suppliers WHERE owner_id=? ORDER BY name", Session.ownerId), null)
            .text("Quantity", "").text("Unit price", "").text("Date (YYYY-MM-DD)", Ui.today())
            .text("Reference #", "").area("Notes", "");
        if (!f.show(this, "Record purchase")) return;
        Long product = f.id("Product");
        if (product == null) throw new AppException("Product is required");
        Service.recordPurchase(product, f.id("Supplier"), Ui.positiveInt(f.str("Quantity"), "Quantity"),
            Ui.nonNegative(f.str("Unit price"), "Unit price"), f.str("Date (YYYY-MM-DD)"), f.str("Reference #"), f.str("Notes"));
        refresh();
        Anim.toast(this, "Purchase recorded: +" + f.str("Quantity") + " units in stock");
    }
}
