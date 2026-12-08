package com.inventory;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.util.Map;
import java.util.prefs.Preferences;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;

/** Look and feel (FlatLaf), palette and small styled components shared by every screen. */
final class Theme {
    private Theme() {}

    static final Color ACCENT = new Color(0x4F46E5);
    static final Color ACCENT_DARK = new Color(0x4338CA);
    static final Color SUCCESS = new Color(0x16A34A);
    static final Color WARNING = new Color(0xD97706);
    static final Color DANGER = new Color(0xDC2626);
    static final Color INFO = new Color(0x2563EB);
    static final Color PURPLE = new Color(0x9333EA);
    static final Color MUTED = new Color(0x6B7280);
    static final Color SIDEBAR = new Color(0x111827);
    static final Color SIDEBAR_HOVER = new Color(0x1F2937);
    static final Color SIDEBAR_TEXT = new Color(0xD1D5DB);
    static final Color SIDEBAR_LABEL = new Color(0x6B7280);

    private static boolean dark;
    private static final Preferences PREFS = Preferences.userNodeForPackage(Theme.class);

    static boolean isDark() {
        return dark;
    }

    static void setup() {
        apply(PREFS.getBoolean("dark", false));
    }

    static void apply(boolean darkMode) {
        dark = darkMode;
        try {
            PREFS.putBoolean("dark", darkMode);
        } catch (RuntimeException ignored) {
            // preferences are a convenience only
        }
        FlatLaf.setGlobalExtraDefaults(Map.of("@accentColor", "#4F46E5"));
        if (darkMode) FlatDarkLaf.setup();
        else FlatLightLaf.setup();
        UIManager.put("defaultFont", new Font("Segoe UI", Font.PLAIN, 13));
        UIManager.put("Button.arc", 10);
        UIManager.put("Component.arc", 10);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("ProgressBar.arc", 10);
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("Table.rowHeight", 32);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.intercellSpacing", new Dimension(0, 1));
        UIManager.put("Table.selectionBackground", darkMode ? new Color(0x3730A3) : new Color(0xE0E7FF));
        UIManager.put("Table.selectionForeground", darkMode ? Color.WHITE : new Color(0x1E1B4B));
        UIManager.put("Table.selectionInactiveBackground", darkMode ? new Color(0x312E81) : new Color(0xEEF2FF));
        UIManager.put("Table.selectionInactiveForeground", darkMode ? Color.WHITE : new Color(0x1E1B4B));
        UIManager.put("Table.gridColor", line());
        UIManager.put("Table.alternateRowColor", darkMode ? new Color(0x303236) : new Color(0xFAFAFB));
        UIManager.put("Table.background", card());
        UIManager.put("TableHeader.height", 36);
        UIManager.put("TableHeader.separatorColor", line());
        UIManager.put("TableHeader.bottomSeparatorColor", line());
        UIManager.put("TableHeader.background", darkMode ? new Color(0x2B2D30) : new Color(0xF9FAFB));
        UIManager.put("TabbedPane.selectedBackground", card());
        UIManager.put("TabbedPane.underlineColor", ACCENT);
        UIManager.put("TabbedPane.tabHeight", 38);
        UIManager.put("OptionPane.buttonAreaBorder", BorderFactory.createEmptyBorder(12, 0, 0, 0));
    }

    /** Toggle light/dark and refresh every open window. */
    static void toggle() {
        apply(!dark);
        FlatLaf.updateUI();
    }

    static Color page() {
        return dark ? new Color(0x1E1F22) : new Color(0xF3F4F6);
    }

    static Color card() {
        return dark ? new Color(0x2B2D30) : Color.WHITE;
    }

    static Color line() {
        return dark ? new Color(0x3C3F44) : new Color(0xE5E7EB);
    }

    static Color text() {
        return dark ? new Color(0xE5E7EB) : new Color(0x111827);
    }

    static Color subtle() {
        return dark ? new Color(0x9CA3AF) : MUTED;
    }

    static Font font(int style, float size) {
        return new Font("Segoe UI", style, Math.round(size));
    }

    static JLabel label(String text, int style, float size, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font(style, size));
        if (color != null) l.setForeground(color);
        return l;
    }

    /** Rounded card border with inner padding. */
    static Border cardBorder(int pad) {
        return BorderFactory.createCompoundBorder(new Round(line(), 12), BorderFactory.createEmptyBorder(pad, pad, pad, pad));
    }

    /** White (or dark) rounded panel with a hairline border. */
    static class Card extends javax.swing.JPanel {
        Card(java.awt.LayoutManager layout, int pad) {
            super(layout);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(pad, pad, pad, pad));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(card());
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            g2.setColor(line());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static JButton primary(String text, Runnable action) {
        JButton b = Ui.button(text, action);
        b.setBackground(ACCENT);
        b.setForeground(Color.WHITE);
        b.setFont(font(Font.BOLD, 13));
        b.putClientProperty("JButton.buttonType", "roundRect");
        b.setFocusPainted(false);
        b.setMargin(new Insets(6, 14, 6, 14));
        return b;
    }

    static JButton secondary(String text, Runnable action) {
        JButton b = Ui.button(text, action);
        b.setMargin(new Insets(6, 12, 6, 12));
        b.setFocusPainted(false);
        return b;
    }

    static JButton danger(String text, Runnable action) {
        JButton b = secondary(text, action);
        b.setForeground(DANGER);
        return b;
    }

    /** Colour for status-like values shown as pills in tables. */
    static Color statusColor(String v) {
        if (v == null) return null;
        return switch (v) {
            case "LOW STOCK", "dead", "sale_out", "inactive" -> DANGER;
            case "Reorder", "slow", "partially_received", "B", "manager" -> WARNING;
            case "OK", "ok", "active", "received", "fast", "A", "purchase_in", "po_receipt_in" -> SUCCESS;
            case "ordered", "return_in", "opening_stock", "adjustment" -> INFO;
            case "admin" -> PURPLE;
            case "draft", "cancelled", "no_stock", "C", "staff" -> MUTED;
            default -> null;
        };
    }

    /** Rounded line border. */
    static final class Round extends AbstractBorder {
        private final Color color;
        private final int arc;

        Round(Color color, int arc) {
            this.color = color;
            this.arc = arc;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(x, y, w - 1, h - 1, arc, arc);
            g2.dispose();
        }

        @Override
        public Insets getBorderInsets(Component c) {
            return new Insets(1, 1, 1, 1);
        }
    }
}
