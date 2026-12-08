package com.inventory;

import java.io.File;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Entry point: animated splash while the SQLite database opens, then the login JFrame. */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        String path = System.getProperty("inventory.db",
            System.getenv().getOrDefault("INVENTORY_DB", "data" + File.separator + "inventory.db"));
        try {
            Theme.setup();
        } catch (Throwable t) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // default look and feel is fine
            }
        }
        Splash[] splash = new Splash[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                splash[0] = new Splash();
                splash[0].setVisible(true);
                splash[0].step(0.25, "Loading interface...");
            });
            pause(450);
            SwingUtilities.invokeLater(() -> splash[0].step(0.6, "Opening database " + path));
            File f = new File(path).getAbsoluteFile();
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            Db.init(f.getPath());
            pause(400);
            SwingUtilities.invokeLater(() -> splash[0].step(0.85, "Checking schema and append-only triggers..."));
            Seed.ifEmpty();
            Seed.renameDemoUsers();
            Barcode.ensureAll(null);
            pause(400);
            SwingUtilities.invokeLater(() -> splash[0].step(1.0, "Ready"));
            pause(450);
        } catch (Exception e) {
            if (splash[0] != null) splash[0].dispose();
            JOptionPane.showMessageDialog(null, "Cannot open database " + path + "\n" + e.getMessage(),
                "Inventory", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
        Cursors.install();
        SwingUtilities.invokeLater(() -> {
            Sound.startup();
            splash[0].dispose();
            new LoginFrame().setVisible(true);
        });
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
