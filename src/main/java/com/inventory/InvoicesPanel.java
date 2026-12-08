package com.inventory;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

/** Invoices: generate a new one (sells the items and opens the PDF), open, print or re-save. */
class InvoicesPanel extends Page {
    InvoicesPanel() {
        super("Invoices", "Generate, open and print PDF invoices");
        actions(Theme.secondary("Print", () -> print(this, Invoice.save(Ui.requireSelected(table, "invoice")))),
            Theme.secondary("Open PDF", () -> Invoice.open(Invoice.save(Ui.requireSelected(table, "invoice")))),
            when("sale:write", Theme.secondary("From a sale", this::fromSale)),
            when("sale:write", Theme.primary("+  Generate invoice", this::generate)));
        tableBody("All invoices");
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    try {
                        Invoice.open(Invoice.save(Ui.requireSelected(table, "invoice")));
                    } catch (Exception ex) {
                        Ui.error(InvoicesPanel.this, ex);
                    }
                }
            }
        });
    }

    @Override
    public void refresh() {
        load("SELECT i.id, i.invoice_number, i.invoice_date AS date, COALESCE(i.customer_name, 'Walk-in customer') AS customer,"
            + " (SELECT COUNT(*) FROM invoice_items it WHERE it.invoice_id=i.id) AS items,"
            + " (SELECT SUM(quantity) FROM invoice_items it WHERE it.invoice_id=i.id) AS units, i.total_amount, u.full_name AS served_by"
            + " FROM invoices i JOIN users u ON u.id=i.created_by WHERE i.owner_id=? ORDER BY i.id DESC", Session.ownerId);
    }

    /** Selects the invoice row and opens its freshly written PDF. */
    private void finish(long invoiceId) {
        File pdf = Invoice.save(invoiceId);
        refresh();
        for (int i = 0; i < table.getRowCount(); i++) {
            if (((Number) table.getValueAt(i, 0)).longValue() == invoiceId) table.setRowSelectionInterval(i, i);
        }
        Anim.toast(this, "Invoice " + pdf.getName().replace(".pdf", "") + " generated");
        Invoice.open(pdf);
    }

    /** Invoice for one existing sale (uses the sale already recorded, so stock is not changed again). */
    private void fromSale() {
        Session.require("sale:write");
        List<Ui.Item> sales = Ui.items(false, "SELECT s.id, s.sale_date || '   ' || p.name || '   x' || s.quantity || '   = '"
            + " || printf('%.2f', s.quantity*s.unit_price) FROM sales s JOIN products p ON p.id=s.product_id"
            + " WHERE s.owner_id=? AND s.id NOT IN (SELECT sale_id FROM invoice_items) ORDER BY s.id DESC LIMIT 200", Session.ownerId);
        if (sales.isEmpty()) throw new AppException("Every sale already has an invoice");
        Ui.Form f = new Ui.Form().combo("Sale", sales, null).text("Customer (optional)", "");
        if (!f.show(this, "Invoice from a sale")) return;
        Long sale = f.id("Sale");
        if (sale == null) throw new AppException("Choose a sale");
        finish(Service.invoiceForSale(sale, f.str("Customer (optional)")));
    }

    /** Builds an invoice from chosen products: records the sales (one transaction) and opens the PDF. */
    private void generate() {
        Session.require("sale:write");
        List<Map<String, Object>> products = Db.query("SELECT p.id, p.sku, p.name, p.unit_price,"
            + " COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0) AS stock"
            + " FROM products p WHERE p.owner_id=? AND p.is_active=1 ORDER BY p.name", Session.ownerId);
        if (products.isEmpty()) throw new AppException("No active products to invoice");

        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(this), "Generate invoice", JDialog.ModalityType.APPLICATION_MODAL);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));

        JTextField customer = new JTextField(22);
        customer.putClientProperty("JTextField.placeholderText", "Walk-in customer");
        List<Ui.Item> items = new ArrayList<>();
        for (Map<String, Object> p : products) {
            items.add(new Ui.Item(Db.num(p.get("id")), p.get("sku") + " - " + p.get("name") + "   (" + Invoice.money(Db.dbl(p.get("unit_price")))
                + ", stock " + p.get("stock") + ")"));
        }
        JComboBox<Ui.Item> product = new JComboBox<>(items.toArray(new Ui.Item[0]));
        JSpinner qty = new JSpinner(new SpinnerNumberModel(1, 1, 100000, 1));
        JTextField price = new JTextField(8);
        price.putClientProperty("JTextField.placeholderText", "list price");

        DefaultTableModel lines = new DefaultTableModel(new String[] {"id", "sku", "product", "quantity", "unit_price", "line_total"}, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int c) {
                return c == 0 || c == 3 ? Long.class : c >= 4 ? Double.class : String.class;
            }
        };
        JTable lineTable = Ui.table();
        lineTable.setModel(lines);
        JLabel total = Theme.label("Total  0.00", Font.BOLD, 20, Theme.text());
        Runnable recalc = () -> {
            double t = 0;
            for (int i = 0; i < lines.getRowCount(); i++) t += ((Number) lines.getValueAt(i, 5)).doubleValue();
            total.setText("Total  " + Invoice.money(t));
        };
        lines.addTableModelListener(e -> recalc.run());

        Runnable addLine = () -> {
            Ui.Item it = (Ui.Item) product.getSelectedItem();
            Map<String, Object> p = products.stream().filter(x -> Db.num(x.get("id")) == it.id()).findFirst().orElseThrow();
            long q = ((Number) qty.getValue()).longValue();
            double unit = price.getText().isBlank() ? Db.dbl(p.get("unit_price")) : Ui.nonNegative(price.getText(), "Unit price");
            long already = 0;
            int row = -1;
            for (int i = 0; i < lines.getRowCount(); i++) {
                if (((Number) lines.getValueAt(i, 0)).longValue() == it.id() && ((Number) lines.getValueAt(i, 4)).doubleValue() == unit) row = i;
                if (((Number) lines.getValueAt(i, 0)).longValue() == it.id()) already += ((Number) lines.getValueAt(i, 3)).longValue();
            }
            long stock = Db.num(p.get("stock"));
            if (already + q > stock) throw new AppException("Only " + stock + " of " + p.get("name") + " in stock");
            if (row >= 0) {
                long nq = ((Number) lines.getValueAt(row, 3)).longValue() + q;
                lines.setValueAt(nq, row, 3);
                lines.setValueAt(Math.round(nq * unit * 100) / 100.0, row, 5);
            } else {
                lines.addRow(new Object[] {it.id(), p.get("sku"), p.get("name"), q, unit, Math.round(q * unit * 100) / 100.0});
            }
            qty.setValue(1);
            price.setText("");
            Sound.click();
        };

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridy = 0;
        form.add(Theme.label("Customer", Font.BOLD, 13, Theme.text()), g);
        g.gridwidth = 3;
        form.add(customer, g);
        g.gridwidth = 1;
        g.gridy = 1;
        form.add(Theme.label("Product", Font.BOLD, 13, Theme.text()), g);
        g.weightx = 1;
        form.add(product, g);
        g.weightx = 0;
        form.add(Theme.label("Qty", Font.BOLD, 13, Theme.text()), g);
        form.add(qty, g);
        form.add(Theme.label("Price", Font.BOLD, 13, Theme.text()), g);
        form.add(price, g);
        form.add(Theme.secondary("Add line", addLine), g);

        JPanel head = new JPanel(new BorderLayout(0, 10));
        head.add(Theme.label("Generate invoice", Font.BOLD, 20, Theme.text()), BorderLayout.NORTH);
        head.add(form, BorderLayout.CENTER);
        root.add(head, BorderLayout.NORTH);
        root.add(Ui.scroll(lineTable), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(total, BorderLayout.WEST);
        bottom.add(Ui.bar(
            Theme.danger("Remove line", () -> {
                int r = lineTable.getSelectedRow();
                if (r < 0) throw new AppException("Select a line first");
                lines.removeRow(lineTable.convertRowIndexToModel(r));
            }),
            Theme.secondary("Cancel", d::dispose),
            Theme.primary("Generate & open PDF", () -> {
                if (lines.getRowCount() == 0) throw new AppException("Add at least one line");
                List<Service.CartLine> cart = new ArrayList<>();
                for (int i = 0; i < lines.getRowCount(); i++) {
                    cart.add(new Service.CartLine(((Number) lines.getValueAt(i, 0)).longValue(), ((Number) lines.getValueAt(i, 3)).longValue(),
                        ((Number) lines.getValueAt(i, 4)).doubleValue()));
                }
                long id = Service.checkout(customer.getText(), cart);
                d.dispose();
                finish(id);
            })), BorderLayout.EAST);
        bottom.add(Theme.label("Generating records the sale and takes the items out of stock.", Font.ITALIC, 12, Theme.subtle()),
            BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);

        d.setContentPane(root);
        d.setSize(new Dimension(860, 560));
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }

    /** Sends a PDF to the default printer through the system's PDF app; falls back to opening it. */
    static void print(Component parent, File pdf) {
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.PRINT)) {
                java.awt.Desktop.getDesktop().print(pdf);
                Anim.toast(parent, "Sent " + pdf.getName() + " to the printer");
                return;
            }
        } catch (Exception ignored) {
            // no PDF print handler: open it instead
        }
        Invoice.open(pdf);
        Anim.toast(parent, "Opened " + pdf.getName() + ": print it from the viewer", Theme.INFO);
    }
}
