package com.inventory;

import java.awt.AWTEvent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;

/** Custom brand cursors drawn in code: an indigo arrow, and a violet "pointer" arrow with a ring for clickable things. */
final class Cursors {
    private static Cursor arrow;
    private static Cursor hand;

    private Cursors() {}

    static Cursor arrow() {
        if (arrow == null) arrow = make(false);
        return arrow;
    }

    static Cursor hand() {
        if (hand == null) hand = make(true);
        return hand;
    }

    /** Gives every window that opens the custom arrow cursor. */
    static void install() {
        if (GraphicsEnvironment.isHeadless()) return;
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e.getID() == WindowEvent.WINDOW_OPENED && e.getSource() instanceof Window w) w.setCursor(arrow());
        }, AWTEvent.WINDOW_EVENT_MASK);
    }

    static BufferedImage image(boolean pointer, int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        double s = size / 32.0;
        g.scale(s, s);
        Path2D p = new Path2D.Double();
        p.moveTo(2, 1);
        p.lineTo(2, 21);
        p.lineTo(7, 16.5);
        p.lineTo(10.5, 24);
        p.lineTo(13.5, 22.6);
        p.lineTo(10.2, 15.4);
        p.lineTo(16.5, 15.4);
        p.closePath();
        g.setColor(new Color(0, 0, 0, 60));
        g.translate(1.2, 1.2);
        g.fill(p);
        g.translate(-1.2, -1.2);
        g.setColor(pointer ? new Color(0x7C3AED) : new Color(0x4F46E5));
        g.fill(p);
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(Color.WHITE);
        g.draw(p);
        if (pointer) {
            g.setColor(new Color(0x7C3AED));
            g.setStroke(new BasicStroke(2f));
            g.drawOval(17, 17, 11, 11);
            g.setColor(new Color(0xC4B5FD));
            g.fill(new java.awt.geom.Ellipse2D.Double(20.5, 20.5, 4, 4));
        }
        g.dispose();
        return img;
    }

    private static Cursor make(boolean pointer) {
        try {
            Toolkit tk = Toolkit.getDefaultToolkit();
            Dimension best = tk.getBestCursorSize(32, 32);
            int size = Math.max(16, Math.min(best.width, best.height));
            if (size <= 0) throw new IllegalStateException();
            return tk.createCustomCursor(image(pointer, size), new Point(Math.round(2f * size / 32), Math.round(1f * size / 32)),
                pointer ? "inventory-pointer" : "inventory-arrow");
        } catch (Exception | Error e) {
            return Cursor.getPredefinedCursor(pointer ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR);
        }
    }
}
