package com.inventory;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;

/**
 * EAN-13 barcodes (no library): every product gets a unique in-store code
 * "20" + 3-digit workspace + 7-digit product id + check digit. Products can
 * also be linked to any scanned code (a manufacturer EAN/UPC, a QR text, the SKU).
 */
final class Barcode {
    private Barcode() {}

    private static final String[] L = {"0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011"};
    private static final String[] G = {"0100111", "0110011", "0011011", "0100001", "0011101", "0111001", "0000101", "0010001", "0001001", "0010111"};
    private static final String[] R = {"1110010", "1100110", "1101100", "1000010", "1011100", "1001110", "1010000", "1000100", "1001000", "1110100"};
    private static final String[] PARITY = {"LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL"};

    static int checkDigit(String twelve) {
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (twelve.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        return (10 - sum % 10) % 10;
    }

    static boolean isEan13(String code) {
        return code != null && code.matches("\\d{13}") && checkDigit(code.substring(0, 12)) == code.charAt(12) - '0';
    }

    /** The default unique code for a product. */
    static String forProduct(long ownerId, long productId) {
        String twelve = String.format("20%03d%07d", ownerId % 1000, productId % 10_000_000);
        return twelve + checkDigit(twelve);
    }

    /** 95 modules ("1" = bar) for an EAN-13 code. */
    static String modules(String code) {
        if (!isEan13(code)) throw new AppException("Not a valid EAN-13 code: " + code);
        StringBuilder m = new StringBuilder("101");
        String parity = PARITY[code.charAt(0) - '0'];
        for (int i = 1; i <= 6; i++) {
            int d = code.charAt(i) - '0';
            m.append(parity.charAt(i - 1) == 'L' ? L[d] : G[d]);
        }
        m.append("01010");
        for (int i = 7; i <= 12; i++) m.append(R[code.charAt(i) - '0']);
        return m.append("101").toString();
    }

    /** Draws the barcode with its digits inside the given box (quiet zones included). */
    static void draw(Graphics2D g, String code, double x, double y, double w, double h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setColor(Color.WHITE);
        g.fill(new Rectangle2D.Double(x, y, w, h));
        g.setColor(Color.BLACK);
        if (!isEan13(code)) {
            // linked non-EAN code: show it as text only
            g.setFont(Theme.font(Font.BOLD, (float) Math.max(9, h * 0.22)));
            FontMetrics fm = g.getFontMetrics();
            g.drawString(code, (float) (x + (w - fm.stringWidth(code)) / 2), (float) (y + h / 2 + fm.getAscent() / 2.0));
            return;
        }
        String m = modules(code);
        double unit = w / (m.length() + 18.0); // 9-module quiet zone each side (digit sits in the left one)
        double barTop = y + h * 0.04;
        double textH = Math.max(8, unit * 9);
        double fullBar = h - textH * 0.55 - h * 0.04;
        double bar = h - textH - h * 0.06;
        double left = x + unit * 9;
        for (int i = 0; i < m.length(); i++) {
            if (m.charAt(i) != '1') continue;
            boolean guard = i < 3 || (i >= 45 && i < 50) || i >= 92;
            g.fill(new Rectangle2D.Double(left + i * unit, barTop, unit, guard ? fullBar : bar));
        }
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, (int) Math.round(textH)));
        float base = (float) (barTop + bar + textH * 0.95);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(code.substring(0, 1), (float) (x + unit * 7 - fm.stringWidth("0")), base);
        drawSpaced(g, code.substring(1, 7), left + 3 * unit, 42 * unit, base);
        drawSpaced(g, code.substring(7), left + 50 * unit, 42 * unit, base);
    }

    private static void drawSpaced(Graphics2D g, String digits, double x, double width, float base) {
        FontMetrics fm = g.getFontMetrics();
        double step = width / digits.length();
        for (int i = 0; i < digits.length(); i++) {
            String d = digits.substring(i, i + 1);
            g.drawString(d, (float) (x + i * step + (step - fm.stringWidth(d)) / 2), base);
        }
    }

    static BufferedImage image(String code, int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        draw(g, code, 0, 0, w, h);
        g.dispose();
        return img;
    }

    /** PDF drawing operators for the bars (x, y = bottom-left, in points). */
    static String pdf(String code, double x, double y, double w, double h) {
        StringBuilder s = new StringBuilder("0 0 0 rg\n");
        String m = modules(code);
        double unit = w / (m.length() + 18.0);
        double left = x + unit * 9;
        for (int i = 0; i < m.length(); i++) {
            if (m.charAt(i) != '1') continue;
            boolean guard = i < 3 || (i >= 45 && i < 50) || i >= 92;
            double bh = guard ? h : h * 0.86;
            s.append(String.format("%.2f %.2f %.2f %.2f re f%n", left + i * unit, y + (h - bh), unit, bh).replace(',', '.'));
        }
        return s.toString();
    }

    // ---------------- product barcodes in the database ----------------

    /** Gives every product of the workspace (or all workspaces when ownerId is null) its default unique barcode. */
    static void ensureAll(Long ownerId) {
        List<Map<String, Object>> missing = Db.query("SELECT p.id, p.owner_id FROM products p LEFT JOIN product_barcodes b ON b.product_id=p.id"
            + " WHERE b.product_id IS NULL AND (? IS NULL OR p.owner_id=?)", ownerId, ownerId);
        if (missing.isEmpty()) return;
        Db.tx(c -> {
            for (Map<String, Object> p : missing) {
                long owner = Db.num(p.get("owner_id"));
                long id = Db.num(p.get("id"));
                Db.exec(c, "INSERT OR IGNORE INTO product_barcodes(product_id, owner_id, barcode) VALUES(?,?,?)", id, owner, forProduct(owner, id));
            }
        });
    }

    static String of(long productId) {
        ensureAll(Session.ownerId);
        Object b = Db.scalar("SELECT barcode FROM product_barcodes WHERE product_id=? AND owner_id=?", productId, Session.ownerId);
        return b == null ? null : b.toString();
    }

    /** Finds an active or inactive product of this workspace by barcode, by UPC-A (12 digits) or by SKU. */
    static Map<String, Object> find(String scanned) {
        if (scanned == null || scanned.isBlank()) return null;
        String code = scanned.trim();
        ensureAll(Session.ownerId);
        String sql = "SELECT p.id, p.name, p.sku, p.unit_price, p.is_active, b.barcode,"
            + " COALESCE((SELECT SUM(quantity) FROM stock_movements m WHERE m.product_id=p.id),0) AS stock"
            + " FROM products p JOIN product_barcodes b ON b.product_id=p.id WHERE p.owner_id=? AND ";
        Map<String, Object> p = Db.one(sql + "b.barcode=?", Session.ownerId, code);
        if (p == null && code.matches("\\d{12}")) p = Db.one(sql + "b.barcode=?", Session.ownerId, "0" + code);
        if (p == null) p = Db.one(sql + "upper(p.sku)=upper(?)", Session.ownerId, code);
        return p;
    }
}
