package com.inventory;

import java.util.List;
import java.util.Map;

/** Product catalogue with live stock, thresholds and safe delete (replaces app/ui/products.py). */
class ProductsPanel extends Page {
    ProductsPanel() {
        super("Products", "Catalogue, prices, thresholds and live stock levels");
        actions(Theme.secondary("Barcode labels", this::labels),
            when("product:write", Theme.secondary("Set barcode", this::setBarcode)),
            when("export:view", Theme.secondary("Export PDF", () -> Ui.exportPdf(this, table, "products", "Products"))),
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
        Barcode.ensureAll(Session.ownerId);
        load("SELECT p.id, p.sku, p.name, b.barcode, c.name AS category, s.name AS supplier, p.unit_price,"
            + " COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0) AS stock,"
            + " p.min_threshold, p.lead_time_days, p.safety_stock,"
            + " CASE WHEN p.is_active=0 THEN 'inactive' WHEN COALESCE((SELECT SUM(quantity) FROM stock_movements m"
            + " WHERE m.product_id=p.id),0) <= p.min_threshold THEN 'LOW STOCK' ELSE 'OK' END AS status"
            + " FROM products p LEFT JOIN categories c ON c.id=p.category_id LEFT JOIN suppliers s ON s.id=p.supplier_id"
            + " LEFT JOIN product_barcodes b ON b.product_id=p.id"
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

    /** Label sheet for the selected products (or every product in the table when none is selected). */
    private void labels() {
        java.util.List<Long> ids = new java.util.ArrayList<>();
        int[] rows = table.getSelectedRows();
        if (rows.length <= 1) {
            String[] opts = rows.length == 1 ? new String[] {"Selected product", "All products in the list"} : new String[] {"All products in the list"};
            int choice = javax.swing.JOptionPane.showOptionDialog(this, "Print labels for:", "Barcode labels",
                javax.swing.JOptionPane.DEFAULT_OPTION, javax.swing.JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
            if (choice < 0) return;
            if (rows.length == 1 && choice == 0) ids.add(((Number) table.getValueAt(rows[0], 0)).longValue());
            else for (int i = 0; i < table.getRowCount(); i++) ids.add(((Number) table.getValueAt(i, 0)).longValue());
        } else {
            for (int r : rows) ids.add(((Number) table.getValueAt(r, 0)).longValue());
        }
        String copies = javax.swing.JOptionPane.showInputDialog(this, "Copies of each label:", "1");
        if (copies == null) return;
        Labels.show(this, Labels.forProducts(ids, (int) Ui.positiveInt(copies, "Copies")));
    }

    private void setBarcode() {
        long id = Ui.requireSelected(table, "product");
        String current = Barcode.of(id);
        String code = (String) javax.swing.JOptionPane.showInputDialog(this,
            "Scan or type the barcode for this product (for example the maker's EAN on the box). "
            + "Leave the generated code to keep it.", "Set barcode", javax.swing.JOptionPane.QUESTION_MESSAGE, null, null, current);
        if (code == null || code.trim().equals(current)) return;
        Service.assignBarcode(id, code);
        refresh();
        Anim.toast(this, "Barcode saved: " + code.trim());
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
