# Select Component

Dropdown select input with label, validation, and error display. It is designed for GMD forms and can emit field state when `fieldKey` is provided.

## Usage

### Basic

```html
<gmd-select name="plan" label="Plan" options="Basic,Pro,Enterprise"></gmd-select>
```

### Required

```html
<gmd-select name="country" label="Country" required="true" options="US,CA,UK"></gmd-select>
```

### Field key for form state

```html
<gmd-select name="plan" label="Plan" fieldKey="plan" required="true" options="Basic,Pro,Enterprise"></gmd-select>
```

## Properties

| Property     | Type                  | Default     | Description                               |
| ------------ | --------------------- | ----------- | ----------------------------------------- |
| `fieldKey`   | `string \| undefined` | `undefined` | Key used to emit form state events.       |
| `name`       | `string`              | `''`        | Select name and id.                       |
| `label`      | `string \| undefined` | `undefined` | Label shown above the select.             |
| `value`      | `string \| undefined` | `undefined` | Initial value.                            |
| `required`   | `boolean`             | `false`     | Marks the field as required.              |
| `options`    | `string`              | `''`        | Comma-separated list of options.          |
| `disabled`   | `boolean`             | `false`     | Disables the select.                      |
| `multiple`   | `boolean`             | `false`     | Allows several values (see below).        |
| `searchable` | `boolean`             | `false`     | Adds a search field over the options.     |
| `add-tag`    | `boolean`             | `false`     | Accepts typed values outside the options. |
| `pattern`    | `string \| undefined` | `undefined` | RegExp a typed value must match.          |

`multiple`, `searchable` and `add-tag` are HTML boolean attributes: writing the bare attribute (`multiple`) or `multiple="true"` turns it on, `multiple="false"` or no attribute leaves it off. `addTag` is accepted as well as `add-tag`.

## Several values, search, free values

Without these three attributes the field is a native dropdown, as before. With any of them it becomes a combobox:

- `multiple`: the chosen values are shown as tags and sent as **one comma-separated string**, sorted, like `gmd-checkbox-group` (`"EGLL,KJFK"`). The list offers "Select all" (the options matching the search), "Clear" and a counter of chosen values. Backspace in an empty search removes the last value. After 20 tags the others are counted (`+12`).
- `searchable`: typing filters the options (case-insensitive substring), so a list of a few hundred values stays usable.
- `add-tag`: a typed value that is not an option can be added ("Add …", or Enter). Without `add-tag` only the options are accepted. A typed value that matches an option except for case picks that option. A value cannot contain a comma, since the comma separates values.

Keyboard: Arrow keys move through the options, Enter picks the active one, Escape closes the list.

```html
<!-- Several values from a long list -->
<gmd-select
  name="airport"
  label="Airports"
  fieldKey="airport"
  multiple
  searchable
  options="{#api.metadata['airports']}:KJFK,KLAX"
></gmd-select>

<!-- Several values, suggested or typed -->
<gmd-select name="origin" label="Origin airports" fieldKey="origin" multiple searchable add-tag></gmd-select>
```

The server applies the same rules when the form is submitted: with `multiple`, each value must be an option; with `add-tag`, values outside the options are accepted, and a single value with a comma is refused. It does not check `pattern`.

### Format of the free values

`pattern` is a regular expression that the values typed with `add-tag` must match. A value that does not match shows an error while it is typed and cannot be added. Without `pattern`, any typed value is accepted.

`pattern` helps the user fill in the form, it is not a security control: only the browser checks it, so a subscription created by calling the API directly can hold a value that does not match.

```html
<!-- Four capital letters, or one of the options -->
<gmd-select name="origin" label="Origin airports" fieldKey="origin" multiple add-tag pattern="[A-Z]{4}" options="KJFK,any"></gmd-select>
```

- The whole value must match, with or without `^` and `$`.
- With `multiple`, each value is checked on its own, not the comma-separated string.
- The listed options are always accepted, even when they do not match (`any` above).
- `pattern` has no effect without `add-tag`, since only the options are accepted then.
- An invalid regular expression is reported to the form author as an `invalidRegex` config error, as for `gmd-input`. The typed values are then not checked.
- Inside the attribute, write `"` as `\x22`, and `>` as `\x3e` when it follows `]`, `--` or `--!`: the sanitizer removes an attribute containing `]>` or `-->`, and the typed values are then not checked.

## Options format

- Comma-separated: `"Basic,Pro,Enterprise"`
- EL expression with fallback: `"{#api.metadata['plans']}:Basic,Pro,Enterprise"`

When options use EL, the fallback list is used for preview/editing contexts where runtime values cannot be resolved, unless `gmd-form-editor` is given `resolvedOptions` for the field's `fieldKey`: the preview then shows those. Outside the editor, provide `GMD_RESOLVED_OPTIONS`, as the Developer Portal does. An `options` attribute containing `]>` or `-->` is removed by the sanitizer: write `] >` in the expression.
If no fallback is provided for an EL expression, the component reports a `missingElFallback` config error.

## Theming

```scss
@use '@gravitee/gravitee-markdown' as gmd;

.my-scope {
  @include gmd.select-overrides(
    (
      // Label styling
      outlined-label-text-color: #111827,
      outlined-label-text-size: 0.875rem,
      outlined-label-text-weight: 500,

      // Field styling
      outlined-input-text-color: #111827,
      container-text-size: 1rem,
      outlined-outline-width: 1px,
      outlined-outline-color: #94a3b8,
      outlined-container-shape: 0.375rem,
      outlined-container-color: #ffffff,
      outlined-focus-outline-color: #2563eb,
      outlined-disabled-container-color: #f5f5f5,

      // Combobox (multiple, searchable, add-tag)
      accent-color: #2563eb,
      panel-container-color: #ffffff,
      panel-elevation-shadow: 0 4px 12px rgb(0 0 0 / 12%),
      panel-max-height: 16rem,
      option-hover-container-color: #eff6ff,
      tag-container-color: #dbeafe,
      tag-text-color: #111827,

      // Error messages (also used for required indicator)
      error-text-color: #dc2626,
      subscript-text-size: 0.8125rem
    )
  );
}
```
