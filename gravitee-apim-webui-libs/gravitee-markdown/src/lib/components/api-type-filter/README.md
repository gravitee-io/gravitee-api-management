# gmd-api-type-filter

Interactive API type filter for the portal catalog. Works like `gmd-category-list`: selection updates `?apiTypes=`, and `gmd-api-catalog` reacts automatically.

## Attributes

| Attribute | Description |
|-----------|-------------|
| `types` | Options to display: `HTTP`, `LLM`, `MCP` (e.g. `types="HTTP,LLM"`) |
| `layout` | `chips` (default), `dropdown`, or `list` (`sidebar` alias) |
| `orientation` | `horizontal` or `vertical` for chips/list |
| `collapsible` | `true` to show an expand/collapse control (chips/list) |
| `collapsed` | Initial collapsed state when `collapsible` is true |
| `showAll` | Include an All option |
| `label` | Dropdown / collapse header label |
| `selected` | Optional highlight override |

## Examples

```html
<gmd-api-type-filter types="HTTP,LLM" layout="chips" orientation="horizontal" />

<gmd-api-type-filter
  types="HTTP,LLM,MCP"
  layout="list"
  orientation="vertical"
  collapsible="true"
  label="API type"
/>
```
