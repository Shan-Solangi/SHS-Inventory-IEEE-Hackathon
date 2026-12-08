package com.inventory;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;

/** Main window: dark sidebar navigation + one page per module (replaces app/ui/app.py). */
public class MainFrame extends JFrame {
    /** Implemented by every page so it can reload from the database. */
    interface Refreshable {
        void refresh();
    }

    private final CardLayout cards = new CardLayout();
    private final Anim.FadePanel content = new Anim.FadePanel(cards);
    private final Map<String, JComponent> pages = new LinkedHashMap<>();
    private final Map<String, Nav> navs = new LinkedHashMap<>();
    private final JPanel menu = new JPanel();
    private String current;

    public MainFrame() {
        this(null);
    }

    MainFrame(String startPage) {
        super("Smart Inventory & Stock Management");
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(1180, 700));
        setSize(1360, 820);
        content.setBackground(Theme.page());

        menu.setLayout(new BoxLayout(menu, BoxLayout.Y_AXIS));
        menu.setOpaque(false);
        section("OVERVIEW");
        page("dashboard:view", "Dashboard", DashboardPanel::new);
        page("dashboard:view", "AI Assistant", AssistantPanel::new);
        section("INVENTORY");
        page("product:view", "Products", ProductsPanel::new);
        page("category:view", "Categories", CategoriesPanel::new);
        page("supplier:view", "Suppliers", SuppliersPanel::new);
        page("stock:view", "Stock Ledger", MovementsPanel::new);
        section("TRANSACTIONS");
        page("purchase:view", "Purchases", PurchasesPanel::new);
        page("purchase_order:view", "Purchase Orders", PurchaseOrdersPanel::new);
        page("sale:view", "Sales & Returns", SalesPanel::new);
        page("sale:view", "Barcode Scanner", ScanPanel::new);
        page("sale:view", "Invoices", InvoicesPanel::new);
        section("INSIGHTS");
        page("analytics:view", "Reports", ReportsPanel::new);
        page("audit:view", "Audit Log", AuditPanel::new);
        if (Session.can("user:manage")) {
            section("ADMIN");
            page("user:manage", "Users", UsersPanel::new);
        }

        JPanel root = new JPanel(new BorderLayout());
        root.add(sidebar(), BorderLayout.WEST);
        root.add(content, BorderLayout.CENTER);
        setContentPane(root);
        setLocationRelativeTo(null);
        show(startPage != null && pages.containsKey(startPage) ? startPage : pages.keySet().iterator().next());
        if (startPage == null) {
            javax.swing.SwingUtilities.invokeLater(() -> Anim.toast(content, Session.greeting() + "! Welcome back.", Theme.ACCENT));
        }
    }

    private void section(String title) {
        JLabel l = Theme.label(title, Font.BOLD, 11, Theme.SIDEBAR_LABEL);
        l.setBorder(BorderFactory.createEmptyBorder(12, 22, 4, 0));
        l.setAlignmentX(LEFT_ALIGNMENT);
        menu.add(l);
    }

    private void page(String permission, String title, Supplier<JComponent> factory) {
        if (!Session.can(permission)) return;
        JComponent p = factory.get();
        pages.put(title, p);
        content.add(p, title);
        Nav n = new Nav(title, () -> show(title));
        navs.put(title, n);
        menu.add(n);
    }

    private JComponent sidebar() {
        JPanel side = new JPanel(new BorderLayout());
        side.setBackground(Theme.SIDEBAR);
        side.setPreferredSize(new Dimension(236, 0));

        JPanel brand = new JPanel(new BorderLayout(10, 0));
        brand.setOpaque(false);
        brand.setBorder(BorderFactory.createEmptyBorder(20, 20, 4, 16));
        brand.add(new Badge("SI", Theme.ACCENT, 36), BorderLayout.WEST);
        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        names.add(Theme.label("Smart Inventory", Font.BOLD, 15, Color.WHITE));
        names.add(Theme.label("Stock management", Font.PLAIN, 11, Theme.SIDEBAR_LABEL));
        brand.add(names, BorderLayout.CENTER);
        side.add(brand, BorderLayout.NORTH);

        JPanel menuWrap = new JPanel(new BorderLayout());
        menuWrap.setOpaque(false);
        menuWrap.add(menu, BorderLayout.NORTH);
        javax.swing.JScrollPane menuScroll = new javax.swing.JScrollPane(menuWrap,
            javax.swing.JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        menuScroll.setBorder(BorderFactory.createEmptyBorder());
        menuScroll.setOpaque(false);
        menuScroll.getViewport().setOpaque(false);
        menuScroll.getVerticalScrollBar().setUnitIncrement(16);
        side.add(menuScroll, BorderLayout.CENTER);

        JPanel foot = new JPanel();
        foot.setOpaque(false);
        foot.setLayout(new BoxLayout(foot, BoxLayout.Y_AXIS));
        foot.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0x1F2937)),
            BorderFactory.createEmptyBorder(10, 0, 12, 0)));
        foot.add(new Nav(Theme.isDark() ? "Light mode" : "Dark mode", this::toggleTheme));
        foot.add(new Nav(Sound.enabled() ? "Sounds: on" : "Sounds: off", this::toggleSound));
        foot.add(new Nav("Log out", this::logout));
        foot.add(Box.createVerticalStrut(8));
        JPanel user = new JPanel(new BorderLayout(10, 0));
        user.setOpaque(false);
        user.setBorder(BorderFactory.createEmptyBorder(6, 20, 0, 12));
        user.setAlignmentX(LEFT_ALIGNMENT);
        user.add(new Badge(initials(Session.name), roleColor(), 34), BorderLayout.WEST);
        JPanel who = new JPanel();
        who.setOpaque(false);
        who.setLayout(new BoxLayout(who, BoxLayout.Y_AXIS));
        who.add(Theme.label(Session.name, Font.BOLD, 13, Color.WHITE));
        who.add(Theme.label(Session.role + "  |  " + Session.email, Font.PLAIN, 11, Theme.SIDEBAR_LABEL));
        user.add(who, BorderLayout.CENTER);
        foot.add(user);
        side.add(foot, BorderLayout.SOUTH);
        return side;
    }

    private static Color roleColor() {
        Color c = Theme.statusColor(Session.role);
        return c == null ? Theme.MUTED : c;
    }

    private static String initials(String name) {
        if (name == null || name.isBlank()) return "?";
        String[] p = name.trim().split("\\s+");
        return (p[0].substring(0, 1) + (p.length > 1 ? p[p.length - 1].substring(0, 1) : "")).toUpperCase();
    }

    /** Pages visible to the signed-in role, in sidebar order. */
    java.util.Set<String> pageTitles() {
        return pages.keySet();
    }

    void show(String title) {
        current = title;
        cards.show(content, title);
        content.play();
        navs.forEach((k, n) -> n.setSelected(k.equals(title)));
        try {
            refreshPage(title);
        } catch (Exception e) {
            Ui.error(this, e);
        }
    }

    /** Reloads one page from the database; errors propagate (used by tests). */
    void refreshPage(String title) {
        if (pages.get(title) instanceof Refreshable r) r.refresh();
    }

    private void toggleTheme() {
        Theme.toggle();
        MainFrame next = new MainFrame(current);
        next.setBounds(getBounds());
        next.setExtendedState(getExtendedState());
        next.setVisible(true);
        dispose();
    }

    private void toggleSound() {
        Sound.toggle();
        for (java.awt.Component c : ((JComponent) getContentPane()).getComponents()) relabelSound(c);
        Anim.toast(content, Sound.enabled() ? "Sounds on" : "Sounds off", Theme.INFO);
    }

    private static void relabelSound(java.awt.Component c) {
        if (c instanceof Nav n && n.getText().startsWith("Sounds:")) n.setText(Sound.enabled() ? "Sounds: on" : "Sounds: off");
        if (c instanceof java.awt.Container k) for (java.awt.Component x : k.getComponents()) relabelSound(x);
    }

    private void logout() {
        Session.clear();
        dispose();
        new LoginFrame().setVisible(true);
    }

    /** Sidebar entry. */
    static final class Nav extends JButton {
        private float hover;
        private javax.swing.Timer hoverAnim;

        Nav(String text, Runnable action) {
            super(text);
            setHorizontalAlignment(SwingConstants.LEFT);
            setFont(Theme.font(Font.PLAIN, 13));
            setForeground(Theme.SIDEBAR_TEXT);
            setBorder(BorderFactory.createEmptyBorder(0, 22, 0, 10));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setCursor(Cursors.hand());
            setAlignmentX(LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
            setPreferredSize(new Dimension(220, 34));
            addActionListener(e -> {
                Sound.click();
                try {
                    action.run();
                } catch (Exception ex) {
                    Ui.error(this, ex);
                }
            });
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { fade(1f); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { fade(0f); }
            });
        }

        private void fade(float to) {
            if (hoverAnim != null) hoverAnim.stop();
            float from = hover;
            hoverAnim = Anim.run(180, p -> {
                hover = (float) (from + (to - from) * p);
                repaint();
            }, null);
        }

        @Override
        public void setSelected(boolean b) {
            super.setSelected(b);
            setForeground(b ? Color.WHITE : Theme.SIDEBAR_TEXT);
            setFont(Theme.font(b ? Font.BOLD : Font.PLAIN, 13));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (isSelected()) {
                g2.setColor(new Color(0x4F46E5));
                g2.fillRoundRect(10, 3, getWidth() - 20, getHeight() - 6, 10, 10);
            } else if (hover > 0.01f) {
                g2.setComposite(java.awt.AlphaComposite.SrcOver.derive(Math.min(1f, hover)));
                g2.setColor(Theme.SIDEBAR_HOVER);
                int slide = Math.round((1 - hover) * 12);
                g2.fillRoundRect(10 + slide, 3, getWidth() - 20 - slide, getHeight() - 6, 10, 10);
                g2.setColor(new Color(0x818CF8));
                g2.fillRoundRect(10, 9, 3, getHeight() - 18, 3, 3);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Round coloured badge with initials. */
    static final class Badge extends JComponent {
        private final String text;
        private final Color color;
        private final int size;

        Badge(String text, Color color, int size) {
            this.text = text;
            this.color = color;
            this.size = size;
            setPreferredSize(new Dimension(size, size));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int y = (getHeight() - size) / 2;
            g2.setColor(color);
            g2.fillRoundRect(0, y, size, size, 10, 10);
            g2.setColor(Color.WHITE);
            g2.setFont(Theme.font(Font.BOLD, size * 0.38f));
            var fm = g2.getFontMetrics();
            g2.drawString(text, (size - fm.stringWidth(text)) / 2, y + (size + fm.getAscent() - fm.getDescent()) / 2);
            g2.dispose();
        }
    }
}
