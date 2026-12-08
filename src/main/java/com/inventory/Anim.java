package com.inventory;

import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.util.function.DoubleConsumer;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Lightweight Swing animations: easing timer, fade-in panel, count-up label and toast notifications. */
final class Anim {
    private Anim() {}

    /** Calls onFrame with eased progress 0..1 for ms milliseconds (about 60 fps), then done. */
    static Timer run(int ms, DoubleConsumer onFrame, Runnable done) {
        long start = System.nanoTime();
        Timer t = new Timer(15, null);
        t.addActionListener(e -> {
            double p = Math.min(1, (System.nanoTime() - start) / 1e6 / ms);
            onFrame.accept(easeOut(p));
            if (p >= 1) {
                t.stop();
                if (done != null) done.run();
            }
        });
        onFrame.accept(0);
        t.start();
        return t;
    }

    static double easeOut(double p) {
        return 1 - Math.pow(1 - p, 3);
    }

    /** Panel whose children fade and slide in when {@link #play()} is called. */
    static class FadePanel extends JPanel {
        private float alpha = 1f;
        private Timer timer;

        FadePanel(LayoutManager layout) {
            super(layout);
        }

        void play() {
            if (timer != null) timer.stop();
            timer = run(320, p -> {
                alpha = (float) p;
                repaint();
            }, null);
        }

        @Override
        public void paint(Graphics g) {
            if (alpha >= 1f) {
                super.paint(g);
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(getBackground());
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.setComposite(AlphaComposite.SrcOver.derive(alpha));
            g2.translate(0, Math.round((1 - alpha) * 14));
            super.paint(g2);
            g2.dispose();
        }
    }

    /** Label that counts up to a number. */
    static final class CountLabel extends JLabel {
        private Timer timer;

        void countTo(double target, String format) {
            if (timer != null) timer.stop();
            timer = run(900, p -> setText(String.format(format, format.contains("d") ? (Object) Math.round(target * p) : (Object) (target * p))), null);
        }
    }

    /** Rounded notification that slides up in the bottom-right corner of a window, then fades out. */
    static void toast(Component anywhere, String message) {
        toast(anywhere, message, Theme.SUCCESS);
    }

    static void toast(Component anywhere, String message, Color accent) {
        JRootPane root = SwingUtilities.getRootPane(anywhere);
        if (root == null) return;
        if (Theme.DANGER.equals(accent)) Sound.error();
        else if (Theme.SUCCESS.equals(accent)) Sound.success();
        else Sound.notifySoft();
        JLayeredPane layer = root.getLayeredPane();
        float[] alpha = {0f};
        JPanel box = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setComposite(AlphaComposite.SrcOver.derive(alpha[0]));
                g2.setColor(new Color(0x111827));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.setColor(accent);
                g2.fillRoundRect(0, 0, 6, getHeight(), 6, 6);
                g2.dispose();
            }

            @Override
            public void paint(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setComposite(AlphaComposite.SrcOver.derive(alpha[0]));
                super.paint(g2);
                g2.dispose();
            }
        };
        box.setOpaque(false);
        box.setBorder(BorderFactory.createEmptyBorder(14, 22, 14, 22));
        JLabel l = new JLabel("•  " + message);
        l.setFont(Theme.font(Font.BOLD, 13));
        l.setForeground(Color.WHITE);
        box.add(l);
        java.awt.Dimension d = box.getPreferredSize();
        int w = Math.max(d.width, 260), h = d.height;
        int stacked = 0;
        for (Component c : layer.getComponentsInLayer(JLayeredPane.POPUP_LAYER)) {
            if ("toast".equals(c.getName())) stacked++;
        }
        box.setName("toast");
        int x = layer.getWidth() - w - 28, yEnd = layer.getHeight() - h - 28 - stacked * (h + 10);
        box.setBounds(x, yEnd + 40, w, h);
        layer.add(box, JLayeredPane.POPUP_LAYER);
        run(350, p -> {
            alpha[0] = (float) p;
            box.setLocation(x, (int) (yEnd + 40 * (1 - p)));
            layer.repaint();
        }, () -> {
            Timer hold = new Timer(2200, e -> run(400, p -> {
                alpha[0] = (float) (1 - p);
                layer.repaint();
            }, () -> {
                layer.remove(box);
                layer.repaint();
            }));
            hold.setRepeats(false);
            hold.start();
        });
    }
}
