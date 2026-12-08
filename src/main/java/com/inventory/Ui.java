package com.inventory;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

/** Swing helpers, dialogs and input validation. */
final class Ui {
    private Ui() {}

    /** Combo-box entry with a database id. */
    record Item(long id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    static final Item NONE = new Item(0, "(none)");

    static DefaultTableModel model(String[] cols, List<Object[]> rows) {
        DefaultTableModel m = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int c) {
                for (int r = 0; r < getRowCount(); r++) {
                    Object v = getValueAt(r, c);
                    if (v != null) return v instanceof Number ? (v instanceof Double ? Double.class : Long.class) : v.getClass();
                }
                return Object.class;
            }
        };
        for (Object[] r : rows) {
            for (int i = 0; i < r.length; i++) if (r[i] instanceof Integer n) r[i] = n.longValue();
            m.addRow(r);
        }
        return m;
    }

    static JTable table() {
        return new Grid();
    }

    /** Styled read-only table: friendly headers, money/number formats, coloured status pills. */
    static final class Grid extends JTable {
        private static final java.util.Set<String> PILLS = java.util.Set.of("status", "class", "classification", "type", "role");
        private static final java.util.Set<String> MONEY = java.util.Set.of("unit_price", "total", "revenue", "line_total", "total_amount");
        private static final javax.swing.border.Border HEADER_PAD = javax.swing.BorderFactory.createEmptyBorder(0, 12, 0, 12);

        Grid() {
            setAutoCreateRowSorter(true);
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            setFillsViewportHeight(true);
            setShowVerticalLines(false);
            setRowHeight(32);
            getTableHeader().setReorderingAllowed(false);
            getTableHeader().setFont(Theme.font(java.awt.Font.BOLD, 12));
            javax.swing.table.TableCellRenderer headerDefault = getTableHeader().getDefaultRenderer();
            getTableHeader().setDefaultRenderer((t, v, s, f, r, c) -> {
                Component comp = headerDefault.getTableCellRendererComponent(t, v, s, f, r, c);
                if (comp instanceof JLabel l) {
                    l.setHorizontalAlignment(JLabel.LEFT);
                    l.setForeground(Theme.subtle());
                    l.setBorder(HEADER_PAD);
                }
                return comp;
            });
            Cell cell = new Cell();
            setDefaultRenderer(Object.class, cell);
            setDefaultRenderer(Number.class, cell);
            setDefaultRenderer(Long.class, cell);
            setDefaultRenderer(Double.class, cell);
        }

        @Override
        public void setModel(javax.swing.table.TableModel m) {
            super.setModel(m);
            if (getColumnModel() == null) return;
            java.awt.FontMetrics body = getFontMetrics(Theme.font(java.awt.Font.PLAIN, 13));
            java.awt.FontMetrics head = getFontMetrics(Theme.font(java.awt.Font.BOLD, 12));
            int rows = Math.min(m.getRowCount(), 200);
            for (int i = 0; i < getColumnCount(); i++) {
                javax.swing.table.TableColumn col = getColumnModel().getColumn(i);
                String raw = m.getColumnName(col.getModelIndex());
                String title = humanize(raw);
                col.setHeaderValue(title);
                if ("id".equals(raw)) {
                    col.setPreferredWidth(50);
                    col.setMaxWidth(70);
                    continue;
                }
                // size each column to its content (capped) so names are not cut off
                int w = head.stringWidth(title);
                for (int r = 0; r < rows; r++) {
                    Object v = m.getValueAt(r, col.getModelIndex());
                    if (v != null) w = Math.max(w, body.stringWidth(v.toString()));
                }
                col.setPreferredWidth(Math.min(w + 30, 320));
            }
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            if (getRowCount() == 0) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(Theme.font(java.awt.Font.PLAIN, 13));
                g2.setColor(Theme.subtle());
                String msg = "Nothing to show";
                java.awt.FontMetrics fm = g2.getFontMetrics();
                g2.drawString(msg, (getWidth() - fm.stringWidth(msg)) / 2, Math.min(getHeight() / 2, 70));
                g2.dispose();
            }
        }

        String raw(int viewCol) {
            return getModel().getColumnName(convertColumnIndexToModel(viewCol));
        }
    }

    static String humanize(String raw) {
        if ("id".equals(raw)) return "#";
        if (raw.endsWith("_%")) raw = raw.substring(0, raw.length() - 2) + " %";
        StringBuilder sb = new StringBuilder();
        for (String w : raw.split("_")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.equals("sku") || w.equals("po") ? w.toUpperCase() : Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        return sb.toString();
    }

    /** Cell renderer with padding, number alignment and status pills. */
    static final class Cell extends javax.swing.table.DefaultTableCellRenderer {
        private java.awt.Color pill;

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            String col = t instanceof Grid g ? g.raw(c) : "";
            Object shown = v;
            pill = null;
            setForeground(null);
            setFont(Theme.font(java.awt.Font.PLAIN, 13));
            if (v instanceof Double d && Grid.MONEY.contains(col)) shown = String.format("%,.2f", d);
            else if (v instanceof Number n && Grid.MONEY.contains(col)) shown = String.format("%,.2f", n.doubleValue());
            Component comp = super.getTableCellRendererComponent(t, shown, sel, false, r, c);
            setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 12, 0, 12));
            setHorizontalAlignment(v instanceof Number ? RIGHT : LEFT);
            if (Grid.PILLS.contains(col) && v != null) {
                pill = Theme.statusColor(v.toString());
                if (pill != null) {
                    setText(v.toString().replace('_', ' '));
                    setHorizontalAlignment(LEFT);
                }
            }
            if ("quantity".equals(col) && Boolean.TRUE.equals(t.getClientProperty("signed")) && v instanceof Number n) {
                setText((n.longValue() > 0 ? "+" : "") + n);
                if (!sel) setForeground(n.longValue() < 0 ? Theme.DANGER : Theme.SUCCESS);
            }
            if ("id".equals(col) && !sel) setForeground(Theme.subtle());
            return comp;
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            if (pill == null) {
                super.paintComponent(g);
                return;
            }
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(getBackground());
            g2.fillRect(0, 0, getWidth(), getHeight());
            java.awt.Font f = Theme.font(java.awt.Font.BOLD, 11);
            g2.setFont(f);
            String text = getText();
            java.awt.FontMetrics fm = g2.getFontMetrics();
            int w = fm.stringWidth(text) + 18;
            int h = 20;
            int y = (getHeight() - h) / 2;
            g2.setColor(new java.awt.Color(pill.getRed(), pill.getGreen(), pill.getBlue(), Theme.isDark() ? 60 : 32));
            g2.fillRoundRect(10, y, w, h, h, h);
            g2.setColor(Theme.isDark() ? pill.brighter() : pill.darker());
            g2.drawString(text, 19, y + (h + fm.getAscent() - fm.getDescent()) / 2);
            g2.dispose();
        }
    }

    /** Case-insensitive filter over every column. */
    static void filter(JTable t, String text) {
        if (!(t.getRowSorter() instanceof javax.swing.table.TableRowSorter<?> s)) return;
        @SuppressWarnings("unchecked")
        javax.swing.table.TableRowSorter<javax.swing.table.TableModel> sorter = (javax.swing.table.TableRowSorter<javax.swing.table.TableModel>) s;
        sorter.setRowFilter(text == null || text.isBlank() ? null
            : javax.swing.RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(text.trim())));
    }

    static JScrollPane scroll(JComponent c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(javax.swing.BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(Theme.card());
        return sp;
    }

    static Long selectedId(JTable t) {
        int r = t.getSelectedRow();
        if (r < 0) return null;
        Object v = t.getModel().getValueAt(t.convertRowIndexToModel(r), 0);
        return v == null ? null : ((Number) v).longValue();
    }

    static long requireSelected(JTable t, String what) {
        Long id = selectedId(t);
        if (id == null) throw new AppException("Select a " + what + " first");
        return id;
    }

    static void error(Component p, Throwable e) {
        String msg = e instanceof AppException ? e.getMessage() : new AppException(e).getMessage();
        Sound.error();
        JOptionPane.showMessageDialog(p, msg, "Error", JOptionPane.ERROR_MESSAGE);
    }

    static void info(Component p, String msg) {
        JOptionPane.showMessageDialog(p, msg, "Inventory", JOptionPane.INFORMATION_MESSAGE);
    }

    static boolean confirm(Component p, String msg) {
        return JOptionPane.showConfirmDialog(p, msg, "Confirm", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }

    /** Button whose action shows any error in a dialog. */
    static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setCursor(Cursors.hand());
        b.addActionListener(e -> {
            try {
                action.run();
            } catch (Exception ex) {
                error(b, ex);
            }
        });
        return b;
    }

    static JPanel bar(JComponent... cs) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        p.setOpaque(false);
        for (JComponent c : cs) if (c != null) p.add(c);
        return p;
    }

    /** id/label pairs for combo boxes; the query must return (id, label). */
    static List<Item> items(boolean withNone, String sql, Object... args) {
        List<Item> out = new ArrayList<>();
        if (withNone) out.add(NONE);
        for (Map<String, Object> r : Db.query(sql, args)) {
            var it = r.values().iterator();
            out.add(new Item(Db.num(it.next()), String.valueOf(it.next())));
        }
        return out;
    }

    static void exportCsv(Component parent, JTable t, String defaultName) {
        Session.require("export:view");
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(defaultName + ".csv"));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        writeCsv(fc.getSelectedFile(), t);
        info(parent, "Exported " + t.getRowCount() + " rows to\n" + fc.getSelectedFile());
    }

    static void exportPdf(Component parent, JTable t, String name, String title) {
        Session.require("export:view");
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(name + ".pdf"));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        Pdf.write(fc.getSelectedFile(), title, t);
        Anim.toast(parent, "PDF exported: " + fc.getSelectedFile().getName(), Theme.INFO);
    }

    /** Writes the visible (filtered, sorted) rows of a table as CSV. */
    static void writeCsv(File file, JTable t) {
        try (PrintWriter w = new PrintWriter(file, StandardCharsets.UTF_8)) {
            int cols = t.getColumnCount();
            List<String> h = new ArrayList<>();
            for (int c = 0; c < cols; c++) h.add(csv(t.getModel().getColumnName(t.convertColumnIndexToModel(c))));
            w.println(String.join(",", h));
            for (int r = 0; r < t.getRowCount(); r++) {
                List<String> line = new ArrayList<>();
                for (int c = 0; c < cols; c++) line.add(csv(t.getValueAt(r, c)));
                w.println(String.join(",", line));
            }
        } catch (Exception e) {
            throw new AppException(e);
        }
    }

    static String csv(Object v) {
        String s = v == null ? "" : v.toString();
        if (s.matches("^[=+\\-@].*")) s = "'" + s; // guard against spreadsheet formula injection
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    // ---------- validation (mirrors app/services/validation.py) ----------

    static String required(String v, String field) {
        if (v == null || v.isBlank()) throw new AppException(field + " is required");
        return v.trim();
    }

    static long positiveInt(String v, String field) {
        try {
            long n = Long.parseLong(required(v, field));
            if (n <= 0) throw new AppException(field + " must be greater than 0");
            return n;
        } catch (NumberFormatException e) {
            throw new AppException(field + " must be a whole number");
        }
    }

    static long nonNegativeInt(String v, String field) {
        try {
            long n = Long.parseLong(required(v, field));
            if (n < 0) throw new AppException(field + " must be 0 or more");
            return n;
        } catch (NumberFormatException e) {
            throw new AppException(field + " must be a whole number");
        }
    }

    static double nonNegative(String v, String field) {
        try {
            double n = Double.parseDouble(required(v, field));
            if (n < 0 || Double.isNaN(n) || Double.isInfinite(n)) throw new AppException(field + " must be 0 or more");
            return n;
        } catch (NumberFormatException e) {
            throw new AppException(field + " must be a number");
        }
    }

    /** ISO date, defaults to today, must not be in the future. */
    static String date(String v, String field) {
        if (v == null || v.isBlank()) return today();
        try {
            LocalDate d = LocalDate.parse(v.trim());
            if (d.isAfter(LocalDate.now())) throw new AppException(field + " cannot be in the future");
            return d.toString();
        } catch (DateTimeParseException e) {
            throw new AppException(field + " must be a date like YYYY-MM-DD");
        }
    }

    static String optionalDate(String v, String field) {
        if (v == null || v.isBlank()) return null;
        try {
            return LocalDate.parse(v.trim()).toString();
        } catch (DateTimeParseException e) {
            throw new AppException(field + " must be a date like YYYY-MM-DD");
        }
    }

    static String today() {
        return LocalDate.now().toString();
    }

    static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** Simple labelled form shown in an OK/Cancel dialog. */
    static final class Form {
        private final JPanel panel = new JPanel(new GridBagLayout());
        private final Map<String, JComponent> fields = new LinkedHashMap<>();
        private int row;

        private Form add(String label, JComponent c) {
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 0;
            g.gridy = row;
            g.anchor = GridBagConstraints.WEST;
            g.insets = new Insets(4, 4, 4, 10);
            panel.add(new JLabel(label), g);
            g.gridx = 1;
            g.fill = GridBagConstraints.HORIZONTAL;
            g.weightx = 1;
            c.setPreferredSize(new Dimension(280, c.getPreferredSize().height));
            panel.add(c, g);
            fields.put(label, c);
            row++;
            return this;
        }

        Form text(String label, Object value) {
            return add(label, new JTextField(value == null ? "" : value.toString()));
        }

        Form password(String label) {
            return add(label, new JPasswordField());
        }

        Form area(String label, Object value) {
            JTextArea a = new JTextArea(value == null ? "" : value.toString(), 3, 20);
            a.setLineWrap(true);
            JScrollPane sp = new JScrollPane(a);
            sp.setPreferredSize(new Dimension(280, 70));
            fields.put(label, a);
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 0;
            g.gridy = row;
            g.anchor = GridBagConstraints.NORTHWEST;
            g.insets = new Insets(4, 4, 4, 10);
            panel.add(new JLabel(label), g);
            g.gridx = 1;
            g.fill = GridBagConstraints.HORIZONTAL;
            panel.add(sp, g);
            row++;
            return this;
        }

        Form combo(String label, List<?> options, Object selected) {
            JComboBox<Object> cb = new JComboBox<>(options.toArray());
            for (Object o : options) {
                if (o.equals(selected) || (o instanceof Item it && selected instanceof Number n && it.id() == n.longValue())) {
                    cb.setSelectedItem(o);
                }
            }
            return add(label, cb);
        }

        boolean show(Component parent, String title) {
            return JOptionPane.showConfirmDialog(parent, panel, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
        }

        String str(String label) {
            JComponent c = fields.get(label);
            String v;
            if (c instanceof JPasswordField pf) return new String(pf.getPassword());
            if (c instanceof JTextField tf) v = tf.getText();
            else if (c instanceof JTextArea ta) v = ta.getText();
            else v = String.valueOf(((JComboBox<?>) c).getSelectedItem());
            return v == null ? "" : v.trim();
        }

        Object sel(String label) {
            return ((JComboBox<?>) fields.get(label)).getSelectedItem();
        }

        /** Selected item id, or null for "(none)". */
        Long id(String label) {
            Object o = sel(label);
            return o instanceof Item it && it.id() > 0 ? it.id() : null;
        }
    }
}
