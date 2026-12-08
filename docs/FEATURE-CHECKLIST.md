# README feature checklist

Each line of the original README (`../Building Project/inventory-app/README.md`) is mapped to
the Java code that implements it and the test in `src/test/java/com/inventory/AppTests.java`
that proves it. Run `test.bat` to check: **26 passed, 0 failed**.

## Features

| README feature | Status | Where in the Java app | Proved by test |
|---|---|---|---|
| Role-based access control: `admin`, `manager`, `staff` permission matrix | ✅ Done | `Session.java` (same matrix as `rbac.py`); every `Service` write calls `Session.require` | RBAC: admin / manager / staff permission matrix |
| Every query is scoped to the workspace owner; other workspaces' data is invisible | ✅ Done | every query filters `owner_id = Session.ownerId`; `Service.owned()` checks references | Workspace isolation |
| Products, categories and suppliers with validation | ✅ Done | `Service.saveProduct/saveCategory/saveSupplier`; Products, Categories, Suppliers pages | Validation boundaries |
| Threshold boundaries | ✅ Done | min threshold ≥ 0, low stock when stock ≤ min | Low-stock alert (boundary 10 ≤ 10) |
| Safe deletion rules | ✅ Done | `Service.deleteProduct/deleteCategory/deleteSupplier` (deactivate instead) | Safe deletion rules |
| Purchases and sales update stock and append a `stock_movements` row in one atomic transaction | ✅ Done | `Service.recordPurchase/recordSale` inside `Db.tx` | Purchase adds stock…; Sale deducts stock… |
| Stock = sum of movements, append-only | ✅ Done | `Db.stock()`; SQLite triggers in `Schema.java` | Stock always equals the sum; Ledgers are append-only |
| Purchase order workflow `draft → ordered → partially_received → received` with partial receipts | ✅ Done | `Service.createPo/addPoItem/markOrdered/receivePoItem/cancelPo`; Purchase Orders page | Purchase order workflow |
| Sales returns that restore stock atomically | ✅ Done | `Service.returnSale` | Sales returns restore stock… |
| Reorder points `avg daily demand × lead time + safety stock`, fallback `min_threshold × 2` | ✅ Done | `Analytics.reorderPoint/reorder`; Reports page | Reorder point = … |
| Analytics: low-stock alerts | ✅ Done | Dashboard card and table, Reports status | Low-stock alert |
| Analytics: ABC analysis | ✅ Done | `Analytics.abc` (share-before rule from `analytics_service.py`) | ABC analysis |
| Analytics: fast/slow/dead stock | ✅ Done | `Analytics.velocity` | Fast / slow / dead |
| Analytics: sales trends | ✅ Done | Dashboard 14-day chart; Reports > Sales trend | GUI pages load |
| Analytics: dashboard KPIs | ✅ Done | `DashboardPanel` (6 animated KPI cards) | GUI pages load |
| Immutable audit ledger (append-only, enforced by SQLite triggers) | ✅ Done | `Db.audit` in every write transaction; Audit Log page | Immutable audit ledger; Ledgers are append-only |
| CSV exports | ✅ Done | `Ui.writeCsv` (escaping + formula-injection guard); Export CSV buttons | CSV export escapes… |
| PDF exports | ✅ Done | `Pdf.java` (multi-page PDF, no library); Export PDF buttons | PDF export produces a valid multi-page PDF |
| JWT authentication: HS256, claims `sub, iat, exp, role, owner_id` | ✅ Done | `Jwt.java`; issued at sign-in, validated on every permission check | JWT: HS256 token…; JWT rejection… |
| JWT secret from the `JWT_SECRET` environment variable only | ✅ Done | `Jwt.secret()`; `run.bat`, `test.bat`, `nbactions.xml` and CI set it | JWT rejection (wrong key) |
| Passwords hashed with bcrypt | ✅ Done | `BCrypt.java`, compatible with the Python hashes in the shared DB | bcrypt is compatible… |

## Quick start, tests and CI

| README item | Status | Java equivalent |
|---|---|---|
| Seed the demo workspace (idempotent) | ✅ Done | `Seed.ifEmpty()` runs at start-up only when the DB is empty |
| Sign in with the 3 seeded accounts | ✅ Done | Login screen with one-click demo buttons |
| Run the app | ✅ Done | `run.bat` (splash → login) or NetBeans Run (F6) |
| Tests: validation, RBAC, JWT rejection, reorder math, low-stock thresholds, append-only | ✅ Done | `test.bat` |
| Integration tests: cross-user denial, forced mid-transaction rollback, two concurrent sales of the last unit | ✅ Done | Workspace isolation; Forced rollback; Two concurrent sales |
| Every test gets its own temporary SQLite file; the demo DB is never touched | ✅ Done | `AppTests.freshDb()` |
| CI on push and pull request with `JWT_SECRET=test-secret-only` | ✅ Added | `.github/workflows/ci.yml` (it runs once the folder is pushed to GitHub) |

## Deliberate differences

| Original | Java edition | Why |
|---|---|---|
| Streamlit web UI | Swing JFrames + FlatLaf | the project brief asked for a NetBeans JFrame desktop app |
| SQLAlchemy repositories | `Db.java` + `Service.java` (all writes); the pages run read-only `SELECT`s for their tables | fewer layers for a desktop app; every business rule still lives in `Service` |
| JWT sent with each web request | JWT kept in the desktop session and checked on every permission check | there is no HTTP layer in a desktop app |
| Out of scope: ML, external APIs, cloud, barcode hardware | Not included | same as the original |
