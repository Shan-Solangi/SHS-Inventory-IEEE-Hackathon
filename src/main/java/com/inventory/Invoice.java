package com.inventory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Printable A4 PDF invoices (no library), with an EAN-13 code that the scanner page recognises. */
final class Invoice {
    private Invoice() {}

    private static final int W = 595, H = 842, M = 42;

    /** In-store EAN-13 for an invoice: "29" + workspace + invoice id. */
    static String barcode(long ownerId, long invoiceId) {
        String twelve = String.format("29%03d%07d", ownerId % 1000, invoiceId % 10_000_000);
        return twelve + Barcode.checkDigit(twelve);
    }

    /** Returns the invoice id for a scanned invoice barcode of this workspace, or null. */
    static Long fromBarcode(String code) {
        if (!Barcode.isEan13(code) || !code.startsWith("29")) return null;
        long owner = Long.parseLong(code.substring(2, 5));
        long id = Long.parseLong(code.substring(5, 12));
        if (owner != Session.ownerId % 1000) return null;
        Object found = Db.scalar("SELECT id FROM invoices WHERE id=? AND owner_id=?", id, Session.ownerId);
        return found == null ? null : id;
    }

    static File folder() {
        File dir = new File(System.getProperty("inventory.invoices", "data" + File.separator + "invoices"));
        dir.mkdirs();
        return dir;
    }

    /** Writes the invoice PDF into data/invoices and returns the file. */
    static File save(long invoiceId) {
        Map<String, Object> inv = load(invoiceId);
        File f = new File(folder(), inv.get("invoice_number") + ".pdf");
        write(invoiceId, f);
        return f;
    }

    private static Map<String, Object> load(long invoiceId) {
        Session.require("sale:view");
        Map<String, Object> inv = Db.one("SELECT i.*, u.full_name AS created_by_name, o.full_name AS owner_name, o.email AS owner_email"
            + " FROM invoices i JOIN users u ON u.id=i.created_by JOIN users o ON o.id=i.owner_id WHERE i.id=? AND i.owner_id=?",
            invoiceId, Session.ownerId);
        if (inv == null) throw new AppException("Invoice not found");
        return inv;
    }

    static void write(long invoiceId, File file) {
        Map<String, Object> inv = load(invoiceId);
        List<Map<String, Object>> items = Db.query("SELECT it.description, p.sku, it.quantity, it.unit_price FROM invoice_items it"
            + " JOIN products p ON p.id=it.product_id WHERE it.invoice_id=? ORDER BY it.id", invoiceId);
        List<String> pages = new ArrayList<>();
        int perPage = 22;
        int pageCount = Math.max(1, (items.size() + perPage - 1) / perPage);
        double total = 0;
        for (Map<String, Object> it : items) total += Db.num(it.get("quantity")) * Db.dbl(it.get("unit_price"));
        for (int pg = 0; pg < pageCount; pg++) {
            StringBuilder s = new StringBuilder();
            // header band
            s.append("0.31 0.27 0.90 rg 0 ").append(H - 110).append(' ').append(W).append(" 110 re f\n");
            s.append("0.49 0.23 0.93 rg 0 ").append(H - 116).append(' ').append(W).append(" 6 re f\n");
            Pdf.text(s, "F2", 30, M, H - 62, "INVOICE", "1 1 1");
            Pdf.text(s, "F1", 10, M, H - 84, "Smart Inventory & Stock Management", "0.88 0.90 1");
            Pdf.text(s, "F2", 12, 360, H - 52, String.valueOf(inv.get("invoice_number")), "1 1 1");
            Pdf.text(s, "F1", 10, 360, H - 70, "Date: " + inv.get("invoice_date"), "0.88 0.90 1");
            Pdf.text(s, "F1", 10, 360, H - 86, "Page " + (pg + 1) + " of " + pageCount, "0.88 0.90 1");

            int y = H - 160;
            Pdf.text(s, "F2", 9, M, y, "FROM", "0.42 0.45 0.50");
            Pdf.text(s, "F2", 11, M, y - 16, String.valueOf(inv.get("owner_name")), "0.07 0.09 0.15");
            Pdf.text(s, "F1", 10, M, y - 31, String.valueOf(inv.get("owner_email")), "0.29 0.33 0.39");
            Pdf.text(s, "F2", 9, 230, y, "BILL TO", "0.42 0.45 0.50");
            Object cust = inv.get("customer_name");
            Pdf.text(s, "F2", 11, 230, y - 16, cust == null ? "Walk-in customer" : cust.toString(), "0.07 0.09 0.15");
            Pdf.text(s, "F2", 9, 400, y, "SERVED BY", "0.42 0.45 0.50");
            Pdf.text(s, "F1", 11, 400, y - 16, String.valueOf(inv.get("created_by_name")), "0.07 0.09 0.15");

            // items table
            y = H - 240;
            int[] x = {M, M + 26, M + 250, M + 330, M + 380, M + 450};
            s.append("0.93 0.95 1 rg ").append(M).append(' ').append(y - 6).append(' ').append(W - 2 * M).append(" 22 re f\n");
            String[] head = {"#", "DESCRIPTION", "SKU", "QTY", "UNIT PRICE", "AMOUNT"};
            for (int c = 0; c < head.length; c++) Pdf.text(s, "F2", 8, x[c] + 4, y + 2, head[c], "0.19 0.18 0.51");
            y -= 24;
            for (int i = pg * perPage; i < Math.min(items.size(), (pg + 1) * perPage); i++) {
                Map<String, Object> it = items.get(i);
                long q = Db.num(it.get("quantity"));
                double u = Db.dbl(it.get("unit_price"));
                if (i % 2 == 1) s.append("0.98 0.98 0.99 rg ").append(M).append(' ').append(y - 6).append(' ').append(W - 2 * M).append(" 20 re f\n");
                Pdf.text(s, "F1", 9, x[0] + 4, y, String.valueOf(i + 1), "0.42 0.45 0.50");
                Pdf.text(s, "F1", 9, x[1] + 4, y, Pdf.fit(String.valueOf(it.get("description")), 220), "0.07 0.09 0.15");
                Pdf.text(s, "F1", 9, x[2] + 4, y, String.valueOf(it.get("sku")), "0.29 0.33 0.39");
                Pdf.text(s, "F1", 9, x[3] + 4, y, String.valueOf(q), "0.07 0.09 0.15");
                Pdf.text(s, "F1", 9, x[4] + 4, y, money(u), "0.07 0.09 0.15");
                Pdf.text(s, "F2", 9, x[5] + 4, y, money(q * u), "0.07 0.09 0.15");
                y -= 20;
            }
            if (pg == pageCount - 1) {
                y -= 10;
                s.append("0.90 0.91 0.93 rg ").append(M).append(' ').append(y + 8).append(' ').append(W - 2 * M).append(" 1 re f\n");
                Pdf.text(s, "F1", 10, x[4] + 4, y - 10, "Subtotal", "0.29 0.33 0.39");
                Pdf.text(s, "F1", 10, x[5] + 4, y - 10, money(total), "0.07 0.09 0.15");
                s.append("0.31 0.27 0.90 rg ").append(x[4]).append(' ').append(y - 46).append(' ').append(W - M - x[4]).append(" 28 re f\n");
                Pdf.text(s, "F2", 12, x[4] + 8, y - 37, "TOTAL", "1 1 1");
                Pdf.text(s, "F2", 12, x[5] + 4, y - 37, money(total), "1 1 1");
            }

            // footer: invoice barcode + thanks
            String code = barcode(Session.ownerId, invoiceId);
            s.append(Barcode.pdf(code, M - 8, 70, 150, 48));
            Pdf.text(s, "F1", 8, M + 6, 58, code + "   scan to open this invoice", "0.42 0.45 0.50");
            Pdf.text(s, "F2", 11, 330, 92, "Thank you for your business!", "0.31 0.27 0.90");
            Pdf.text(s, "F1", 8, 330, 78, "Goods sold are recorded in the append-only stock ledger.", "0.42 0.45 0.50");
            pages.add(s.toString());
        }
        Pdf.document(file, W, H, pages);
    }

    static String money(double v) {
        return String.format(java.util.Locale.US, "%,.2f", v);
    }

    /** Opens a PDF with the system viewer (where the desktop supports it). */
    static void open(File f) {
        try {
            if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(f);
        } catch (Exception e) {
            throw new AppException("Saved " + f.getAbsolutePath() + " but could not open it: " + e.getMessage());
        }
    }
}
