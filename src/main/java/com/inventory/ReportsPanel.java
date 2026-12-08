package com.inventory;

import java.awt.BorderLayout;
import java.time.LocalDate;
import javax.swing.JTabbedPane;
import javax.swing.JTable;

/** Analytics (replaces app/ui/reports.py). Rules: docs/rules.md. */
class ReportsPanel extends Page {
    private final JTabbedPane tabs = new JTabbedPane();
    private final JTable abc = Ui.table();
    private final JTable velocity = Ui.table();
    private final JTable trend = Ui.table();

    ReportsPanel() {
        super("Reports", "Reorder points, ABC analysis, stock velocity and sales trend");
        actions(when("export:view", Theme.secondary("Export PDF", () -> export(true))),
            when("export:view", Theme.secondary("Export CSV", () -> export(false))));
        tabs.putClientProperty("JTabbedPane.tabType", "card");
        tabs.addTab("Reorder recommendations", tableCard(table, "Reorder at = demand per day x lead days + safety  (fallback: min x 2)"));
        tabs.addTab("ABC analysis", tableCard(abc, "Revenue over the last 90 days: A = top 80%, B = next 15%, C = rest"));
        tabs.addTab("Fast / slow / dead", tableCard(velocity, "Net units sold in the last 30 days"));
        tabs.addTab("Sales trend", tableCard(trend, "Daily sales, last 90 days"));
        add(tabs, BorderLayout.CENTER);
    }

    private void export(boolean pdf) {
        JTable[] all = {table, abc, velocity, trend};
        String[] names = {"reorder", "abc_analysis", "stock_velocity", "sales_trend"};
        int i = tabs.getSelectedIndex();
        if (pdf) Ui.exportPdf(this, all[i], names[i], tabs.getTitleAt(i));
        else Ui.exportCsv(this, all[i], names[i]);
    }

    @Override
    public void refresh() {
        table.setModel(Ui.model(Analytics.REORDER_COLS, Analytics.reorder()));
        abc.setModel(Ui.model(Analytics.ABC_COLS, Analytics.abc()));
        velocity.setModel(Ui.model(Analytics.VELOCITY_COLS, Analytics.velocity()));
        trend.setModel(Db.model("SELECT sale_date AS date, COUNT(*) AS sales, SUM(quantity) AS units,"
            + " ROUND(SUM(quantity*unit_price),2) AS revenue FROM sales WHERE owner_id=? AND sale_date>=?"
            + " GROUP BY sale_date ORDER BY sale_date DESC", Session.ownerId, LocalDate.now().minusDays(89).toString()));
    }
}
