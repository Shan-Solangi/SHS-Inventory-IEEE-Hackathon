package com.inventory;

import java.util.Map;

/** Suppliers (replaces app/ui/suppliers.py). */
class SuppliersPanel extends Page {
    SuppliersPanel() {
        super("Suppliers", "Vendors you buy stock from");
        actions(when("export:view", Theme.secondary("Export PDF", () -> Ui.exportPdf(this, table, "suppliers", "Suppliers"))),
            when("export:view", Theme.secondary("Export CSV", () -> Ui.exportCsv(this, table, "suppliers"))),
            when("supplier:write", Theme.danger("Delete", this::delete)),
            when("supplier:write", Theme.secondary("Edit", () -> edit(Ui.requireSelected(table, "supplier")))),
            when("supplier:write", Theme.primary("+  New supplier", () -> edit(null))));
        tableBody("All suppliers");
    }

    @Override
    public void refresh() {
        load("SELECT s.id, s.name, s.contact_person, s.phone, s.email, s.address,"
            + " (SELECT COUNT(*) FROM products p WHERE p.supplier_id=s.id) AS products"
            + " FROM suppliers s WHERE s.owner_id=? ORDER BY s.name", Session.ownerId);
    }

    private void edit(Long id) {
        Session.require("supplier:write");
        Map<String, Object> r = id == null ? Map.of() : Db.one("SELECT * FROM suppliers WHERE id=? AND owner_id=?", id, Session.ownerId);
        Ui.Form f = new Ui.Form().text("Name", r.get("name")).text("Contact person", r.get("contact_person"))
            .text("Phone", r.get("phone")).text("Email", r.get("email")).area("Address", r.get("address"));
        if (!f.show(this, id == null ? "New supplier" : "Edit supplier")) return;
        Service.saveSupplier(id, f.str("Name"), f.str("Contact person"), f.str("Phone"), f.str("Email"), f.str("Address"));
        refresh();
        Anim.toast(this, "Supplier saved: " + f.str("Name"));
    }

    private void delete() {
        long id = Ui.requireSelected(table, "supplier");
        if (!Ui.confirm(this, "Delete this supplier?")) return;
        Service.deleteSupplier(id);
        refresh();
        Anim.toast(this, "Supplier deleted", Theme.DANGER);
    }
}
