package com.inventory;

/** Immutable audit ledger viewer. */
class AuditPanel extends Page {
    AuditPanel() {
        super("Audit Log", "Who changed what, and when. Entries can't be edited or deleted");
        actions(when("export:view", Theme.secondary("Export PDF", () -> Ui.exportPdf(this, table, "audit_log", "Audit Log"))),
            when("export:view", Theme.secondary("Export CSV", () -> Ui.exportCsv(this, table, "audit_log"))));
        tableBody("Audit entries");
    }

    @Override
    public void refresh() {
        load("SELECT a.id, a.created_at, u.email AS user, a.action, a.entity_type, a.entity_id, a.old_values, a.new_values"
            + " FROM audit_log a LEFT JOIN users u ON u.id=a.user_id WHERE a.owner_id=? ORDER BY a.id DESC", Session.ownerId);
    }
}
