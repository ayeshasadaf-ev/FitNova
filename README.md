# FitNova (Java, no Maven)

Plain Java `HttpServer` + HTML/CSS/JS + MySQL (JDBC). No Maven, no Spring Boot.
Needs only a **JDK 17+** and **MySQL 8+**.

## Run (unchanged)
1. Create the database once: open `sql/schema.sql` in MySQL Workbench and execute it.
2. In PowerShell, inside this folder:
   ```powershell
   $env:FITNOVA_DB_PASSWORD='your-mysql-password'
   ./run.bat
   ```
   (If you skip the first line, run.bat asks for the password.)
3. The first run downloads two jars (Gson, MySQL driver) into `lib/`. After that it works offline.
4. Open http://localhost:8080

Optional env vars: `FITNOVA_DB_USER` (default root), `FITNOVA_DB_URL`, `FITNOVA_PORT` (default 8080).

**Already have the old database?** Nothing to do. On every start the server upgrades the database itself
(new tables, new columns, demo products) and keeps your existing users and data.

## What is in this version
Matches the FitNova deck (Phase 1 plus a demo of the Phase 2 gifting/orders flow).

| Area | Features |
|---|---|
| Discover | 13 pieces for women and men from 2 pilot brands, search + category + audience filters, product page with size chart, "your size" badge |
| Fit Finder | Photo + height scan (consent first, quality check on the device, max 3 tries, photo never uploaded), manual measurements, saved profile, size range with match %, per-brand sizes, "how did it fit?" feedback |
| Color Studio | Undertone palette + 3-question undertone helper |
| Style Studio | Girl/boy preview that recolours live, mood, layer colour, skin tone, saved looks (open/delete) |
| Account | Profile, fit history, orders, gifts, privacy (photo consent, delete my fit data, delete my account) |
| Orders (demo) | Cash on delivery or demo card; no real payment is taken |
| Gifting | Private link valid 72 hours; the recipient enters measurements on `gift.html`; the buyer only receives the resulting size |
| Exchanges | Shoppers request a size exchange from their orders (within the exchange window); the brand approves or declines |
| Brand Admin panel | `/brand.html`: analytics + customer fit feedback, colours and design options, products, size charts (validate, version, rollback), exchange requests, booth locations, integration status, brand and plan |
| AZITA Nexus console | `/company.html`: **AZITA Admin** (platform analytics, user accounts, platform settings, privacy and security, partner brands, contracts) and **AZITA Tech Team** (booth support, brand API integration, fit model monitor and retrain, infrastructure) |

**Staff accounts** are not built in. Set these environment variables before the first start and the accounts are created once; leave a pair unset and that account is simply not created:

| Account | Email variable | Password variable |
|---|---|---|
| Brand Admin (FitNova Studio) | `FITNOVA_BRAND_EMAIL` | `FITNOVA_BRAND_PASSWORD` |
| Brand Admin (Northline Atelier) | `FITNOVA_NORTHLINE_EMAIL` | `FITNOVA_NORTHLINE_PASSWORD` |
| AZITA Admin | `FITNOVA_AZITA_EMAIL` | `FITNOVA_AZITA_PASSWORD` |
| AZITA Tech Team | `FITNOVA_TECH_EMAIL` | `FITNOVA_TECH_PASSWORD` |

## Honest notes
- **Photo measurement uses AI:** Google MediaPipe Pose (a pretrained neural network, bundled in `web/vendor/mediapipe/pose`, works offline) finds 33 body landmarks and a body outline in the photo, entirely in the browser. FitNova turns the outline into bust/waist/hip estimates (`web/pose-scan.js`) and blends them with a height + build estimate on the server (`Sizing.estimate`). The model is pretrained by Google, not trained by FitNova. The constants in `CAL` at the top of `pose-scan.js` are anthropometric estimates; calibrate them against real tape measurements before relying on exact values.
- Size matching itself (measurements to size chart) is still rule-based, not ML.
- **Real photos:** drop your own product photos into `web/images/photos/` (file names are listed in the `README.txt` there, e.g. `soft-knit-midi-dress.jpg`). Discover, product pages, saved pieces and gift pages use a photo automatically when it exists and fall back to the illustration otherwise. No code changes or restart needed, just refresh the page. Only use photos you own or are licensed to use.
- Images are bundled illustrations (modest, fully covered western outfits for girls and boys), so they work offline.
  To use photos instead, put files in `web/images/products/` and set the product image to `/images/products/<file>`.
- Not included (deck Phase 2/3): store booths/kiosks, tailor integration, embeddable brand widget, generated designs, real payments.

## Layout
- `src/com/fitnova/` Java source (`FitNovaServer` routing and roles, `Schema` auto-upgrade, `Sizing`, `ShopApi`, `AccountApi`, `BrandApi`, `CompanyApi`, `TechApi`, `Platform` settings/audit/metrics, `Db` helper)
- `web/` frontend: shopper site (`index.html`, `app.js`, `styles.css`, `gift.html`), Brand Admin panel (`brand.html`, `brand.js`), AZITA console (`company.html`, `company.js`), shared `panel-core.js` and `panel.css`
- `sql/schema.sql` first-time database schema + original demo data
- `lib/` jars (auto-downloaded, not committed)
- `out/` compiled classes (created by run.bat)

The password is never stored in the code; it is only read from `FITNOVA_DB_PASSWORD`.

## Panels and roles
Four roles, three separate sites. The server checks the role on every request (not just the page).

| Role | Works in | Can do |
|---|---|---|
| `SHOPPER` | `/` | Shop, Fit Finder, Style Studio, orders, exchanges, gifts, privacy |
| `BRAND_ADMIN` | `/brand.html` | Only their own brand: analytics, fit feedback, colours and design options, products, size charts, exchanges, booths, integration status, brand details and plan |
| `AZITA_ADMIN` | `/company.html` | Platform analytics, user accounts, platform settings, privacy and security (retention purge, sign-out-all, audit log), partner brands, contracts |
| `AZITA_TECH` | `/company.html` | Booth support tickets, brand API integration (keys, test), fit model monitor and retrain, infrastructure |

Signing in on the shop with a staff account sends the person to their own panel. A staff account cannot open another role's panel.

How the panels connect (so it is not just screens):
- **Contracts drive booth limits.** A brand can only add booths up to its active contract's limit, and can only be activated with an active contract. Suspended or onboarding brands are hidden from shoppers.
- **Exchanges.** Shopper requests an exchange, brand approves it, marks it exchanged, and the order's size changes.
- **Booth support.** A brand reports a booth problem; the tech team takes it to resolved, and the brand sees the resolution.
- **Brand API.** `POST /api/v1/recommend` with header `X-Api-Key` returns a size for one of the brand's products. Each call updates the integration's call count and status.
- **Fit model.** Retraining learns a small cm calibration from shopper fit feedback ("too tight" / "too loose"). It is applied to every size suggestion and can be rolled back. Photo measurement (MediaPipe) is pretrained and is not retrained here.
- **Platform settings** (registration open, pause orders, password length, session length, gift link lifetime, exchange window, retention days, model alert level) all change real behaviour.
- **Infrastructure** shows real JVM, database and request counters read from the running server.

## Photo tips (for the pose model)
Stand straight facing the camera, arms slightly away from the body, head to feet in frame, plain background, fitted clothing. An optional side photo improves the depth estimate. Fashion-style or turned poses are rejected with a message.
