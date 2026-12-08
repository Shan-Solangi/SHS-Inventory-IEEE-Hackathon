package com.inventory;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.WindowConstants;

/** Sign-in window (replaces app/ui/auth_view.py). */
public class LoginFrame extends JFrame {
    private final JTextField email = new JTextField();
    private final JPasswordField password = new JPasswordField();
    private final JLabel error = Theme.label(" ", Font.PLAIN, 12, Theme.DANGER);

    public LoginFrame() {
        super("Smart Inventory - Sign in");
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        JPanel root = new JPanel(new GridLayout(1, 2));
        root.add(new Brand());
        root.add(form());
        setContentPane(root);
        setSize(940, 580);
        setMinimumSize(new Dimension(860, 540));
        setLocationRelativeTo(null);
    }

    private JComponent form() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(Theme.card());
        JPanel f = new JPanel();
        f.setOpaque(false);
        f.setLayout(new BoxLayout(f, BoxLayout.Y_AXIS));
        f.setPreferredSize(new Dimension(340, 440));

        f.add(left(Theme.label("Welcome back", Font.BOLD, 26, Theme.text())));
        f.add(Box.createVerticalStrut(4));
        f.add(left(Theme.label("Sign in to manage your inventory", Font.PLAIN, 13, Theme.subtle())));
        f.add(Box.createVerticalStrut(26));

        email.putClientProperty("JTextField.placeholderText", "you@company.com");
        password.putClientProperty("JTextField.placeholderText", "Password");
        password.putClientProperty("JPasswordField.showRevealButton", true);
        for (JTextField t : new JTextField[] {email, password}) {
            t.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            t.setPreferredSize(new Dimension(340, 40));
            t.setFont(Theme.font(Font.PLAIN, 14));
            t.setAlignmentX(LEFT_ALIGNMENT);
        }
        f.add(left(Theme.label("Email", Font.BOLD, 12, Theme.text())));
        f.add(Box.createVerticalStrut(6));
        f.add(email);
        f.add(Box.createVerticalStrut(14));
        f.add(left(Theme.label("Password", Font.BOLD, 12, Theme.text())));
        f.add(Box.createVerticalStrut(6));
        f.add(password);
        f.add(Box.createVerticalStrut(8));
        f.add(left(error));
        f.add(Box.createVerticalStrut(8));

        JButton login = Theme.primary("Sign in", this::login);
        login.setFont(Theme.font(Font.BOLD, 14));
        login.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        login.setAlignmentX(LEFT_ALIGNMENT);
        f.add(login);
        f.add(Box.createVerticalStrut(10));
        JButton register = Theme.secondary("Create a new workspace", this::register);
        register.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        register.setAlignmentX(LEFT_ALIGNMENT);
        f.add(register);
        f.add(Box.createVerticalStrut(22));

        f.add(left(Theme.label("DEMO ACCOUNTS  (password: password123)", Font.BOLD, 11, Theme.subtle())));
        f.add(Box.createVerticalStrut(8));
        JPanel demos = new JPanel(new GridLayout(1, 3, 8, 0));
        demos.setOpaque(false);
        demos.setAlignmentX(LEFT_ALIGNMENT);
        demos.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        java.util.Map<String, String> who = java.util.Map.of("admin", "Shan", "manager", "Shahzaib", "staff", "Hamza");
        for (String r : new String[] {"admin", "manager", "staff"}) {
            JButton b = Theme.secondary("<html><center><b>" + who.get(r) + "</b><br><span style='font-size:9px'>"
                + r.substring(0, 1).toUpperCase() + r.substring(1) + "</span></center></html>", () -> {
                email.setText(r + "@demo.local");
                password.setText("password123");
                login();
            });
            b.setForeground(Theme.statusColor(r));
            b.setCursor(Cursors.hand());
            demos.add(b);
        }
        f.add(demos);

        getRootPane().setDefaultButton(login);
        outer.add(f, new GridBagConstraints(0, 0, 1, 1, 1, 1, GridBagConstraints.CENTER, GridBagConstraints.NONE,
            new Insets(0, 0, 0, 0), 0, 0));
        return outer;
    }

    private static JComponent left(JComponent c) {
        c.setAlignmentX(LEFT_ALIGNMENT);
        return c;
    }

    private void login() {
        try {
            Service.login(email.getText(), new String(password.getPassword()));
        } catch (AppException e) {
            error.setText(e.getMessage());
            shake();
            password.selectAll();
            password.requestFocusInWindow();
            return;
        }
        new MainFrame().setVisible(true);
        dispose();
    }

    /** Small horizontal shake on a failed sign-in. */
    private void shake() {
        Sound.error();
        java.awt.Point start = getLocation();
        Anim.run(420, p -> setLocation(start.x + (int) (Math.sin(p * Math.PI * 6) * 10 * (1 - p)), start.y),
            () -> setLocation(start));
    }

    private void register() {
        Ui.Form f = new Ui.Form().text("Full name", "").text("Email", "").password("Password").password("Confirm password");
        if (!f.show(this, "Create workspace")) return;
        if (!f.str("Password").equals(f.str("Confirm password"))) throw new AppException("Passwords do not match");
        Service.register(f.str("Full name"), f.str("Email"), f.str("Password"));
        email.setText(f.str("Email").toLowerCase());
        password.setText("");
        error.setText(" ");
        Ui.info(this, "Workspace created. Sign in with " + email.getText());
    }

    /** Left-hand gradient panel with the product pitch. */
    private static final class Brand extends JPanel {
        private double phase;
        private final javax.swing.Timer drift = new javax.swing.Timer(30, e -> {
            phase += 0.02;
            repaint();
        });

        @Override
        public void addNotify() {
            super.addNotify();
            drift.start();
        }

        @Override
        public void removeNotify() {
            drift.stop();
            super.removeNotify();
        }

        Brand() {
            super(new BorderLayout());
            setBorder(BorderFactory.createEmptyBorder(48, 48, 40, 40));
            JPanel top = new JPanel();
            top.setOpaque(false);
            top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
            MainFrame.Badge badge = new MainFrame.Badge("SI", new Color(255, 255, 255, 40), 48);
            badge.setAlignmentX(LEFT_ALIGNMENT);
            badge.setMaximumSize(new Dimension(48, 48));
            top.add(badge);
            top.add(Box.createVerticalStrut(28));
            top.add(left(Theme.label("Smart Inventory", Font.BOLD, 32, Color.WHITE)));
            top.add(left(Theme.label("& Stock Management", Font.PLAIN, 22, new Color(0xC7D2FE))));
            top.add(Box.createVerticalStrut(28));
            String[] points = {
                "Live stock from an append-only ledger",
                "Purchases, sales, returns and purchase orders",
                "Reorder points, ABC and fast/slow/dead analysis",
                "Admin, manager and staff roles with a full audit log",
            };
            for (String p : points) {
                top.add(left(Theme.label("•   " + p, Font.PLAIN, 14, new Color(0xE0E7FF))));
                top.add(Box.createVerticalStrut(12));
            }
            add(top, BorderLayout.NORTH);
            add(Theme.label("Hackathon Fall '26  |  Java Swing + SQLite", Font.PLAIN, 12, new Color(0xA5B4FC)), BorderLayout.SOUTH);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setPaint(new GradientPaint(0, 0, new Color(0x4338CA), getWidth(), getHeight(), new Color(0x7C3AED)));
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.setColor(new Color(255, 255, 255, 18));
            g2.fillOval((int) (getWidth() - 220 + Math.sin(phase) * 24), (int) (getHeight() - 260 + Math.cos(phase) * 18), 380, 380);
            g2.fillOval((int) (-120 + Math.cos(phase * 0.7) * 20), (int) (-140 + Math.sin(phase * 0.7) * 16), 300, 300);
            g2.setColor(new Color(255, 255, 255, 10));
            g2.fillOval((int) (getWidth() * 0.55 + Math.sin(phase * 1.3) * 30), (int) (getHeight() * 0.42), 140, 140);
            g2.dispose();
        }
    }
}
