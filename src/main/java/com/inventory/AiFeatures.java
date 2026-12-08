package com.inventory;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Window;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/** One-click AI features: dashboard business insights and supplier e-mail drafts for purchase orders. */
final class AiFeatures {
    private AiFeatures() {}

    /** Live workspace snapshot (only the parts the signed-in role may read) for the insights prompt. */
    static Map<String, Object> snapshot() {
        Map<String, Object> m = Json.map();
        for (String tool : List.of("dashboard_summary", "low_stock", "reorder_suggestions", "abc_analysis", "sales_velocity", "sales_report")) {
            try {
                m.put(tool, Assistant.run(tool, Json.map("days", 30), a -> false));
            } catch (AppException e) {
                m.put(tool, "not available for this role");
            }
        }
        return m;
    }

    static String insights() {
        String system = "You are a sharp retail operations analyst. Write for a busy shop owner. Plain text only, no markdown symbols.";
        String user = "Here is a live JSON snapshot of my inventory workspace (today is " + java.time.LocalDate.now() + "):\n"
            + Json.write(snapshot()) + "\n\nWrite a short business brief with exactly these sections:\n"
            + "HEALTH SCORE: a number out of 100 and one sentence why.\n"
            + "HIGHLIGHTS: 3 lines starting with '- '.\n"
            + "RISKS: 3 lines starting with '- ' (stock-outs, dead stock, slow sellers).\n"
            + "ACTIONS THIS WEEK: 3 numbered, specific actions with product names and quantities.\n"
            + "Use only numbers from the data. Under 220 words.";
        return Assistant.clean(Groq.complete(system, user));
    }

    static String supplierEmail(long poId) {
        Session.require("purchase_order:view");
        Map<String, Object> po = Db.one("SELECT po.*, s.name AS supplier, s.contact_person, s.email AS supplier_email FROM purchase_orders po"
            + " JOIN suppliers s ON s.id=po.supplier_id WHERE po.id=? AND po.owner_id=?", poId, Session.ownerId);
        if (po == null) throw new AppException("Purchase order not found");
        List<Map<String, Object>> items = Db.query("SELECT p.name, p.sku, i.quantity_ordered, i.quantity_received, i.unit_price"
            + " FROM po_items i JOIN products p ON p.id=i.product_id WHERE i.purchase_order_id=? AND i.owner_id=?", poId, Session.ownerId);
        if (items.isEmpty()) throw new AppException("Add at least one item to the purchase order first");
        String user = "Write a professional, friendly e-mail to our supplier about this purchase order.\n"
            + "Purchase order: " + Json.write(po) + "\nItems: " + Json.write(items) + "\n"
            + "Sender: " + Session.name + " (" + Session.email + ").\n"
            + "If status is draft or ordered: place/confirm the order and ask them to confirm the delivery date. "
            + "If partially_received: thank them and politely chase the remaining quantities. "
            + "Start with 'Subject: ...' then the body. List items as '- qty x name (SKU) @ price'. Plain text, under 180 words.";
        return Assistant.clean(Groq.complete("You write clear business e-mails for a small inventory team.", user));
    }

    /** Opens a dialog that shows an animated progress bar, runs the AI work in the background, then shows the text. */
    static void show(Component parent, String title, String subtitle, Supplier<String> work) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog d = new JDialog(owner, title, JDialog.ModalityType.MODELESS);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        root.setBackground(Theme.page());
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(Theme.label(title, Font.BOLD, 20, Theme.text()), BorderLayout.NORTH);
        head.add(Theme.label(subtitle, Font.PLAIN, 12, Theme.subtle()), BorderLayout.SOUTH);
        root.add(head, BorderLayout.NORTH);

        JTextArea text = new JTextArea();
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(Theme.font(Font.PLAIN, 14));
        text.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        text.setEditable(false);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JLabel wait = Theme.label("Asking Groq (" + Groq.model() + ")...", Font.ITALIC, 13, Theme.subtle());
        JPanel loading = new JPanel(new BorderLayout(0, 8));
        loading.setOpaque(false);
        loading.setBorder(BorderFactory.createEmptyBorder(60, 40, 60, 40));
        loading.add(wait, BorderLayout.NORTH);
        loading.add(bar, BorderLayout.CENTER);
        Theme.Card card = new Theme.Card(new BorderLayout(), 2);
        card.add(loading, BorderLayout.CENTER);
        root.add(card, BorderLayout.CENTER);

        javax.swing.JButton copy = Theme.secondary("Copy", () -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text.getText()), null);
            Anim.toast(text, "Copied to clipboard");
        });
        copy.setEnabled(false);
        Runnable[] start = new Runnable[1];
        javax.swing.JButton again = Theme.secondary("Regenerate", () -> start[0].run());
        again.setEnabled(false);
        root.add(Ui.bar(again, copy, Theme.primary("Close", d::dispose)), BorderLayout.SOUTH);

        start[0] = () -> {
            copy.setEnabled(false);
            again.setEnabled(false);
            card.removeAll();
            card.add(loading, BorderLayout.CENTER);
            card.revalidate();
            card.repaint();
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() {
                    return work.get();
                }

                @Override
                protected void done() {
                    String result;
                    boolean ok = true;
                    try {
                        result = get();
                    } catch (Exception e) {
                        Throwable c = e.getCause() == null ? e : e.getCause();
                        result = c instanceof AppException ? c.getMessage() : "Something went wrong: " + c.getMessage();
                        ok = false;
                    }
                    text.setText(result);
                    text.setForeground(ok ? Theme.text() : Theme.DANGER);
                    text.setCaretPosition(0);
                    JScrollPane sp = new JScrollPane(text);
                    sp.setBorder(BorderFactory.createEmptyBorder());
                    card.removeAll();
                    card.add(sp, BorderLayout.CENTER);
                    card.revalidate();
                    card.repaint();
                    copy.setEnabled(ok);
                    again.setEnabled(true);
                }
            }.execute();
        };
        d.setContentPane(root);
        d.setSize(new Dimension(680, 560));
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
        start[0].run();
    }

    static final Color AI = new Color(0x7C3AED);
}
