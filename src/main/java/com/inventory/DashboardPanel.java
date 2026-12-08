package com.inventory;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;

/** KPIs, revenue chart, low-stock alerts and recent activity (replaces app/ui/dashboard.py). */
class DashboardPanel extends Page {
    private final JPanel kpis = new JPanel(new GridLayout(1, 6, 14, 0));
    private final JTable low = Ui.table();
    private final JTable recent = Ui.table();
    private final Chart chart = new Chart();

    DashboardPanel() {
        super("Dashboard", Session.greeting() + "  |  today's overview of your workspace");
        actions(Theme.primary("AI insights", () -> AiFeatures.show(this, "AI business insights",
            "Health score, highlights, risks and actions from your live data", AiFeatures::insights)));
        kpis.setOpaque(false);
        recent.putClientProperty("signed", true);

        Theme.Card chartCard = new Theme.Card(new BorderLayout(0, 8), 16);
        chartCard.add(Theme.label("Revenue, last 14 days", Font.BOLD, 15, Theme.text()), BorderLayout.NORTH);
        chartCard.add(chart, BorderLayout.CENTER);

        JPanel middle = new JPanel(new GridLayout(1, 2, 16, 0));
        middle.setOpaque(false);
        middle.add(chartCard);
        middle.add(tableCard(low, "Low-stock alerts"));

        JPanel center = new JPanel(new GridLayout(2, 1, 0, 16));
        center.setOpaque(false);
        center.add(middle);
        center.add(tableCard(recent, "Recent stock activity"));

        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setOpaque(false);
        body.add(kpis, BorderLayout.NORTH);
        body.add(center, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);
    }

    private static JComponent kpi(String label, double value, String format, String hint, Color accent) {
        Theme.Card c = new Theme.Card(new BorderLayout(), 0) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(accent);
                g2.fillRoundRect(0, 10, 4, getHeight() - 20, 4, 4);
                g2.dispose();
            }
        };
        c.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 14));
        JPanel col = new JPanel();
        col.setOpaque(false);
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.add(Theme.label(label.toUpperCase(), Font.BOLD, 11, Theme.subtle()));
        col.add(Box.createVerticalStrut(6));
        Anim.CountLabel number = new Anim.CountLabel();
        number.setFont(Theme.font(Font.BOLD, 26));
        number.setForeground(Theme.text());
        number.countTo(value, format);
        col.add(number);
        col.add(Box.createVerticalStrut(2));
        col.add(Theme.label(hint, Font.PLAIN, 12, Theme.subtle()));
        c.add(col, BorderLayout.CENTER);
        return c;
    }

    @Override
    public void refresh() {
        long o = Session.ownerId;
        String since30 = LocalDate.now().minusDays(29).toString();
        String stockSql = "COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0)";
        long products = Db.num(Db.scalar("SELECT COUNT(*) FROM products WHERE owner_id=? AND is_active=1", o));
        long units = Db.num(Db.scalar("SELECT COALESCE(SUM(" + stockSql + "),0) FROM products p WHERE p.owner_id=? AND p.is_active=1", o));
        double value = Db.dbl(Db.scalar("SELECT COALESCE(SUM(" + stockSql + " * p.unit_price),0) FROM products p WHERE p.owner_id=? AND p.is_active=1", o));
        long lowCount = Db.num(Db.scalar("SELECT COUNT(*) FROM products p WHERE p.owner_id=? AND p.is_active=1 AND " + stockSql + " <= p.min_threshold", o));
        double revenue = Db.dbl(Db.scalar("SELECT COALESCE(SUM(quantity*unit_price),0) FROM sales WHERE owner_id=? AND sale_date>=?", o, since30));
        long orders = Db.num(Db.scalar("SELECT COUNT(*) FROM sales WHERE owner_id=? AND sale_date>=?", o, since30));
        long openPo = Db.num(Db.scalar("SELECT COUNT(*) FROM purchase_orders WHERE owner_id=? AND status IN ('draft','ordered','partially_received')", o));

        kpis.removeAll();
        kpis.add(kpi("Active products", products, "%,d", "in catalogue", Theme.ACCENT));
        kpis.add(kpi("Units in stock", units, "%,d", "across all products", Theme.INFO));
        kpis.add(kpi("Stock value", value, "%,.0f", "at list price", Theme.PURPLE));
        kpis.add(kpi("Low stock", lowCount, "%,d", lowCount == 0 ? "all good" : "need attention", lowCount == 0 ? Theme.SUCCESS : Theme.DANGER));
        kpis.add(kpi("Sales, 30 days", revenue, "%,.0f", orders + " sales", Theme.SUCCESS));
        kpis.add(kpi("Open POs", openPo, "%,d", "awaiting delivery", Theme.WARNING));
        kpis.revalidate();
        kpis.repaint();

        chart.setData(Analytics.dailyRevenue(14));
        low.setModel(Db.model("SELECT p.id, p.sku, p.name AS product, " + stockSql + " AS stock, p.min_threshold,"
            + " 'LOW STOCK' AS status FROM products p WHERE p.owner_id=? AND p.is_active=1 AND " + stockSql + " <= p.min_threshold"
            + " ORDER BY stock", o));
        recent.setModel(Db.model("SELECT m.id, m.movement_date AS date, p.name AS product, m.movement_type AS type, m.quantity"
            + " FROM stock_movements m JOIN products p ON p.id=m.product_id WHERE m.owner_id=? ORDER BY m.id DESC LIMIT 30", o));
    }

    /** Simple bar chart drawn with Java2D: no chart library needed. */
    static final class Chart extends JComponent {
        private final List<String> labels = new ArrayList<>();
        private final List<Double> values = new ArrayList<>();
        private double grow = 1;
        private int hoverIndex = -1;

        Chart() {
            setPreferredSize(new Dimension(300, 180));
            addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
                @Override
                public void mouseMoved(java.awt.event.MouseEvent e) {
                    int n = values.size();
                    double slot = (getWidth() - 64) / (double) Math.max(n, 1);
                    int i = (int) ((e.getX() - 56) / slot);
                    int next = e.getX() >= 56 && i >= 0 && i < n ? i : -1;
                    if (next != hoverIndex) {
                        hoverIndex = next;
                        repaint();
                    }
                }
            });
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    hoverIndex = -1;
                    repaint();
                }
            });
        }

        void setData(Map<LocalDate, Double> data) {
            labels.clear();
            values.clear();
            DateTimeFormatter f = DateTimeFormatter.ofPattern("d MMM");
            data.forEach((d, v) -> {
                labels.add(d.format(f));
                values.add(v);
            });
            Anim.run(900, p -> {
                grow = p;
                repaint();
            }, null);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            int left = 56, bottom = 24, top = 10, right = 8;
            double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
            double scale = niceMax(max);
            g2.setFont(Theme.font(Font.PLAIN, 11));
            FontMetrics fm = g2.getFontMetrics();
            int plotH = h - top - bottom;
            for (int i = 0; i <= 4; i++) {
                int y = top + plotH - plotH * i / 4;
                g2.setColor(Theme.line());
                g2.drawLine(left, y, w - right, y);
                g2.setColor(Theme.subtle());
                String t = String.format("%,.0f", scale * i / 4);
                g2.drawString(t, left - 8 - fm.stringWidth(t), y + fm.getAscent() / 2 - 1);
            }
            int n = values.size();
            if (n == 0) {
                g2.dispose();
                return;
            }
            double slot = (w - left - right) / (double) n;
            int bw = (int) Math.max(4, slot * 0.6);
            for (int i = 0; i < n; i++) {
                int x = (int) (left + slot * i + (slot - bw) / 2);
                // bars grow one after another
                double local = Math.max(0, Math.min(1, grow * 1.6 - i * 0.6 / n));
                int bh = scale == 0 ? 0 : (int) Math.round(values.get(i) / scale * plotH * Anim.easeOut(local));
                int by = top + plotH - Math.max(bh, 2);
                if (values.get(i) > 0) {
                    g2.setPaint(new java.awt.GradientPaint(0, by, i == hoverIndex ? new Color(0x818CF8) : new Color(0x6366F1),
                        0, top + plotH, i == hoverIndex ? Theme.ACCENT : new Color(0x4338CA)));
                } else {
                    g2.setColor(Theme.line());
                }
                g2.fillRoundRect(x, by, bw, Math.max(bh, 2), 6, 6);
                if (i == hoverIndex && values.get(i) > 0) {
                    String tip = labels.get(i) + ":  " + String.format("%,.2f", values.get(i));
                    int tw = fm.stringWidth(tip) + 16;
                    int tx = Math.max(left, Math.min(x + bw / 2 - tw / 2, w - right - tw));
                    int ty = Math.max(0, by - 30);
                    g2.setColor(new Color(0x111827));
                    g2.fillRoundRect(tx, ty, tw, 22, 8, 8);
                    g2.setColor(Color.WHITE);
                    g2.drawString(tip, tx + 8, ty + 15);
                }
                if (i % 2 == (n - 1) % 2) {
                    g2.setColor(Theme.subtle());
                    String l = labels.get(i);
                    g2.drawString(l, (int) (left + slot * i + (slot - fm.stringWidth(l)) / 2), h - 6);
                }
            }
            if (max == 0) {
                g2.setColor(Theme.subtle());
                String msg = "No sales in this period";
                g2.drawString(msg, left + (w - left - fm.stringWidth(msg)) / 2, top + plotH / 2);
            }
            g2.dispose();
        }

        private static double niceMax(double v) {
            if (v <= 0) return 100;
            double mag = Math.pow(10, Math.floor(Math.log10(v)));
            for (double m : new double[] {1, 2, 2.5, 5, 10}) {
                if (m * mag >= v) return m * mag;
            }
            return 10 * mag;
        }
    }
}
