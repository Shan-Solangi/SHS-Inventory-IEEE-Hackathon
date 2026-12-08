package com.inventory;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * Business rules (mirrors app/services/*.py). Every write checks the role,
 * validates input and runs in one atomic transaction with an audit row.
 * The JFrame screens only collect input and call these methods.
 */
final class Service {
    private Service() {}

    static final String EMAIL = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

    // ---------------- validation ----------------

    private static String req(String v, String field) {
        if (v == null || v.isBlank()) throw new AppException(field + " is required");
        return v.trim();
    }

    private static String opt(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static void positive(long v, String field) {
        if (v <= 0) throw new AppException(field + " must be greater than 0");
    }

    private static void nonNegative(double v, String field) {
        if (v < 0 || Double.isNaN(v) || Double.isInfinite(v)) throw new AppException(field + " must be 0 or more");
    }

    /** ISO date, null/blank = today, never in the future. */
    static String pastDate(String v, String field) {
        if (v == null || v.isBlank()) return LocalDate.now().toString();
        try {
            LocalDate d = LocalDate.parse(v.trim());
            if (d.isAfter(LocalDate.now())) throw new AppException(field + " cannot be in the future");
            return d.toString();
        } catch (DateTimeParseException e) {
            throw new AppException(field + " must be a date like YYYY-MM-DD");
        }
    }

    private static String email(String v) {
        String e = req(v, "Email").toLowerCase();
        if (!e.matches(EMAIL)) throw new AppException("Email is not valid");
        return e;
    }

    private static void password(String pw) {
        if (pw == null || pw.length() < 8) throw new AppException("Password must be at least 8 characters");
    }

    private static Map<String, Object> owned(String table, long id, String what) {
        Map<String, Object> r = Db.one("SELECT * FROM " + table + " WHERE id=? AND owner_id=?", id, Session.ownerId);
        if (r == null) throw new AppException(what + " not found");
        return r;
    }

    private static void ownedRef(String table, Long id, String what) {
        if (id != null) owned(table, id, what);
    }

    // ---------------- auth ----------------

    static void login(String emailText, String pw) {
        String mail = emailText == null ? "" : emailText.trim().toLowerCase();
        Map<String, Object> user = Db.one("SELECT * FROM users WHERE email=?", mail);
        if (user == null || !BCrypt.check(pw == null ? "" : pw, (String) user.get("password_hash"))) {
            throw new AppException("Invalid email or password");
        }
        if (Db.num(user.get("is_active")) != 1) throw new AppException("This account is deactivated");
        Session.start(user);
    }

    /** New admin owning a new, empty workspace. */
    static long register(String name, String emailText, String pw) {
        String n = req(name, "Full name");
        String mail = email(emailText);
        password(pw);
        long[] id = new long[1];
        Db.tx(c -> {
            id[0] = Db.insert(c, "INSERT INTO users(email,full_name,password_hash,role) VALUES(?,?,?,'admin')",
                mail, n, BCrypt.hash(pw));
            long prevUser = Session.userId, prevOwner = Session.ownerId;
            Session.userId = id[0];
            Session.ownerId = id[0];
            Db.audit(c, "USER_REGISTERED", "user", id[0], null, Db.json("email", mail, "role", "admin"));
            Session.userId = prevUser;
            Session.ownerId = prevOwner;
        });
        return id[0];
    }

    // ---------------- products ----------------

    static long saveProduct(Long id, String name, String sku, Long categoryId, Long supplierId, double price,
                            long minThreshold, Long leadTime, long safetyStock, long openingStock) {
        Session.require("product:write");
        String n = req(name, "Name");
        String s = req(sku, "SKU").toUpperCase();
        nonNegative(price, "Unit price");
        if (minThreshold < 0) throw new AppException("Min threshold must be 0 or more");
        if (leadTime != null && leadTime < 1) throw new AppException("Lead time must be at least 1 day");
        if (safetyStock < 0) throw new AppException("Safety stock must be 0 or more");
        if (openingStock < 0) throw new AppException("Opening stock must be 0 or more");
        ownedRef("categories", categoryId, "Category");
        ownedRef("suppliers", supplierId, "Supplier");
        Map<String, Object> old = id == null ? null : owned("products", id, "Product");
        String json = Db.json("name", n, "sku", s, "unit_price", price, "min_threshold", minThreshold,
            "lead_time_days", leadTime, "safety_stock", safetyStock);
        long[] out = {id == null ? 0 : id};
        Db.tx(c -> {
            if (id == null) {
                out[0] = Db.insert(c, "INSERT INTO products(owner_id,category_id,supplier_id,name,sku,unit_price,min_threshold,lead_time_days,safety_stock)"
                    + " VALUES(?,?,?,?,?,?,?,?,?)", Session.ownerId, categoryId, supplierId, n, s, price, minThreshold, leadTime, safetyStock);
                if (openingStock > 0) Db.movement(c, out[0], "opening_stock", openingStock, LocalDate.now().toString(), "opening", null, "Opening stock");
                Db.audit(c, "PRODUCT_CREATED", "product", out[0], null, json);
            } else {
                Db.exec(c, "UPDATE products SET category_id=?, supplier_id=?, name=?, sku=?, unit_price=?, min_threshold=?,"
                    + " lead_time_days=?, safety_stock=?, updated_at=datetime('now') WHERE id=? AND owner_id=?",
                    categoryId, supplierId, n, s, price, minThreshold, leadTime, safetyStock, id, Session.ownerId);
                Db.audit(c, "PRODUCT_UPDATED", "product", id,
                    Db.json("name", old.get("name"), "sku", old.get("sku"), "unit_price", old.get("unit_price")), json);
            }
        });
        return out[0];
    }

    static void toggleProduct(long id) {
        Session.require("product:write");
        long active = Db.num(owned("products", id, "Product").get("is_active"));
        Db.tx(c -> {
            Db.exec(c, "UPDATE products SET is_active=?, updated_at=datetime('now') WHERE id=? AND owner_id=?",
                active == 1 ? 0 : 1, id, Session.ownerId);
            Db.audit(c, active == 1 ? "PRODUCT_DEACTIVATED" : "PRODUCT_ACTIVATED", "product", id,
                Db.json("is_active", active == 1), Db.json("is_active", active != 1));
        });
    }

    static void deleteProduct(long id) {
        Session.require("product:write");
        owned("products", id, "Product");
        if (count("stock_movements", "product_id", id) > 0) throw new AppException("Product has stock history; deactivate it instead");
        if (count("purchases", "product_id", id) > 0) throw new AppException("Product has purchases; deactivate it instead");
        if (count("sales", "product_id", id) > 0) throw new AppException("Product has sales; deactivate it instead");
        if (count("po_items", "product_id", id) > 0) throw new AppException("Product is used by purchase orders; deactivate it instead");
        Db.tx(c -> {
            Db.exec(c, "DELETE FROM products WHERE id=? AND owner_id=?", id, Session.ownerId);
            Db.audit(c, "PRODUCT_DELETED", "product", id, null, null);
        });
    }

    private static long count(String table, String col, long id) {
        return Db.num(Db.scalar("SELECT COUNT(*) FROM " + table + " WHERE " + col + "=?", id));
    }

    // ---------------- categories & suppliers ----------------

    static long saveCategory(Long id, String name, String description) {
        Session.require("category:write");
        String n = req(name, "Name");
        String d = opt(description);
        Map<String, Object> old = id == null ? null : owned("categories", id, "Category");
        long[] out = {id == null ? 0 : id};
        Db.tx(c -> {
            if (id == null) {
                out[0] = Db.insert(c, "INSERT INTO categories(owner_id,name,description) VALUES(?,?,?)", Session.ownerId, n, d);
                Db.audit(c, "CATEGORY_CREATED", "category", out[0], null, Db.json("name", n));
            } else {
                Db.exec(c, "UPDATE categories SET name=?, description=? WHERE id=? AND owner_id=?", n, d, id, Session.ownerId);
                Db.audit(c, "CATEGORY_UPDATED", "category", id, Db.json("name", old.get("name")), Db.json("name", n));
            }
        });
        return out[0];
    }

    static void deleteCategory(long id) {
        Session.require("category:write");
        owned("categories", id, "Category");
        if (count("products", "category_id", id) > 0) throw new AppException("Category is used by products and cannot be deleted");
        Db.tx(c -> {
            Db.exec(c, "DELETE FROM categories WHERE id=? AND owner_id=?", id, Session.ownerId);
            Db.audit(c, "CATEGORY_DELETED", "category", id, null, null);
        });
    }

    static long saveSupplier(Long id, String name, String contact, String phone, String emailText, String address) {
        Session.require("supplier:write");
        String n = req(name, "Name");
        String mail = opt(emailText) == null ? null : email(emailText);
        Map<String, Object> old = id == null ? null : owned("suppliers", id, "Supplier");
        long[] out = {id == null ? 0 : id};
        Db.tx(c -> {
            if (id == null) {
                out[0] = Db.insert(c, "INSERT INTO suppliers(owner_id,name,contact_person,phone,email,address) VALUES(?,?,?,?,?,?)",
                    Session.ownerId, n, opt(contact), opt(phone), mail, opt(address));
                Db.audit(c, "SUPPLIER_CREATED", "supplier", out[0], null, Db.json("name", n));
            } else {
                Db.exec(c, "UPDATE suppliers SET name=?, contact_person=?, phone=?, email=?, address=? WHERE id=? AND owner_id=?",
                    n, opt(contact), opt(phone), mail, opt(address), id, Session.ownerId);
                Db.audit(c, "SUPPLIER_UPDATED", "supplier", id, Db.json("name", old.get("name")), Db.json("name", n));
            }
        });
        return out[0];
    }

    static void deleteSupplier(long id) {
        Session.require("supplier:write");
        owned("suppliers", id, "Supplier");
        if (count("products", "supplier_id", id) + count("purchase_orders", "supplier_id", id) + count("purchases", "supplier_id", id) > 0) {
            throw new AppException("Supplier is used by products, purchases or purchase orders and cannot be deleted");
        }
        Db.tx(c -> {
            Db.exec(c, "DELETE FROM suppliers WHERE id=? AND owner_id=?", id, Session.ownerId);
            Db.audit(c, "SUPPLIER_DELETED", "supplier", id, null, null);
        });
    }

    // ---------------- purchases, sales, returns ----------------

    private static Map<String, Object> activeProduct(long productId) {
        Map<String, Object> p = owned("products", productId, "Product");
        if (Db.num(p.get("is_active")) != 1) throw new AppException("Product is inactive");
        return p;
    }

    static long recordPurchase(long productId, Long supplierId, long qty, double price, String date, String ref, String notes) {
        Session.require("purchase:write");
        activeProduct(productId);
        ownedRef("suppliers", supplierId, "Supplier");
        positive(qty, "Quantity");
        nonNegative(price, "Unit price");
        String d = pastDate(date, "Purchase date");
        long[] id = new long[1];
        Db.tx(c -> {
            id[0] = Db.insert(c, "INSERT INTO purchases(owner_id,supplier_id,product_id,quantity,unit_price,purchase_date,reference_number,notes)"
                + " VALUES(?,?,?,?,?,?,?,?)", Session.ownerId, supplierId, productId, qty, price, d, opt(ref), opt(notes));
            Db.movement(c, productId, "purchase_in", qty, d, "purchase", id[0], opt(ref));
            Db.audit(c, "PURCHASE_RECORDED", "purchase", id[0], null,
                Db.json("product_id", productId, "quantity", qty, "unit_price", price, "purchase_date", d));
        });
        return id[0];
    }

    /** Records a sale; the stock check happens inside the write transaction. Price null = list price. */
    static long recordSale(long productId, long qty, Double price, String date, String ref, String notes) {
        Session.require("sale:write");
        Map<String, Object> p = activeProduct(productId);
        positive(qty, "Quantity");
        double unit = price == null ? Db.dbl(p.get("unit_price")) : price;
        nonNegative(unit, "Unit price");
        String d = pastDate(date, "Sale date");
        long[] id = new long[1];
        Db.tx(c -> {
            long available = Db.stock(c, productId);
            if (available < qty) {
                throw new AppException("Insufficient stock for " + p.get("name") + ": available " + available + ", requested " + qty);
            }
            id[0] = Db.insert(c, "INSERT INTO sales(owner_id,product_id,quantity,unit_price,sale_date,reference_number,notes)"
                + " VALUES(?,?,?,?,?,?,?)", Session.ownerId, productId, qty, unit, d, opt(ref), opt(notes));
            Db.movement(c, productId, "sale_out", -qty, d, "sale", id[0], opt(ref));
            Db.audit(c, "SALE_RECORDED", "sale", id[0], null,
                Db.json("product_id", productId, "quantity", qty, "unit_price", unit, "sale_date", d));
        });
        return id[0];
    }

    static long returnableQty(long saleId) {
        Map<String, Object> s = owned("sales", saleId, "Sale");
        return Db.num(s.get("quantity")) - Db.num(Db.scalar("SELECT COALESCE(SUM(quantity),0) FROM sales_returns WHERE sale_id=?", saleId));
    }

    static long returnSale(long saleId, long qty, String date, String reason) {
        Session.require("sales_return:write");
        Map<String, Object> s = owned("sales", saleId, "Sale");
        positive(qty, "Quantity");
        String d = pastDate(date, "Return date");
        if (LocalDate.parse(d).isBefore(LocalDate.parse((String) s.get("sale_date")))) {
            throw new AppException("Return date cannot be before the sale date");
        }
        long product = Db.num(s.get("product_id"));
        long[] id = new long[1];
        Db.tx(c -> {
            long already = Db.num(Db.scalar(c, "SELECT COALESCE(SUM(quantity),0) FROM sales_returns WHERE sale_id=?", saleId));
            long left = Db.num(s.get("quantity")) - already;
            if (qty > left) throw new AppException("Return exceeds the quantity still returnable (" + left + ")");
            id[0] = Db.insert(c, "INSERT INTO sales_returns(owner_id,sale_id,product_id,quantity,return_date,reason) VALUES(?,?,?,?,?,?)",
                Session.ownerId, saleId, product, qty, d, opt(reason));
            Db.movement(c, product, "return_in", qty, d, "sales_return", id[0], opt(reason));
            Db.audit(c, "SALE_RETURNED", "sales_return", id[0], null, Db.json("sale_id", saleId, "quantity", qty, "return_date", d));
        });
        return id[0];
    }

    // ---------------- purchase orders ----------------

    static long createPo(String number, long supplierId, String orderDate, String expectedDate, String notes) {
        Session.require("purchase_order:write");
        String num = req(number, "PO number");
        owned("suppliers", supplierId, "Supplier");
        String d = pastDate(orderDate, "Order date");
        String exp = null;
        if (opt(expectedDate) != null) {
            try {
                exp = LocalDate.parse(expectedDate.trim()).toString();
            } catch (DateTimeParseException e) {
                throw new AppException("Expected date must be a date like YYYY-MM-DD");
            }
        }
        String expected = exp;
        long[] id = new long[1];
        Db.tx(c -> {
            id[0] = Db.insert(c, "INSERT INTO purchase_orders(owner_id,supplier_id,po_number,status,order_date,expected_date,notes)"
                + " VALUES(?,?,?,'draft',?,?,?)", Session.ownerId, supplierId, num, d, expected, opt(notes));
            Db.audit(c, "PO_CREATED", "purchase_order", id[0], null, Db.json("po_number", num, "status", "draft"));
        });
        return id[0];
    }

    static long addPoItem(long poId, long productId, long qty, double price) {
        Session.require("purchase_order:write");
        Map<String, Object> po = owned("purchase_orders", poId, "Purchase order");
        if (!"draft".equals(po.get("status"))) throw new AppException("Items can only be changed while the order is draft");
        activeProduct(productId);
        positive(qty, "Quantity");
        nonNegative(price, "Unit price");
        long[] id = new long[1];
        Db.tx(c -> {
            id[0] = Db.insert(c, "INSERT INTO po_items(owner_id,purchase_order_id,product_id,quantity_ordered,unit_price) VALUES(?,?,?,?,?)",
                Session.ownerId, poId, productId, qty, price);
            Db.exec(c, "UPDATE purchase_orders SET total_amount=(SELECT COALESCE(SUM(quantity_ordered*unit_price),0) FROM po_items"
                + " WHERE purchase_order_id=?), updated_at=datetime('now') WHERE id=?", poId, poId);
            Db.audit(c, "PO_ITEM_ADDED", "purchase_order", poId, null, Db.json("po_item_id", id[0], "product_id", productId, "quantity", qty));
        });
        return id[0];
    }

    static void markOrdered(long poId) {
        Session.require("purchase_order:write");
        Map<String, Object> po = owned("purchase_orders", poId, "Purchase order");
        if (!"draft".equals(po.get("status"))) throw new AppException("Only draft orders can be marked as ordered");
        if (count("po_items", "purchase_order_id", poId) == 0) throw new AppException("Add at least one item before ordering");
        setPoStatus(poId, "draft", "ordered");
    }

    static void cancelPo(long poId) {
        Session.require("purchase_order:write");
        String status = (String) owned("purchase_orders", poId, "Purchase order").get("status");
        if (!"draft".equals(status) && !"ordered".equals(status)) {
            throw new AppException("Only draft or ordered purchase orders can be cancelled");
        }
        setPoStatus(poId, status, "cancelled");
    }

    private static void setPoStatus(long poId, String from, String to) {
        Db.tx(c -> {
            Db.exec(c, "UPDATE purchase_orders SET status=?, updated_at=datetime('now') WHERE id=?", to, poId);
            Db.audit(c, "PO_STATUS_CHANGED", "purchase_order", poId, Db.json("status", from), Db.json("status", to));
        });
    }

    /** Receives part or all of one PO line: purchases row + po_receipt_in movement + status update, atomically. */
    static String receivePoItem(long poId, long itemId, long qty, String date) {
        Session.require("purchase_order:receive");
        Map<String, Object> po = owned("purchase_orders", poId, "Purchase order");
        String status = (String) po.get("status");
        if (!"ordered".equals(status) && !"partially_received".equals(status)) {
            throw new AppException("Only ordered or partially received orders can be received");
        }
        positive(qty, "Quantity");
        String d = pastDate(date, "Receipt date");
        String[] next = new String[1];
        Db.tx(c -> {
            Map<String, Object> it = Db.one(c, "SELECT * FROM po_items WHERE id=? AND purchase_order_id=?", itemId, poId);
            if (it == null) throw new AppException("Item does not belong to this purchase order");
            long remaining = Db.num(it.get("quantity_ordered")) - Db.num(it.get("quantity_received"));
            if (qty > remaining) throw new AppException("Receipt exceeds remaining quantity (" + remaining + ")");
            long product = Db.num(it.get("product_id"));
            Db.exec(c, "UPDATE po_items SET quantity_received=quantity_received+?, received_date=? WHERE id=?", qty, d, itemId);
            long purchaseId = Db.insert(c, "INSERT INTO purchases(owner_id,purchase_order_id,supplier_id,product_id,quantity,unit_price,purchase_date,reference_number)"
                + " VALUES(?,?,?,?,?,?,?,?)", Session.ownerId, poId, po.get("supplier_id"), product, qty, it.get("unit_price"), d, po.get("po_number"));
            Db.movement(c, product, "po_receipt_in", qty, d, "po_receipt", purchaseId, (String) po.get("po_number"));
            long open = Db.num(Db.scalar(c, "SELECT COUNT(*) FROM po_items WHERE purchase_order_id=? AND quantity_received < quantity_ordered", poId));
            next[0] = open == 0 ? "received" : "partially_received";
            Db.exec(c, "UPDATE purchase_orders SET status=?, received_date=?, updated_at=datetime('now') WHERE id=?",
                next[0], open == 0 ? d : null, poId);
            Db.audit(c, "PO_RECEIVED", "purchase_order", poId, Db.json("status", status),
                Db.json("status", next[0], "po_item_id", itemId, "quantity", qty));
        });
        return next[0];
    }

    // ---------------- users ----------------

    private static Map<String, Object> workspaceUser(long id) {
        Map<String, Object> u = Db.one("SELECT * FROM users WHERE id=? AND (id=? OR workspace_owner_id=?)", id, Session.ownerId, Session.ownerId);
        if (u == null) throw new AppException("User not found");
        return u;
    }

    private static String role(String r) {
        if (!"admin".equals(r) && !"manager".equals(r) && !"staff".equals(r)) throw new AppException("Role must be admin, manager or staff");
        return r;
    }

    static long addUser(String name, String emailText, String roleName, String pw) {
        Session.require("user:manage");
        String n = req(name, "Full name");
        String mail = email(emailText);
        String r = role(roleName);
        password(pw);
        long[] id = new long[1];
        Db.tx(c -> {
            id[0] = Db.insert(c, "INSERT INTO users(workspace_owner_id,email,full_name,password_hash,role) VALUES(?,?,?,?,?)",
                Session.ownerId, mail, n, BCrypt.hash(pw), r);
            Db.audit(c, "USER_ADDED", "user", id[0], null, Db.json("email", mail, "full_name", n, "role", r));
        });
        return id[0];
    }

    static void changeRole(long id, String roleName) {
        Session.require("user:manage");
        Map<String, Object> u = workspaceUser(id);
        String r = role(roleName);
        if (id == Session.ownerId) throw new AppException("The workspace owner's role cannot be changed");
        Db.tx(c -> {
            Db.exec(c, "UPDATE users SET role=?, updated_at=datetime('now') WHERE id=?", r, id);
            Db.audit(c, "USER_ROLE_CHANGED", "user", id, Db.json("role", u.get("role")), Db.json("role", r));
        });
    }

    static void toggleUser(long id) {
        Session.require("user:manage");
        Map<String, Object> u = workspaceUser(id);
        if (id == Session.userId || id == Session.ownerId) throw new AppException("You cannot deactivate yourself or the workspace owner");
        long active = Db.num(u.get("is_active"));
        Db.tx(c -> {
            Db.exec(c, "UPDATE users SET is_active=?, updated_at=datetime('now') WHERE id=?", active == 1 ? 0 : 1, id);
            Db.audit(c, active == 1 ? "USER_DEACTIVATED" : "USER_ACTIVATED", "user", id,
                Db.json("is_active", active == 1), Db.json("is_active", active != 1));
        });
    }

    static void resetPassword(long id, String pw) {
        Session.require("user:manage");
        workspaceUser(id);
        password(pw);
        Db.tx(c -> {
            Db.exec(c, "UPDATE users SET password_hash=?, updated_at=datetime('now') WHERE id=?", BCrypt.hash(pw), id);
            Db.audit(c, "USER_PASSWORD_RESET", "user", id, null, null);
        });
    }

    // ---------------- barcodes and invoices (Java-edition extras) ----------------

    /** Links a scanned or typed code (EAN/UPC, QR text, etc.) to a product; codes are unique per workspace. */
    static void assignBarcode(long productId, String code) {
        Session.require("product:write");
        owned("products", productId, "Product");
        String c = req(code, "Barcode");
        if (c.length() > 64) throw new AppException("Barcode must be 64 characters or fewer");
        Object other = Db.scalar("SELECT product_id FROM product_barcodes WHERE owner_id=? AND barcode=? AND product_id<>?", Session.ownerId, c, productId);
        if (other != null) throw new AppException("Barcode " + c + " is already used by another product");
        Object old = Db.scalar("SELECT barcode FROM product_barcodes WHERE product_id=?", productId);
        Db.tx(x -> {
            Db.exec(x, "INSERT INTO product_barcodes(product_id, owner_id, barcode) VALUES(?,?,?)"
                + " ON CONFLICT(product_id) DO UPDATE SET barcode=excluded.barcode", productId, Session.ownerId, c);
            Db.audit(x, "BARCODE_ASSIGNED", "product", productId, old == null ? null : Db.json("barcode", old), Db.json("barcode", c));
        });
    }

    /** One line of a checkout cart. Price null = list price. */
    record CartLine(long productId, long quantity, Double unitPrice) {}

    /**
     * Sells every cart line and creates one invoice, all in a single transaction:
     * if any line has too little stock, nothing is written.
     */
    static long checkout(String customer, java.util.List<CartLine> cart) {
        Session.require("sale:write");
        if (cart == null || cart.isEmpty()) throw new AppException("The cart is empty");
        java.util.Map<Long, Long> wanted = new java.util.LinkedHashMap<>();
        java.util.List<Object[]> lines = new java.util.ArrayList<>();
        for (CartLine l : cart) {
            Map<String, Object> p = activeProduct(l.productId());
            positive(l.quantity(), "Quantity");
            double unit = l.unitPrice() == null ? Db.dbl(p.get("unit_price")) : l.unitPrice();
            nonNegative(unit, "Unit price");
            wanted.merge(l.productId(), l.quantity(), Long::sum);
            lines.add(new Object[] {l.productId(), l.quantity(), unit, p.get("name")});
        }
        String d = LocalDate.now().toString();
        long[] id = new long[1];
        Db.tx(c -> {
            for (java.util.Map.Entry<Long, Long> w : wanted.entrySet()) {
                long available = Db.stock(c, w.getKey());
                if (available < w.getValue()) {
                    Object name = Db.scalar(c, "SELECT name FROM products WHERE id=?", w.getKey());
                    throw new AppException("Insufficient stock for " + name + ": available " + available + ", requested " + w.getValue());
                }
            }
            long seq = Db.num(Db.scalar(c, "SELECT COUNT(*) FROM invoices WHERE owner_id=?", Session.ownerId)) + 1;
            String number;
            do {
                number = String.format("INV-%d-%04d", LocalDate.now().getYear(), seq++);
            } while (Db.scalar(c, "SELECT 1 FROM invoices WHERE owner_id=? AND invoice_number=?", Session.ownerId, number) != null);
            double total = 0;
            for (Object[] l : lines) total += ((Long) l[1]) * ((Double) l[2]);
            total = Math.round(total * 100) / 100.0;
            id[0] = Db.insert(c, "INSERT INTO invoices(owner_id,invoice_number,customer_name,invoice_date,total_amount,created_by) VALUES(?,?,?,?,?,?)",
                Session.ownerId, number, opt(customer), d, total, Session.userId);
            for (Object[] l : lines) {
                long pid = (Long) l[0];
                long qty = (Long) l[1];
                double unit = (Double) l[2];
                long sale = Db.insert(c, "INSERT INTO sales(owner_id,product_id,quantity,unit_price,sale_date,reference_number,notes)"
                    + " VALUES(?,?,?,?,?,?,?)", Session.ownerId, pid, qty, unit, d, number, "Barcode checkout");
                Db.movement(c, pid, "sale_out", -qty, d, "sale", sale, number);
                Db.audit(c, "SALE_RECORDED", "sale", sale, null, Db.json("product_id", pid, "quantity", qty, "unit_price", unit, "sale_date", d));
                Db.insert(c, "INSERT INTO invoice_items(invoice_id,sale_id,product_id,description,quantity,unit_price) VALUES(?,?,?,?,?,?)",
                    id[0], sale, pid, l[3], qty, unit);
            }
            Db.audit(c, "INVOICE_CREATED", "invoice", id[0], null, Db.json("invoice_number", number, "customer", opt(customer), "total", total));
        });
        return id[0];
    }

    /** Creates an invoice for an existing sale (or returns the invoice it is already on). */
    static long invoiceForSale(long saleId, String customer) {
        Session.require("sale:write");
        Map<String, Object> s = owned("sales", saleId, "Sale");
        Object existing = Db.scalar("SELECT invoice_id FROM invoice_items WHERE sale_id=?", saleId);
        if (existing != null) return Db.num(existing);
        Object name = Db.scalar("SELECT name FROM products WHERE id=?", s.get("product_id"));
        long[] id = new long[1];
        Db.tx(c -> {
            long seq = Db.num(Db.scalar(c, "SELECT COUNT(*) FROM invoices WHERE owner_id=?", Session.ownerId)) + 1;
            String number;
            do {
                number = String.format("INV-%d-%04d", LocalDate.now().getYear(), seq++);
            } while (Db.scalar(c, "SELECT 1 FROM invoices WHERE owner_id=? AND invoice_number=?", Session.ownerId, number) != null);
            long qty = Db.num(s.get("quantity"));
            double unit = Db.dbl(s.get("unit_price"));
            id[0] = Db.insert(c, "INSERT INTO invoices(owner_id,invoice_number,customer_name,invoice_date,total_amount,created_by) VALUES(?,?,?,?,?,?)",
                Session.ownerId, number, opt(customer), s.get("sale_date"), Math.round(qty * unit * 100) / 100.0, Session.userId);
            Db.insert(c, "INSERT INTO invoice_items(invoice_id,sale_id,product_id,description,quantity,unit_price) VALUES(?,?,?,?,?,?)",
                id[0], saleId, s.get("product_id"), name, qty, unit);
            Db.audit(c, "INVOICE_CREATED", "invoice", id[0], null, Db.json("invoice_number", number, "sale_id", saleId));
        });
        return id[0];
    }
}
