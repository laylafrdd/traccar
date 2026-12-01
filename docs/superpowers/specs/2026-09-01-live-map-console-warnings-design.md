# Live Map Console Warning Remediation

## Goal

Remove application-originated console warnings that occur when opening and using the Live Map. Preserve the existing user experience, including browser-side Nominatim place search for non-empty queries.

## Scope

The work covers these warning classes:

- Empty Nominatim request and its resulting CORS/network failure.
- Unstable React-Redux selectors returning new arrays.
- Invalid position coordinates passed to MapLibre.
- MUI 9 props forwarded to DOM elements.
- Invalid controlled Select values.
- Unstable React list keys for geocoder results.
- Typography markup that can render a block element within a paragraph.

React DevTools advice and MapLibre's unavailable browser geolocation notice are external development/browser diagnostics. They are not application defects and will remain unchanged.

## Geocoder

`MapGeocoder` will trim its input before scheduling work. An empty query clears results and loading state, then exits the effect without creating a timer, abort controller, or Nominatim request.

For a non-empty query, the component keeps its 300 ms debounce and cancellation behavior. It will check `response.ok` before parsing JSON. Network, CORS, and non-success HTTP failures go to the existing application error action instead of being logged directly. A valid Nominatim GeoJSON response continues to populate the existing result list.

The browser remains the Nominatim client. No backend endpoint or Nominatim proxy is added.

## Coordinate Validation

`map/core/mapUtil.js` will expose one coordinate predicate. It accepts only finite numeric latitude and longitude within their respective geographic ranges. Numeric zero remains valid.

Map markers, selected-device camera movements, default camera fitting, and status-card popup placement will use that predicate before providing coordinates to MapLibre. Automatic default-camera behavior will continue to exclude `(0, 0)` as its existing no-location sentinel, but only after validating the coordinates. Invalid positions will be omitted from map operations rather than coerced to zero or rendered with invalid GeoJSON.

## Redux Derivations

Components will select stable objects from Redux and derive arrays using `useMemo` outside selectors. This applies to position lists in `MapPositions` and the task/device lists that currently call `Object.values` inside selectors. Sorting remains non-mutating and is recalculated only when its source object changes.

## MUI 9 Migration

All remaining legacy MUI component props will migrate to MUI 9 slots:

- `primaryTypographyProps` becomes `slotProps.primary` on `ListItemText`.
- `InputProps` becomes `slotProps.input` on `TextField`.
- `InputLabelProps` becomes `slotProps.inputLabel` on `TextField`.

Where a TextField receives props from Autocomplete render parameters, existing slot props are merged before adding local input-label styling. This preserves Autocomplete behavior.

## Render and Selection Safety

Geocoder result keys will use a stable external feature identity, with a deterministic fallback only when the provider omits it.

Task device Select controls will use `''` as the no-selection value and only pass a device ID that is present in loaded options. This prevents MUI's out-of-range warning during missing-device or asynchronous-option cases. Zero is not implicitly converted to empty through truthiness checks.

Typography components that contain layout components will render as `div` elements or be structurally separated so a paragraph cannot contain a div.

## Verification

The frontend has no configured unit-test runner. Verification will therefore use the existing `npm run lint` and `npm run build` commands plus a browser smoke test:

- Open Live Map with an empty geocoder query and confirm no request is sent.
- Search a valid place and select a result.
- Render devices with valid and invalid/missing coordinates.
- Select a device and open the status card.
- Open Live Map forms and pages containing migrated MUI inputs.

The smoke test will distinguish application warnings from React DevTools advice and unavailable browser geolocation notices.
