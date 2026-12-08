package com.inventory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JTable;

/** Minimal PDF 1.4 writer for table reports (landscape A4, Helvetica, automatic page breaks). No library needed. */
final class Pdf {
    private Pdf() {}

    private static final int W = 842, H = 595, MARGIN = 36, ROW = 15;

    static void write(File file, String title, JTable t) {
        int cols = t.getColumnCount();
        String[] headers = new String[cols];
        for (int c = 0; c < cols; c++) headers[c] = Ui.humanize(t.getModel().getColumnName(t.convertColumnIndexToModel(c)));
        List<String[]> rows = new ArrayList<>();
        for (int r = 0; r < t.getRowCount(); r++) {
            String[] row = new String[cols];
            for (int c = 0; c < cols; c++) {
                Object v = t.getValueAt(r, c);
                row[c] = v == null ? "" : v instanceof Double d ? String.format("%.2f", d) : v.toString();
            }
            rows.add(row);
        }
        write(file, title, headers, rows);
    }

    static void write(File file, String title, String[] headers, List<String[]> rows) {
        int cols = headers.length;
        // column widths proportional to content length (in characters), capped
        double[] weight = new double[cols];
        for (int c = 0; c < cols; c++) {
            weight[c] = Math.min(Math.max(headers[c].length(), 3), 40);
            for (String[] r : rows) weight[c] = Math.max(weight[c], Math.min(r[c].length(), 40));
        }
        double total = 0;
        for (double w : weight) total += w;
        double[] x = new double[cols + 1];
        x[0] = MARGIN;
        for (int c = 0; c < cols; c++) x[c + 1] = x[c] + (W - 2 * MARGIN) * weight[c] / total;

        int perPage = (H - 2 * MARGIN - 70) / ROW;
        int pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        List<String> streams = new ArrayList<>();
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        for (int p = 0; p < pages; p++) {
            StringBuilder s = new StringBuilder();
            s.append("0.31 0.27 0.90 rg 0 ").append(H - 8).append(' ').append(W).append(" 8 re f\n");
            text(s, "F2", 18, MARGIN, H - MARGIN - 14, title, "0.07 0.09 0.15");
            text(s, "F1", 9, MARGIN, H - MARGIN - 30, "Smart Inventory & Stock Management  |  generated " + stamp
                + "  |  " + rows.size() + " rows  |  page " + (p + 1) + " of " + pages, "0.42 0.45 0.50");
            int y = H - MARGIN - 60;
            s.append("0.95 0.96 0.97 rg ").append(MARGIN).append(' ').append(y - 4).append(' ').append(W - 2 * MARGIN).append(' ').append(ROW).append(" re f\n");
            for (int c = 0; c < cols; c++) text(s, "F2", 8, x[c] + 3, y, fit(headers[c], x[c + 1] - x[c]), "0.22 0.25 0.32");
            y -= ROW;
            for (int i = p * perPage; i < Math.min(rows.size(), (p + 1) * perPage); i++) {
                if (i % 2 == 1) {
                    s.append("0.98 0.98 0.99 rg ").append(MARGIN).append(' ').append(y - 4).append(' ').append(W - 2 * MARGIN).append(' ').append(ROW).append(" re f\n");
                }
                for (int c = 0; c < cols; c++) text(s, "F1", 8, x[c] + 3, y, fit(rows.get(i)[c], x[c + 1] - x[c]), "0.07 0.09 0.15");
                y -= ROW;
            }
            streams.add(s.toString());
        }

        document(file, W, H, streams);
    }

    /** Writes a PDF whose pages are the given content streams (fonts /F1 Helvetica, /F2 Helvetica-Bold). */
    static void document(File file, int W, int H, List<String> streams) {
        int pages = streams.size();
        // objects: 1 catalog, 2 pages, 3 font regular, 4 font bold, then (page, content) pairs
        List<String> objs = new ArrayList<>();
        StringBuilder kids = new StringBuilder();
        for (int p = 0; p < pages; p++) kids.append(5 + p * 2).append(" 0 R ");
        objs.add("<< /Type /Catalog /Pages 2 0 R >>");
        objs.add("<< /Type /Pages /Kids [" + kids + "] /Count " + pages + " >>");
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
        for (int p = 0; p < pages; p++) {
            objs.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + W + " " + H + "] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents "
                + (6 + p * 2) + " 0 R >>");
            byte[] data = streams.get(p).getBytes(StandardCharsets.ISO_8859_1);
            objs.add("<< /Length " + data.length + " >>\nstream\n" + streams.get(p) + "\nendstream");
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            buf.write("%PDF-1.4\n".getBytes(StandardCharsets.ISO_8859_1));
            List<Integer> offsets = new ArrayList<>();
            for (int i = 0; i < objs.size(); i++) {
                offsets.add(buf.size());
                buf.write(((i + 1) + " 0 obj\n" + objs.get(i) + "\nendobj\n").getBytes(StandardCharsets.ISO_8859_1));
            }
            int xref = buf.size();
            StringBuilder tail = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
            for (int o : offsets) tail.append(String.format("%010d 00000 n \n", o));
            tail.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
            buf.write(tail.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(buf.toByteArray());
        } catch (Exception e) {
            throw new AppException(e);
        }
    }

    static void text(StringBuilder s, String font, int size, double x, double y, String t, String rgb) {
        s.append(rgb).append(" rg BT /").append(font).append(' ').append(size).append(" Tf ")
            .append(String.format("%.1f %.1f", x, (double) y).replace(',', '.')).append(" Td (").append(escape(t)).append(") Tj ET\n");
    }

    /** Truncates text to roughly fit a column width (Helvetica 8pt ~ 4.4pt per char). */
    static String fit(String t, double width) {
        int max = Math.max(3, (int) ((width - 6) / 4.4));
        return t.length() <= max ? t : t.substring(0, max - 1) + "...";
    }

    private static String escape(String t) {
        StringBuilder b = new StringBuilder();
        for (char ch : t.toCharArray()) {
            if (ch == '(' || ch == ')' || ch == '\\') b.append('\\').append(ch);
            else if (ch < 32 || ch > 255) b.append('?');
            else b.append(ch);
        }
        return b.toString();
    }
}
