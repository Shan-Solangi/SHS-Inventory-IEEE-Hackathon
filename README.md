# Smart Inventory and Stock Management System — Java Swing (JFrame) edition

A desktop port of the Streamlit app in `../Building Project/inventory-app`, built with
Java Swing JFrames, a modern FlatLaf look and feel (light and dark mode, animations), and the same
SQLite schema and business rules (`docs/rules.md`).

Every feature of the original README is implemented and tested, plus an **AI assistant powered by Groq**. See
**[docs/FEATURE-CHECKLIST.md](docs/FEATURE-CHECKLIST.md)** for the feature → code → test map.

![Dashboard](docs/screenshots/Dashboard.png)

## Run

Double-click **`run.bat`**. It compiles the sources with JDK 17+, shows an animated splash while the
database opens, then the login window. It sets `JWT_SECRET=dev-local-secret` if you haven't set one.
On the login window, click **Shan**, **Shahzaib** or **Hamza** to sign in as a demo account.

| Name | Email | Password | Role |
|---|---|---|---|
| Shan | `admin@demo.local` | `password123` | admin (workspace owner) |
| Shahzaib | `manager@demo.local` | `password123` | manager |
| Hamza | `staff@demo.local` | `password123` | staff |

After sign-in the app greets you by name and role ("Hello Shan Admin", "Hello Shahzaib Manager", "Hello Hamza Staff").

## Barcodes, scanner and invoices

![Barcode scanner](docs/screenshots/barcode-scanner.png)

- **Every product has its own unique EAN-13 barcode** (`20` + workspace + product id + check digit), shown in
  the Products table. **Set barcode** links a product to any other code instead, such as the maker's EAN printed on the box.
- **Barcode labels** (Products page): A4 sheet of 3 x 8 labels with name, SKU, price and barcode. **Print...**
  sends it to any printer; **Save PDF** saves a vector PDF. See [docs/sample-barcode-labels.pdf](docs/sample-barcode-labels.pdf).
- **Barcode Scanner** page, three ways to scan:
  1. **USB / Bluetooth scanner**: it types the code and Enter into the scan box. Nothing to install.
  2. **Phone camera (e.g. Galaxy A52)**: click **Phone camera**, open the address it shows in **Chrome** on the phone
     (same Wi-Fi), tap *Advanced > Proceed* on the certificate warning, allow the camera and point it at a barcode.
     The app serves a small HTTPS page itself (JDK built-in server and `keytool` certificate, no download);
     the phone reads codes with Chrome's built-in barcode detector. A 6-digit pairing code in the address keeps
     other devices out. If Windows asks about the firewall, allow Java on private networks.
  3. **Simulate scan** (mock): picks a random product, for demos without a scanner or phone.
- Modes: **Sell** (adds to the cart), **Receive stock** (+1 purchase per scan), **Look up**. Unknown codes can be
  linked to a product or turned into a new product on the spot. Scanning an invoice's barcode opens that invoice.
- **Checkout & invoice** sells the whole cart in one transaction (all lines or none) and saves a PDF invoice in
  `data/invoices/` and opens it at once. The **Invoices** page has **+ Generate invoice** (pick products and
  quantities, then *Generate & open PDF*), **From a sale** (invoice an existing sale), **Open PDF** and **Print**.
  Sales also has an **Invoice** button for a single sale.
  See [docs/sample-invoice.pdf](docs/sample-invoice.pdf).

**Custom cursor and sounds:** an indigo arrow cursor and a violet pointer cursor for buttons, drawn in code.
Sounds are generated in code too: a click when you change pages, chimes for success, a buzz for errors, the scanner
beep and a start-up chime. Switch them with **Sounds: on/off** in the sidebar.

## AI assistant (Groq)

The **AI Assistant** page (in the sidebar for every role) is a chatbot that works with the whole system.

![AI Assistant](docs/screenshots/ai-assistant.png)

- **Ask questions in plain English**: "what is low on stock?", "top sellers last 30 days",
  "which products are dead stock?", "how much is our stock worth?". The bot calls 10 read tools
  (dashboard KPIs, product search, low stock, reorder points, ABC, fast/slow/dead, sales report,
  suppliers, purchase orders, stock ledger) and answers only from live data.
- **Give it jobs**: "sell 3 wireless mice", "we bought 50 lamps at 9.50", "create a PO for 40 USB-C
  cables from their supplier". It shows a confirmation dialog first, then records the sale, purchase or
  draft PO through `Service`, so stock checks, transactions and the audit log all apply.
- **Respects roles**: the AI has exactly the signed-in user's permissions (staff can't create POs through it,
  for example) and only sees the user's own workspace.
- Animated "thinking" bubble that shows what the bot is doing, quick-question chips, and double-click
  a reply to copy it.

Two more AI features:

- **Dashboard → AI insights**: a business brief with a health score, highlights, risks and three actions
  for this week, written from a live snapshot of KPIs, stock and analytics.
- **Purchase Orders → AI supplier e-mail**: drafts an e-mail to the supplier for the selected PO
  (placing it, or chasing the remaining quantities if partly received). Review it, then click Copy.

**Setup:** put your key in a file named **`.env`** next to `run.bat`:

```
GROQ_API_KEY=your-groq-key
# optional, default openai/gpt-oss-120b (falls back to openai/gpt-oss-20b when rate limited)
GROQ_MODEL=openai/gpt-oss-120b
```

`.env` is git-ignored, so the key never goes into the code or the repository. The
`GROQ_API_KEY` environment variable also works. The rest of the app works without a key or internet.

## Tests

Double-click **`test.bat`**. It runs 36 tests covering every feature in the README of the original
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
- AI assistant (with a scripted fake model, so no network is needed): tool calls return live workspace data,
  data changes need confirmation and follow the role's permissions, and the insights snapshot is built
- barcodes (EAN-13 encoding, unique per product, lookup by code / UPC / SKU, linking rules), atomic barcode checkout
  with invoice, invoice and label PDFs, the scanner page modes, the phone scanner's HTTPS endpoints and pairing code,
  and the team-name greetings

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
- **AI Assistant**: chat with your inventory; AI insights on the dashboard; AI supplier e-mails on purchase orders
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
  Groq.java, Json.java                         Groq API client (key from .env), JSON
  Assistant.java, AssistantPanel.java          AI chat: tools + chat page
  AiFeatures.java                              AI insights and supplier e-mails
  Barcode.java, Labels.java                    EAN-13 barcodes, label sheets (print / PDF)
  ScanPanel.java, PhoneScanner.java            scanner page, phone camera over Wi-Fi (HTTPS)
  Invoice.java, InvoicesPanel.java             PDF invoices
  Sound.java, Cursors.java                     generated sounds and custom cursors
  Theme.java, Ui.java, Anim.java, Splash.java  look and feel, tables, animations
src/test/java/com/inventory/AppTests.java      README feature tests
lib/                                           sqlite-jdbc, slf4j-api, flatlaf jars
data/inventory.db                              SQLite database
run.bat / test.bat                             launch / test
.env                                           your GROQ_API_KEY (git-ignored, not committed)
nbactions.xml                                  NetBeans Run/Debug settings
.github/workflows/ci.yml                       CI: runs test.bat on push and pull request
docs/FEATURE-CHECKLIST.md                      README feature → code → test map
```
