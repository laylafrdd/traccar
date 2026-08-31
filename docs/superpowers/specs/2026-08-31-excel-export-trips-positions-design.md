# Design Spec: Excel Export for Trips & Positions Reports

**Date:** 2026-08-31
**Status:** Approved (pending user spec review)
**Approach:** C (Hybrid — frontend-only, with DRY formatter extraction)

## 1. Goal & Scope

Add Excel (.xlsx) download functionality to two report menus in the Traccar web frontend (`traccar-web` submodule).

### In Scope
- **Trips report** — The export code already exists (`onExport` at `TripReportPage.jsx:128`, `formats={['xlsx']}` at line 253) but the export button does not appear in the UI. Task: **debug & fix** so the SplitButton dropdown with "Export (XLSX)" renders after data loads and the download works.
- **Positions report** — Currently exports only `csv/gpx/kml/kmz` via backend. Task: **add** client-side `xlsx` export using the existing `exportExcel.js` helper and data already in state (`items`).

### Out of Scope
- Chart report (excluded per user request — no export needed).
- Backend changes (no new endpoints, no jxls templates, no `PositionResource.java` modifications).
- Scheduled report xlsx for positions.
- PDF export.

## 2. Trips Report Fix

### Problem
`TripReportPage.jsx` already defines:
- `onExport` (line 128-163): builds a `Map<sheetName, rows[]>` from `items`, calls `exportExcel(t('reportTrips'), 'trips.xlsx', sheets, theme)`.
- `formats={['xlsx']}` passed to `ReportFilter` (line 253).

The `ReportFilter` component (line 86-101 of `ReportFilter.jsx`) only adds export options to the dropdown when `loaded` is true:
```js
const loaded = from && to && !loading;
const evaluateOptions = () => {
  const result = { json: t('reportShow') };
  if (onExport && loaded) {
    formats.forEach((format) => {
      result[format] = `${t('reportExport')} (${format.toUpperCase()})`;
    });
    result.print = t('reportPrint');
  }
  ...
};
```

If `options` has only 1 key (`json`), a plain `<Button>` renders (no dropdown). If `> 1` keys, `<SplitButton>` renders with a dropdown arrow.

The user reports the button "doesn't appear" — meaning `loaded` is likely never becoming `true`, so only the `json` option exists and the plain Show button renders instead of the SplitButton dropdown.

### Root Cause Hypotheses (to verify during implementation)
1. **`loaded` never becomes `true`** — After the v6.14.5 merge, the `useEffect` at `ReportFilter.jsx:103-107` calls `onShow` when `from && to` are set. If the callback identity or dependency chain is broken, `loading` may stay `true` or data may not load, keeping `loaded = false`.
2. **`onExport` not reaching ReportFilter** — unlikely (code shows it passed at line 249), but verify at runtime.
3. **Empty `items`** — if `onExport` runs but `sheets.size === 0`, `exportExcel` returns early silently. But this would mean the button appears but does nothing, not "button doesn't exist."

### Fix Strategy
- Systematic debugging: inspect `loaded`, `options`, `from`, `to`, `loading` values in `ReportFilter` during render after a Trips query.
- Verify the chain: `useEffect` → `onShow` → `setItems` → `setLoading(false)` → re-render → `loaded=true` → `options` has 3 keys → `SplitButton` renders.
- Fix whatever breaks the chain.

### Acceptance Criteria
- After selecting device(s) + period + clicking Show, the button becomes a SplitButton dropdown with options: "Show", "Export (XLSX)", "Print".
- Clicking "Export (XLSX)" downloads `trips.xlsx` with one sheet per device, columns matching the selected `columns`, formatted values.

## 3. Positions Report — Add XLSX Export

### Current State
`PositionsReportPage.jsx` exports via backend:
```js
const onExport = useCatch(async ({ deviceIds, from, to, format }) => {
  const query = new URLSearchParams({ from, to });
  if (geofenceId) query.append('geofenceId', geofenceId);
  deviceIds.forEach((deviceId) => query.append('deviceId', deviceId));
  window.location.assign(`/api/positions/${format}?${query.toString()}`);
});
```
Formats: `['csv', 'gpx', 'kml', 'kmz']` (line 160). No xlsx. No backend `/api/positions/xlsx` endpoint exists.

### Design — Branch `onExport` by Format
```js
const onExport = useCatch(async ({ deviceIds, from, to, format }) => {
  if (format === 'xlsx') {
    const sheets = new Map();
    items.forEach((item) => {
      const deviceName = devices[item.deviceId]?.name || String(item.deviceId);
      if (!sheets.has(deviceName)) sheets.set(deviceName, []);
      const row = {};
      columns.forEach((key) => {
        const header = positionAttributes[key]?.name || key;
        row[header] = formatPositionValue(item, key, options);
      });
      sheets.get(deviceName).push(row);
    });
    await exportExcel(t('reportPositions'), 'positions.xlsx', sheets, theme);
  } else {
    // Existing backend export for csv/gpx/kml/kmz
    const query = new URLSearchParams({ from, to });
    if (geofenceId) query.append('geofenceId', geofenceId);
    deviceIds.forEach((deviceId) => query.append('deviceId', deviceId));
    window.location.assign(`/api/positions/${format}?${query.toString()}`);
  }
});
```

### Add `'xlsx'` to Formats Array (line 160)
```js
formats={['xlsx', 'csv', 'gpx', 'kml', 'kmz']}
```
`xlsx` listed first so it's the default export option (before CSV).

### New Imports in PositionsReportPage
- `exportExcel` from `../common/util/exportExcel`
- `useTheme` from `@mui/material/styles`
- `useSelector` from `react-redux` (to get device names — currently not imported)
- `formatPositionValue` from `../common/util/formatPositionValue` (new file, Section 4)
- Formatter/preference hooks already present or to add: `useAttributePreference`, `usePreference`, `positionAttributes` (already available)

### Build the `options` Object
The `formatPositionValue(item, key, options)` call needs an `options` object containing all formatting preferences. Build it once inside the component body (outside `onExport`), so it's available via closure:

```js
const distanceUnit = useAttributePreference('distanceUnit');
const altitudeUnit = useAttributePreference('altitudeUnit');
const speedUnit = useAttributePreference('speedUnit');
const volumeUnit = useAttributePreference('volumeUnit');
const coordinateFormat = usePreference('coordinateFormat');

const options = {
  distanceUnit, altitudeUnit, speedUnit, volumeUnit,
  coordinateFormat, positionAttributes, t,
};
```

### Sheet Structure
- One sheet per device (same pattern as Trips).
- Each row = one position.
- Columns = the user-selected `columns` array.
- Header labels = `positionAttributes[key]?.name || key`.

### Edge Cases
- **Empty items:** `exportExcel.js` handles `sheets.size === 0` by returning early (line 11-13). Safe — no download, no error.
- **Table display limit:** The table renders `items.slice(0, 4000)` (line 211) but export uses **all** `items`, not the sliced subset.
- **Device name missing:** Fall back to `String(item.deviceId)` if device not in store.

### Acceptance Criteria
- Positions report shows dropdown with "Export (XLSX)" as the first export option (before CSV).
- Clicking it downloads `positions.xlsx` with one sheet per device.
- Columns match the user-selected columns; values are formatted (speed, distance, time, coordinates, address, etc.) consistently with the table.
- Existing csv/gpx/kml/kmz exports still work unchanged.

## 4. Extract `formatPositionValue` Pure Function

### Problem
`PositionValue.jsx` (line 30-151) renders values for the positions table. It returns **JSX** in some cases (`AddressValue`, `GeofencesValue`, `DriverValue`, `<Link>` for media/accumulators/network). For Excel export, we need **plain strings**, not React elements.

### Current `PositionValue.jsx` Structure
- Gets `key`, `value` from position (property vs attribute).
- Calls `formatValue()` — a pure function returning strings for most cases (time, coordinates, speed, distance, voltage, etc.).
- Then wraps result in JSX for `address`, `totalDistance`, `hours`, `network`, `geofenceIds`, `driverUniqueId`, `image/video/audio`.

### Design — New File: `formatPositionValue.js`

Location: `traccar-web/src/common/util/formatPositionValue.js`

```js
import {
  formatAlarm, formatAltitude, formatBoolean, formatCoordinate,
  formatCourse, formatDistance, formatNumber, formatNumericHours,
  formatPercentage, formatSpeed, formatTime, formatTemperature,
  formatVoltage, formatVolume, formatConsumption,
} from './formatter';
import { speedToKnots } from './converter';

// Returns a plain string (or null) for a position field.
// options: { distanceUnit, altitudeUnit, speedUnit, volumeUnit,
//            coordinateFormat, positionAttributes, t }
const formatPositionValue = (position, key, options) => {
  const value = position.hasOwnProperty(key)
    ? position[key]
    : position.attributes[key];

  if (value == null) return null;

  switch (key) {
    case 'fixTime':
    case 'deviceTime':
    case 'serverTime':
      return formatTime(value, 'seconds');
    case 'latitude':
      return formatCoordinate('latitude', value, options.coordinateFormat);
    case 'longitude':
      return formatCoordinate('longitude', value, options.coordinateFormat);
    case 'obdSpeed':
      return formatSpeed(speedToKnots(value, 'kmh'), options.speedUnit, options.t);
    case 'course':
      return formatCourse(value);
    case 'altitude':
      return formatAltitude(value, options.altitudeUnit, options.t);
    case 'fuelConsumption':
      return formatConsumption(value, options.t);
    case 'coolantTemp':
      return formatTemperature(value);
    case 'alarm':
      return formatAlarm(value, options.t);
    case 'address':
      // For Excel: return raw address string (no async reverse-geocode).
      return value || '';
    default:
      switch (options.positionAttributes[key]?.dataType) {
        case 'speed':   return formatSpeed(value, options.speedUnit, options.t);
        case 'distance': return formatDistance(value, options.distanceUnit, options.t);
        case 'voltage': return formatVoltage(value, options.t);
        case 'percentage': return formatPercentage(value);
        case 'volume':  return formatVolume(value, options.volumeUnit, options.t);
        case 'hours':   return formatNumericHours(value, options.t);
        default:
          if (typeof value === 'number') return formatNumber(value);
          if (typeof value === 'boolean') return formatBoolean(value, options.t);
          return value;
      }
  }
};

export default formatPositionValue;
```

### Refactor `PositionValue.jsx`
- Import `formatPositionValue`.
- Replace the inner `formatValue` function with a call to the extracted one.
- Keep the JSX-wrapping logic (for `address`, `totalDistance`, `network`, `geofenceIds`, `driverUniqueId`, `media`) since those are display-only concerns.
- The component calls `formatPositionValue` for the plain value, then wraps as needed.
- **No behavior change** — the refactor is extract-only.

### Key Decisions
1. **Address in Excel:** Use raw `position.address` string. No async reverse-geocode (that's a UI-only feature via `AddressValue`). If address is empty, cell stays empty.
2. **Geofence/Driver/Media in Excel:** Return the raw value (geofence IDs array → joined string; driverUniqueId → string; media path → string). These are edge cases; raw is acceptable for export.
3. **No behavior change** in `PositionValue.jsx` — the refactor is extract-only.

### Acceptance Criteria
- `formatPositionValue` is a pure function returning `string | null`.
- `PositionValue.jsx` renders identically after refactor (same JSX output for all cases).
- Excel export uses `formatPositionValue` for every column value.

## 5. File Inventory

| File | Change | Type |
|------|--------|------|
| `traccar-web/src/common/util/formatPositionValue.js` | New — extracted pure formatter | New file |
| `traccar-web/src/common/components/PositionValue.jsx` | Refactor — use `formatPositionValue` (extract-only, no behavior change) | Edit |
| `traccar-web/src/reports/PositionsReportPage.jsx` | Add xlsx export branch + new imports + `'xlsx'` to formats | Edit |
| `traccar-web/src/reports/TripReportPage.jsx` | Debug & fix (TBD — depends on root cause found) | Edit |

## 6. Data Flow

### Positions xlsx
```
User selects device + period → clicks Show
  → onShow fetches /api/positions → setItems(data)
  → loaded = true → ReportFilter shows SplitButton with xlsx option
User clicks "Export (XLSX)"
  → onExport({deviceIds, from, to, format: 'xlsx'})
  → branch: format === 'xlsx'
  → iterate items, group by deviceId → sheets Map<deviceName, row[]>
  → each row: columns.map(key → formatPositionValue(item, key, options))
  → exportExcel(title, 'positions.xlsx', sheets, theme)
  → exceljs builds workbook → file-saver triggers download
```

### Trips xlsx (after fix)
```
Same flow; onExport already builds sheets from items + devices
→ exportExcel(t('reportTrips'), 'trips.xlsx', sheets, theme)
```

## 7. Testing Strategy

No formal test framework in `traccar-web/package.json` (no jest/vitest test scripts). Verification is manual.

### Manual Test Cases

1. **Positions xlsx:**
   - Select a device, pick a period with data, click Show.
   - Verify SplitButton dropdown shows: Show / Export (XLSX) / Export (CSV) / Export (GPX) / Export (KML) / Export (KMZ) / Print.
   - Click "Export (XLSX)" → verify `positions.xlsx` downloads.
   - Open in Excel: one sheet per device, headers match selected columns, values formatted (speed=kmh, distance=km, time readable, coordinates in chosen format).
   - Verify existing CSV/GPX/KML/KMZ still download correctly.
   - Edge: empty result → no download, no error.

2. **Trips xlsx (after fix):**
   - Same flow → verify dropdown appears with XLSX option.
   - Click → `trips.xlsx` downloads with correct content.

3. **PositionValue refactor regression:**
   - Open Positions report → verify all column values render identically (address with reverse-geocode, speed, distance, coordinates, booleans, etc.).
   - Open any other page using `PositionValue` (e.g., main map popup, replay) → verify unchanged.

### Lint/Typecheck
Run `npm run lint` in `traccar-web/` to catch syntax/eslint errors.

## 8. Risk Assessment

- **Low risk:** Positions xlsx addition is additive (new format branch), existing formats untouched.
- **Low risk:** `formatPositionValue` extraction is behavior-preserving refactor.
- **Medium risk:** Trips fix depends on root cause — could be a state management issue from the v6.14.5 merge, or a subtle `useCatchCallback` deps issue. Investigation will reveal.
- **No backend risk:** All changes are frontend-only.

## 9. Implementation Order

1. Extract `formatPositionValue.js` + refactor `PositionValue.jsx` (no behavior change — safe foundation).
2. Add xlsx export to `PositionsReportPage.jsx` (additive — test immediately).
3. Debug & fix Trips export button (investigative — depends on root cause).
4. Lint + manual verification of all three.
