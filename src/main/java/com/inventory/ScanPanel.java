package com.inventory;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

/**
 * Barcode scanner / point of sale. Codes arrive from a USB or Bluetooth scanner (they type the
 * code + Enter into the scan box), from a phone camera over Wi-Fi, or from "Simulate scan".
 * Sell mode builds a cart that checks out into one invoice; Receive mode adds +1 stock.
 */
class ScanPanel extends Page {
    enum Mode { SELL, RECEIVE, LOOKUP }

    private final JTextField scanBox = new JTextField();
    private final DefaultTableModel cart = new DefaultTableModel(
        new String[] {"id", "sku", "product", "quantity", "unit_price", "line_total"}, 0) {
        @Override
        public boolean isCellEditable(int r, int c) {
            return false;
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c == 0 || c == 3 ? Long.class : c >= 4 ? Double.class : String.class;
        }
    };
    private final JTextField customer = new JTextField(16);
    private final JLabel total = Theme.label("0.00", Font.BOLD, 28, Theme.text());
    private final JLabel lastName = Theme.label("Nothing scanned yet", Font.BOLD, 18, Theme.text());
    private final JLabel lastInfo = Theme.label("Scan a product barcode to start", Font.PLAIN, 13, Theme.subtle());
    private final JLabel lastCode = new JLabel();
    private final JLabel status = Theme.label(" ", Font.BOLD, 13, Theme.SUCCESS);
    private final Flash flash = new Flash();
    Mode mode = Mode.SELL;
    /** False in tests: no dialogs or external viewers. */
    boolean interactive = !java.awt.GraphicsEnvironment.isHeadless();

    ScanPanel() {
        super("Barcode Scanner", "Scan with a USB scanner, your phone camera, or a simulated scan");
        actions(Theme.secondary("Simulate scan", this::simulate),
            Theme.primary("Phone camera", this::phone));
        table.setModel(cart);

        // scan box
        scanBox.setFont(Theme.font(Font.BOLD, 20));
        scanBox.putClientProperty("JTextField.placeholderText", "Scan or type a barcode / SKU, then press Enter");
        scanBox.addActionListener(e -> {
            String code = scanBox.getText().trim();
            scanBox.setText("");
            if (!code.isEmpty()) report(handle(code, false));
        });
        JPanel modes = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        modes.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (Mode m : Mode.values()) {
            String label = switch (m) {
                case SELL -> "Sell (add to cart)";
                case RECEIVE -> "Receive stock (+1)";
                case LOOKUP -> "Look up only";
            };
            JToggleButton b = new JToggleButton(label, m == mode);
            b.setCursor(Cursors.hand());
            b.putClientProperty("JButton.buttonType", "roundRect");
            b.addActionListener(e -> {
                mode = m;
                Sound.click();
                scanBox.requestFocusInWindow();
            });
            g.add(b);
            modes.add(b);
        }
        Theme.Card scanCard = new Theme.Card(new BorderLayout(0, 10), 14);
        JPanel scanTop = new JPanel(new BorderLayout());
        scanTop.setOpaque(false);
        scanTop.add(Theme.label("Scan", Font.BOLD, 15, Theme.text()), BorderLayout.WEST);
        scanTop.add(modes, BorderLayout.EAST);
        scanCard.add(scanTop, BorderLayout.NORTH);
        scanCard.add(scanBox, BorderLayout.CENTER);
        scanCard.add(status, BorderLayout.SOUTH);

        // last scanned product
        Theme.Card last = new Theme.Card(new BorderLayout(0, 10), 16);
        JPanel lastText = new JPanel();
        lastText.setOpaque(false);
        lastText.setLayout(new BoxLayout(lastText, BoxLayout.Y_AXIS));
        lastText.add(Theme.label("LAST SCANNED", Font.BOLD, 11, Theme.subtle()));
        lastText.add(Box.createVerticalStrut(6));
        lastText.add(lastName);
        lastText.add(Box.createVerticalStrut(4));
        lastText.add(lastInfo);
        last.add(lastText, BorderLayout.NORTH);
        lastCode.setHorizontalAlignment(JLabel.CENTER);
        last.add(lastCode, BorderLayout.CENTER);
        last.add(flash, BorderLayout.SOUTH);

        // cart
        JPanel cartButtons = Ui.bar(Theme.secondary("+1", () -> bump(1)), Theme.secondary("-1", () -> bump(-1)),
            Theme.danger("Remove", this::removeLine), Theme.secondary("Clear", () -> cart.setRowCount(0)));
        customer.putClientProperty("JTextField.placeholderText", "Customer (optional)");
        JPanel totals = new JPanel(new BorderLayout(10, 0));
        totals.setOpaque(false);
        JPanel t = new JPanel();
        t.setOpaque(false);
        t.setLayout(new BoxLayout(t, BoxLayout.Y_AXIS));
        t.add(Theme.label("TOTAL", Font.BOLD, 11, Theme.subtle()));
        t.add(total);
        totals.add(t, BorderLayout.WEST);
        totals.add(Ui.bar(customer, when("sale:write", Theme.primary("Checkout & invoice", this::checkout))), BorderLayout.EAST);
        JPanel cartCard = tableCard(table, "Cart");
        JPanel south = new JPanel(new BorderLayout(0, 10));
        south.setOpaque(false);
        south.add(cartButtons, BorderLayout.NORTH);
        south.add(totals, BorderLayout.SOUTH);
        cartCard.add(south, BorderLayout.SOUTH);
        cart.addTableModelListener(e -> updateTotal());

        JPanel middle = new JPanel(new BorderLayout(16, 0));
        middle.setOpaque(false);
        last.setPreferredSize(new Dimension(360, 0));
        middle.add(last, BorderLayout.WEST);
        middle.add(cartCard, BorderLayout.CENTER);

        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setOpaque(false);
        body.add(scanCard, BorderLayout.NORTH);
        body.add(middle, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);
    }

    @Override
    public void refresh() {
        Barcode.ensureAll(Session.ownerId);
        SwingUtilities.invokeLater(scanBox::requestFocusInWindow);
    }

    private void report(String msg) {
        boolean bad = msg.startsWith("!");
        status.setText(bad ? msg.substring(1) : msg);
        status.setForeground(bad ? Theme.DANGER : Theme.SUCCESS);
        flash.play(bad ? Theme.DANGER : Theme.SUCCESS);
    }

    /** Handles one scanned code; returns a message ("!" prefix = problem). Runs on the Swing thread. */
    String handle(String code, boolean fromPhone) {
        Sound.scan();
        Long invoice = Invoice.fromBarcode(code);
        if (invoice != null) {
            File f = Invoice.save(invoice);
            if (!fromPhone && interactive) Invoice.open(f);
            return "Invoice " + f.getName().replace(".pdf", "") + (fromPhone ? " found (opened on PC)" : " opened");
        }
        Map<String, Object> p = Barcode.find(code);
        if (p == null) {
            lastName.setText("Unknown barcode");
            lastInfo.setText(code);
            lastCode.setIcon(null);
            if (!interactive) {
                // tests: no dialog
            } else if (fromPhone) {
                SwingUtilities.invokeLater(() -> unknown(code));
            } else {
                unknown(code);
            }
            Sound.error();
            return "!Unknown barcode " + code + ": link it to a product on the PC";
        }
        show(p);
        long id = Db.num(p.get("id"));
        String name = String.valueOf(p.get("name"));
        if (Db.num(p.get("is_active")) != 1) {
            Sound.error();
            return "!" + name + " is inactive";
        }
        switch (mode) {
            case SELL -> {
                long inCart = 0;
                int row = -1;
                for (int i = 0; i < cart.getRowCount(); i++) {
                    if (((Number) cart.getValueAt(i, 0)).longValue() == id) {
                        row = i;
                        inCart = ((Number) cart.getValueAt(i, 3)).longValue();
                    }
                }
                long stock = Db.num(p.get("stock"));
                if (inCart + 1 > stock) {
                    Sound.error();
                    return "!Out of stock: " + name + " has " + stock + " left";
                }
                double price = Db.dbl(p.get("unit_price"));
                if (row >= 0) {
                    cart.setValueAt(inCart + 1, row, 3);
                    cart.setValueAt(Math.round((inCart + 1) * price * 100) / 100.0, row, 5);
                } else {
                    cart.addRow(new Object[] {id, p.get("sku"), name, 1L, price, price});
                }
                return "Added " + name + " (" + (inCart + 1) + " in cart)";
            }
            case RECEIVE -> {
                Map<String, Object> prod = Db.one("SELECT supplier_id, unit_price FROM products WHERE id=?", id);
                Object lastCost = Db.scalar("SELECT unit_price FROM purchases WHERE product_id=? ORDER BY id DESC LIMIT 1", id);
                double cost = lastCost == null ? Db.dbl(prod.get("unit_price")) : Db.dbl(lastCost);
                Object sup = prod.get("supplier_id");
                Service.recordPurchase(id, sup == null ? null : Db.num(sup), 1, cost, Ui.today(), "SCAN", "Received by barcode scan");
                long now = Db.num(Db.scalar("SELECT COALESCE(SUM(quantity),0) FROM stock_movements WHERE product_id=?", id));
                show(Barcode.find(code));
                return "Received +1 " + name + " (stock " + now + ")";
            }
            default -> {
                return name + ": " + p.get("stock") + " in stock, price " + Invoice.money(Db.dbl(p.get("unit_price")));
            }
        }
    }

    private void show(Map<String, Object> p) {
        lastName.setText(String.valueOf(p.get("name")));
        lastInfo.setText(p.get("sku") + "   |   price " + Invoice.money(Db.dbl(p.get("unit_price"))) + "   |   stock " + p.get("stock"));
        String code = String.valueOf(p.get("barcode"));
        lastCode.setIcon(new ImageIcon(Barcode.image(code, 300, 120)));
        lastCode.setToolTipText(code);
    }

    private void updateTotal() {
        double sum = 0;
        for (int i = 0; i < cart.getRowCount(); i++) sum += ((Number) cart.getValueAt(i, 5)).doubleValue();
        total.setText(Invoice.money(sum));
    }

    private void bump(int delta) {
        int r = table.getSelectedRow();
        if (r < 0) throw new AppException("Select a cart line first");
        int m = table.convertRowIndexToModel(r);
        long q = ((Number) cart.getValueAt(m, 3)).longValue() + delta;
        if (q <= 0) {
            cart.removeRow(m);
            return;
        }
        long stock = Db.num(Db.scalar("SELECT COALESCE(SUM(quantity),0) FROM stock_movements WHERE product_id=?", cart.getValueAt(m, 0)));
        if (q > stock) throw new AppException("Only " + stock + " in stock");
        double price = ((Number) cart.getValueAt(m, 4)).doubleValue();
        cart.setValueAt(q, m, 3);
        cart.setValueAt(Math.round(q * price * 100) / 100.0, m, 5);
    }

    private void removeLine() {
        int r = table.getSelectedRow();
        if (r < 0) throw new AppException("Select a cart line first");
        cart.removeRow(table.convertRowIndexToModel(r));
    }

    List<Service.CartLine> cartLines() {
        List<Service.CartLine> lines = new ArrayList<>();
        for (int i = 0; i < cart.getRowCount(); i++) {
            lines.add(new Service.CartLine(((Number) cart.getValueAt(i, 0)).longValue(), ((Number) cart.getValueAt(i, 3)).longValue(),
                ((Number) cart.getValueAt(i, 4)).doubleValue()));
        }
        return lines;
    }

    private void checkout() {
        long id = Service.checkout(customer.getText(), cartLines());
        File pdf = Invoice.save(id);
        cart.setRowCount(0);
        customer.setText("");
        Anim.toast(this, "Invoice " + pdf.getName().replace(".pdf", "") + " generated and opened");
        Invoice.open(pdf);
    }

    /** Unknown code: link it to an existing product, or create a new product with it. */
    private void unknown(String code) {
        if (!Session.can("product:write")) {
            Ui.info(this, "Barcode " + code + " is not in the catalogue.\nAsk a manager or admin to add it.");
            return;
        }
        Object[] opts = {"Link to existing product", "Create new product", "Cancel"};
        int c = JOptionPane.showOptionDialog(this, "Barcode " + code + " is not in the catalogue yet.", "New barcode",
            JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
        try {
            if (c == 0) {
                Ui.Form f = new Ui.Form().combo("Product", Ui.items(false, "SELECT id, sku || ' - ' || name FROM products WHERE owner_id=? ORDER BY name",
                    Session.ownerId), null);
                if (!f.show(this, "Link barcode " + code)) return;
                Long pid = f.id("Product");
                if (pid == null) return;
                Service.assignBarcode(pid, code);
                Anim.toast(this, "Barcode linked");
                report(handle(code, false));
            } else if (c == 1) {
                String sku = "SCAN-" + (code.length() > 8 ? code.substring(code.length() - 8) : code).toUpperCase().replaceAll("[^A-Z0-9]", "");
                Ui.Form f = new Ui.Form().text("Name", "").text("SKU", sku).text("Unit price", "").text("Opening stock", 10)
                    .text("Min threshold", 5);
                if (!f.show(this, "New product for barcode " + code)) return;
                long pid = Service.saveProduct(null, f.str("Name"), f.str("SKU"), null, null, Ui.nonNegative(f.str("Unit price"), "Unit price"),
                    Ui.nonNegativeInt(f.str("Min threshold"), "Min threshold"), null, 0, Ui.nonNegativeInt(f.str("Opening stock"), "Opening stock"));
                Service.assignBarcode(pid, code);
                Anim.toast(this, "Product created: " + f.str("Name"));
                report(handle(code, false));
            }
        } catch (AppException e) {
            Ui.error(this, e);
        }
    }

    /** Mock scanner: picks a random product barcode, as if a scanner had read it. */
    private void simulate() {
        List<Map<String, Object>> codes = Db.query("SELECT b.barcode FROM product_barcodes b JOIN products p ON p.id=b.product_id"
            + " WHERE p.owner_id=? AND p.is_active=1", Session.ownerId);
        if (codes.isEmpty()) throw new AppException("No products to scan");
        String code = String.valueOf(codes.get(new Random().nextInt(codes.size())).get("barcode"));
        scanBox.setText(code);
        report(handle(code, false));
        scanBox.setText("");
    }

    private void phone() {
        PhoneScanner.start(PhoneScanner.DEFAULT_PORT, code -> {
            String msg = handle(code, true);
            report(msg);
            return msg;
        });
        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(this), "Phone camera scanner", JDialog.ModalityType.MODELESS);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        root.add(Theme.label("Scan with your phone (e.g. Galaxy A52)", Font.BOLD, 18, Theme.text()), BorderLayout.NORTH);
        JLabel url = Theme.label(PhoneScanner.url(), Font.BOLD, 22, Theme.ACCENT);
        JPanel mid = new JPanel(new GridLayout(0, 1, 0, 6));
        mid.add(Theme.label("1.  Connect the phone to the same Wi-Fi as this PC.", Font.PLAIN, 14, Theme.text()));
        mid.add(Theme.label("2.  Open Chrome on the phone and type this address:", Font.PLAIN, 14, Theme.text()));
        mid.add(url);
        mid.add(Theme.label("3.  Chrome warns about the certificate (it is this PC's own): tap Advanced > Proceed.", Font.PLAIN, 14, Theme.text()));
        mid.add(Theme.label("4.  Allow the camera, then point it at any product barcode or label.", Font.PLAIN, 14, Theme.text()));
        mid.add(Theme.label("If Windows asks about the firewall, allow Java on private networks.", Font.ITALIC, 12, Theme.subtle()));
        mid.add(Theme.label("Scans follow the mode on this page (Sell / Receive / Look up).", Font.ITALIC, 12, Theme.subtle()));
        root.add(mid, BorderLayout.CENTER);
        root.add(Ui.bar(Theme.secondary("Copy address", () -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(PhoneScanner.url()), null);
            Anim.toast(d, "Address copied");
        }), Theme.danger("Stop phone scanner", () -> {
            PhoneScanner.stop();
            d.dispose();
            Anim.toast(this, "Phone scanner stopped", Theme.INFO);
        }), Theme.primary("Keep running", d::dispose)), BorderLayout.SOUTH);
        d.setContentPane(root);
        d.pack();
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }

    /** Green/red pulse bar under the last-scanned card. */
    static final class Flash extends JComponent {
        private Color color = new Color(0, 0, 0, 0);
        private float alpha;

        Flash() {
            setPreferredSize(new Dimension(10, 6));
        }

        void play(Color c) {
            color = c;
            Anim.run(700, p -> {
                alpha = (float) (1 - p);
                repaint();
            }, null);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), Math.round(alpha * 255)));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 6, 6);
            g2.dispose();
        }
    }
}
