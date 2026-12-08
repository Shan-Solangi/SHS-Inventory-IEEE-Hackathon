package com.inventory;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.Printable;
import java.awt.print.PrinterJob;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/** Barcode label sheets (A4, 3 x 8 labels): preview, print to any printer, or save as PDF. */
final class Labels {
    private Labels() {}

    record Label(String name, String sku, double price, String barcode) {}

    static final int COLS = 3, ROWS = 8;
    // A4 in points
    private static final double PW = 595, PH = 842, MX = 20, MY = 36;
    private static final double LW = (PW - 2 * MX) / COLS, LH = (PH - 2 * MY) / ROWS;

    static List<Label> forProducts(List<Long> ids, int copies) {
        List<Label> out = new ArrayList<>();
        for (long id : ids) {
            Map<String, Object> p = Db.one("SELECT name, sku, unit_price FROM products WHERE id=? AND owner_id=?", id, Session.ownerId);
            if (p == null) continue;
            String code = Barcode.of(id);
            for (int i = 0; i < Math.max(1, copies); i++) {
                out.add(new Label(String.valueOf(p.get("name")), String.valueOf(p.get("sku")), Db.dbl(p.get("unit_price")), code));
            }
        }
        if (out.isEmpty()) throw new AppException("Select at least one product");
        return out;
    }

    static int pages(List<Label> labels) {
        return Math.max(1, (labels.size() + COLS * ROWS - 1) / (COLS * ROWS));
    }

    /** Draws one sheet in points (1 unit = 1/72 inch). */
    static void drawPage(Graphics2D g, List<Label> labels, int page) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        for (int i = 0; i < COLS * ROWS; i++) {
            int idx = page * COLS * ROWS + i;
            if (idx >= labels.size()) break;
            Label l = labels.get(idx);
            double x = MX + (i % COLS) * LW, y = MY + (i / COLS) * LH;
            g.setColor(new Color(0xE5E7EB));
            g.draw(new java.awt.geom.RoundRectangle2D.Double(x + 3, y + 3, LW - 6, LH - 6, 8, 8));
            g.setColor(new Color(0x111827));
            g.setFont(new Font("SansSerif", Font.BOLD, 9));
            g.drawString(Pdf.fit(l.name(), LW * 0.9), (float) (x + 10), (float) (y + 16));
            g.setFont(new Font("SansSerif", Font.PLAIN, 7));
            g.setColor(new Color(0x6B7280));
            g.drawString(l.sku(), (float) (x + 10), (float) (y + 26));
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(0x4F46E5));
            String price = Invoice.money(l.price());
            g.drawString(price, (float) (x + LW - 12 - g.getFontMetrics().stringWidth(price)), (float) (y + 18));
            Barcode.draw(g, l.barcode(), x + 8, y + 30, LW - 16, LH - 38);
        }
    }

    static BufferedImage preview(List<Label> labels, int page, double scale) {
        BufferedImage img = new BufferedImage((int) (PW * scale), (int) (PH * scale), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.scale(scale, scale);
        drawPage(g, labels, page);
        g.dispose();
        return img;
    }

    /** Vector PDF of the label sheets. */
    static void pdf(List<Label> labels, File file) {
        List<String> pages = new ArrayList<>();
        for (int p = 0; p < pages(labels); p++) {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < COLS * ROWS; i++) {
                int idx = p * COLS * ROWS + i;
                if (idx >= labels.size()) break;
                Label l = labels.get(idx);
                double x = MX + (i % COLS) * LW;
                double top = PH - MY - (i / COLS) * LH; // PDF y grows upwards
                s.append(String.format("0.90 0.91 0.92 RG 0.5 w %.1f %.1f %.1f %.1f re S%n", x + 3, top - LH + 3, LW - 6, LH - 6).replace(',', '.'));
                Pdf.text(s, "F2", 9, x + 10, top - 16, Pdf.fit(l.name(), LW * 0.75), "0.07 0.09 0.15");
                Pdf.text(s, "F1", 7, x + 10, top - 26, l.sku(), "0.42 0.45 0.50");
                Pdf.text(s, "F2", 10, x + LW - 62, top - 18, Invoice.money(l.price()), "0.31 0.27 0.90");
                if (Barcode.isEan13(l.barcode())) {
                    s.append(Barcode.pdf(l.barcode(), x + 8, top - LH + 18, LW - 16, LH - 50));
                    Pdf.text(s, "F1", 8, x + LW / 2 - 28, top - LH + 8, l.barcode(), "0 0 0");
                } else {
                    Pdf.text(s, "F2", 11, x + 12, top - LH / 2 - 10, l.barcode(), "0 0 0");
                }
            }
            pages.add(s.toString());
        }
        Pdf.document(file, (int) PW, (int) PH, pages);
    }

    /** Sends the sheets to a printer chosen in the system print dialog. Returns false if cancelled. */
    static boolean print(List<Label> labels) {
        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName("Smart Inventory barcode labels");
        job.setPrintable((Graphics g, PageFormat pf, int page) -> {
            if (page >= pages(labels)) return Printable.NO_SUCH_PAGE;
            Graphics2D g2 = (Graphics2D) g;
            g2.translate(pf.getImageableX(), pf.getImageableY());
            double s = Math.min(pf.getImageableWidth() / PW, pf.getImageableHeight() / PH);
            g2.scale(s, s);
            drawPage(g2, labels, page);
            return Printable.PAGE_EXISTS;
        });
        if (!job.printDialog()) return false;
        try {
            job.print();
            return true;
        } catch (Exception e) {
            throw new AppException("Printing failed: " + e.getMessage() + ". Use Save PDF and print it instead.");
        }
    }

    /** Preview dialog with Print and Save PDF buttons. */
    static void show(Component parent, List<Label> labels) {
        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(parent), "Barcode labels (" + labels.size() + ")", JDialog.ModalityType.APPLICATION_MODAL);
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        JPanel sheets = new JPanel();
        sheets.setLayout(new javax.swing.BoxLayout(sheets, javax.swing.BoxLayout.Y_AXIS));
        sheets.setBackground(new Color(0x9CA3AF));
        for (int p = 0; p < pages(labels); p++) {
            JLabel img = new JLabel(new ImageIcon(preview(labels, p, 1.1)));
            img.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            img.setAlignmentX(Component.CENTER_ALIGNMENT);
            sheets.add(img);
        }
        JScrollPane sp = new JScrollPane(sheets);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        root.add(Theme.label("A4 sheet, 3 x 8 labels. Each product has its own unique EAN-13 code.", Font.PLAIN, 13, Theme.subtle()), BorderLayout.NORTH);
        root.add(sp, BorderLayout.CENTER);
        root.add(Ui.bar(
            Theme.secondary("Save PDF", () -> {
                JFileChooser fc = new JFileChooser();
                fc.setSelectedFile(new File("barcode-labels.pdf"));
                if (fc.showSaveDialog(d) != JFileChooser.APPROVE_OPTION) return;
                pdf(labels, fc.getSelectedFile());
                Anim.toast(d, "Labels saved: " + fc.getSelectedFile().getName());
                Invoice.open(fc.getSelectedFile());
            }),
            Theme.primary("Print...", () -> {
                if (print(labels)) Anim.toast(d, "Labels sent to the printer");
            }),
            Theme.secondary("Close", d::dispose)), BorderLayout.SOUTH);
        d.setContentPane(root);
        d.setSize(new Dimension(760, 820));
        d.setLocationRelativeTo(parent);
        d.setVisible(true);
    }
}
