<p align="center">
  <img src="img/logo.svg" alt="Forked logo" height="120">
</p>

<h1 align="center">Forked</h1>

<p align="center">
  <a href="https://github.com/RafayelGardishyan/Forked/actions/workflows/ci.yml"><img src="https://github.com/RafayelGardishyan/Forked/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/RafayelGardishyan/Forked/actions/workflows/ci.yml"><img src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/RafayelGardishyan/Forked/badges/coverage.json" alt="Coverage"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT"></a>
</p>

<p align="center">
  <a href="https://ko-fi.com/E4L62CSVI1"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="ko-fi"></a>
</p>

A personal project for a **self-hosted personal recipe book**, designed to feel like a clean physical ring-binder recipe notebook on the web.

**Try the live demo:** [forked-demo.fly.dev](https://forked-demo.fly.dev/) (open editing enabled; resets every 5 minutes).

It is built with Java 21, Javalin, Hibernate, PostgreSQL, JTE, and HTMX. Recipes are publicly readable by anyone with the link, while editing is unlocked for the owner using a Passkey (WebAuthn) on a hidden login page.

## Screenshots

### Recipe Page (Desktop Flap, Yield Scaling & Ingredient Tooltips)
![Recipe page with sticky left ingredients flap, scaled hover tooltips, underlined temperatures and durations](docs/screenshots/recipe.png)

### Alphabetical Index & Nested Variants
![Alphabetical recipe index with right-edge A-Z tabs and nested recipe variants](docs/screenshots/index.png)

### Rich Notebook Editor
![Recipe editor with live @ingredient highlighting, section dividers, and drag reordering](docs/screenshots/editor.png)

## Features

- **Notebook index & A-Z letter tabs:** Minimal main index listing recipes alphabetically with right-edge letter dividers and nested recipe variants (e.g. `Original`, `With honey`, `Sugarfree`).
- **Skeuomorphic desktop ingredients flap:** Sticky left-side ingredients card on desktop with the instructions column centered, plus a clean inline layout on mobile.
- **Interactive yield scaling:** Increment/decrement buttons and horizontal click-and-drag yield scrubbing that live-scales both the ingredient list and inline `@ingredient` tooltips.
- **Rich notebook step editor:** Auto-resizing step rows with `@ingredient` mention autocomplete, partial matching (e.g. `@Bananas` matches `Ripe Bananas`), sentence-aware capitalization, section dividers, drag-and-drop reordering, and clickable step-number toggles for flush-left intro/outro paragraphs.
- **Metric & Imperial support with live unit toggle:** Author recipes in metric or imperial units with global ingredient history (automatically remembers your last used unit per ingredient), automatic formatting and underlining for Celsius and Fahrenheit temperatures (`180°C`, `350°F`) and durations (`5 minutes`, `10-15 min`, `2 hours`, `1 to 2 days`, `30 seconds`), and a footer toggle that converts weights, volumes, hover tooltips, and temperatures between Metric (°C) and Imperial (°F) on the fly.
- **Print-ready recipes:** Dedicated Print button and print stylesheet with right-aligned yield and clean page footers.
- **Two flexible authentication modes:**
  - **Passkey login (default):** First-load setup automatically opens the hidden login page until you register your owner passkey. Afterward, public pages contain no login link and reject all write requests.
  - **Separate editor port (`EDITOR_PORT`):** Optionally disable login altogether and expose `PORT` (`8080`) as strictly public read-only while serving the full editable UI on a second port (`EDITOR_PORT`, e.g. `8081`) behind your VPN, Tailscale, LAN, or reverse-proxy auth.
- **Private-by-default REST API (`/api/v1`) & Swagger UI:** Clean JSON API for reading, scaling, creating, updating, and deleting recipes—with self-hosted Swagger UI (`/api/v1/docs`), OpenAPI 3.1 JSON (`/api/v1/openapi.json`), and an agent-friendly guide at `/llms.txt` (and `/llm.txt`). Private by default with personal Bearer tokens and an optional public-read toggle under **Account → API**. See [docs/api.md](docs/api.md) and [docs/agent-guide.md](docs/agent-guide.md).
- **Optional built-in MCP server (`/mcp`):** Off by default. Enable under **Account → API** (Passkey mode) or via `MCP_ENABLED=true` to connect AI assistants over Streamable HTTP—supporting both **Passkey OAuth 2.1 login** (agent opens a link, you sign in with your Passkey and approve) and personal Bearer tokens.

## Quick Start (`docker compose up`)

Forked publishes a prebuilt multi-arch Docker image (`linux/amd64` and `linux/arm64`) to GitHub Container Registry: `ghcr.io/rafayelgardishyan/forked:latest`.

Running the full stack (application + PostgreSQL) takes a single command:

```bash
curl -O https://raw.githubusercontent.com/RafayelGardishyan/Forked/main/docker-compose.yaml
docker compose up -d
```

1. Wait a few seconds for the image to pull and PostgreSQL to become healthy.
2. Open **http://localhost:8080** in your browser.
   > Use `http://localhost:8080` (not `127.0.0.1`) so your browser allows WebAuthn passkeys over HTTP during local testing.
3. Because no owner account exists yet, the app automatically redirects to `/login` for **Initial Setup**.
4. Enter an owner name and register your first passkey (Touch ID, Face ID, Windows Hello, 1Password, YubiKey, etc.).
5. You are signed in immediately with an `HttpOnly` session cookie and redirected to your recipe book.

To stop the stack (data is preserved in the `recipes_pgdata` Docker volume):

```bash
docker compose down
```

## Production Deployment

### 1. Create a `.env` file

Copy the example environment file and edit at least `POSTGRES_PASSWORD`, `WEBAUTHN_RP_ID`, and `WEBAUTHN_ORIGIN`:

```bash
cp .env.example .env
```

Example production `.env`:

```dotenv
PORT=8080
POSTGRES_DB=recipes
POSTGRES_USER=recipes
POSTGRES_PASSWORD=replace-with-a-long-random-password

# Optional: move the hidden login page to a custom path
LOGIN_PATH=/login

# Strongly recommended behind a reverse proxy
WEBAUTHN_RP_ID=recipes.example.com
WEBAUTHN_ORIGIN=https://recipes.example.com

# Optional site branding and print footer
SITE_TITLE=My Recipes
SITE_FOOTER_TEXT=Jane Doe
SITE_FOOTER_URL=https://example.com
PUBLIC_BASE_URL=https://recipes.example.com
```

Start with:

```bash
docker compose up -d
```

*(If you prefer building from source instead of pulling the prebuilt image, clone the repository, uncomment `build: .` in `docker-compose.yaml`, and run `docker compose up -d --build`.)*

### 2. Put it behind HTTPS (required for Passkeys)

Browsers require **HTTPS** for WebAuthn passkeys on any host other than `localhost`. Terminate TLS with a reverse proxy such as Caddy, Nginx, or Traefik and forward `Host`, `X-Forwarded-Proto`, and `X-Forwarded-Host`.

#### Caddy example

```caddyfile
recipes.example.com {
    reverse_proxy 127.0.0.1:8080
}
```

#### Nginx example

```nginx
server {
    listen 443 ssl http2;
    server_name recipes.example.com;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
}
```

### 3. Authentication Modes: Passkey Login vs. Separate Editor Port

Forked supports two ways to protect editing while keeping recipes publicly readable:

- **Passkey login mode (default):** Leave `EDITOR_PORT` unset. Forked runs on a single port (`PORT=8080`). Unauthenticated visitors can browse, scale, and print recipes and never see a login link. To sign in from another browser or device, visit `https://recipes.example.com/login` (or your configured `LOGIN_PATH`). While signed in, click **Account** on the index page to register additional device passkeys or sign out. If you ever lose access to all passkeys, clear the `passkey_credentials` and `owner_accounts` tables in PostgreSQL to re-trigger the first-load setup page (your recipes remain untouched).
- **Separate editor port mode (`EDITOR_PORT`):** Set `EDITOR_PORT=8081` (or any unused port) if you prefer network-level access control instead of passkey logins. `PORT` (`8080`) becomes strictly public read-only (spoofed headers cannot unlock editing, and `/login` is disabled), while `EDITOR_PORT` (`8081`) serves the full editable version. Expose `8080` publicly and restrict `8081` to your private network, Tailscale/WireGuard VPN, or an auth proxy such as Authelia.

### 4. Backups & Upgrades

**Backup PostgreSQL:**

```bash
docker compose exec db pg_dump -U recipes recipes > recipes-backup.sql
```

**Restore PostgreSQL:**

```bash
cat recipes-backup.sql | docker compose exec -T db psql -U recipes recipes
```

**Upgrade:**

```bash
docker compose pull
docker compose up -d
```

## Configuration Reference

| Variable | Default | Description |
| --- | --- | --- |
| `PORT` | `8080` | HTTP port (public read-only when `EDITOR_PORT` is also set) |
| `EDITOR_PORT` | *(unset)* | Optional second HTTP port for trusted read-write access without passkey login |
| `POSTGRES_DB` | `recipes` | PostgreSQL database name (used by Docker Compose) |
| `POSTGRES_USER` | `recipes` | PostgreSQL user (used by Docker Compose) |
| `POSTGRES_PASSWORD` | `recipes` | PostgreSQL password (change in production) |
| `DB_URL` | `jdbc:postgresql://localhost:5432/recipes` | JDBC URL when running outside Docker Compose |
| `DB_USER` | `recipes` | Database username when running outside Docker Compose |
| `DB_PASSWORD` | `recipes` | Database password when running outside Docker Compose |
| `DB_DDL_AUTO` | `update` | Hibernate schema management mode |
| `LOGIN_PATH` | `/login` | Hidden path for initial setup, passkey sign-in, and account management |
| `WEBAUTHN_RP_ID` | *(derived from Host)* | WebAuthn Relying Party ID (domain without scheme or port) |
| `WEBAUTHN_ORIGIN` | *(derived from scheme + Host)* | Expected WebAuthn origin (e.g. `https://recipes.example.com`) |
| `SITE_TITLE` | `Recipes` | Browser tab title and fallback print footer label |
| `SITE_FOOTER_TEXT` | *(empty)* | Optional copyright/footer text shown at the bottom of pages |
| `SITE_FOOTER_URL` | *(empty)* | Optional URL wrapping `SITE_FOOTER_TEXT` |
| `PUBLIC_BASE_URL` | *(empty)* | Optional base URL printed in the bottom-right corner of printed recipes |
| `API_CORS_ORIGINS` | `none` | CORS policy for `/api/v1/*`, `/mcp`, and OAuth metadata: `none` (same-origin only), `*`, or comma-separated allowed origins |
| `API_PUBLIC_READ` | `false` | In split-port mode (`EDITOR_PORT`), allow unauthenticated `GET` access to `/api/v1/recipes*` on `PORT` (Passkey mode uses the Account &rarr; API toggle) |
| `API_DOCS_ENABLED` | `true` | Serve Swagger UI (`/api/v1/docs`) and OpenAPI 3.1 JSON (`/api/v1/openapi.json`); set `false` to disable |
| `MCP_ENABLED` | `false` | Enable the optional built-in Streamable HTTP MCP server at `/mcp` (in Passkey mode, can also be toggled under Account &rarr; API) |

## Local Development (Without Building a Docker Image)

Requirements: Java 21+ and Docker (for PostgreSQL).

Start a local PostgreSQL container:

```bash
docker run -d --name recipes-dev-db \
  -e POSTGRES_DB=recipes \
  -e POSTGRES_USER=recipes \
  -e POSTGRES_PASSWORD=recipes \
  -p 127.0.0.1:5432:5432 \
  postgres:16-alpine
```

Run the application locally with Gradle:

```bash
./gradlew run
```

Run the automated test suite and generate a JaCoCo HTML/XML coverage report (uses an in-memory H2 database and tests the full WebAuthn EC P-256 registration and sign-in flow):

```bash
./gradlew check jacocoTestReport
```

The HTML coverage report is written to `build/reports/jacoco/test/html/index.html`.

## Architecture & Security Notes

- **Single-owner model:** Once the first passkey is registered, public registration endpoints return `403 Forbidden`. Additional passkeys can only be registered while authenticated.
- **Session security:** Session cookies are 256-bit random tokens stored as SHA-256 hashes in PostgreSQL (`auth_sessions`) with `HttpOnly`, `SameSite=Lax`, 30-day expiry, and `Secure` automatically enabled over HTTPS.
- **HTTP headers:** Responses include `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, and `Referrer-Policy: same-origin`.
- **Health endpoint:** `GET /api/v1/health` returns `{"status":"ok","canEdit":false}` for container and reverse-proxy health checks.
- **REST API security:** `/api/v1/recipes*` is private by default. Personal API tokens (`fk_...`) are stored as SHA-256 hashes in `api_tokens` and scoped strictly to `/api/v1/*`—they cannot register passkeys or manage tokens/settings. See [docs/api.md](docs/api.md) for the full API reference.

## License

MIT License. See [LICENSE](LICENSE).
