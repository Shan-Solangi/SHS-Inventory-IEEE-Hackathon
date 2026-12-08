package com.inventory;

import java.util.List;
import java.util.Map;

/** Product catalogue with live stock, thresholds and safe delete (replaces app/ui/products.py). */
class ProductsPanel extends Page {
    ProductsPanel() {
        super("Products", "Catalogue, prices, thresholds and live stock levels");
        actions(when("export:view", Theme.secondary("Export PDF", () -> Ui.exportPdf(this, table, "products", "Products"))),
            when("export:view", Theme.secondary("Export CSV", () -> Ui.exportCsv(this, table, "products"))),
            when("product:write", Theme.danger("Delete", this::delete)),
            when("product:write", Theme.secondary("Activate / Deactivate", this::toggle)),
            when("product:write", Theme.secondary("Edit", () -> edit(Ui.requireSelected(table, "product")))),
            when("product:write", Theme.primary("+  New product", () -> edit(null))));
        tableBody("All products");
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && Session.can("product:write")) {
                    try {
                        edit(Ui.requireSelected(table, "product"));
                    } catch (Exception ex) {
                        Ui.error(ProductsPanel.this, ex);
                    }
                }
            }
        });
    }

    @Override
    public void refresh() {
        load("SELECT p.id, p.sku, p.name, c.name AS category, s.name AS supplier, p.unit_price,"
            + " COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0) AS stock,"
            + " p.min_threshold, p.lead_time_days, p.safety_stock,"
            + " CASE WHEN p.is_active=0 THEN 'inactive' WHEN COALESCE((SELECT SUM(quantity) FROM stock_movements m"
            + " WHERE m.product_id=p.id),0) <= p.min_threshold THEN 'LOW STOCK' ELSE 'OK' END AS status"
            + " FROM products p LEFT JOIN categories c ON c.id=p.category_id LEFT JOIN suppliers s ON s.id=p.supplier_id"
            + " WHERE p.owner_id=? ORDER BY p.name", Session.ownerId);
    }

    private void edit(Long id) {
        Session.require("product:write");
        Map<String, Object> p = id == null ? Map.of() : Db.one("SELECT * FROM products WHERE id=? AND owner_id=?", id, Session.ownerId);
        if (p == null) throw new AppException("Product not found");
        List<Ui.Item> cats = Ui.items(true, "SELECT id, name FROM categories WHERE owner_id=? ORDER BY name", Session.ownerId);
        List<Ui.Item> sups = Ui.items(true, "SELECT id, name FROM suppliers WHERE owner_id=? ORDER BY name", Session.ownerId);
        Ui.Form f = new Ui.Form()
            .text("Name", p.get("name")).text("SKU", p.get("sku"))
            .combo("Category", cats, p.get("category_id")).combo("Supplier", sups, p.get("supplier_id"))
            .text("Unit price", p.get("unit_price")).text("Min threshold", p.getOrDefault("min_threshold", 0))
            .text("Lead time (days)", p.get("lead_time_days")).text("Safety stock", p.getOrDefault("safety_stock", 0));
        if (id == null) f.text("Opening stock", 0);
        if (!f.show(this, id == null ? "New product" : "Edit product")) return;
        String lead = f.str("Lead time (days)");
        Service.saveProduct(id, f.str("Name"), f.str("SKU"), f.id("Category"), f.id("Supplier"),
            Ui.nonNegative(f.str("Unit price"), "Unit price"),
            Ui.nonNegativeInt(f.str("Min threshold"), "Min threshold"),
            lead.isEmpty() ? null : Ui.positiveInt(lead, "Lead time"),
            Ui.nonNegativeInt(f.str("Safety stock"), "Safety stock"),
            id == null ? Ui.nonNegativeInt(f.str("Opening stock"), "Opening stock") : 0);
        refresh();
        Anim.toast(this, (id == null ? "Product created: " : "Product updated: ") + f.str("Name"));
    }

    private void toggle() {
        Service.toggleProduct(Ui.requireSelected(table, "product"));
        refresh();
        Anim.toast(this, "Product status changed", Theme.INFO);
    }

    private void delete() {
        long id = Ui.requireSelected(table, "product");
        if (!Ui.confirm(this, "Delete this product permanently? This cannot be undone.")) return;
        Service.deleteProduct(id);
        refresh();
        Anim.toast(this, "Product deleted", Theme.DANGER);
    }
}
