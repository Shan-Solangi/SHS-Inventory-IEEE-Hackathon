package com.inventory;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JTable;

/**
 * Tests for every feature listed in the README. Plain Java (no JUnit needed):
 * run with test.bat. Every test gets its own temporary SQLite file with the
 * demo seed; data/inventory.db is never touched.
 */
public final class AppTests {
    private static final Map<String, Runnable> TESTS = new LinkedHashMap<>();
    private static final String TODAY = LocalDate.now().toString();
    private static final String TOMORROW = LocalDate.now().plusDays(1).toString();

    // Seeded product ids: 1 Wireless Mouse (150, min 20), 2 Mechanical Keyboard (60, min 10), 3 USB-C Cable (25, min 30)
    private static final long MOUSE = 1, KEYBOARD = 2, CABLE = 3;

    private AppTests() {}

    // ---------------- helpers ----------------

    private static void freshDb() {
        try {
            File f = File.createTempFile("inventory-test-", ".db");
            f.deleteOnExit();
            Files.delete(f.toPath());
            Db.init(f.getPath());
            Session.clear();
            Seed.ifEmpty();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void as(String role) {
        Service.login(role + "@demo.local", "password123");
    }

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void eq(Object expected, Object actual, String msg) {
        if (expected instanceof Number e && actual instanceof Number a) {
            if (e.doubleValue() == a.doubleValue()) return;
        } else if (expected == null ? actual == null : expected.equals(actual)) {
            return;
        }
        throw new AssertionError(msg + ": expected <" + expected + "> but was <" + actual + ">");
    }

    private static void fails(String messagePart, Runnable r) {
        try {
            r.run();
        } catch (AppException e) {
            if (!e.getMessage().toLowerCase().contains(messagePart.toLowerCase())) {
                throw new AssertionError("expected error containing '" + messagePart + "' but got '" + e.getMessage() + "'");
            }
            return;
        }
        throw new AssertionError("expected an error containing '" + messagePart + "'");
    }

    private static long stock(long product) {
        return Db.num(Db.scalar("SELECT COALESCE(SUM(quantity),0) FROM stock_movements WHERE product_id=?", product));
    }

    private static byte[] read(File f) {
        try {
            return Files.readAllBytes(f.toPath());
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static long rows(String table) {
        return Db.num(Db.scalar("SELECT COUNT(*) FROM " + table));
    }

    private static Object[] row(List<Object[]> rows, long id) {
        for (Object[] r : rows) if (Db.num(r[0]) == id) return r;
        throw new AssertionError("no row for product " + id);
    }

    private static void test(String name, Runnable body) {
        TESTS.put(name, body);
    }

    // ---------------- tests ----------------

    static {
        test("Auth: seeded accounts sign in with bcrypt passwords", () -> {
            freshDb();
            for (String r : new String[] {"admin", "manager", "staff"}) {
                as(r);
                eq(r, Session.role, "role after login");
                eq(1L, Session.ownerId, "workspace owner");
            }
            fails("invalid email or password", () -> Service.login("admin@demo.local", "wrong-password"));
            fails("invalid email or password", () -> Service.login("nobody@demo.local", "password123"));
        });

        test("bcrypt is compatible with hashes made by the Python app", () -> {
            String python = "$2b$04$abcdefghijklmnopqrstuuwHJMEGjfAzmL1lWmUmlphguIbWfjYey"; // bcrypt.hashpw(b"hello", salt)
            check(BCrypt.check("hello", python), "python hash must verify");
            check(!BCrypt.check("Hello", python), "wrong password must fail");
            String h = BCrypt.hash("password123");
            check(h.startsWith("$2b$12$") && BCrypt.check("password123", h), "new hash round-trips");
        });

        test("Deactivated users cannot sign in", () -> {
            freshDb();
            as("admin");
            Service.toggleUser(3);
            fails("deactivated", () -> as("staff"));
        });

        test("RBAC: admin / manager / staff permission matrix", () -> {
            freshDb();
            as("staff");
            fails("cannot perform 'product:write'", () -> Service.saveProduct(null, "X", "X-1", null, null, 1, 0, null, 0, 0));
            fails("cannot perform 'supplier:write'", () -> Service.saveSupplier(null, "S", null, null, null, null));
            fails("cannot perform 'purchase_order:write'", () -> Service.createPo("PO-9", 1, TODAY, null, null));
            fails("cannot perform 'sales_return:write'", () -> Service.returnSale(1, 1, TODAY, null));
            fails("cannot perform 'user:manage'", () -> Service.addUser("A", "a@b.co", "staff", "password123"));
            check(Service.recordSale(MOUSE, 1, null, TODAY, null, null) > 0, "staff can sell");
            check(Service.recordPurchase(MOUSE, null, 1, 1, TODAY, null, null) > 0, "staff can purchase");
            check(!Session.can("export:view") && !Session.can("audit:view"), "staff cannot export or view audit");
            as("manager");
            check(Service.saveProduct(null, "Webcam", "cam-1", null, null, 30, 5, 3L, 2, 10) > 0, "manager can add products");
            fails("cannot perform 'user:manage'", () -> Service.addUser("A", "a@b.co", "staff", "password123"));
            as("admin");
            check(Service.addUser("New Person", "new@demo.local", "staff", "password123") > 0, "admin manages users");
        });

        test("Workspace isolation: other workspaces' data is invisible", () -> {
            freshDb();
            long other = Service.register("Olivia Other", "olivia@other.test", "password123");
            Service.login("olivia@other.test", "password123");
            eq(other, Session.ownerId, "new admin owns a new workspace");
            eq(0L, Db.scalar("SELECT COUNT(*) FROM products WHERE owner_id=?", Session.ownerId), "empty catalogue");
            fails("product not found", () -> Service.toggleProduct(MOUSE));
            fails("product not found", () -> Service.recordSale(MOUSE, 1, null, TODAY, null, null));
            fails("supplier not found", () -> Service.saveProduct(null, "Mine", "M-1", null, 1L, 1, 0, null, 0, 0));
            fails("sale not found", () -> Service.returnSale(1, 1, TODAY, null));
            fails("user not found", () -> Service.toggleUser(3));
            check(Analytics.reorder().isEmpty(), "reports only see own products");
        });

        test("Validation boundaries (quantity, price, thresholds, lead time, dates, email, password)", () -> {
            freshDb();
            as("admin");
            fails("quantity must be greater than 0", () -> Service.recordPurchase(MOUSE, null, 0, 1, TODAY, null, null));
            fails("unit price must be 0 or more", () -> Service.recordPurchase(MOUSE, null, 1, -0.01, TODAY, null, null));
            fails("min threshold", () -> Service.saveProduct(null, "A", "A-1", null, null, 1, -1, null, 0, 0));
            fails("lead time", () -> Service.saveProduct(null, "A", "A-1", null, null, 1, 0, 0L, 0, 0));
            fails("safety stock", () -> Service.saveProduct(null, "A", "A-1", null, null, 1, 0, null, -1, 0));
            fails("cannot be in the future", () -> Service.recordSale(MOUSE, 1, null, TOMORROW, null, null));
            fails("must be a date", () -> Service.recordSale(MOUSE, 1, null, "08/12/2026", null, null));
            fails("email is not valid", () -> Service.saveSupplier(null, "S", null, null, "not-an-email", null));
            fails("at least 8", () -> Service.addUser("A", "a@b.co", "staff", "short"));
            fails("name is required", () -> Service.saveCategory(null, "  ", null));
            check(Service.saveProduct(null, "Free sample", "free-1", null, null, 0, 0, 1L, 0, 0) > 0, "price 0 and lead time 1 are allowed");
            fails("sku already exists", () -> Service.saveProduct(null, "Dup", "MOU-1", null, null, 1, 0, null, 0, 0));
        });

        test("Purchase adds stock and a purchase_in movement atomically", () -> {
            freshDb();
            as("admin");
            long before = stock(MOUSE);
            long id = Service.recordPurchase(MOUSE, 1L, 40, 8.5, TODAY, "INV-1", null);
            eq(before + 40, stock(MOUSE), "stock after purchase");
            eq(1L, Db.scalar("SELECT COUNT(*) FROM stock_movements WHERE movement_type='purchase_in' AND reference_id=?", String.valueOf(id)), "movement");
            eq(1L, Db.scalar("SELECT COUNT(*) FROM audit_log WHERE action='PURCHASE_RECORDED' AND entity_id=?", id), "audit row");
        });

        test("Sale deducts stock; overselling is rejected with nothing written", () -> {
            freshDb();
            as("staff");
            long id = Service.recordSale(CABLE, 5, null, TODAY, "S-1", null);
            eq(20L, stock(CABLE), "stock after sale");
            eq(6.0, Db.scalar("SELECT unit_price FROM sales WHERE id=?", id), "blank price uses list price");
            long sales = rows("sales"), moves = rows("stock_movements");
            fails("insufficient stock", () -> Service.recordSale(CABLE, 21, null, TODAY, null, null));
            eq(sales, rows("sales"), "no sale row");
            eq(moves, rows("stock_movements"), "no movement row");
            Service.recordSale(CABLE, 20, null, TODAY, null, null);
            eq(0L, stock(CABLE), "selling the exact remaining stock is allowed");
        });

        test("Stock always equals the sum of movements", () -> {
            freshDb();
            as("admin");
            Service.recordPurchase(KEYBOARD, null, 10, 40, TODAY, null, null);
            long s = Service.recordSale(KEYBOARD, 7, 45.0, TODAY, null, null);
            Service.returnSale(s, 2, TODAY, "damaged box");
            eq(60L + 10 - 7 + 2, stock(KEYBOARD), "ledger total");
        });

        test("Forced mid-transaction failure rolls everything back", () -> {
            freshDb();
            as("admin");
            long sales = rows("sales"), moves = rows("stock_movements"), audit = rows("audit_log");
            fails("forced", () -> Db.tx(c -> {
                long id = Db.insert(c, "INSERT INTO sales(owner_id,product_id,quantity,unit_price,sale_date) VALUES(1,1,5,1,?)", TODAY);
                Db.movement(c, MOUSE, "sale_out", -5, TODAY, "sale", id, null);
                Db.audit(c, "SALE_RECORDED", "sale", id, null, null);
                throw new AppException("forced failure");
            }));
            eq(sales, rows("sales"), "sales unchanged");
            eq(moves, rows("stock_movements"), "movements unchanged");
            eq(audit, rows("audit_log"), "audit unchanged");
        });

        test("Ledgers are append-only (SQLite triggers)", () -> {
            freshDb();
            fails("append-only", () -> Db.tx(c -> Db.exec(c, "UPDATE stock_movements SET quantity=999 WHERE id=1")));
            fails("append-only", () -> Db.tx(c -> Db.exec(c, "DELETE FROM stock_movements")));
            fails("append-only", () -> Db.tx(c -> Db.exec(c, "UPDATE audit_log SET action='x'")));
            fails("append-only", () -> Db.tx(c -> Db.exec(c, "DELETE FROM audit_log")));
        });

        test("Two concurrent sales of the last unit: exactly one succeeds", () -> {
            freshDb();
            as("admin");
            Service.recordSale(CABLE, 24, null, TODAY, null, null);
            eq(1L, stock(CABLE), "one unit left");
            AtomicInteger ok = new AtomicInteger(), refused = new AtomicInteger();
            CountDownLatch start = new CountDownLatch(1);
            List<Thread> threads = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Thread t = new Thread(() -> {
                    try {
                        start.await();
                        Service.recordSale(CABLE, 1, null, TODAY, null, null);
                        ok.incrementAndGet();
                    } catch (AppException e) {
                        refused.incrementAndGet();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                threads.add(t);
                t.start();
            }
            start.countDown();
            for (Thread t : threads) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            eq(1, ok.get(), "successful sales");
            eq(1, refused.get(), "refused sales");
            eq(0L, stock(CABLE), "stock never negative");
        });

        test("Sales returns restore stock, capped at the returnable quantity", () -> {
            freshDb();
            as("admin");
            long sale = Service.recordSale(MOUSE, 10, null, TODAY, null, null);
            Service.returnSale(sale, 4, TODAY, "wrong colour");
            eq(144L, stock(MOUSE), "stock after return");
            eq(6L, Service.returnableQty(sale), "still returnable");
            fails("exceeds", () -> Service.returnSale(sale, 7, TODAY, null));
            Service.returnSale(sale, 6, TODAY, null);
            eq(0L, Service.returnableQty(sale), "fully returned");
            long older = Service.recordSale(MOUSE, 1, null, LocalDate.now().minusDays(2).toString(), null, null);
            fails("before the sale date", () -> Service.returnSale(older, 1, LocalDate.now().minusDays(3).toString(), null));
            fails("cannot be in the future", () -> Service.returnSale(older, 1, TOMORROW, null));
        });

        test("Purchase order workflow: draft > ordered > partially_received > received", () -> {
            freshDb();
            as("manager");
            long po = Service.createPo("PO-7001", 1, TODAY, null, "test");
            fails("only ordered or partially received", () -> Service.receivePoItem(po, 1, 1, TODAY));
            fails("at least one item", () -> Service.markOrdered(po));
            long a = Service.addPoItem(po, MOUSE, 10, 8);
            long b = Service.addPoItem(po, KEYBOARD, 5, 30);
            eq(230.0, Db.scalar("SELECT total_amount FROM purchase_orders WHERE id=?", po), "PO total");
            Service.markOrdered(po);
            fails("only be changed while the order is draft", () -> Service.addPoItem(po, CABLE, 1, 1));
            eq("partially_received", Service.receivePoItem(po, a, 4, TODAY), "after partial receipt");
            eq(154L, stock(MOUSE), "stock after partial receipt");
            fails("exceeds remaining quantity (6)", () -> Service.receivePoItem(po, a, 7, TODAY));
            Service.receivePoItem(po, a, 6, TODAY);
            eq("received", Service.receivePoItem(po, b, 5, TODAY), "after final receipt");
            eq(3L, Db.scalar("SELECT COUNT(*) FROM purchases WHERE purchase_order_id=?", po), "one purchase row per receipt");
            eq(3L, Db.scalar("SELECT COUNT(*) FROM stock_movements WHERE movement_type='po_receipt_in'"), "receipt movements");
            fails("only draft or ordered", () -> Service.cancelPo(po));
            long po2 = Service.createPo("PO-7002", 1, TODAY, null, null);
            Service.cancelPo(po2);
            eq("cancelled", Db.scalar("SELECT status FROM purchase_orders WHERE id=?", po2), "cancel from draft");
            fails("already exists", () -> Service.createPo("PO-7001", 1, TODAY, null, null));
        });

        test("Safe deletion rules for products, categories and suppliers", () -> {
            freshDb();
            as("admin");
            fails("stock history; deactivate", () -> Service.deleteProduct(MOUSE));
            fails("used by products", () -> Service.deleteCategory(1));
            fails("cannot be deleted", () -> Service.deleteSupplier(1));
            long p = Service.saveProduct(null, "Temp", "TMP-1", null, null, 1, 0, null, 0, 0);
            Service.deleteProduct(p);
            eq(0L, Db.scalar("SELECT COUNT(*) FROM products WHERE id=?", p), "unused product deleted");
            Service.toggleProduct(MOUSE);
            eq(0L, Db.scalar("SELECT is_active FROM products WHERE id=?", MOUSE), "deactivated");
            fails("inactive", () -> Service.recordSale(MOUSE, 1, null, TODAY, null, null));
            long c = Service.saveCategory(null, "Empty", null);
            Service.deleteCategory(c);
        });

        test("Reorder point = avg daily demand x lead time + safety stock (fallback min x 2)", () -> {
            eq(17L, Analytics.reorderPoint(90, 7L, 10, 20), "90 units/90 days x 7 + 10");
            eq(12L, Analytics.reorderPoint(100, 10L, 0, 5), "rounded up: 11.11 -> 12");
            eq(40L, Analytics.reorderPoint(0, 7L, 10, 20), "no demand -> fallback");
            eq(40L, Analytics.reorderPoint(90, null, 10, 20), "no lead time -> fallback");
            eq(40L, Analytics.reorderPoint(-3, 7L, 10, 20), "net negative demand -> fallback");
            freshDb();
            as("admin");
            Service.recordSale(MOUSE, 90, null, TODAY, null, null);
            Object[] r = row(Analytics.reorder(), MOUSE);
            eq(17L, r[8], "reorder point from real sales");
            eq("formula", r[9], "basis");
        });

        test("Low-stock alert when stock <= min threshold", () -> {
            freshDb();
            as("admin");
            eq("LOW STOCK", row(Analytics.reorder(), CABLE)[10], "cable 25 <= 30");
            eq("OK", row(Analytics.reorder(), KEYBOARD)[10], "keyboard 60 > 20");
            Service.recordSale(KEYBOARD, 50, null, TODAY, null, null);
            eq("LOW STOCK", row(Analytics.reorder(), KEYBOARD)[10], "keyboard 10 <= 10 (boundary)");
        });

        test("ABC analysis: A < 80%, B < 95%, C rest (share before product)", () -> {
            freshDb();
            as("admin");
            Service.recordSale(MOUSE, 1, 85.0, TODAY, null, null);   // 85%
            Service.recordSale(KEYBOARD, 1, 10.0, TODAY, null, null); // 10%
            Service.recordSale(CABLE, 1, 5.0, TODAY, null, null);     // 5%
            List<Object[]> abc = Analytics.abc();
            eq("A", row(abc, MOUSE)[6], "top product");
            eq("B", row(abc, KEYBOARD)[6], "cumulative before = 85%");
            eq("C", row(abc, CABLE)[6], "cumulative before = 95%");
        });

        test("Fast / slow / dead stock over 30 days", () -> {
            freshDb();
            as("admin");
            Service.recordSale(MOUSE, 30, null, TODAY, null, null);
            Service.recordSale(KEYBOARD, 10, null, TODAY, null, null);
            List<Object[]> v = Analytics.velocity();
            eq("fast", row(v, MOUSE)[5], "above average (20)");
            eq("slow", row(v, KEYBOARD)[5], "below average");
            eq("dead", row(v, CABLE)[5], "no sales but stock");
        });

        test("Immutable audit ledger records every write", () -> {
            freshDb();
            as("manager");
            long before = rows("audit_log");
            long p = Service.saveProduct(null, "Audit me", "AUD-1", null, null, 2, 1, null, 0, 0);
            Service.saveProduct(p, "Audit me 2", "AUD-1", null, null, 3, 1, null, 0, 0);
            Service.toggleProduct(p);
            eq(before + 3, rows("audit_log"), "three audit rows");
            eq(2L, Db.scalar("SELECT user_id FROM audit_log ORDER BY id DESC LIMIT 1"), "records the acting user");
        });

        test("CSV export escapes commas/quotes and guards against formula injection", () -> {
            JTable t = Ui.table();
            t.setModel(Ui.model(new String[] {"id", "name"}, List.<Object[]>of(new Object[] {1L, "Cable, \"USB\""},
                new Object[] {2L, "=SUM(A1)"})));
            try {
                File f = File.createTempFile("export", ".csv");
                f.deleteOnExit();
                Ui.writeCsv(f, t);
                List<String> lines = Files.readAllLines(f.toPath());
                eq("id,name", lines.get(0), "header");
                eq("1,\"Cable, \"\"USB\"\"\"", lines.get(1), "escaped row");
                eq("2,'=SUM(A1)", lines.get(2), "formula neutralised");
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });

        test("User management: roles, owner protection, password reset", () -> {
            freshDb();
            as("admin");
            Service.changeRole(3, "manager");
            as("staff");
            eq("manager", Session.role, "role change takes effect on next sign-in");
            as("admin");
            fails("owner's role cannot be changed", () -> Service.changeRole(1, "staff"));
            fails("cannot deactivate yourself", () -> Service.toggleUser(1));
            Service.resetPassword(2, "new-password-1");
            Service.login("manager@demo.local", "new-password-1");
            fails("already exists", () -> {
                as("admin");
                Service.addUser("Dup", "staff@demo.local", "staff", "password123");
            });
        });

        test("JWT: HS256 token with sub, iat, exp, role, owner_id is issued at sign-in", () -> {
            freshDb();
            as("manager");
            check(Session.token != null && Session.token.split("[.]").length == 3, "token has three parts");
            Map<String, String> claims = Jwt.validate(Session.token);
            eq("2", claims.get("sub"), "sub");
            eq("manager", claims.get("role"), "role");
            eq("1", claims.get("owner_id"), "owner_id");
            check(Long.parseLong(claims.get("exp")) - Long.parseLong(claims.get("iat")) == 3600, "expires after 60 minutes");
        });

        test("JWT rejection: tampered, wrong key, expired, missing claims, forged role", () -> {
            freshDb();
            as("staff");
            String good = Session.token;
            String[] p = good.split("[.]");
            String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                new String(java.util.Base64.getUrlDecoder().decode(p[1])).replace("staff", "admin").getBytes());
            fails("invalid token", () -> Jwt.validate(p[0] + "." + forgedPayload + "." + p[2]));
            long now = System.currentTimeMillis() / 1000;
            String claims = "{\"sub\":\"3\",\"iat\":" + now + ",\"exp\":" + (now + 600) + ",\"role\":\"staff\",\"owner_id\":1}";
            fails("invalid token", () -> Jwt.validate(Jwt.sign(claims, "some-other-secret")));
            fails("expired", () -> Jwt.validate(Jwt.sign(claims.replace("\"exp\":" + (now + 600), "\"exp\":" + (now - 5)), Jwt.secret())));
            fails("claims", () -> Jwt.validate(Jwt.sign("{\"sub\":\"3\",\"iat\":" + now + ",\"exp\":" + (now + 600) + "}", Jwt.secret())));
            fails("missing token", () -> Jwt.validate(""));
            fails("invalid token", () -> Jwt.validate("not.a.jwt"));
            Session.role = "admin"; // tampering with in-memory state does not help: the signed token decides
            fails("cannot perform 'user:manage'", () -> Service.addUser("X", "x@y.co", "admin", "password123"));
            Session.token = null;
            fails("authentication is required", () -> Service.recordSale(MOUSE, 1, null, TODAY, null, null));
        });

        test("PDF export produces a valid multi-page PDF report", () -> {
            List<Object[]> data = new ArrayList<>();
            for (int i = 1; i <= 80; i++) data.add(new Object[] {(long) i, "Item (" + i + ")", 12.5 * i});
            JTable t = Ui.table();
            t.setModel(Ui.model(new String[] {"id", "product", "revenue"}, data));
            try {
                File f = File.createTempFile("report", ".pdf");
                f.deleteOnExit();
                Pdf.write(f, "Test Report", t);
                String pdf = new String(Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
                check(pdf.startsWith("%PDF-1.4") && pdf.trim().endsWith("%%EOF"), "PDF header/footer");
                check(pdf.contains("/Count 3"), "80 rows span 3 pages");
                check(pdf.contains("(Test Report)") && pdf.contains("Item " + (char) 92 + "(80" + (char) 92 + ")"), "text and escaping");
                int xref = Integer.parseInt(pdf.substring(pdf.lastIndexOf("startxref") + 10, pdf.lastIndexOf("%%EOF")).trim());
                check(pdf.startsWith("xref", xref), "xref offset is correct");
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });

        test("AI: JSON reader and writer round-trip Groq-style payloads", () -> {
            String text = "{\"a\":[1,2.5,true,null,\"x\\\"y\\n\u00e9\"],\"b\":{\"c\":-3}}";
            Map<String, Object> m = Json.object(text);
            eq(5L, (long) ((List<?>) m.get("a")).size(), "array length");
            eq("x\"y\n\u00e9", ((List<?>) m.get("a")).get(4), "escaped string");
            eq(-3L, ((Map<?, ?>) m.get("b")).get("c"), "nested number");
            eq(text, Json.write(m), "round trip");
            eq("x", ((Map<?, ?>) Json.parse("{\"k\":\"\\u0078\"}")).get("k"), "unicode escape");
            check(Assistant.TOOLS.size() == 13, "13 tools are described to the model");
        });

        test("AI assistant: model tool calls read live, workspace-scoped data", () -> {
            freshDb();
            as("staff");
            List<List<Map<String, Object>>> seen = new ArrayList<>();
            Assistant bot = new Assistant((msgs, tools) -> {
                seen.add(new ArrayList<>(msgs));
                if (seen.size() == 1) {
                    return Json.map("role", "assistant", "content", null, "tool_calls", List.of(Json.map("id", "c1", "type", "function",
                        "function", Json.map("name", "search_products", "arguments", "{\"query\":\"mouse\"}"))));
                }
                return Json.map("role", "assistant", "content", "**Wireless Mouse** has 150 units.");
            });
            List<String> tools = new ArrayList<>();
            String answer = bot.ask("How many mice?", a -> false, tools::add);
            eq("Wireless Mouse has 150 units.", answer, "final answer, markdown cleaned");
            eq(List.of("Searching products"), tools, "tool progress reported");
            Map<String, Object> toolMsg = seen.get(1).get(seen.get(1).size() - 1);
            eq("tool", toolMsg.get("role"), "tool result sent back to the model");
            check(toolMsg.get("content").toString().contains("Wireless Mouse"), "tool result has live product data");
            check(seen.get(0).get(0).get("content").toString().contains("role: staff"), "system prompt knows the role");
        });

        test("AI assistant: data changes need user confirmation and follow RBAC", () -> {
            freshDb();
            as("staff");
            long before = stock(MOUSE);
            Map<?, ?> r = (Map<?, ?>) Assistant.run("record_sale", Json.map("product_id", MOUSE, "quantity", 2), a -> false);
            eq("cancelled", r.get("status"), "declined sale is cancelled");
            eq(before, stock(MOUSE), "no stock change when declined");
            r = (Map<?, ?>) Assistant.run("record_sale", Json.map("product_id", MOUSE, "quantity", 2), a -> true);
            eq("recorded", r.get("status"), "confirmed sale recorded");
            eq(before - 2, stock(MOUSE), "stock reduced through Service");
            fails("insufficient stock", () -> Assistant.run("record_sale", Json.map("product_id", MOUSE, "quantity", 99999), a -> true));
            fails("cannot perform", () -> Assistant.run("create_purchase_order", Json.map("supplier_id", 1, "items",
                List.of(Json.map("product_id", CABLE, "quantity", 5, "unit_price", 2))), a -> true));
            as("manager");
            long pos = rows("purchase_orders");
            r = (Map<?, ?>) Assistant.run("create_purchase_order", Json.map("supplier_id", 1, "items",
                List.of(Json.map("product_id", CABLE, "quantity", 5, "unit_price", 2.5))), a -> true);
            eq("created", r.get("status"), "manager can create PO via AI");
            eq(pos + 1, rows("purchase_orders"), "PO row added");
            eq(12.5, Db.dbl(Db.scalar("SELECT total_amount FROM purchase_orders WHERE id=?", r.get("purchase_order_id"))), "PO total");
        });

        test("AI insights: snapshot gathers dashboard, stock and analytics data", () -> {
            freshDb();
            as("admin");
            Map<String, Object> snap = AiFeatures.snapshot();
            check(snap.get("dashboard_summary") instanceof Map, "dashboard summary included");
            check(snap.get("reorder_suggestions") instanceof List, "reorder suggestions included");
            check(Json.write(snap).contains("USB-C Cable"), "snapshot names real products");
        });

        test("Team names and greetings: Hello Shan Admin / Shahzaib Manager / Hamza Staff", () -> {
            freshDb();
            as("admin");
            eq("Hello Shan Admin", Session.greeting(), "admin greeting");
            as("manager");
            eq("Hello Shahzaib Manager", Session.greeting(), "manager greeting");
            as("staff");
            eq("Hello Hamza Staff", Session.greeting(), "staff greeting");
        });

        test("Barcodes: valid EAN-13, unique per product, found by code / UPC / SKU", () -> {
            eq(7, Barcode.checkDigit("590123412345"), "EAN-13 check digit");
            check(Barcode.isEan13("4006381333931") && !Barcode.isEan13("4006381333932"), "check digit validation");
            eq(95, Barcode.modules("5901234123457").length(), "95 modules");
            eq("10100010110100111011001100100110111101001110101010110011011011001000010101110010011101000100101",
                Barcode.modules("5901234123457"), "module pattern");
            freshDb();
            as("staff");
            java.util.Set<String> codes = new java.util.HashSet<>();
            for (long id : new long[] {MOUSE, KEYBOARD, CABLE}) {
                String c = Barcode.of(id);
                check(Barcode.isEan13(c) && c.startsWith("20"), "in-store EAN-13 for product " + id);
                codes.add(c);
            }
            eq(3, codes.size(), "every product has its own code");
            eq(MOUSE, Db.num(Barcode.find(Barcode.of(MOUSE)).get("id")), "find by barcode");
            eq(CABLE, Db.num(Barcode.find("cab-1").get("id")), "find by SKU, any case");
            check(Barcode.find("0000000000000") == null, "unknown code");
            fails("cannot perform", () -> Service.assignBarcode(MOUSE, "4006381333931"));
            as("manager");
            Service.assignBarcode(MOUSE, "4006381333931");
            eq(MOUSE, Db.num(Barcode.find("4006381333931").get("id")), "linked maker code");
            fails("already used", () -> Service.assignBarcode(KEYBOARD, "4006381333931"));
            Service.assignBarcode(KEYBOARD, "036000291452");
            eq(KEYBOARD, Db.num(Barcode.find("036000291452").get("id")), "12-digit UPC code");
            check(Db.num(Db.scalar("SELECT COUNT(*) FROM audit_log WHERE action='BARCODE_ASSIGNED'")) == 2, "barcode changes audited");
        });

        test("Barcode checkout: one invoice, all lines atomic, oversell writes nothing", () -> {
            freshDb();
            as("staff");
            long mouse = stock(MOUSE), cable = stock(CABLE), sales = rows("sales");
            fails("insufficient stock", () -> Service.checkout("Ali", List.of(new Service.CartLine(MOUSE, 2, null),
                new Service.CartLine(CABLE, 999, null))));
            eq(mouse, stock(MOUSE), "no partial sale");
            eq(sales, rows("sales"), "no sale rows");
            eq(0L, rows("invoices"), "no invoice");
            long inv = Service.checkout("Ali", List.of(new Service.CartLine(MOUSE, 2, null), new Service.CartLine(CABLE, 3, 5.0)));
            eq(mouse - 2, stock(MOUSE), "mouse sold");
            eq(cable - 3, stock(CABLE), "cable sold");
            eq(2L, rows("invoice_items"), "two invoice lines");
            eq(40.0, Db.dbl(Db.scalar("SELECT total_amount FROM invoices WHERE id=?", inv)), "total 2 x 12.50 + 3 x 5.00");
            String number = String.valueOf(Db.scalar("SELECT invoice_number FROM invoices WHERE id=?", inv));
            check(number.matches("INV-\\d{4}-0001"), "invoice number " + number);
            eq(2L, Db.num(Db.scalar("SELECT COUNT(*) FROM sales WHERE reference_number=?", number)), "sales reference the invoice");
            fails("empty", () -> Service.checkout(null, List.of()));
            long again = Service.invoiceForSale(Db.num(Db.scalar("SELECT MIN(id) FROM sales")), "Bob");
            eq(again, Service.invoiceForSale(Db.num(Db.scalar("SELECT MIN(id) FROM sales")), "Bob"), "one invoice per sale");
        });

        test("Invoice PDF and barcode label sheets are valid PDFs", () -> {
            freshDb();
            as("staff");
            long inv = Service.checkout(null, List.of(new Service.CartLine(KEYBOARD, 1, null)));
            File pdf = Invoice.save(inv);
            String text = new String(read(pdf), java.nio.charset.StandardCharsets.ISO_8859_1);
            check(text.startsWith("%PDF-1.4") && text.trim().endsWith("%%EOF"), "invoice PDF structure");
            check(text.contains("INVOICE") && text.contains("Walk-in customer") && text.contains("Hamza"), "invoice content");
            eq(inv, Invoice.fromBarcode(Invoice.barcode(Session.ownerId, inv)), "invoice barcode scans back to the invoice");
            List<Labels.Label> labels = Labels.forProducts(List.of(MOUSE, KEYBOARD, CABLE), 9);
            eq(27, labels.size(), "9 copies x 3 products");
            eq(2, Labels.pages(labels), "24 labels per A4 page");
            try {
                File f = File.createTempFile("labels-", ".pdf");
                f.deleteOnExit();
                Labels.pdf(labels, f);
                String l = new String(read(f), java.nio.charset.StandardCharsets.ISO_8859_1);
                check(l.startsWith("%PDF-1.4") && l.contains("/Count 2") && l.contains(Barcode.of(CABLE)), "label PDF");
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
            check(Labels.preview(labels, 0, 1).getWidth() == 595, "label preview renders");
        });

        test("Scanner page: sell adds to cart, receive adds stock, unknown codes flagged", () -> {
            freshDb();
            as("staff");
            ScanPanel scan = new ScanPanel();
            scan.interactive = false;
            String mouse = Barcode.of(MOUSE);
            check(scan.handle(mouse, true).startsWith("Added Wireless Mouse (1"), "first scan adds");
            check(scan.handle(mouse, true).contains("(2 in cart)"), "second scan increments");
            eq(2L, scan.cartLines().get(0).quantity(), "cart quantity");
            check(scan.handle("99999999", true).startsWith("!Unknown barcode"), "unknown code");
            long before = stock(CABLE);
            scan.mode = ScanPanel.Mode.RECEIVE;
            check(scan.handle("CAB-1", true).startsWith("Received +1"), "receive by SKU");
            eq(before + 1, stock(CABLE), "stock +1");
            scan.mode = ScanPanel.Mode.LOOKUP;
            check(scan.handle(mouse, true).contains("in stock"), "look up only");
            eq(before + 1, stock(CABLE), "look up changes nothing");
            check(Sound.synth(0.2, new double[][] {{880, 100}}).length == 8820, "sound synthesis");
            check(Cursors.image(true, 32).getRGB(4, 8) != 0, "custom cursor drawn");
        });

        test("Phone scanner: HTTPS page and /scan need the pairing code", () -> {
            freshDb();
            as("staff");
            List<String> got = new ArrayList<>();
            try {
                File ks = File.createTempFile("scanner-", ".p12");
                Files.delete(ks.toPath());
                ks.deleteOnExit();
                System.setProperty("inventory.scanner.keystore", ks.getPath());
                PhoneScanner.start(0, code -> {
                    got.add(code);
                    return "Added " + code;
                });
                int port = PhoneScanner.port();
                javax.net.ssl.SSLContext trustAll = javax.net.ssl.SSLContext.getInstance("TLS");
                trustAll.init(null, new javax.net.ssl.TrustManager[] {new javax.net.ssl.X509TrustManager() {
                    public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) {}
                    public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) {}
                    public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
                }}, null);
                java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().sslContext(trustAll).build();
                String base = "https://localhost:" + port;
                var page = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/?k=" + PhoneScanner.token())).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
                eq(200, page.statusCode(), "page with pairing code");
                check(page.body().contains("BarcodeDetector") && page.body().contains("getUserMedia"), "camera scanner page");
                var denied = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/?k=000000x")).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
                eq(403, denied.statusCode(), "wrong pairing code refused");
                var scan = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/scan?k=" + PhoneScanner.token()))
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString("2000100000014")).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                eq(200, scan.statusCode(), "scan accepted");
                check(scan.body().contains("\"ok\":true") && scan.body().contains("Added 2000100000014"), "message back to phone");
                eq(List.of("2000100000014"), got, "code delivered to the app");
                var bad = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/scan?k=nope"))
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString("x")).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                eq(403, bad.statusCode(), "scan without pairing code refused");
                eq(1, got.size(), "refused scan not delivered");
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                PhoneScanner.stop();
            }
        });

        test("GUI: every JFrame page builds and loads for each role", () -> {
            freshDb();
            Map<String, Integer> expectedPages = Map.of("admin", 14, "manager", 13, "staff", 12);
            for (String r : new String[] {"admin", "manager", "staff"}) {
                as(r);
                MainFrame f = new MainFrame();
                try {
                    eq(expectedPages.get(r), f.pageTitles().size(), r + " page count");
                    for (String title : f.pageTitles()) f.refreshPage(title);
                    check(r.equals("admin") == f.pageTitles().contains("Users"), "Users page only for admin");
                    check(f.pageTitles().contains("AI Assistant"), "AI Assistant page for every role");
                } finally {
                    f.dispose();
                }
            }
            new LoginFrame().dispose();
        });
    }

    public static void main(String[] args) {
        System.setProperty("inventory.sound", "off");
        try {
            java.nio.file.Path inv = Files.createTempDirectory("invoices-");
            inv.toFile().deleteOnExit();
            System.setProperty("inventory.invoices", inv.toString());
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        int passed = 0;
        List<String> failed = new ArrayList<>();
        long t0 = System.currentTimeMillis();
        for (Map.Entry<String, Runnable> t : TESTS.entrySet()) {
            try {
                t.getValue().run();
                passed++;
                System.out.println("  PASS  " + t.getKey());
            } catch (Throwable e) {
                failed.add(t.getKey());
                System.out.println("  FAIL  " + t.getKey() + "\n        " + e);
            }
        }
        System.out.printf("%n%d passed, %d failed in %.1fs%n", passed, failed.size(), (System.currentTimeMillis() - t0) / 1000.0);
        System.exit(failed.isEmpty() ? 0 : 1);
    }
}
