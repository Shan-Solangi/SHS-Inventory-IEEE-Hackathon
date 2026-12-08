package com.inventory;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JComponent;
import javax.swing.JWindow;

/** Animated start-up splash: gradient, logo, title and a progress bar while the database opens. */
final class Splash extends JWindow {
    private double progress;
    private String status = "Starting...";
    private double spin;

    Splash() {
        setSize(560, 320);
        setLocationRelativeTo(null);
        setContentPane(new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                paintSplash((Graphics2D) g, getWidth(), getHeight());
            }
        });
        new javax.swing.Timer(16, e -> {
            spin += 0.06;
            repaint();
        }).start();
    }

    void step(double to, String text) {
        status = text;
        double from = progress;
        Anim.run(380, p -> progress = from + (to - from) * p, null);
    }

    private void paintSplash(Graphics2D g, int w, int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(0x312E81), w, h, new Color(0x7C3AED)));
        g.fillRect(0, 0, w, h);
        // drifting circles
        g.setColor(new Color(255, 255, 255, 22));
        g.fillOval((int) (w - 200 + Math.sin(spin) * 18), (int) (-80 + Math.cos(spin) * 14), 300, 300);
        g.fillOval((int) (-90 + Math.cos(spin * 0.8) * 16), (int) (h - 150 + Math.sin(spin * 0.8) * 12), 240, 240);
        // logo
        g.setColor(new Color(255, 255, 255, 46));
        g.fillRoundRect(44, 52, 64, 64, 18, 18);
        g.setColor(Color.WHITE);
        g.setFont(Theme.font(Font.BOLD, 26));
        FontMetrics fm = g.getFontMetrics();
        g.drawString("SI", 44 + (64 - fm.stringWidth("SI")) / 2, 52 + (64 + fm.getAscent() - fm.getDescent()) / 2);
        // spinner arc
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(255, 255, 255, 160));
        g.drawArc(w - 76, 56, 30, 30, (int) Math.toDegrees(-spin * 2), 260);
        // titles
        g.setColor(Color.WHITE);
        g.setFont(Theme.font(Font.BOLD, 32));
        g.drawString("Smart Inventory", 44, 166);
        g.setColor(new Color(0xC7D2FE));
        g.setFont(Theme.font(Font.PLAIN, 18));
        g.drawString("& Stock Management System", 44, 194);
        // progress bar
        int bw = w - 88, by = h - 64;
        g.setColor(new Color(255, 255, 255, 50));
        g.fillRoundRect(44, by, bw, 8, 8, 8);
        g.setColor(Color.WHITE);
        g.fillRoundRect(44, by, (int) (bw * progress), 8, 8, 8);
        g.setFont(Theme.font(Font.PLAIN, 12));
        g.setColor(new Color(0xE0E7FF));
        g.drawString(status, 44, by - 10);
        String pct = Math.round(progress * 100) + "%";
        g.drawString(pct, 44 + bw - g.getFontMetrics().stringWidth(pct), by - 10);
        g.setColor(new Color(0xA5B4FC));
        g.drawString("Java Swing  |  FlatLaf  |  SQLite  |  bcrypt + JWT", 44, h - 30);
    }
}
