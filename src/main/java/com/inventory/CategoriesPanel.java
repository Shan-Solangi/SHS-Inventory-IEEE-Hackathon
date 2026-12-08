package com.inventory;

import java.util.Map;

/** Product categories. */
class CategoriesPanel extends Page {
    CategoriesPanel() {
        super("Categories", "Group products for reporting");
        actions(when("category:write", Theme.danger("Delete", this::delete)),
            when("category:write", Theme.secondary("Edit", () -> edit(Ui.requireSelected(table, "category")))),
            when("category:write", Theme.primary("+  New category", () -> edit(null))));
        tableBody("All categories");
    }

    @Override
    public void refresh() {
        load("SELECT c.id, c.name, c.description, (SELECT COUNT(*) FROM products p WHERE p.category_id=c.id) AS products,"
            + " c.created_at FROM categories c WHERE c.owner_id=? ORDER BY c.name", Session.ownerId);
    }

    private void edit(Long id) {
        Session.require("category:write");
        Map<String, Object> r = id == null ? Map.of() : Db.one("SELECT * FROM categories WHERE id=? AND owner_id=?", id, Session.ownerId);
        Ui.Form f = new Ui.Form().text("Name", r.get("name")).area("Description", r.get("description"));
        if (!f.show(this, id == null ? "New category" : "Edit category")) return;
        Service.saveCategory(id, f.str("Name"), f.str("Description"));
        refresh();
        Anim.toast(this, "Category saved: " + f.str("Name"));
    }

    private void delete() {
        long id = Ui.requireSelected(table, "category");
        if (!Ui.confirm(this, "Delete this category?")) return;
        Service.deleteCategory(id);
        refresh();
        Anim.toast(this, "Category deleted", Theme.DANGER);
    }
}
