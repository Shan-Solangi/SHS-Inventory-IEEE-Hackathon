package com.inventory;

import java.awt.BorderLayout;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableModel;

/** A screen: title + subtitle + actions, then a card holding a searchable table. */
abstract class Page extends JPanel implements MainFrame.Refreshable {
    protected final JTable table = Ui.table();
    private final JPanel actions = Ui.bar();
    private final JPanel header = new JPanel(new BorderLayout());

    Page(String title, String subtitle) {
        super(new BorderLayout(0, 16));
        setBackground(Theme.page());
        setBorder(BorderFactory.createEmptyBorder(22, 26, 22, 26));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(Theme.label(title, Font.BOLD, 24, Theme.text()));
        titles.add(Box.createVerticalStrut(2));
        titles.add(Theme.label(subtitle, Font.PLAIN, 13, Theme.subtle()));
        header.setOpaque(false);
        header.add(titles, BorderLayout.WEST);
        JPanel right = new JPanel(new BorderLayout());
        right.setOpaque(false);
        right.add(actions, BorderLayout.SOUTH);
        header.add(right, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
    }

    /** Buttons on the right of the title; null entries (no permission) are skipped. */
    protected void actions(JComponent... cs) {
        for (JComponent c : cs) if (c != null) actions.add(c);
    }

    /** Only build a write button when the role allows it. */
    protected static JComponent when(String permission, JComponent c) {
        return Session.can(permission) ? c : null;
    }

    /** Card with a heading, live search box, row count and the given table. */
    static JPanel tableCard(JTable t, String heading) {
        Theme.Card card = new Theme.Card(new BorderLayout(0, 10), 14);
        JTextField search = new JTextField(18);
        search.putClientProperty("JTextField.placeholderText", "Search...");
        search.putClientProperty("JTextField.showClearButton", true);
        JLabel count = Theme.label("", Font.PLAIN, 12, Theme.subtle());
        Runnable update = () -> {
            Ui.filter(t, search.getText());
            count.setText(t.getRowCount() + (t.getRowCount() == 1 ? " row" : " rows"));
        };
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { update.run(); }
            @Override public void removeUpdate(DocumentEvent e) { update.run(); }
            @Override public void changedUpdate(DocumentEvent e) { update.run(); }
        });
        // the row sorter is replaced after the model, so re-filter and recount once it exists
        t.addPropertyChangeListener("rowSorter", e -> update.run());
        t.addPropertyChangeListener("model", e -> ((TableModel) e.getNewValue()).addTableModelListener(x -> update.run()));
        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        if (heading != null) top.add(Theme.label(heading, Font.BOLD, 15, Theme.text()), BorderLayout.WEST);
        JPanel right = Ui.bar(count, search);
        top.add(right, BorderLayout.EAST);
        card.add(top, BorderLayout.NORTH);
        card.add(Ui.scroll(t), BorderLayout.CENTER);
        return card;
    }

    /** Default body: a single table card. */
    protected void tableBody(String heading) {
        add(tableCard(table, heading), BorderLayout.CENTER);
    }

    protected void load(String sql, Object... args) {
        table.setModel(Db.model(sql, args));
    }
}
