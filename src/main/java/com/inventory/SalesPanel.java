package com.inventory;

import java.util.Map;

/** Sales (stock checked inside the transaction) and sales returns (replaces app/ui/sales.py). */
class SalesPanel extends Page {
    SalesPanel() {
        super("Sales & Returns", "Sell stock and process customer returns");
        actions(when("export:view", Theme.secondary("Export PDF", () -> Ui.exportPdf(this, table, "sales", "Sales"))),
            when("export:view", Theme.secondary("Export CSV", () -> Ui.exportCsv(this, table, "sales"))),
            when("sales_return:write", Theme.secondary("Return selected sale", this::saleReturn)),
            when("sale:write", Theme.secondary("Invoice", this::invoice)),
            when("sale:write", Theme.primary("+  Record sale", this::sale)));
        tableBody("Sales history");
    }

    @Override
    public void refresh() {
        load("SELECT sa.id, sa.sale_date AS date, p.sku, p.name AS product, sa.quantity, sa.unit_price,"
            + " ROUND(sa.quantity*sa.unit_price,2) AS total,"
            + " COALESCE((SELECT SUM(r.quantity) FROM sales_returns r WHERE r.sale_id=sa.id),0) AS returned,"
            + " sa.reference_number, sa.notes FROM sales sa JOIN products p ON p.id=sa.product_id"
            + " WHERE sa.owner_id=? ORDER BY sa.sale_date DESC, sa.id DESC", Session.ownerId);
    }

    private void sale() {
        Session.require("sale:write");
        Ui.Form f = new Ui.Form()
            .combo("Product", Ui.items(false, "SELECT p.id, p.sku || ' - ' || p.name || '   (in stock: ' ||"
                + " COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0) || ')'"
                + " FROM products p WHERE p.owner_id=? AND p.is_active=1 ORDER BY p.name", Session.ownerId), null)
            .text("Quantity", "").text("Unit price (blank = list price)", "").text("Date (YYYY-MM-DD)", Ui.today())
            .text("Reference #", "").area("Notes", "");
        if (!f.show(this, "Record sale")) return;
        Long product = f.id("Product");
        if (product == null) throw new AppException("Product is required");
        String price = f.str("Unit price (blank = list price)");
        Service.recordSale(product, Ui.positiveInt(f.str("Quantity"), "Quantity"),
            price.isEmpty() ? null : Ui.nonNegative(price, "Unit price"),
            f.str("Date (YYYY-MM-DD)"), f.str("Reference #"), f.str("Notes"));
        refresh();
        Anim.toast(this, "Sale recorded: -" + f.str("Quantity") + " units");
        Map<String, Object> p = Db.one("SELECT name, min_threshold FROM products WHERE id=?", product);
        long left = Db.num(Db.scalar("SELECT COALESCE(SUM(quantity),0) FROM stock_movements WHERE product_id=?", product));
        if (left <= Db.num(p.get("min_threshold"))) {
            Anim.toast(this, "Low stock: " + p.get("name") + " has " + left + " left", Theme.DANGER);
        }
    }

    private void invoice() {
        long saleId = Ui.requireSelected(table, "sale");
        String customer = javax.swing.JOptionPane.showInputDialog(this, "Customer name (optional):", "");
        if (customer == null) return;
        java.io.File pdf = Invoice.save(Service.invoiceForSale(saleId, customer));
        Anim.toast(this, "Invoice saved: " + pdf.getName());
        Invoice.open(pdf);
    }

    private void saleReturn() {
        long saleId = Ui.requireSelected(table, "sale");
        long remaining = Service.returnableQty(saleId);
        if (remaining <= 0) throw new AppException("This sale has already been fully returned");
        String qtyLabel = "Quantity (max " + remaining + ")";
        Ui.Form f = new Ui.Form().text(qtyLabel, remaining).text("Date (YYYY-MM-DD)", Ui.today()).area("Reason", "");
        if (!f.show(this, "Return for sale #" + saleId)) return;
        Service.returnSale(saleId, Ui.positiveInt(f.str(qtyLabel), "Quantity"), f.str("Date (YYYY-MM-DD)"), f.str("Reason"));
        refresh();
        Anim.toast(this, "Return processed, stock restored", Theme.INFO);
    }
}
