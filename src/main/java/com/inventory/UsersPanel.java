package com.inventory;

import java.util.List;
import java.util.Map;

/** Workspace user management, admin only (replaces app/ui/users.py). */
class UsersPanel extends Page {
    private static final List<String> ROLES = List.of("staff", "manager", "admin");

    UsersPanel() {
        super("Users", "People in your workspace and their roles");
        actions(Theme.secondary("Reset password", this::resetPassword),
            Theme.secondary("Activate / Deactivate", this::toggle),
            Theme.secondary("Change role", this::changeRole),
            Theme.primary("+  Add user", this::add));
        tableBody("Team");
    }

    @Override
    public void refresh() {
        load("SELECT id, full_name, email, role, CASE is_active WHEN 1 THEN 'active' ELSE 'inactive' END AS status, created_at"
            + " FROM users WHERE id=? OR workspace_owner_id=? ORDER BY id", Session.ownerId, Session.ownerId);
    }

    private Map<String, Object> selected() {
        long id = Ui.requireSelected(table, "user");
        Map<String, Object> u = Db.one("SELECT * FROM users WHERE id=?", id);
        if (u == null) throw new AppException("User not found");
        return u;
    }

    private void add() {
        Ui.Form f = new Ui.Form().text("Full name", "").text("Email", "").combo("Role", ROLES, "staff").password("Password");
        if (!f.show(this, "Add user")) return;
        Service.addUser(f.str("Full name"), f.str("Email"), (String) f.sel("Role"), f.str("Password"));
        refresh();
        Anim.toast(this, "User added: " + f.str("Email"));
    }

    private void changeRole() {
        Map<String, Object> u = selected();
        Ui.Form f = new Ui.Form().combo("Role", ROLES, u.get("role"));
        if (!f.show(this, "Role for " + u.get("email"))) return;
        Service.changeRole(Db.num(u.get("id")), (String) f.sel("Role"));
        refresh();
        Anim.toast(this, "Role updated", Theme.INFO);
    }

    private void toggle() {
        Service.toggleUser(Db.num(selected().get("id")));
        refresh();
        Anim.toast(this, "User status changed", Theme.INFO);
    }

    private void resetPassword() {
        Map<String, Object> u = selected();
        Ui.Form f = new Ui.Form().password("New password");
        if (!f.show(this, "Reset password for " + u.get("email"))) return;
        Service.resetPassword(Db.num(u.get("id")), f.str("New password"));
        Anim.toast(this, "Password updated");
    }
}
