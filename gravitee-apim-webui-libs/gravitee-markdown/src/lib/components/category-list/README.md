# gmd-category-list

Interactive category filter for the portal catalog.

## Attributes

| Attribute | Description |
|-----------|-------------|
| `layout` | `chips` (default), `dropdown`, or `list` (`sidebar` alias) |
| `orientation` | `horizontal` or `vertical` for chips/list. Defaults: chips → horizontal, list → vertical |
| `collapsible` | `true` to show an expand/collapse control (chips/list) |
| `collapsed` | Initial collapsed state when `collapsible` is true |
| `showAll` | Include an All option |
| `label` | Dropdown / collapse header label |
| `selected` | Optional highlight override |

## Examples

Horizontal chips:

```html
<gmd-category-list layout="chips" orientation="horizontal" />
```

Vertical chips:

```html
<gmd-category-list layout="chips" orientation="vertical" />
```

Collapsible vertical list:

```html
<gmd-category-list
  layout="list"
  orientation="vertical"
  collapsible="true"
  collapsed="false"
  label="Category"
/>
```
