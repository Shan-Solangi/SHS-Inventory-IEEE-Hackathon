package com.inventory;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * AI assistant brain (no Swing): keeps the conversation, describes the
 * inventory "tools" to the model, and runs the tools the model asks for.
 * Every tool goes through Session/Service, so the signed-in role's
 * permissions and workspace isolation apply to the AI exactly as to the UI.
 * Tools that change data only run after the user confirms.
 */
final class Assistant {
    /** Language-model transport: Groq in the app, a scripted fake in tests. */
    interface Llm {
        Map<String, Object> chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools);
    }

    /** Asks the human to approve a data-changing action; returns true to proceed. */
    interface Confirm {
        boolean ask(String action);
    }

    private static final int MAX_STEPS = 8;
    private static final String STOCK = "COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0)";

    private final Llm llm;
    private final List<Map<String, Object>> history = new ArrayList<>();
    /** True after a tool changed data (the UI refreshes pages and shows a toast). */
    boolean changedData;

    Assistant() {
        this((m, t) -> Groq.chat(m, t, 0.2));
    }

    Assistant(Llm llm) {
        this.llm = llm;
        reset();
    }

    void reset() {
        history.clear();
        history.add(Json.map("role", "system", "content", systemPrompt()));
    }

    static String systemPrompt() {
        return "You are Smart Inventory Assistant, built into a desktop inventory and stock management app.\n"
            + "Signed-in user: " + Session.name + " (role: " + Session.role + "). Today is " + LocalDate.now() + ".\n"
            + "Rules:\n"
            + "- Always use the tools to get real data. Never invent products, numbers, ids or prices.\n"
            + "- To find a product id, call search_products first.\n"
            + "- To record a sale, purchase or purchase order, call the matching tool directly; the app shows the user a "
            + "confirmation dialog, so do not ask for confirmation in chat. If the tool says it was cancelled, accept that.\n"
            + "- If a tool returns an error (for example a permission or stock error), explain it simply.\n"
            + "- Money is in the workspace currency; show amounts with 2 decimals.\n"
            + "- Answer in short plain text. Use '-' bullet lines for lists. Do not use markdown tables or headings.\n"
            + "- Keep answers under 150 words unless the user asks for detail.";
    }

    /** Sends one user message, runs any tools the model calls, and returns the final answer. */
    @SuppressWarnings("unchecked")
    String ask(String userText, Confirm confirm, Consumer<String> onTool) {
        // keep the request small: system prompt + the most recent turns (cut only at a user message)
        while (history.size() > 24) {
            history.remove(1);
            while (history.size() > 1 && !"user".equals(history.get(1).get("role"))) history.remove(1);
        }
        history.add(Json.map("role", "user", "content", userText));
        for (int step = 0; step < MAX_STEPS; step++) {
            Map<String, Object> msg = llm.chat(history, TOOLS);
            List<Object> calls = (List<Object>) msg.get("tool_calls");
            Map<String, Object> keep = Json.map("role", "assistant", "content", msg.get("content") == null ? "" : msg.get("content"));
            if (calls != null && !calls.isEmpty()) keep.put("tool_calls", calls);
            history.add(keep);
            if (calls == null || calls.isEmpty()) {
                Object c = msg.get("content");
                return c == null || c.toString().isBlank() ? "(no answer)" : clean(c.toString());
            }
            for (Object o : calls) {
                Map<String, Object> call = (Map<String, Object>) o;
                Map<String, Object> fn = (Map<String, Object>) call.get("function");
                String name = String.valueOf(fn.get("name"));
                Object rawArgs = fn.get("arguments");
                String result;
                try {
                    Map<String, Object> args = rawArgs == null || rawArgs.toString().isBlank()
                        ? Json.map() : rawArgs instanceof Map ? (Map<String, Object>) rawArgs : Json.object(rawArgs.toString());
                    if (onTool != null) onTool.accept(label(name));
                    result = Json.write(run(name, args, confirm));
                    if (writes(name) && !result.contains("\"cancelled\"")) changedData = true;
                } catch (AppException e) {
                    result = Json.write(Json.map("error", e.getMessage()));
                } catch (RuntimeException e) {
                    result = Json.write(Json.map("error", "Tool failed: " + e.getMessage()));
                }
                history.add(Json.map("role", "tool", "tool_call_id", call.get("id"), "name", name, "content", result));
            }
        }
        return "I could not finish that request in a few steps. Please try asking more specifically.";
    }

    /** Light clean-up of markdown the model may still produce. */
    static String clean(String s) {
        return s.replace((char) 0x202F, ' ').replace((char) 0x00A0, ' ').replace((char) 0x2011, '-').replace("**", "").replace("__", "").replaceAll("(?m)^#{1,6}\\s*", "").trim();
    }

    static String label(String tool) {
        return switch (tool) {
            case "dashboard_summary" -> "Reading dashboard KPIs";
            case "search_products" -> "Searching products";
            case "low_stock" -> "Checking low stock";
            case "reorder_suggestions" -> "Calculating reorder points";
            case "abc_analysis" -> "Running ABC analysis";
            case "sales_velocity" -> "Checking sales velocity";
            case "sales_report" -> "Reading sales report";
            case "list_suppliers" -> "Listing suppliers";
            case "purchase_orders" -> "Reading purchase orders";
            case "recent_activity" -> "Reading stock ledger";
            case "record_sale" -> "Preparing sale";
            case "record_purchase" -> "Preparing purchase";
            case "create_purchase_order" -> "Preparing purchase order";
            default -> tool;
        };
    }

    // ---------------- tool definitions ----------------

    private static Map<String, Object> prop(String type, String description) {
        return Json.map("type", type, "description", description);
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> props, String... required) {
        return Json.map("type", "function", "function", Json.map("name", name, "description", description,
            "parameters", Json.map("type", "object", "properties", props, "required", List.of(required))));
    }

    static final List<Map<String, Object>> TOOLS = List.of(
        tool("dashboard_summary", "Key numbers: active products, units in stock, stock value, low-stock count, 30-day sales, open purchase orders.", Json.map()),
        tool("search_products", "Find products by name, SKU, category or supplier (empty query lists all). Returns id, sku, price, stock, min threshold.",
            Json.map("query", prop("string", "Text to search for, or empty for all products"))),
        tool("low_stock", "Products whose stock is at or below their minimum threshold.", Json.map()),
        tool("reorder_suggestions", "Reorder point per product (avg daily demand x lead time + safety stock) with status and suggested order quantity.", Json.map()),
        tool("abc_analysis", "ABC classification by revenue over the last 90 days.", Json.map()),
        tool("sales_velocity", "Fast / slow / dead movers over the last 30 days.", Json.map()),
        tool("sales_report", "Revenue and units sold per product for the last N days, plus totals.",
            Json.map("days", prop("integer", "Number of days to look back, default 30"))),
        tool("list_suppliers", "All suppliers with contact details and how many products each supplies.", Json.map()),
        tool("purchase_orders", "Purchase orders with status, supplier and totals.",
            Json.map("status", prop("string", "Optional: draft, ordered, partially_received, received or cancelled"))),
        tool("recent_activity", "Latest stock ledger movements (purchases, sales, returns, receipts).",
            Json.map("limit", prop("integer", "How many movements, default 15"))),
        tool("record_sale", "Record a sale (reduces stock). The user is asked to confirm first.",
            Json.map("product_id", prop("integer", "Product id from search_products"),
                "quantity", prop("integer", "Units sold"),
                "unit_price", prop("number", "Optional price per unit; defaults to the list price")),
            "product_id", "quantity"),
        tool("record_purchase", "Record a stock purchase (increases stock). The user is asked to confirm first.",
            Json.map("product_id", prop("integer", "Product id from search_products"),
                "quantity", prop("integer", "Units bought"),
                "unit_price", prop("number", "Cost per unit"),
                "supplier_id", prop("integer", "Optional supplier id")),
            "product_id", "quantity", "unit_price"),
        tool("create_purchase_order", "Create a draft purchase order with one or more items. The user is asked to confirm first.",
            Json.map("supplier_id", prop("integer", "Supplier id from list_suppliers"),
                "items", Json.map("type", "array", "description", "Order lines",
                    "items", Json.map("type", "object", "properties", Json.map(
                        "product_id", prop("integer", "Product id"),
                        "quantity", prop("integer", "Units to order"),
                        "unit_price", prop("number", "Cost per unit")),
                        "required", List.of("product_id", "quantity", "unit_price"))),
                "notes", prop("string", "Optional notes")),
            "supplier_id", "items"));

    // ---------------- tool execution ----------------

    private static long longArg(Map<String, Object> a, String k) {
        Object v = a.get(k);
        if (v == null) throw new AppException("Missing " + k);
        return v instanceof Number n ? n.longValue() : Long.parseLong(v.toString().trim());
    }

    private static Double doubleArg(Map<String, Object> a, String k) {
        Object v = a.get(k);
        if (v == null || v.toString().isBlank()) return null;
        return v instanceof Number n ? n.doubleValue() : Double.parseDouble(v.toString().trim());
    }

    private static List<Map<String, Object>> rows(List<Object[]> data, String[] cols, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object[] r : data) {
            if (out.size() >= limit) break;
            Map<String, Object> m = Json.map();
            for (int i = 0; i < cols.length && i < r.length; i++) m.put(cols[i], r[i]);
            out.add(m);
        }
        return out;
    }

    private static Map<String, Object> product(long id) {
        Map<String, Object> p = Db.one("SELECT p.id, p.name, p.sku, p.unit_price, " + STOCK + " AS stock FROM products p WHERE p.id=? AND p.owner_id=?",
            id, Session.ownerId);
        if (p == null) throw new AppException("Product " + id + " not found in this workspace");
        return p;
    }

    @SuppressWarnings("unchecked")
    static Object run(String name, Map<String, Object> a, Confirm confirm) {
        long o = Session.ownerId;
        switch (name) {
            case "dashboard_summary": {
                Session.require("dashboard:view");
                String since = LocalDate.now().minusDays(29).toString();
                return Json.map(
                    "active_products", Db.num(Db.scalar("SELECT COUNT(*) FROM products WHERE owner_id=? AND is_active=1", o)),
                    "units_in_stock", Db.num(Db.scalar("SELECT COALESCE(SUM(" + STOCK + "),0) FROM products p WHERE p.owner_id=? AND p.is_active=1", o)),
                    "stock_value", Db.dbl(Db.scalar("SELECT ROUND(COALESCE(SUM(" + STOCK + " * p.unit_price),0),2) FROM products p WHERE p.owner_id=? AND p.is_active=1", o)),
                    "low_stock_products", Db.num(Db.scalar("SELECT COUNT(*) FROM products p WHERE p.owner_id=? AND p.is_active=1 AND " + STOCK + " <= p.min_threshold", o)),
                    "sales_revenue_30d", Db.dbl(Db.scalar("SELECT ROUND(COALESCE(SUM(quantity*unit_price),0),2) FROM sales WHERE owner_id=? AND sale_date>=?", o, since)),
                    "sales_count_30d", Db.num(Db.scalar("SELECT COUNT(*) FROM sales WHERE owner_id=? AND sale_date>=?", o, since)),
                    "open_purchase_orders", Db.num(Db.scalar("SELECT COUNT(*) FROM purchase_orders WHERE owner_id=? AND status IN ('draft','ordered','partially_received')", o)));
            }
            case "search_products": {
                Session.require("product:view");
                String q = "%" + String.valueOf(a.getOrDefault("query", "")).trim().toLowerCase() + "%";
                return Db.query("SELECT p.id, p.sku, p.name, c.name AS category, s.name AS supplier, s.id AS supplier_id, p.unit_price,"
                    + " " + STOCK + " AS stock, p.min_threshold, p.lead_time_days, CASE p.is_active WHEN 1 THEN 'active' ELSE 'inactive' END AS status"
                    + " FROM products p LEFT JOIN categories c ON c.id=p.category_id LEFT JOIN suppliers s ON s.id=p.supplier_id"
                    + " WHERE p.owner_id=? AND (lower(p.name) LIKE ? OR lower(p.sku) LIKE ? OR lower(COALESCE(c.name,'')) LIKE ?"
                    + " OR lower(COALESCE(s.name,'')) LIKE ?) ORDER BY p.name LIMIT 40", o, q, q, q, q);
            }
            case "low_stock": {
                Session.require("stock:view");
                return Db.query("SELECT p.id, p.sku, p.name, " + STOCK + " AS stock, p.min_threshold FROM products p"
                    + " WHERE p.owner_id=? AND p.is_active=1 AND " + STOCK + " <= p.min_threshold ORDER BY stock", o);
            }
            case "reorder_suggestions":
                Session.require("analytics:view");
                return rows(Analytics.reorder(), Analytics.REORDER_COLS, 40);
            case "abc_analysis":
                Session.require("analytics:view");
                return rows(Analytics.abc(), Analytics.ABC_COLS, 40);
            case "sales_velocity":
                Session.require("analytics:view");
                return rows(Analytics.velocity(), Analytics.VELOCITY_COLS, 40);
            case "sales_report": {
                Session.require("sale:view");
                long days = a.get("days") == null ? 30 : Math.max(1, Math.min(365, longArg(a, "days")));
                String since = LocalDate.now().minusDays(days - 1).toString();
                List<Map<String, Object>> by = Db.query("SELECT p.name, p.sku, SUM(s.quantity) AS units, ROUND(SUM(s.quantity*s.unit_price),2) AS revenue,"
                    + " COUNT(*) AS sales FROM sales s JOIN products p ON p.id=s.product_id WHERE s.owner_id=? AND s.sale_date>=?"
                    + " GROUP BY p.id ORDER BY revenue DESC", o, since);
                double total = by.stream().mapToDouble(r -> Db.dbl(r.get("revenue"))).sum();
                long units = by.stream().mapToLong(r -> Db.num(r.get("units"))).sum();
                return Json.map("days", days, "since", since, "total_revenue", Math.round(total * 100) / 100.0, "total_units", units, "by_product", by);
            }
            case "list_suppliers":
                Session.require("supplier:view");
                return Db.query("SELECT s.id, s.name, s.contact_person, s.phone, s.email,"
                    + " (SELECT COUNT(*) FROM products p WHERE p.supplier_id=s.id) AS products FROM suppliers s WHERE s.owner_id=? ORDER BY s.name", o);
            case "purchase_orders": {
                Session.require("purchase_order:view");
                String st = a.get("status") == null ? "" : a.get("status").toString().trim();
                return Db.query("SELECT po.id, po.po_number, s.name AS supplier, po.status, po.order_date, po.expected_date, po.total_amount,"
                    + " (SELECT COUNT(*) FROM po_items i WHERE i.purchase_order_id=po.id) AS items FROM purchase_orders po"
                    + " JOIN suppliers s ON s.id=po.supplier_id WHERE po.owner_id=? AND (?='' OR po.status=?) ORDER BY po.id DESC LIMIT 30", o, st, st);
            }
            case "recent_activity": {
                Session.require("stock:view");
                long limit = a.get("limit") == null ? 15 : Math.max(1, Math.min(50, longArg(a, "limit")));
                return Db.query("SELECT m.movement_date AS date, p.name AS product, m.movement_type AS type, m.quantity, m.reference_type, m.notes"
                    + " FROM stock_movements m JOIN products p ON p.id=m.product_id WHERE m.owner_id=? ORDER BY m.id DESC LIMIT ?", o, limit);
            }
            case "record_sale": {
                Session.require("sale:write");
                long pid = longArg(a, "product_id");
                long qty = longArg(a, "quantity");
                Double price = doubleArg(a, "unit_price");
                Map<String, Object> p = product(pid);
                double unit = price == null ? Db.dbl(p.get("unit_price")) : price;
                String text = String.format("Record a SALE of %d x %s (%s) at %.2f each = %.2f?%nStock now: %d", qty, p.get("name"), p.get("sku"),
                    unit, unit * qty, Db.num(p.get("stock")));
                if (!confirm.ask(text)) return Json.map("status", "cancelled", "message", "The user cancelled the sale.");
                long id = Service.recordSale(pid, qty, price, Ui.today(), "AI-assistant", "Recorded via AI assistant");
                return Json.map("status", "recorded", "sale_id", id, "product", p.get("name"), "quantity", qty, "unit_price", unit,
                    "stock_after", Db.num(product(pid).get("stock")));
            }
            case "record_purchase": {
                Session.require("purchase:write");
                long pid = longArg(a, "product_id");
                long qty = longArg(a, "quantity");
                Double price = doubleArg(a, "unit_price");
                if (price == null) throw new AppException("unit_price is required for a purchase");
                Long sup = a.get("supplier_id") == null ? null : longArg(a, "supplier_id");
                Map<String, Object> p = product(pid);
                String text = String.format("Record a PURCHASE of %d x %s (%s) at %.2f each = %.2f?%nStock now: %d", qty, p.get("name"), p.get("sku"),
                    price, price * qty, Db.num(p.get("stock")));
                if (!confirm.ask(text)) return Json.map("status", "cancelled", "message", "The user cancelled the purchase.");
                long id = Service.recordPurchase(pid, sup, qty, price, Ui.today(), "AI-assistant", "Recorded via AI assistant");
                return Json.map("status", "recorded", "purchase_id", id, "product", p.get("name"), "quantity", qty,
                    "stock_after", Db.num(product(pid).get("stock")));
            }
            case "create_purchase_order": {
                Session.require("purchase_order:write");
                long sup = longArg(a, "supplier_id");
                Map<String, Object> s = Db.one("SELECT name FROM suppliers WHERE id=? AND owner_id=?", sup, o);
                if (s == null) throw new AppException("Supplier " + sup + " not found in this workspace");
                Object itemsObj = a.get("items");
                if (!(itemsObj instanceof List<?> items) || items.isEmpty()) throw new AppException("At least one item is required");
                StringBuilder text = new StringBuilder("Create a DRAFT purchase order for " + s.get("name") + ":\n");
                double total = 0;
                List<long[]> lines = new ArrayList<>();
                List<Double> prices = new ArrayList<>();
                for (Object it : items) {
                    Map<String, Object> line = (Map<String, Object>) it;
                    long pid = longArg(line, "product_id");
                    long qty = longArg(line, "quantity");
                    Double price = doubleArg(line, "unit_price");
                    if (price == null) throw new AppException("unit_price is required for every item");
                    Map<String, Object> p = product(pid);
                    text.append(String.format("- %d x %s at %.2f%n", qty, p.get("name"), price));
                    total += qty * price;
                    lines.add(new long[] {pid, qty});
                    prices.add(price);
                }
                text.append(String.format("Total: %.2f", total));
                if (!confirm.ask(text.toString())) return Json.map("status", "cancelled", "message", "The user cancelled the purchase order.");
                String number = "PO-AI-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMdd-HHmmss"));
                String notes = a.get("notes") == null ? "Drafted by AI assistant" : a.get("notes").toString();
                long po = Service.createPo(number, sup, Ui.today(), null, notes);
                for (int i = 0; i < lines.size(); i++) Service.addPoItem(po, lines.get(i)[0], lines.get(i)[1], prices.get(i));
                return Json.map("status", "created", "purchase_order_id", po, "po_number", number, "supplier", s.get("name"),
                    "total", Math.round(total * 100) / 100.0, "next_step", "Open Purchase Orders and click Mark ordered when ready.");
            }
            default:
                throw new AppException("Unknown tool " + name);
        }
    }

    static boolean writes(String tool) {
        return tool.startsWith("record_") || tool.startsWith("create_");
    }
}
