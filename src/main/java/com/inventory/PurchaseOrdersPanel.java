package com.inventory;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JTable;

/** Purchase orders: draft -> ordered -> partially_received -> received, with partial receipts. */
class PurchaseOrdersPanel extends Page {
    private final JTable items = Ui.table();

    PurchaseOrdersPanel() {
        super("Purchase Orders", "Draft  >  Ordered  >  Partially received  >  Received");
        actions(Theme.secondary("AI supplier e-mail", this::draftEmail),
            when("purchase_order:write", Theme.danger("Cancel PO", this::cancel)),
            when("purchase_order:write", Theme.secondary("Add item", this::addItem)),
            when("purchase_order:write", Theme.secondary("Mark ordered", this::markOrdered)),
            when("purchase_order:receive", Theme.secondary("Receive items", this::receive)),
            when("purchase_order:write", Theme.primary("+  New PO", this::create)));
        JPanel body = new JPanel(new GridLayout(2, 1, 0, 16));
        body.setOpaque(false);
        body.add(tableCard(table, "Orders"));
        body.add(tableCard(items, "Items in selected order"));
        add(body, BorderLayout.CENTER);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) loadItems();
        });
    }

    @Override
    public void refresh() {
        Long keep = Ui.selectedId(table);
        load("SELECT po.id, po.po_number, s.name AS supplier, po.status, po.order_date, po.expected_date,"
            + " po.received_date, po.total_amount, po.notes FROM purchase_orders po JOIN suppliers s ON s.id=po.supplier_id"
            + " WHERE po.owner_id=? ORDER BY po.id DESC", Session.ownerId);
        for (int i = 0; i < table.getRowCount(); i++) {
            if (keep != null && ((Number) table.getValueAt(i, 0)).longValue() == keep) table.setRowSelectionInterval(i, i);
        }
        if (table.getSelectedRow() < 0 && table.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
        loadItems();
    }

    private void loadItems() {
        Long po = Ui.selectedId(table);
        items.setModel(Db.model("SELECT i.id, p.sku, p.name AS product, i.quantity_ordered, i.quantity_received,"
            + " i.quantity_ordered-i.quantity_received AS remaining, i.unit_price, ROUND(i.quantity_ordered*i.unit_price,2) AS line_total,"
            + " i.received_date FROM po_items i JOIN products p ON p.id=i.product_id WHERE i.purchase_order_id=? AND i.owner_id=?",
            po == null ? -1 : po, Session.ownerId));
    }

    private void draftEmail() {
        long id = Ui.requireSelected(table, "purchase order");
        String number = String.valueOf(selectedPo().get("po_number"));
        AiFeatures.show(this, "Supplier e-mail for " + number, "Drafted by AI from the order and its items. Review before sending.",
            () -> AiFeatures.supplierEmail(id));
    }

    private Map<String, Object> selectedPo() {
        long id = Ui.requireSelected(table, "purchase order");
        Map<String, Object> po = Db.one("SELECT * FROM purchase_orders WHERE id=? AND owner_id=?", id, Session.ownerId);
        if (po == null) throw new AppException("Purchase order not found");
        return po;
    }

    private void create() {
        Session.require("purchase_order:write");
        List<Ui.Item> sups = Ui.items(false, "SELECT id, name FROM suppliers WHERE owner_id=? ORDER BY name", Session.ownerId);
        if (sups.isEmpty()) throw new AppException("Add a supplier first");
        long next = Db.num(Db.scalar("SELECT COUNT(*) FROM purchase_orders WHERE owner_id=?", Session.ownerId)) + 2001;
        Ui.Form f = new Ui.Form().text("PO number", "PO-" + next).combo("Supplier", sups, null)
            .text("Order date (YYYY-MM-DD)", Ui.today()).text("Expected date (optional)", "").area("Notes", "");
        if (!f.show(this, "New purchase order")) return;
        Service.createPo(f.str("PO number"), f.id("Supplier"), f.str("Order date (YYYY-MM-DD)"),
            f.str("Expected date (optional)"), f.str("Notes"));
        refresh();
        Anim.toast(this, "Purchase order created: " + f.str("PO number"));
    }

    private void addItem() {
        Map<String, Object> po = selectedPo();
        if (!"draft".equals(po.get("status"))) throw new AppException("Items can only be changed while the order is draft");
        Ui.Form f = new Ui.Form()
            .combo("Product", Ui.items(false, "SELECT id, sku || ' - ' || name FROM products WHERE owner_id=? AND is_active=1 ORDER BY name", Session.ownerId), null)
            .text("Quantity", "").text("Unit price", "");
        if (!f.show(this, "Add item to " + po.get("po_number"))) return;
        Long product = f.id("Product");
        if (product == null) throw new AppException("Product is required");
        Service.addPoItem(Db.num(po.get("id")), product, Ui.positiveInt(f.str("Quantity"), "Quantity"),
            Ui.nonNegative(f.str("Unit price"), "Unit price"));
        refresh();
        Anim.toast(this, "Item added to " + po.get("po_number"));
    }

    private void markOrdered() {
        Service.markOrdered(Db.num(selectedPo().get("id")));
        refresh();
        Anim.toast(this, "Order placed with supplier", Theme.INFO);
    }

    private void cancel() {
        Map<String, Object> po = selectedPo();
        if (!Ui.confirm(this, "Cancel " + po.get("po_number") + "?")) return;
        Service.cancelPo(Db.num(po.get("id")));
        refresh();
        Anim.toast(this, po.get("po_number") + " cancelled", Theme.DANGER);
    }

    private void receive() {
        Map<String, Object> po = selectedPo();
        long poId = Db.num(po.get("id"));
        List<Ui.Item> open = Ui.items(false, "SELECT i.id, p.sku || ' - ' || p.name || '   (remaining ' ||"
            + " (i.quantity_ordered-i.quantity_received) || ')' FROM po_items i JOIN products p ON p.id=i.product_id"
            + " WHERE i.purchase_order_id=? AND i.quantity_received < i.quantity_ordered", poId);
        if (open.isEmpty()) throw new AppException("Nothing left to receive on this order");
        Ui.Form f = new Ui.Form().combo("Item", open, Ui.selectedId(items)).text("Quantity received", "")
            .text("Date (YYYY-MM-DD)", Ui.today());
        if (!f.show(this, "Receive " + po.get("po_number"))) return;
        String status = Service.receivePoItem(poId, f.id("Item"), Ui.positiveInt(f.str("Quantity received"), "Quantity"),
            f.str("Date (YYYY-MM-DD)"));
        refresh();
        Anim.toast(this, po.get("po_number") + " is now " + status.replace('_', ' '));
    }
}
