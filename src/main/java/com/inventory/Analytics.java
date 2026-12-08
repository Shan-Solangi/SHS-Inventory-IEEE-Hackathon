package com.inventory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reorder points, ABC, fast/slow/dead and trends (rules: docs/rules.md, app/services/analytics_service.py). */
final class Analytics {
    private Analytics() {}

    static final String[] REORDER_COLS = {"id", "sku", "product", "stock", "min", "demand_per_day",
        "lead_days", "safety", "reorder_at", "basis", "status", "order_qty"};
    static final String[] ABC_COLS = {"id", "sku", "product", "revenue", "share_%", "cumulative_%", "class"};
    static final String[] VELOCITY_COLS = {"id", "sku", "product", "net_units_sold_30d", "stock", "classification"};

    /** Per-product stock, net units sold (sales minus returns) and sales revenue since a date. */
    static List<Map<String, Object>> productStats(String since) {
        return Db.query("SELECT p.id, p.sku, p.name, p.unit_price, p.min_threshold, p.lead_time_days, p.safety_stock,"
            + " COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0) AS stock,"
            + " COALESCE((SELECT -SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id"
            + "   AND m.movement_type IN ('sale_out','return_in') AND m.movement_date>=?),0) AS net_sold,"
            + " COALESCE((SELECT SUM(quantity*unit_price) FROM sales s WHERE s.product_id=p.id AND s.sale_date>=?),0) AS revenue"
            + " FROM products p WHERE p.owner_id=? AND p.is_active=1 ORDER BY p.name", since, since, Session.ownerId);
    }

    /** reorder_point = ceil(avg_daily_demand x lead_time + safety_stock); fallback min_threshold x 2. */
    static long reorderPoint(long netSold90, Long leadTime, long safety, long minThreshold) {
        if (netSold90 <= 0 || leadTime == null || leadTime <= 0) return minThreshold * 2;
        return (long) Math.ceil(netSold90 / 90.0 * leadTime + safety);
    }

    static List<Object[]> reorder() {
        List<Object[]> rows = new ArrayList<>();
        for (Map<String, Object> p : productStats(LocalDate.now().minusDays(89).toString())) {
            long net = Db.num(p.get("net_sold"));
            long min = Db.num(p.get("min_threshold"));
            Object leadObj = p.get("lead_time_days");
            Long lead = leadObj == null ? null : Db.num(leadObj);
            long rp = reorderPoint(net, lead, Db.num(p.get("safety_stock")), min);
            boolean fallback = net <= 0 || lead == null || lead <= 0;
            long stock = Db.num(p.get("stock"));
            String status = stock <= min ? "LOW STOCK" : stock <= rp ? "Reorder" : "OK";
            long suggest = stock <= rp ? Math.max(rp * 2 - stock, 1) : 0;
            rows.add(new Object[] {p.get("id"), p.get("sku"), p.get("name"), stock, min, Math.round(net / 90.0 * 100) / 100.0,
                leadObj, p.get("safety_stock"), rp, fallback ? "fallback" : "formula", status, suggest});
        }
        rows.sort(Comparator.comparingInt((Object[] r) -> "LOW STOCK".equals(r[10]) ? 0 : "Reorder".equals(r[10]) ? 1 : 2));
        return rows;
    }

    /** A while the cumulative share before the product is under 80%, B under 95%, else C. */
    static List<Object[]> abc() {
        List<Map<String, Object>> stats = productStats(LocalDate.now().minusDays(89).toString());
        stats.sort(Comparator.comparingDouble((Map<String, Object> m) -> -Db.dbl(m.get("revenue"))));
        double total = stats.stream().mapToDouble(m -> Db.dbl(m.get("revenue"))).sum();
        double cum = 0;
        List<Object[]> rows = new ArrayList<>();
        for (Map<String, Object> p : stats) {
            double rev = Db.dbl(p.get("revenue"));
            String cls = "C";
            double share = 0;
            if (total > 0 && rev > 0) {
                double before = cum / total;
                share = rev / total;
                cum += rev;
                cls = before < 0.80 ? "A" : before < 0.95 ? "B" : "C";
            }
            rows.add(new Object[] {p.get("id"), p.get("sku"), p.get("name"), Math.round(rev * 100) / 100.0,
                Math.round(share * 10000) / 100.0, total > 0 ? Math.round(cum / total * 10000) / 100.0 : 0.0, cls});
        }
        return rows;
    }

    static List<Object[]> velocity() {
        List<Map<String, Object>> s30 = productStats(LocalDate.now().minusDays(29).toString());
        double avg = s30.stream().mapToLong(m -> Db.num(m.get("net_sold"))).filter(n -> n > 0).average().orElse(0);
        List<Object[]> rows = new ArrayList<>();
        for (Map<String, Object> p : s30) {
            long net = Db.num(p.get("net_sold"));
            long stock = Db.num(p.get("stock"));
            String cls = net <= 0 ? (stock > 0 ? "dead" : "no_stock") : net >= avg ? "fast" : "slow";
            rows.add(new Object[] {p.get("id"), p.get("sku"), p.get("name"), net, stock, cls});
        }
        return rows;
    }

    /** Revenue per day for the last n days (oldest first, zero-filled) for the dashboard chart. */
    static LinkedHashMap<LocalDate, Double> dailyRevenue(int days) {
        LinkedHashMap<LocalDate, Double> out = new LinkedHashMap<>();
        LocalDate start = LocalDate.now().minusDays(days - 1L);
        for (int i = 0; i < days; i++) out.put(start.plusDays(i), 0.0);
        for (Map<String, Object> r : Db.query("SELECT sale_date, SUM(quantity*unit_price) AS rev FROM sales"
                + " WHERE owner_id=? AND sale_date>=? GROUP BY sale_date", Session.ownerId, start.toString())) {
            out.computeIfPresent(LocalDate.parse((String) r.get("sale_date")), (k, v) -> Db.dbl(r.get("rev")));
        }
        return out;
    }
}
