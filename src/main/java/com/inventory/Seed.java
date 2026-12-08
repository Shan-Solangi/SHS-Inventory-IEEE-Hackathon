package com.inventory;

import java.time.LocalDate;

/** Demo workspace for an empty database (same accounts as scripts/seed.py). */
final class Seed {
    private Seed() {}

    static void ifEmpty() {
        if (Db.num(Db.scalar("SELECT COUNT(*) FROM users")) > 0) return;
        Db.tx(c -> {
            String pw = BCrypt.hash("password123");
            long admin = Db.insert(c, "INSERT INTO users(email,full_name,password_hash,role) VALUES(?,?,?,?)",
                "admin@demo.local", "Ada Admin", pw, "admin");
            Db.insert(c, "INSERT INTO users(workspace_owner_id,email,full_name,password_hash,role) VALUES(?,?,?,?,?)",
                admin, "manager@demo.local", "Mo Manager", pw, "manager");
            Db.insert(c, "INSERT INTO users(workspace_owner_id,email,full_name,password_hash,role) VALUES(?,?,?,?,?)",
                admin, "staff@demo.local", "Sam Staff", pw, "staff");
            Session.userId = admin;
            Session.ownerId = admin;
            long cat = Db.insert(c, "INSERT INTO categories(owner_id,name,description) VALUES(?,?,?)",
                admin, "Electronics", "Computer accessories");
            long sup = Db.insert(c, "INSERT INTO suppliers(owner_id,name,contact_person,phone,email) VALUES(?,?,?,?,?)",
                admin, "TechSource Ltd", "Tara", "+1-555-0100", "sales@techsource.example");
            Object[][] products = {
                {"Wireless Mouse", "MOU-1", 12.5, 20, 7, 10, 150},
                {"Mechanical Keyboard", "KEY-1", 45.0, 10, 14, 5, 60},
                {"USB-C Cable", "CAB-1", 6.0, 30, 5, 15, 25},
            };
            String today = LocalDate.now().toString();
            for (Object[] p : products) {
                long id = Db.insert(c, "INSERT INTO products(owner_id,category_id,supplier_id,name,sku,unit_price,min_threshold,lead_time_days,safety_stock)"
                    + " VALUES(?,?,?,?,?,?,?,?,?)", admin, cat, sup, p[0], p[1], p[2], p[3], p[4], p[5]);
                Db.movement(c, id, "opening_stock", ((Number) p[6]).longValue(), today, "opening", null, "Opening stock");
            }
            Db.audit(c, "SEED", "workspace", admin, null, Db.json("seeded", true));
        });
        Session.clear();
    }
}
