package com.inventory;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;

/** AI chat page: ask about stock, sales and reorders, or tell it to record sales/purchases/POs (with confirmation). */
class AssistantPanel extends JPanel implements MainFrame.Refreshable {
    private final Assistant bot = new Assistant();
    private final JPanel thread = new JPanel();
    private final JScrollPane scroll;
    private final JTextField input = new JTextField();
    private final JButton send = Theme.primary("Send", this::sendTyped);
    private Typing typing;
    private boolean busy;

    AssistantPanel() {
        super(new BorderLayout(0, 14));
        setBackground(Theme.page());
        setBorder(BorderFactory.createEmptyBorder(22, 26, 22, 26));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(Theme.label("AI Assistant", Font.BOLD, 24, Theme.text()));
        titles.add(Box.createVerticalStrut(2));
        titles.add(Theme.label("Ask about stock, sales and reorders, or tell it to record a sale. Powered by Groq ("
            + Groq.model() + ")", Font.PLAIN, 13, Theme.subtle()));
        header.add(titles, BorderLayout.WEST);
        JPanel right = new JPanel(new BorderLayout());
        right.setOpaque(false);
        right.add(Ui.bar(Theme.secondary("New chat", this::newChat)), BorderLayout.SOUTH);
        header.add(right, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        thread.setLayout(new BoxLayout(thread, BoxLayout.Y_AXIS));
        thread.setOpaque(false);
        thread.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(thread, BorderLayout.NORTH);
        scroll = new JScrollPane(top);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(18);

        Theme.Card card = new Theme.Card(new BorderLayout(0, 10), 14);
        card.add(scroll, BorderLayout.CENTER);
        card.add(composer(), BorderLayout.SOUTH);
        add(card, BorderLayout.CENTER);
        welcome();
    }

    private JComponent composer() {
        JPanel box = new JPanel(new BorderLayout(0, 8));
        box.setOpaque(false);
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        chips.setOpaque(false);
        for (String s : List.of("What is low on stock?", "What should I reorder this week?", "Top sellers last 30 days",
            "Give me a quick business summary", "Which products are dead stock?")) {
            chips.add(chip(s));
        }
        box.add(chips, BorderLayout.NORTH);
        input.putClientProperty("JTextField.placeholderText", "Ask anything, e.g. \"sell 3 wireless mice\" or \"how much stock value do we have?\"");
        input.setFont(Theme.font(Font.PLAIN, 14));
        input.addActionListener(e -> sendTyped());
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.add(input, BorderLayout.CENTER);
        row.add(send, BorderLayout.EAST);
        box.add(row, BorderLayout.SOUTH);
        return box;
    }

    private JComponent chip(String text) {
        JButton b = new JButton(text);
        b.setFont(Theme.font(Font.PLAIN, 12));
        b.setFocusPainted(false);
        b.putClientProperty("JButton.buttonType", "roundRect");
        b.setCursor(Cursors.hand());
        b.addActionListener(e -> send(text));
        return b;
    }

    private void welcome() {
        String hi = Session.greeting() + "! I'm your inventory assistant. I can read live data "
            + "from this workspace (stock, sales, suppliers, purchase orders, reorder and ABC analysis) and, as "
            + ("admin".equals(Session.role) ? "an " : "a ") + Session.role + ", I can also do things for you, like recording a sale. I always ask before changing anything.";
        if (!Groq.configured()) {
            hi = "The AI assistant is not set up yet. Add a line GROQ_API_KEY=your-key to the .env file next to run.bat, then restart the app.";
        }
        addBubble(hi, false);
    }

    private void newChat() {
        bot.reset();
        thread.removeAll();
        welcome();
    }

    @Override
    public void refresh() {
        SwingUtilities.invokeLater(input::requestFocusInWindow);
    }

    private void sendTyped() {
        String t = input.getText().trim();
        if (!t.isEmpty()) send(t);
    }

    private void send(String text) {
        if (busy) return;
        busy = true;
        input.setText("");
        send.setEnabled(false);
        addBubble(text, true);
        typing = new Typing();
        addRow(typing, false);
        java.awt.Component self = this;
        new SwingWorker<String, String>() {
            @Override
            protected String doInBackground() {
                return bot.ask(text, AssistantPanel.this::confirmOnEdt, this::publish);
            }

            @Override
            protected void process(List<String> tools) {
                for (String t : tools) typing.setStep(t);
            }

            @Override
            protected void done() {
                removeTyping();
                String answer;
                try {
                    answer = get();
                } catch (Exception e) {
                    Throwable c = e.getCause() == null ? e : e.getCause();
                    answer = c instanceof AppException ? c.getMessage() : "Something went wrong: " + c.getMessage();
                }
                addBubble(answer, false);
                Sound.notifySoft();
                if (bot.changedData) {
                    bot.changedData = false;
                    Anim.toast(self, "AI assistant updated the inventory", Theme.SUCCESS);
                }
                busy = false;
                send.setEnabled(true);
                input.requestFocusInWindow();
            }
        }.execute();
    }

    /** Shows the confirmation dialog on the Swing thread and waits for the answer. */
    private boolean confirmOnEdt(String action) {
        AtomicBoolean ok = new AtomicBoolean();
        try {
            SwingUtilities.invokeAndWait(() -> ok.set(JOptionPane.showConfirmDialog(this, action + "\n\nThe AI assistant wants to do this. Allow it?",
                "Confirm AI action", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION));
        } catch (Exception e) {
            return false;
        }
        return ok.get();
    }

    private void removeTyping() {
        if (typing != null) {
            typing.stop();
            thread.remove(typing.getParent());
            typing = null;
        }
    }

    private void addBubble(String text, boolean mine) {
        addRow(new Bubble(text, mine), mine);
    }

    private void addRow(JComponent c, boolean mine) {
        JPanel row = new JPanel(new FlowLayout(mine ? FlowLayout.RIGHT : FlowLayout.LEFT, 0, 4));
        row.setOpaque(false);
        if (!mine) {
            MainFrame.Badge ai = new MainFrame.Badge("AI", Theme.PURPLE, 30);
            JPanel wrap = new JPanel(new BorderLayout());
            wrap.setOpaque(false);
            wrap.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8));
            wrap.add(ai, BorderLayout.NORTH);
            row.add(wrap);
        }
        row.add(c);
        row.setAlignmentX(LEFT_ALIGNMENT);
        thread.add(row);
        thread.revalidate();
        // slide the new message in, then keep the newest message in view
        Anim.run(260, p -> {
            row.setBorder(BorderFactory.createEmptyBorder((int) Math.round((1 - p) * 14), 0, 0, 0));
            row.revalidate();
            scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
        }, () -> SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum())));
    }

    static String html(String text) {
        String esc = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
        return "<html><div style='width:" + Math.min(560, Math.max(60, text.length() * 7)) + "px'>" + esc + "</div></html>";
    }

    /** Rounded chat bubble. */
    static final class Bubble extends JPanel {
        private final boolean mine;

        Bubble(String text, boolean mine) {
            super(new BorderLayout());
            this.mine = mine;
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
            JLabel l = new JLabel(html(text));
            l.setFont(Theme.font(Font.PLAIN, 14));
            l.setForeground(mine ? Color.WHITE : Theme.text());
            l.setToolTipText("Double-click to copy");
            l.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) {
                        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                            .setContents(new java.awt.datatransfer.StringSelection(text), null);
                        Anim.toast(l, "Copied to clipboard");
                    }
                }
            });
            add(l);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(mine ? Theme.ACCENT : (Theme.isDark() ? new Color(0x1F2937) : new Color(0xEEF2FF)));
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Animated "thinking" bubble that also shows which tool the AI is using. */
    final class Typing extends JPanel {
        private final Timer timer;
        private final JLabel step = Theme.label("Thinking", Font.ITALIC, 13, Theme.subtle());
        private int phase;

        Typing() {
            super(new BorderLayout(10, 0));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
            JComponent dots = new JComponent() {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    for (int i = 0; i < 3; i++) {
                        double t = Math.sin((phase / 6.0) - i * 0.9);
                        int y = 8 - (int) Math.round(Math.max(0, t) * 5);
                        g2.setColor(new Color(0x7C3AED));
                        g2.fillOval(i * 12, y, 8, 8);
                    }
                    g2.dispose();
                }
            };
            dots.setPreferredSize(new Dimension(34, 18));
            add(dots, BorderLayout.WEST);
            add(step, BorderLayout.CENTER);
            timer = new Timer(40, e -> {
                phase++;
                dots.repaint();
            });
            timer.start();
        }

        void setStep(String s) {
            step.setText(s.endsWith("...") ? s : s + "...");
        }

        void stop() {
            timer.stop();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.isDark() ? new Color(0x1F2937) : new Color(0xEEF2FF));
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
            g2.dispose();
            super.paintComponent(g);
        }
    }
}
