# Forked REST API (`v1`)

Forked provides a minimal JSON REST API under `/api/v1` for programmatic access to your recipe book (iOS Shortcuts, meal planners, home-lab automations, or AI agents).

- **Interactive Swagger UI:** `GET /api/v1/docs` (self-hosted, no external CDN)
- **OpenAPI 3.1 Specification:** `GET /api/v1/openapi.json`
- **AI Agent Guide (`llms.txt`):** `GET /llms.txt` (alias: `GET /llm.txt`, source in [docs/agent-guide.md](agent-guide.md))
- **Optional Built-in MCP Server:** `POST /mcp` (disabled by default; enable in **Account &rarr; API** or with `MCP_ENABLED=true`)

---

## Authentication & Access Control

**API access is private by default.** Unauthenticated requests to `/api/v1/recipes*` are rejected until you either present a valid credential or explicitly opt in to public read access.

| Deployment Mode | `GET /api/v1/recipes*` | `POST` / `PUT` / `DELETE /api/v1/recipes*` | `GET /api/v1/health` |
| --- | --- | --- | --- |
| **Passkey mode (default)** | Requires Bearer token (or session cookie), unless **Allow public read access** is enabled | Requires Bearer token (or session cookie) | Always public |
| **Split-port (`EDITOR_PORT`)** | Allowed on `EDITOR_PORT`; on public `PORT`, requires `API_PUBLIC_READ=true` | Allowed on `EDITOR_PORT` only (`403` on `PORT`) | Always public |
| **Demo mode (`DEMO_MODE=true`)** | Open | Open (capped at 50 recipes) | Always public |

### Creating a Personal API Token (Passkey mode)

1. Sign in with your Passkey on your hidden login page (default `/login`).
2. Click the vertical **API** tab on the right edge of the Account sheet (`/login?tab=api`).
3. Enter a label (for example `iOS Shortcut`) and click **+ Generate Token**.
4. Copy the generated `fk_...` token immediately—only its SHA-256 hash is stored in PostgreSQL and the raw value is never shown again.

Send the token in the `Authorization` header:

```bash
curl -H "Authorization: Bearer fk_your_token_here" \
  https://recipes.example.com/api/v1/recipes
```

> **Security boundary:** Bearer tokens authorize `/api/v1/*` recipe operations only. They cannot access `/auth/*`, register Passkeys, toggle API access settings, or create/revoke other tokens.

### Enabling Public Read Access

- **Passkey mode:** Open **Account &rarr; API** (`/login?tab=api`) and flip **Allow public read access** on. All `GET /api/v1/recipes*` endpoints become readable without a token while write operations remain protected.
- **Split-port mode:** Set `API_PUBLIC_READ=true` in your environment.

---

## CORS Configuration

Cross-origin browser requests to `/api/v1/*` are controlled by the `API_CORS_ORIGINS` environment variable:

| Value | Behavior |
| --- | --- |
| `none` *(default)* | Disabled (same-origin only; no `Access-Control-Allow-Origin` header) |
| `*` | Allows any origin (credentials/cookies are never allowed cross-origin) |
| `https://a.example,http://localhost:3000` | Comma-separated allowlist of exact origins (`Vary: Origin` is added automatically) |

Preflight `OPTIONS /api/v1/*` requests return `204 No Content` with `Access-Control-Allow-Methods: GET, POST, PUT, DELETE, OPTIONS` and `Access-Control-Allow-Headers: Authorization, Content-Type, Accept`.

---

## Endpoints

### `GET /api/v1/health`

Always-public health check for containers, load balancers, and reverse proxies.

```json
{
  "status": "ok",
  "canEdit": false
}
```

---

### `GET /api/v1/recipes`

Lists recipes sorted alphabetically by name.

**Query parameters:**
- `q` *(optional)* — Case-insensitive substring search across recipe names and ingredient names.
- `letter` *(optional)* — Single `A`–`Z` letter filter matching the notebook index.
- `full` *(optional)* — Set `full=true` to return full recipe objects (including `ingredients` and `steps`) instead of compact summaries.

**Example response (`200 OK`):**

```json
{
  "recipes": [
    {
      "id": 1,
      "slug": "apple-galette",
      "name": "Apple Galette",
      "variant": null,
      "basePortions": 6,
      "portionType": "PORTION",
      "url": "/recipes/apple-galette"
    },
    {
      "id": 4,
      "slug": "granola-bars-sugarfree-with-banana",
      "name": "Granola Bars",
      "variant": "Sugarfree, with banana",
      "basePortions": 16,
      "portionType": "PIECE",
      "url": "/recipes/granola-bars-sugarfree-with-banana"
    }
  ],
  "total": 2
}
```

---

### `GET /api/v1/recipes/{slug}`

Returns a single recipe by its URL `slug` or numeric `id`.

**Query parameters:**
- `portions` *(optional, integer `1`–`500`)* — Scales numeric ingredient amounts relative to `basePortions` and includes `scaledAmount` on each numeric ingredient.

**Example (`GET /api/v1/recipes/apple-galette?portions=9`):**

```json
{
  "id": 1,
  "slug": "apple-galette",
  "name": "Apple Galette",
  "variant": null,
  "basePortions": 6,
  "portions": 9,
  "portionType": "PORTION",
  "url": "/recipes/apple-galette",
  "ingredients": [
    {
      "type": "section",
      "title": "For the dough"
    },
    {
      "type": "item",
      "name": "All-Purpose Flour",
      "amount": 180,
      "scaledAmount": 270,
      "unit": "GRAMS",
      "unitSymbol": "g"
    },
    {
      "type": "item",
      "name": "Salt",
      "unit": "TEXT",
      "amountText": "to taste"
    }
  ],
  "steps": [
    {
      "type": "section",
      "text": "The dough"
    },
    {
      "type": "step",
      "text": "Mix the @All-Purpose Flour and @Salt in a large bowl."
    },
    {
      "type": "paragraph",
      "text": "Best eaten warm on the day it is baked."
    }
  ]
}
```

---

### `GET /api/v1/recipes/{slug}/ingredients`

Returns only the ingredients and yield metadata for a single recipe (by `slug` or numeric `id`). Supports the same optional `?portions=N` scaling parameter.

**Example (`GET /api/v1/recipes/apple-galette/ingredients?portions=12`):**

```json
{
  "id": 1,
  "slug": "apple-galette",
  "name": "Apple Galette",
  "variant": null,
  "basePortions": 6,
  "portions": 12,
  "portionType": "PORTION",
  "ingredients": [
    {
      "type": "section",
      "title": "For the dough"
    },
    {
      "type": "item",
      "name": "All-Purpose Flour",
      "amount": 180,
      "scaledAmount": 360,
      "unit": "GRAMS",
      "unitSymbol": "g"
    }
  ]
}
```

---

### `POST /api/v1/recipes`

Creates a new recipe. To create a variant under an existing recipe group, use the same `name` and set `variant`.

Returns `201 Created`, a `Location: /api/v1/recipes/{slug}` header, and the full created recipe.

**Request body:**

```json
{
  "name": "Apple Galette",
  "variant": "Spiced Pear",
  "basePortions": 6,
  "portionType": "PORTION",
  "ingredients": [
    { "type": "section", "title": "For the dough" },
    { "type": "item", "name": "All-Purpose Flour", "amount": 180, "unit": "g" },
    { "type": "item", "name": "Salt", "unit": "TEXT", "amountText": "to taste" }
  ],
  "steps": [
    { "type": "section", "text": "Baking" },
    { "type": "step", "text": "Preheat the oven to 190C and mix the @All-Purpose Flour." },
    { "type": "paragraph", "text": "Keeps for 2 days at room temperature." }
  ]
}
```

**Defaults & conveniences:**
- `basePortions` defaults to `2` (must be `1`–`500`).
- `portionType` defaults to `"PORTION"` (allowed: `"PORTION"`, `"PIECE"`).
- Ingredient `type` defaults to `"item"` (allowed: `"item"`, `"section"`).
- Step `type` defaults to `"step"` (allowed: `"step"`, `"paragraph"`, `"section"`).
- Step text automatically normalizes temperature shorthand (`190C` &rarr; `190°C`, `350F` &rarr; `350°F`).
- Ingredient `unit` defaults to `GRAMS` (or `TEXT` when `amount` is omitted and `amountText` is supplied) and accepts both enum codes and symbols (see [Supported Units](#supported-units)).

---

### `PUT /api/v1/recipes/{slug}`

Replaces an existing recipe (resolved by `slug` or numeric `id`) using the same request schema as `POST /api/v1/recipes`.

Returns `200 OK` with the updated recipe. If `name` or `variant` changed, the regenerated `slug` is returned in the response body.

---

### `DELETE /api/v1/recipes/{slug}`

Deletes a recipe by `slug` or numeric `id`. Returns `204 No Content` on success or `404 Not Found` if it does not exist.

---

## Supported Units

Units can be supplied either as the canonical enum name (case-insensitive) or as its singular/plural symbol:

| Category | Canonical Code | Accepted Symbols |
| --- | --- | --- |
| **Metric mass** | `GRAMS`, `KILOGRAMS` | `g`, `kg` |
| **Metric volume** | `MILLILITERS`, `CENTILITERS`, `DECILITERS`, `LITERS` | `ml`, `cl`, `dl`, `L` |
| **Imperial mass** | `OUNCES`, `POUNDS` | `oz`, `lb` |
| **Imperial volume** | `FLUID_OUNCES`, `CUPS`, `PINTS`, `QUARTS`, `GALLONS` | `fl oz`, `cup`, `cups`, `pt`, `qt`, `gal` |
| **Spoons & pinches** | `TEASPOONS`, `TABLESPOONS`, `PINCHES` | `tsp`, `tbsp`, `pinch`, `pinches` |
| **Culinary counts** | `PIECES`, `CLOVES`, `SLICES`, `SPRIGS`, `BUNCHES`, `LEAVES`, `CANS`, `PACKETS`, `DROPS` | `pc`, `pcs`, `clove`, `cloves`, `slice`, `slices`, `sprig`, `sprigs`, `bunch`, `bunches`, `leaf`, `leaves`, `can`, `cans`, `packet`, `packets`, `drop`, `drops` |
| **Free-form text** | `TEXT` | *(use `amountText`, e.g. `"to taste"`)* |

---

## Optional Built-in MCP Server (`/mcp`)

Forked includes an optional stateless **Streamable HTTP MCP** server at `POST /mcp`. It is **disabled by default** (`404 Not Found`) until explicitly enabled:

- **Passkey mode:** Toggle **Enable built-in MCP server** under **Account &rarr; API** (`/login?tab=api`), or set `MCP_ENABLED=true`.
- **Split-port / Demo mode:** Set `MCP_ENABLED=true`.

### Authentication (Passkey OAuth 2.1 + Bearer Tokens)
- **Passkey login via OAuth 2.1 (PKCE + Dynamic Client Registration):** Standard MCP clients automatically discover `/.well-known/oauth-protected-resource` and `/.well-known/oauth-authorization-server`, open `/oauth/authorize` in your browser, let you sign in with your Passkey and click **Approve**, and receive a revocable personal `fk_...` token labeled `MCP: <client name>` under **Account &rarr; API**.
- **Direct Bearer token:** Clients can also pass `Authorization: Bearer fk_...` directly to `POST /mcp`.

### Tools & Resources
- **Tools:** `list_recipes`, `get_recipe`, `get_recipe_ingredients`, `create_recipe`, `update_recipe`, `delete_recipe`
- **Resources:** `forked://guide`, `forked://recipes`, `forked://recipes/{slug}`

---

## Error Responses

All error responses under `/api/v1/*` return a consistent JSON envelope:

```json
{
  "error": "Validation failed",
  "code": "VALIDATION_ERROR",
  "details": [
    { "field": "ingredients[1].amount", "message": "Amount must be greater than zero." }
  ]
}
```

| HTTP Status | `code` | Meaning |
| --- | --- | --- |
| `400` | `BAD_REQUEST` | Malformed JSON body or invalid query parameter (e.g. `portions=0`) |
| `401` | `UNAUTHORIZED` | Missing or invalid `Authorization: Bearer` token (includes `WWW-Authenticate: Bearer`) |
| `403` | `FORBIDDEN` | Blocked by deployment mode (e.g. write or private read on public `PORT` in split-port mode) |
| `404` | `NOT_FOUND` | Recipe or endpoint does not exist |
| `409` | `DEMO_LIMIT_REACHED` | Demo mode recipe cap (50 recipes) reached |
| `422` | `VALIDATION_ERROR` | Semantic validation error (field-level errors listed in `details`) |
| `500` | `INTERNAL_ERROR` | Unexpected server or database error |
