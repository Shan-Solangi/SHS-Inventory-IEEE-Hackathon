package com.inventory;

/** SQLite schema - identical to app/db/schema.py of the Python version. */
final class Schema {
    private Schema() {}

    static final String[] STATEMENTS = {
        """
        CREATE TABLE IF NOT EXISTS users (
            id INTEGER PRIMARY KEY,
            workspace_owner_id INTEGER,
            email TEXT NOT NULL UNIQUE,
            full_name TEXT NOT NULL,
            password_hash TEXT NOT NULL,
            role TEXT NOT NULL CHECK (role IN ('admin','manager','staff')) DEFAULT 'staff',
            is_active INTEGER NOT NULL CHECK (is_active IN (0,1)) DEFAULT 1,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            updated_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (workspace_owner_id) REFERENCES users(id)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_users_email ON users(email)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_users_workspace_owner ON users(workspace_owner_id)
        """,
        """
        CREATE TABLE IF NOT EXISTS categories (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            name TEXT NOT NULL,
            description TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            UNIQUE (owner_id, name)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_categories_owner ON categories(owner_id)
        """,
        """
        CREATE TABLE IF NOT EXISTS suppliers (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            name TEXT NOT NULL,
            contact_person TEXT,
            phone TEXT,
            email TEXT,
            address TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            UNIQUE (owner_id, name)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_suppliers_owner ON suppliers(owner_id)
        """,
        """
        CREATE TABLE IF NOT EXISTS products (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            category_id INTEGER,
            supplier_id INTEGER,
            name TEXT NOT NULL,
            sku TEXT NOT NULL,
            unit_price REAL NOT NULL CHECK (unit_price >= 0),
            min_threshold INTEGER NOT NULL CHECK (min_threshold >= 0) DEFAULT 0,
            lead_time_days INTEGER CHECK (lead_time_days IS NULL OR lead_time_days >= 1),
            safety_stock INTEGER NOT NULL CHECK (safety_stock >= 0) DEFAULT 0,
            is_active INTEGER NOT NULL CHECK (is_active IN (0,1)) DEFAULT 1,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            updated_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (category_id) REFERENCES categories(id),
            FOREIGN KEY (supplier_id) REFERENCES suppliers(id),
            UNIQUE (owner_id, sku)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_products_owner ON products(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_products_owner_category ON products(owner_id, category_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_products_owner_supplier ON products(owner_id, supplier_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_products_owner_sku ON products(owner_id, sku)
        """,
        """
        CREATE TABLE IF NOT EXISTS purchase_orders (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            supplier_id INTEGER NOT NULL,
            po_number TEXT NOT NULL,
            status TEXT NOT NULL CHECK (status IN ('draft','ordered','partially_received','received','cancelled')) DEFAULT 'draft',
            order_date TEXT NOT NULL,
            expected_date TEXT,
            received_date TEXT,
            total_amount REAL NOT NULL CHECK (total_amount >= 0) DEFAULT 0,
            notes TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            updated_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (supplier_id) REFERENCES suppliers(id),
            UNIQUE (owner_id, po_number)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_po_owner ON purchase_orders(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_po_owner_status ON purchase_orders(owner_id, status)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_po_supplier ON purchase_orders(supplier_id)
        """,
        """
        CREATE TABLE IF NOT EXISTS po_items (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            purchase_order_id INTEGER NOT NULL,
            product_id INTEGER NOT NULL,
            quantity_ordered INTEGER NOT NULL CHECK (quantity_ordered > 0),
            quantity_received INTEGER NOT NULL CHECK (quantity_received >= 0) DEFAULT 0,
            unit_price REAL NOT NULL CHECK (unit_price >= 0),
            received_date TEXT,
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders(id) ON DELETE CASCADE,
            FOREIGN KEY (product_id) REFERENCES products(id),
            CHECK (quantity_received <= quantity_ordered)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_po_items_owner ON po_items(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_po_items_po ON po_items(purchase_order_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_po_items_product ON po_items(product_id)
        """,
        """
        CREATE TABLE IF NOT EXISTS purchases (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            purchase_order_id INTEGER,
            supplier_id INTEGER,
            product_id INTEGER NOT NULL,
            quantity INTEGER NOT NULL CHECK (quantity > 0),
            unit_price REAL NOT NULL CHECK (unit_price >= 0),
            purchase_date TEXT NOT NULL,
            reference_number TEXT,
            notes TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders(id),
            FOREIGN KEY (supplier_id) REFERENCES suppliers(id),
            FOREIGN KEY (product_id) REFERENCES products(id)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_purchases_owner ON purchases(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_purchases_owner_product ON purchases(owner_id, product_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_purchases_po ON purchases(purchase_order_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_purchases_supplier ON purchases(supplier_id)
        """,
        """
        CREATE TABLE IF NOT EXISTS sales (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            product_id INTEGER NOT NULL,
            quantity INTEGER NOT NULL CHECK (quantity > 0),
            unit_price REAL NOT NULL CHECK (unit_price >= 0),
            sale_date TEXT NOT NULL,
            reference_number TEXT,
            notes TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (product_id) REFERENCES products(id)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_sales_owner ON sales(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_sales_owner_product ON sales(owner_id, product_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_sales_date ON sales(sale_date)
        """,
        """
        CREATE TABLE IF NOT EXISTS sales_returns (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            sale_id INTEGER NOT NULL,
            product_id INTEGER NOT NULL,
            quantity INTEGER NOT NULL CHECK (quantity > 0),
            return_date TEXT NOT NULL,
            reason TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (sale_id) REFERENCES sales(id),
            FOREIGN KEY (product_id) REFERENCES products(id)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_sales_returns_owner ON sales_returns(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_sales_returns_sale ON sales_returns(sale_id)
        """,
        """
        CREATE TABLE IF NOT EXISTS stock_movements (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            product_id INTEGER NOT NULL,
            movement_type TEXT NOT NULL CHECK (movement_type IN ('purchase_in','sale_out','return_in','po_receipt_in','adjustment','opening_stock')),
            quantity INTEGER NOT NULL CHECK (quantity != 0),
            reference_type TEXT CHECK (reference_type IN ('purchase','sale','sales_return','po_receipt','adjustment','opening')),
            reference_id TEXT,
            movement_date TEXT NOT NULL,
            notes TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (product_id) REFERENCES products(id)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_movements_owner ON stock_movements(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_movements_owner_product ON stock_movements(owner_id, product_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_movements_product_date ON stock_movements(product_id, movement_date)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_movements_date ON stock_movements(movement_date)
        """,
        """
        CREATE TABLE IF NOT EXISTS audit_log (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            user_id INTEGER NOT NULL,
            action TEXT NOT NULL,
            entity_type TEXT NOT NULL,
            entity_id INTEGER,
            old_values TEXT,
            new_values TEXT,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            ip_address TEXT,
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (user_id) REFERENCES users(id)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_audit_owner ON audit_log(owner_id)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_audit_owner_created ON audit_log(owner_id, created_at)
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_audit_entity ON audit_log(entity_type, entity_id)
        """,
        """
        CREATE TRIGGER IF NOT EXISTS trg_stock_movements_no_update
        BEFORE UPDATE ON stock_movements
        BEGIN
            SELECT RAISE(ABORT, 'stock_movements is append-only');
        END
        """,
        """
        CREATE TRIGGER IF NOT EXISTS trg_stock_movements_no_delete
        BEFORE DELETE ON stock_movements
        BEGIN
            SELECT RAISE(ABORT, 'stock_movements is append-only');
        END
        """,
        """
        CREATE TRIGGER IF NOT EXISTS trg_audit_log_no_update
        BEFORE UPDATE ON audit_log
        BEGIN
            SELECT RAISE(ABORT, 'audit_log is append-only');
        END
        """,
        """
        CREATE TRIGGER IF NOT EXISTS trg_audit_log_no_delete
        BEFORE DELETE ON audit_log
        BEGIN
            SELECT RAISE(ABORT, 'audit_log is append-only');
        END
        """,
        // ---- Java-edition extras: barcodes and invoices (new tables only; the original tables are unchanged) ----
        """
        CREATE TABLE IF NOT EXISTS product_barcodes (
            product_id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            barcode TEXT NOT NULL,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (product_id) REFERENCES products(id),
            UNIQUE (owner_id, barcode)
        )
        """,
        """
        CREATE TABLE IF NOT EXISTS invoices (
            id INTEGER PRIMARY KEY,
            owner_id INTEGER NOT NULL,
            invoice_number TEXT NOT NULL,
            customer_name TEXT,
            invoice_date TEXT NOT NULL,
            total_amount REAL NOT NULL CHECK (total_amount >= 0),
            created_by INTEGER NOT NULL,
            created_at TEXT NOT NULL DEFAULT (datetime('now')),
            FOREIGN KEY (owner_id) REFERENCES users(id),
            FOREIGN KEY (created_by) REFERENCES users(id),
            UNIQUE (owner_id, invoice_number)
        )
        """,
        """
        CREATE TABLE IF NOT EXISTS invoice_items (
            id INTEGER PRIMARY KEY,
            invoice_id INTEGER NOT NULL,
            sale_id INTEGER NOT NULL UNIQUE,
            product_id INTEGER NOT NULL,
            description TEXT NOT NULL,
            quantity INTEGER NOT NULL CHECK (quantity > 0),
            unit_price REAL NOT NULL CHECK (unit_price >= 0),
            FOREIGN KEY (invoice_id) REFERENCES invoices(id),
            FOREIGN KEY (sale_id) REFERENCES sales(id),
            FOREIGN KEY (product_id) REFERENCES products(id)
        )
        """,
        """
        CREATE INDEX IF NOT EXISTS idx_invoice_items_invoice ON invoice_items(invoice_id)
        """,
    };
}
