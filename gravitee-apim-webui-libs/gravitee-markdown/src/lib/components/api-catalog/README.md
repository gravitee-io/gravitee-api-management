# `gmd-api-catalog`

Embeds a live, paginated portal catalog grid inside GMD content.

```html
<gmd-api-catalog query="payments" categoryId="finance" pageSize="8" columns="3" />
```

By default each tile shows picture, name, version, description, and type chips.

## Filter by API type

Static filter on the catalog:

```html
<gmd-api-catalog apiTypes="HTTP" pageSize="8" columns="3" />
<gmd-api-catalog apiTypes="LLM" pageSize="8" columns="3" />
<gmd-api-catalog apiTypes="MCP" pageSize="8" columns="3" />
<gmd-api-catalog apiTypes="HTTP,LLM" pageSize="8" columns="3" />
```

Interactive filter widget (recommended) — see `gmd-api-type-filter`:

```html
<gmd-api-type-filter types="HTTP,LLM" layout="chips" />
<gmd-api-catalog pageSize="20" columns="3" showViewToggle="true" />
```

| Value | Matches |
| --- | --- |
| `HTTP` / `PROXY` | `apiType = PROXY` |
| `LLM` / `LLM_PROXY` | `apiType = LLM_PROXY` |
| `MCP` / `MCP_PROXY` | `apiType = MCP_PROXY` or API has MCP enabled |

## Tile / list (table) view

List mode renders a **table**. Configure visible columns with `listColumns`:

```html
<!-- Fixed table with selected columns -->
<gmd-api-catalog
  view="list"
  pageSize="20"
  listColumns="picture,name,version,type,owner,status"
/>

<!-- Let visitors switch Tiles ↔ List; list uses listColumns -->
<gmd-api-catalog
  columns="3"
  showViewToggle="true"
  listColumns="name,version,type,description"
/>
```

Supported `listColumns` values (comma-separated, order preserved):

| Column | Content |
| --- | --- |
| `picture` | Thumbnail |
| `name` | API / product name |
| `version` | Version |
| `description` | Description |
| `type` | API type label |
| `owner` | Owner name |
| `status` | Status |
| `labels` | Labels |
| `mcp` | MCP enabled |

Default when omitted: `name,version,type,description`.

`showViewToggle="true"` writes `?view=tiles|list` into the catalog URL (same pattern as category / API type filters).

## Custom tile content (`cardTemplate`)

Customize what each tile renders with GMD/Markdown and `{#api.*}` placeholders:

Use **single quotes** around `cardTemplate` so markdown images do not break the attribute:

```html
<gmd-api-catalog
  pageSize="8"
  columns="2"
  cardTemplate='![{#api.name}]({#api.picture})

**{#api.name}**

{#api.description}'
/>
```

Available placeholders:

- `{#api.name}`
- `{#api.picture}`
- `{#api.description}`
- `{#api.version}`
- `{#api.type}`
- `{#api.status}`
- `{#api.owner}`
- `{#api.labels}`
- `{#api.mcp}`

You can also use layout components inside the template (`gmd-card`, `gmd-grid`, `gmd-cell`, `gmd-button`, `gmd-md`).

Requires the host app to provide `GMD_PORTAL_CATALOG`.
