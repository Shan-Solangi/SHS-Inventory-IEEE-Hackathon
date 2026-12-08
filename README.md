# Smart Inventory and Stock Management System — Java Swing (JFrame) edition

A desktop port of the Streamlit app in `../Building Project/inventory-app`, built with
Java Swing JFrames, a modern FlatLaf look and feel (light and dark mode, animations), and the same
SQLite schema and business rules (`docs/rules.md`).

Every feature of the original README is implemented and tested. See
**[docs/FEATURE-CHECKLIST.md](docs/FEATURE-CHECKLIST.md)** for the feature → code → test map.

![Dashboard](docs/screenshots/Dashboard.png)

## Run

Double-click **`run.bat`**. It compiles the sources with JDK 17+, shows an animated splash while the
database opens, then the login window. It sets `JWT_SECRET=dev-local-secret` if you haven't set one.
On the login window, click **Admin**, **Manager** or **Staff** to sign in as a demo account.

| Email | Password | Role |
|---|---|---|
| `admin@demo.local` | `password123` | admin (workspace owner) |
| `manager@demo.local` | `password123` | manager |
| `staff@demo.local` | `password123` | staff |

## Tests

Double-click **`test.bat`**. It runs 26 tests covering every feature in the README of the original
app (with `JWT_SECRET=test-secret-only`, like the original CI). Each test gets its own temporary SQLite file, so `data/inventory.db` is never touched.

- bcrypt sign-in (compatible with the Python app's hashes); deactivated accounts can't sign in
- JWT (HS256, claims `sub, iat, exp, role, owner_id`): tampered, wrong-key, expired and incomplete tokens are rejected
- admin / manager / staff permission matrix; workspace isolation (other workspaces are invisible)
- validation boundaries: quantity, price, thresholds, lead time, dates, email, password, duplicate SKU
- purchases and sales update stock and the movement ledger atomically; overselling is refused
- forced mid-transaction rollback; append-only triggers; **two concurrent sales of the last unit**
- sales returns; full purchase-order workflow with partial receipts
- reorder-point math and fallback; low-stock boundary; ABC; fast/slow/dead
- audit trail; CSV export escaping; multi-page PDF export; user management; every JFrame page loads for every role

## Open in Apache NetBeans

File → Open Project → select this `InventoryJFrame` folder (it's a Maven project).
Press **Run** (F6). The main class is `com.inventory.Main`; `nbactions.xml` supplies `JWT_SECRET` for Run and Debug.

## Database (DB Browser for SQLite)

The data lives in **`data/inventory.db`**. Open that file in DB Browser for SQLite to view or edit tables.
The app and DB Browser can be open together. Click **Write Changes** in DB Browser after editing,
because unsaved edits there lock the file. `stock_movements` and `audit_log` are append-only:
triggers block UPDATE and DELETE on them.

If you delete the file, the app creates a new one with the demo workspace the next time it starts.

## Screens

| | |
|---|---|
| ![Login](docs/screenshots/login.png) | ![Products](docs/screenshots/Products.png) |
| ![Purchase orders](docs/screenshots/Purchase_Orders.png) | ![Dark mode](docs/screenshots/dark-Dashboard.png) |

- **Dashboard**: KPI cards, 14-day revenue chart, low-stock alerts, recent stock activity
- **Products / Categories / Suppliers**: add, edit (double-click a product), safe delete, activate/deactivate
- **Stock Ledger**: every stock change, signed and colour-coded
- **Purchases, Purchase Orders, Sales & Returns**: each one updates stock in one transaction
- **Reports**: reorder recommendations, ABC analysis, fast/slow/dead stock, sales trend
- **Audit Log** and **Users** (admin only)
- Live search on every table, CSV and PDF export, and a light/dark toggle in the sidebar

**Animations and presentation touches:** splash screen with progress bar, drifting login background,
shake on a wrong password, page fade-in, animated sidebar hover, count-up KPI numbers, chart bars that
grow in, a chart hover tooltip, and toast notifications that slide in after every action.

| | |
|---|---|
| ![Splash](docs/screenshots/splash.png) | ![Toasts](docs/screenshots/sales-toast.png) |

## Layout

```
src/main/java/com/inventory/
  Main.java, LoginFrame.java, MainFrame.java   JFrames
  *Panel.java, Page.java                       screens
  Service.java, Analytics.java                 business rules (no Swing)
  Db.java, Schema.java                         data access, schema + triggers
  BCrypt.java, Jwt.java, Session.java          passwords, tokens, roles
  Pdf.java                                     PDF report writer
  Theme.java, Ui.java, Anim.java, Splash.java  look and feel, tables, animations
src/test/java/com/inventory/AppTests.java      README feature tests
lib/                                           sqlite-jdbc, slf4j-api, flatlaf jars
data/inventory.db                              SQLite database
run.bat / test.bat                             launch / test
nbactions.xml                                  NetBeans Run/Debug settings
.github/workflows/ci.yml                       CI: runs test.bat on push and pull request
docs/FEATURE-CHECKLIST.md                      README feature → code → test map
```
