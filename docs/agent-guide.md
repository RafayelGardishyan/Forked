# Forked — AI Agent & Tool Usage Guide

> Forked is a self-hosted personal recipe book with a JSON REST API (`/api/v1`), interactive OpenAPI/Swagger documentation (`/api/v1/docs`), and an optional built-in Streamable HTTP MCP server (`/mcp`).

---

## 1. Discovery & Endpoints

| Resource | Path | Notes |
| --- | --- | --- |
| **Agent Guide** | `GET /llms.txt` (alias: `GET /llm.txt`) | This document (`text/markdown`) |
| **OpenAPI 3.1 Spec** | `GET /api/v1/openapi.json` | Full machine-readable REST schema |
| **Swagger UI** | `GET /api/v1/docs` | Interactive API explorer |
| **Health Check** | `GET /api/v1/health` | Always public; returns `{"status":"ok","canEdit":bool}` |
| **REST API** | `/api/v1/recipes*` | Private by default |
| **MCP Server *(optional)*** | `POST /mcp` | Streamable HTTP JSON-RPC 2.0 (disabled by default; returns `404` when off) |
| **MCP OAuth Discovery *(when MCP enabled)*** | `GET /.well-known/oauth-protected-resource`, `GET /.well-known/oauth-authorization-server` | OAuth 2.1 + PKCE + Dynamic Client Registration with Passkey sign-in |

---

## 2. Authentication

Forked is **private by default**. Unauthenticated recipe requests return `401 Unauthorized` (Passkey mode) or `403 Forbidden` (public port in split-port mode) unless the owner explicitly enabled public read access.

### Option A: MCP Passkey Login (OAuth 2.1 + PKCE) — Recommended for MCP Clients
When MCP is enabled in Passkey mode:
1. Connect your MCP client to `<BASE_URL>/mcp`.
2. On `401 Unauthorized`, follow the `WWW-Authenticate: Bearer resource_metadata="..."` header to discover `/.well-known/oauth-protected-resource` and `/.well-known/oauth-authorization-server`.
3. Register dynamically via `POST /oauth/register` and open the `<BASE_URL>/oauth/authorize?...` link for the user.
4. The user signs in with their **Passkey** and clicks **Approve**.
5. Exchange the authorization code + PKCE `code_verifier` at `POST /oauth/token` to receive a personal `fk_...` Bearer token (visible and revocable anytime in the owner's **Account → API** page).

### Option B: Personal API Bearer Token (`fk_...`)
For REST API calls or MCP clients configured with a static token:
- Ask the owner to create a token under **Account → API** (`/login?tab=api`).
- Send `Authorization: Bearer fk_...` on every request to `/api/v1/recipes*` or `/mcp`.
- Tokens are scoped strictly to recipe operations; they cannot register passkeys, manage tokens, or change settings.

---

## 3. REST API Summary (`/api/v1`)

| Method & Path | Purpose | Query Parameters |
| --- | --- | --- |
| `GET /api/v1/health` | Check server availability & edit permission | — |
| `GET /api/v1/recipes` | List or search recipes alphabetically | `q` (name/ingredient substring), `letter` (`A`–`Z`), `full=true` (include ingredients & steps) |
| `GET /api/v1/recipes/{slug}` | Fetch a full recipe by slug or numeric ID | `portions` (`1`–`500`, adds `scaledAmount` to numeric ingredients) |
| `GET /api/v1/recipes/{slug}/ingredients` | Fetch only ingredients & yield metadata | `portions` (`1`–`500`) |
| `POST /api/v1/recipes` | Create a new recipe or variant | Returns `201 Created` + `Location` header |
| `PUT /api/v1/recipes/{slug}` | **Full replacement** of an existing recipe | Returns `200 OK` (with regenerated `slug` if `name`/`variant` changed) |
| `DELETE /api/v1/recipes/{slug}` | Permanently delete a recipe | Returns `204 No Content` |

---

## 4. MCP Tools & Resources (`/mcp`)

When MCP is enabled by the owner, `POST /mcp` exposes the following JSON-RPC 2.0 capabilities:

### Tools
- `list_recipes` *(read-only)* — Filter recipes by `q`, `letter` (`A`–`Z`), and optional `full` (`true`/`false`).
- `get_recipe` *(read-only)* — Fetch a recipe by `slug` (or numeric ID) with optional `portions` (`1`–`500`) scaling.
- `get_recipe_ingredients` *(read-only)* — Fetch scaled ingredients and yield metadata for shopping lists or prep.
- `create_recipe` *(write)* — Create a new recipe or a variant under an existing recipe name. Returns `ingredientHints` when a submitted ingredient closely matches an existing one so you can offer to rename it.
- `update_recipe` *(write, full replacement)* — Replace an existing recipe by `slug` or numeric ID (also returns `ingredientHints` when applicable).
- `delete_recipe` *(destructive)* — Permanently delete a recipe by `slug` or numeric ID.

### Resources
- `forked://guide` — This Markdown usage guide.
- `forked://recipes` — Compact JSON index of all recipes.
- `forked://recipes/{slug}` — Full JSON detail of a single recipe.

---

## 5. Recipe Authoring Conventions (Important for Quality Output)

Follow these Forked conventions when creating or updating recipes so they render beautifully in the notebook UI:

### Recipe Variants ("Forking")
- Variants are grouped automatically in the index when they share the **exact same `name`** and provide a distinct **`variant`** label.
- Example:
  - Parent: `"name": "Granola Bars"`, `"variant": null`
  - Variant: `"name": "Granola Bars"`, `"variant": "Sugarfree, with banana"`

### Inline `@Ingredient` Mentions in Steps
- Reference ingredients inside step text using `@Ingredient Name` (matching the ingredient's `name` field, or a distinctive word from it).
- Forked turns `@All-Purpose Flour` into a highlighted mention with a **live scaled quantity tooltip** when the user scales portions or toggles Metric/Imperial.
- Prefer exact names when two ingredients share words (e.g., use `@Olive Oil` vs `@Sesame Oil`, not `@Oil`).

### Sections, Numbered Steps & Paragraphs
- **Ingredients** support two `type` values:
  - `"item"` *(default)*: an ingredient row (`name`, `amount`, `unit`, or `unit: "TEXT"` + `amountText`).
  - `"section"`: a subheading dividing groups of ingredients (e.g. `{"type": "section", "title": "For the dough"}`).
- **Steps** support three `type` values:
  - `"step"` *(default)*: numbered preparation instruction (max 1000 characters).
  - `"paragraph"`: unnumbered flush-left note (ideal for intro notes, serving ideas, or storage tips).
  - `"section"`: preparation subheading (e.g. `{"type": "section", "text": "Baking"}`).

### Temperatures, Durations & Yields
- Temperatures are automatically formatted and underlined (`180C` → `180°C`, `350F` → `350°F`) and convert live between °C and °F in the UI.
- Write clear durations (`5 minutes`, `10-15 min`, `2 hours`, `30 seconds`) so Forked highlights them.
- `basePortions` must be an integer `1`–`500` (defaults to `2`).
- `portionType` is `"PORTION"` *(default, e.g. servings)* or `"PIECE"` *(e.g. cookies, muffins, bars)*.

### Supported Units
Supply either the canonical enum code (case-insensitive) or its symbol:

| Category | Canonical Codes | Accepted Symbols |
| --- | --- | --- |
| **Metric mass** | `GRAMS`, `KILOGRAMS` | `g`, `kg` |
| **Metric volume** | `MILLILITERS`, `CENTILITERS`, `DECILITERS`, `LITERS` | `ml`, `cl`, `dl`, `L` |
| **Imperial mass** | `OUNCES`, `POUNDS` | `oz`, `lb` |
| **Imperial volume** | `FLUID_OUNCES`, `CUPS`, `PINTS`, `QUARTS`, `GALLONS` | `fl oz`, `cup`, `cups`, `pt`, `qt`, `gal` |
| **Spoons & pinches** | `TEASPOONS`, `TABLESPOONS`, `PINCHES` | `tsp`, `tbsp`, `pinch`, `pinches` |
| **Culinary counts** | `PIECES`, `CLOVES`, `SLICES`, `SPRIGS`, `BUNCHES`, `LEAVES`, `CANS`, `PACKETS`, `DROPS` | `pc`, `pcs`, `clove`, `cloves`, `slice`, `slices`, `sprig`, `sprigs`, `bunch`, `bunches`, `leaf`, `leaves`, `can`, `cans`, `packet`, `packets`, `drop`, `drops` |
| **Free-form text** | `TEXT` | Omit `amount`; set `amountText` (e.g. `"to taste"`, `"a splash"`) |

---

## 6. Recommended Agent Workflows

1. **Find & Scale a Recipe / Build a Grocery List**
   - Search with `list_recipes(q="...")` (or `GET /api/v1/recipes?q=...`).
   - Call `get_recipe_ingredients(slug="...", portions=N)` to get exact `scaledAmount` values ready for a shopping list.
2. **Import a New Recipe**
   - Convert free-form text/webpage recipes into clean structured ingredients (using standard units above) and concise steps with `@Ingredient Name` mentions.
   - Put serving/storage tips in `{"type": "paragraph", "text": "..."}` rather than numbered steps.
3. **Create a Variant of an Existing Recipe**
   - Fetch the original with `get_recipe(slug="...")`.
   - Call `create_recipe` keeping the exact original `name`, setting a concise `variant` (e.g. `"Gluten-Free"`, `"Vegan"`), and adjusting ingredients/steps.
4. **Safely Update an Existing Recipe**
   - `PUT /api/v1/recipes/{slug}` and `update_recipe` perform a **full replacement**.
   - **Always fetch the current recipe first**, apply the requested edits while preserving all untouched ingredients and steps, then send the complete recipe back.
5. **Confirm Before Deleting**
   - `DELETE /api/v1/recipes/{slug}` / `delete_recipe` is permanent and irreversible. Always confirm with the user before deleting a recipe.

---

## 7. Example Write Payload

```json
{
  "name": "Apple Galette",
  "variant": "Spiced Pear",
  "basePortions": 6,
  "portionType": "PORTION",
  "ingredients": [
    { "type": "section", "title": "For the dough" },
    { "type": "item", "name": "All-Purpose Flour", "amount": 180, "unit": "g" },
    { "type": "item", "name": "Cold Butter", "amount": 115, "unit": "g" },
    { "type": "item", "name": "Salt", "unit": "TEXT", "amountText": "to taste" }
  ],
  "steps": [
    { "type": "section", "text": "The dough" },
    { "type": "step", "text": "Rub the @Cold Butter into the @All-Purpose Flour and @Salt until crumbly, then chill for 30 minutes." },
    { "type": "step", "text": "Bake at 190C for 35-40 minutes until deeply golden." },
    { "type": "paragraph", "text": "Best eaten warm with vanilla ice cream." }
  ]
}
```
