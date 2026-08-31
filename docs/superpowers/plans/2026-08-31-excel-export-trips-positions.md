# Excel Export for Trips & Positions Reports — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Excel (.xlsx) download to Trips and Positions report menus in the `traccar-web` React frontend.

**Architecture:** Frontend-only changes. (1) Extract a pure `formatPositionValue` function from `PositionValue.jsx` so Excel export can format position fields without React. (2) Add `xlsx` format to Positions report using the existing `exportExcel.js` helper + exceljs. (3) Debug & fix the Trips report export button that doesn't render despite code existing.

**Tech Stack:** React 19, MUI 9, exceljs 4.4.0, file-saver 2.0.5, Vite 8, SWC, ESLint 10. No test framework (manual verification).

## Global Constraints

- All changes are frontend-only in the `traccar-web/` submodule (path: `D:\Kerjaan\Project\pst-traccar-fork\traccar\traccar-web\`).
- No backend changes (no new endpoints, no jxls templates, no `PositionResource.java` modifications).
- No new npm dependencies — `exceljs` and `file-saver` are already in `package.json`.
- Follow existing code style: `.jsx` extension, no TypeScript types in source, 2-space indent, semicolons, single quotes, `export default`.
- Lint must pass: `npm run lint` (eslint with `--max-warnings 0`).
- No test framework exists — verification is manual (browser testing + lint).
- Chart report is excluded — do not add export to `ChartReportPage.jsx`.
- Source files use `.jsx` extension (Vite config treats `.js` as JSX via esbuild loader, but convention is `.jsx`).

## File Structure

| File | Responsibility | Change |
|------|---------------|--------|
| `src/common/util/formatPositionValue.js` | Pure function: format a position field value to a plain string for Excel export | **Create** |
| `src/common/components/PositionValue.jsx` | React component rendering position field values (display) | **Refactor** (extract-only, no behavior change) |
| `src/reports/PositionsReportPage.jsx` | Positions report page — add xlsx export | **Edit** |
| `src/reports/TripReportPage.jsx` | Trips report page — fix export button not rendering | **Edit** |

---

### Task 1: Create `formatPositionValue` Pure Function

**Files:**
- Create: `traccar-web/src/common/util/formatPositionValue.js`

**Interfaces:**
- Consumes: `formatTime`, `formatCoordinate`, `formatSpeed`, `formatCourse`, `formatAltitude`, `formatConsumption`, `formatTemperature`, `formatAlarm`, `formatDistance`, `formatVoltage`, `formatPercentage`, `formatVolume`, `formatNumericHours`, `formatNumber`, `formatBoolean` from `./formatter`; `speedToKnots` from `./converter`.
- Produces: `formatPositionValue(position, key, options)` → `string | null`. `options` shape: `{ distanceUnit, altitudeUnit, speedUnit, volumeUnit, coordinateFormat, positionAttributes, t }`.

This function is extracted from the inner `formatValue` function in `PositionValue.jsx:47-93`. It returns plain strings (never JSX). For `address`, returns raw string (no async reverse-geocode). For keys needing JSX wrappers in the component (`totalDistance`, `hours`, `network`, `geofenceIds`, `driverUniqueId`, `image`, `video`, `audio`), the pure function still returns the formatted string value — the JSX wrapping stays in the component.

- [ ] **Step 1: Create the file with the pure function**

Create `traccar-web/src/common/util/formatPositionValue.js`:

```js
import {
  formatAlarm,
  formatAltitude,
  formatBoolean,
  formatCoordinate,
  formatCourse,
  formatDistance,
  formatNumber,
  formatNumericHours,
  formatPercentage,
  formatSpeed,
  formatTime,
  formatTemperature,
  formatVoltage,
  formatVolume,
  formatConsumption,
} from './formatter';
import { speedToKnots } from './converter';

const formatPositionValue = (position, key, options) => {
  const { t, positionAttributes, distanceUnit, altitudeUnit, speedUnit, volumeUnit, coordinateFormat } = options;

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
      return formatCoordinate('latitude', value, coordinateFormat);
    case 'longitude':
      return formatCoordinate('longitude', value, coordinateFormat);
    case 'obdSpeed':
      return formatSpeed(speedToKnots(value, 'kmh'), speedUnit, t);
    case 'course':
      return formatCourse(value);
    case 'altitude':
      return formatAltitude(value, altitudeUnit, t);
    case 'fuelConsumption':
      return formatConsumption(value, t);
    case 'coolantTemp':
      return formatTemperature(value);
    case 'alarm':
      return formatAlarm(value, t);
    case 'address':
      return value || '';
    default:
      switch (positionAttributes[key]?.dataType) {
        case 'speed':
          return formatSpeed(value, speedUnit, t);
        case 'distance':
          return formatDistance(value, distanceUnit, t);
        case 'voltage':
          return formatVoltage(value, t);
        case 'percentage':
          return formatPercentage(value);
        case 'volume':
          return formatVolume(value, volumeUnit, t);
        case 'hours':
          return formatNumericHours(value, t);
        default:
          if (typeof value === 'number') return formatNumber(value);
          if (typeof value === 'boolean') return formatBoolean(value, t);
          return value;
      }
  }
};

export default formatPositionValue;
```

- [ ] **Step 2: Run lint to verify the new file is clean**

Run (in `traccar-web/`):
```bash
npm run lint
```
Expected: PASS (0 warnings). If there are errors in the new file, fix them (likely import order or unused var).

- [ ] **Step 3: Commit**

```bash
cd traccar-web
git add src/common/util/formatPositionValue.js
git commit -m "feat: add formatPositionValue pure function for Excel export"
```

---

### Task 2: Refactor `PositionValue.jsx` to Use `formatPositionValue`

**Files:**
- Modify: `traccar-web/src/common/components/PositionValue.jsx`

**Interfaces:**
- Consumes: `formatPositionValue` from `../util/formatPositionValue` (Task 1).
- Produces: `PositionValue` component unchanged behavior — renders the same JSX for all cases.

This is an extract-only refactor. The inner `formatValue` function (lines 47-93) is replaced by a call to `formatPositionValue`. The JSX-wrapping switch (lines 95-151) stays as-is, still using the formatted value. **No behavior change.**

- [ ] **Step 1: Add the import**

In `traccar-web/src/common/components/PositionValue.jsx`, add the import after the existing formatter imports (after line 20):

```js
import formatPositionValue from '../util/formatPositionValue';
```

- [ ] **Step 2: Replace the inner `formatValue` function**

The current `formatValue` function (lines 47-93) is:

```js
  const formatValue = () => {
    switch (key) {
      case 'fixTime':
      case 'deviceTime':
      case 'serverTime':
        return formatTime(value, 'seconds');
      case 'latitude':
        return formatCoordinate('latitude', value, coordinateFormat);
      case 'longitude':
        return formatCoordinate('longitude', value, coordinateFormat);
      case 'obdSpeed':
        return formatSpeed(speedToKnots(value, 'kmh'), speedUnit, t);
      case 'course':
        return formatCourse(value);
      case 'altitude':
        return formatAltitude(value, altitudeUnit, t);
      case 'fuelConsumption':
        return formatConsumption(value, t);
      case 'coolantTemp':
        return formatTemperature(value);
      case 'alarm':
        return formatAlarm(value, t);
      default:
        switch (positionAttributes[key]?.dataType) {
          case 'speed':
            return formatSpeed(value, speedUnit, t);
          case 'distance':
            return formatDistance(value, distanceUnit, t);
          case 'voltage':
            return formatVoltage(value, t);
          case 'percentage':
            return formatPercentage(value);
          case 'volume':
            return formatVolume(value, volumeUnit, t);
          case 'hours':
            return formatNumericHours(value, t);
          default:
            if (typeof value === 'number') {
              return formatNumber(value);
            }
            if (typeof value === 'boolean') {
              return formatBoolean(value, t);
            }
            return value || '';
        }
    }
  };
```

Replace it with:

```js
  const formatValue = () => formatPositionValue(position, key, {
    t,
    positionAttributes,
    distanceUnit,
    altitudeUnit,
    speedUnit,
    volumeUnit,
    coordinateFormat,
  });
```

Note: `address` case is no longer in the inner `formatValue` — it was never there (address is handled in the JSX-wrapping switch at line 95-104 via `AddressValue`). The pure function handles `address` by returning raw string, but the component still uses `AddressValue` JSX for the `address` key. This is correct — the component's outer switch (line 110-150) checks `if (key === 'address')` **before** calling `formatValue`, so the pure function's `address` branch is only used by Excel export, not the component. No behavior change.

- [ ] **Step 3: Remove now-unused imports if any**

After the refactor, some formatter imports in `PositionValue.jsx` may become unused (since `formatValue` no longer calls them directly). Check the full file for which imports are still used by the JSX-wrapping switch (lines 95-151) — that switch does NOT call formatters, it returns JSX. So ALL formatter imports become unused except via `formatPositionValue` (which is in a different file).

Actually, looking again at the JSX-wrapping switch (lines 95-151): it calls `formatValue(value)` for the `default` case (line 149), and for `totalDistance`/`hours` (line 125). For `image`/`video`/`audio`, `network`, `geofenceIds`, `driverUniqueId` — it returns JSX directly without formatters.

So the formatter imports ARE still used — but only through `formatValue` which now delegates to `formatPositionValue`. The imports in `PositionValue.jsx` can be removed since they're no longer referenced directly in this file. Verify with lint.

Remove these imports from `PositionValue.jsx` (lines 4-20) if lint flags them as unused:

```js
import {
  formatAlarm,
  formatAltitude,
  formatBoolean,
  formatCoordinate,
  formatCourse,
  formatDistance,
  formatNumber,
  formatNumericHours,
  formatPercentage,
  formatSpeed,
  formatTime,
  formatTemperature,
  formatVoltage,
  formatVolume,
  formatConsumption,
} from '../util/formatter';
import { speedToKnots } from '../util/converter';
```

Replace with just:

```js
import formatPositionValue from '../util/formatPositionValue';
```

But KEEP the `useAttributePreference`, `usePreference`, `usePositionAttributes`, `AddressValue`, `GeofencesValue`, `DriverValue`, `useTranslation`, `useDeviceReadonly`, `useSelector`, `Link`, `RouterLink` imports — those are still used.

- [ ] **Step 4: Run lint**

Run (in `traccar-web/`):
```bash
npm run lint
```
Expected: PASS (0 warnings). Fix any unused-import errors.

- [ ] **Step 5: Manual regression test**

Start the dev server:
```bash
cd traccar-web
npm start
```

1. Open browser to `http://localhost:3000`.
2. Go to Positions report (`/reports/route`).
3. Select a device, pick a period, click Show.
4. Verify all columns render identically: fixTime, latitude, longitude, speed, address (with reverse-geocode if empty).
5. Go to Position detail page (`/position/<id>`) if accessible — verify values render.
6. Open the main map → click a device → verify position popup values render.

- [ ] **Step 6: Commit**

```bash
cd traccar-web
git add src/common/components/PositionValue.jsx
git commit -m "refactor: extract formatValue to formatPositionValue (no behavior change)"
```

---

### Task 3: Add XLSX Export to Positions Report

**Files:**
- Modify: `traccar-web/src/reports/PositionsReportPage.jsx`

**Interfaces:**
- Consumes: `formatPositionValue` from `../common/util/formatPositionValue` (Task 1), `exportExcel` from `../common/util/exportExcel`, `useTheme` from `@mui/material/styles`, `useSelector` from `react-redux`, `deviceEquality` from `../common/util/deviceEquality`.
- Produces: Positions report page with `xlsx` in formats array and branching `onExport`.

- [ ] **Step 1: Add new imports**

In `traccar-web/src/reports/PositionsReportPage.jsx`, add these imports near the top (after existing imports, before `const PositionsReportPage`):

```js
import { useSelector } from 'react-redux';
import { useTheme } from '@mui/material/styles';
import { useAttributePreference, usePreference } from '../common/util/preferences';
import exportExcel from '../common/util/exportExcel';
import formatPositionValue from '../common/util/formatPositionValue';
import { deviceEquality } from '../common/util/deviceEquality';
```

Check that none of these are already imported (some like `useSelector` may not be in this file yet — verify before adding). If already imported, skip the duplicate.

- [ ] **Step 2: Add device store + theme + preferences inside the component**

Inside the `PositionsReportPage` component body (after `const t = useTranslation();` around line 41), add:

```js
  const theme = useTheme();
  const devices = useSelector((state) => state.devices.items, deviceEquality(['id', 'name']));

  const distanceUnit = useAttributePreference('distanceUnit');
  const altitudeUnit = useAttributePreference('altitudeUnit');
  const speedUnit = useAttributePreference('speedUnit');
  const volumeUnit = useAttributePreference('volumeUnit');
  const coordinateFormat = usePreference('coordinateFormat');
```

- [ ] **Step 3: Build the `options` object**

After the preference hooks above, add:

```js
  const formatOptions = {
    t,
    positionAttributes,
    distanceUnit,
    altitudeUnit,
    speedUnit,
    volumeUnit,
    coordinateFormat,
  };
```

- [ ] **Step 4: Replace `onExport` with branching version**

Find the current `onExport` (line 112-119):

```js
  const onExport = useCatch(async ({ deviceIds, from, to, format }) => {
    const query = new URLSearchParams({ from, to });
    if (geofenceId) {
      query.append('geofenceId', geofenceId);
    }
    deviceIds.forEach((deviceId) => query.append('deviceId', deviceId));
    window.location.assign(`/api/positions/${format}?${query.toString()}`);
  });
```

Replace with:

```js
  const onExport = useCatch(async ({ deviceIds, from, to, format }) => {
    if (format === 'xlsx') {
      const sheets = new Map();
      items.forEach((item) => {
        const deviceName = devices[item.deviceId]?.name || String(item.deviceId);
        if (!sheets.has(deviceName)) {
          sheets.set(deviceName, []);
        }
        const row = {};
        columns.forEach((key) => {
          const header = positionAttributes[key]?.name || key;
          row[header] = formatPositionValue(item, key, formatOptions);
        });
        sheets.get(deviceName).push(row);
      });
      await exportExcel(t('reportPositions'), 'positions.xlsx', sheets, theme);
    } else {
      const query = new URLSearchParams({ from, to });
      if (geofenceId) {
        query.append('geofenceId', geofenceId);
      }
      deviceIds.forEach((deviceId) => query.append('deviceId', deviceId));
      window.location.assign(`/api/positions/${format}?${query.toString()}`);
    }
  });
```

- [ ] **Step 5: Add `'xlsx'` to the formats array**

Find the `ReportFilter` usage (around line 154-161):

```jsx
            <ReportFilter
              onShow={onShow}
              onExport={onExport}
              onSchedule={onSchedule}
              deviceType="single"
              loading={loading}
              formats={['csv', 'gpx', 'kml', 'kmz']}
            >
```

Change the `formats` line to:

```jsx
              formats={['xlsx', 'csv', 'gpx', 'kml', 'kmz']}
```

`xlsx` first so it's the default export option shown in the dropdown.

- [ ] **Step 6: Run lint**

Run (in `traccar-web/`):
```bash
npm run lint
```
Expected: PASS (0 warnings).

- [ ] **Step 7: Manual test**

Start dev server (`npm start` in `traccar-web/`).

1. Go to Positions report (`/reports/route`).
2. Select a device, pick a period with data, click Show.
3. Verify the button becomes a SplitButton dropdown (with arrow).
4. Click the dropdown arrow — verify options: "Show", "Export (XLSX)", "Export (CSV)", "Export (GPX)", "Export (KML)", "Export (KMZ)", "Print".
5. Select "Export (XLSX)" → click the button.
6. Verify `positions.xlsx` downloads.
7. Open in Excel: one sheet per device, headers match selected columns, values formatted (speed=kmh, distance=km, time readable, coordinates).
8. Verify "Export (CSV)" still downloads CSV via backend (unchanged).

- [ ] **Step 8: Commit**

```bash
cd traccar-web
git add src/reports/PositionsReportPage.jsx
git commit -m "feat: add xlsx export to Positions report"
```

---

### Task 4: Debug & Fix Trips Report Export Button

**Files:**
- Modify: `traccar-web/src/reports/TripReportPage.jsx` (and possibly `traccar-web/src/reports/components/ReportFilter.jsx`)

**Interfaces:**
- Consumes: existing `onExport`, `ReportFilter`, `SplitButton`.
- Produces: SplitButton dropdown with "Export (XLSX)" option rendering after data loads.

**Context:** The code for Trips xlsx export already exists and is correct (`onExport` at line 128-163, `formats={['xlsx']}` at line 253). The issue is the button doesn't appear in the UI. The `ReportFilter` only shows the SplitButton (with dropdown) when `options` has more than 1 key, which requires `loaded = from && to && !loading` to be `true`.

- [ ] **Step 1: Investigate the root cause**

Start dev server:
```bash
cd traccar-web
npm start
```

1. Open browser to `http://localhost:3000`, open DevTools (F12).
2. Go to Trips report (`/reports/trips`).
3. In the Console, before doing anything, check for any React errors.
4. Select a device, pick a period, click Show.
5. Wait for data to load (table should populate).
6. Observe the button: does it become a SplitButton (with dropdown arrow) or stay a plain button?

**If the button stays plain (no dropdown arrow):**
- The `loaded` variable is `false`. Check why:
  - Is `from` set in URL params? (Check URL — should have `?from=...&to=...`)
  - Is `to` set?
  - Is `loading` stuck at `true`?
- Add a temporary `console.log` in `ReportFilter.jsx` inside the render, before `evaluateOptions`:
  ```js
  console.log('ReportFilter state:', { from, to, loading, loaded, onExport: !!onExport, formats });
  ```
  Repeat the test. Check the console output after data loads.

**If `loaded` is true but button is still plain:**
- Check `evaluateOptions()` output — is `onExport` truthy? Is `formats` populated?
- The `options` object should have 3 keys: `json`, `xlsx`, `print`.

**If `loaded` is false because `loading` is stuck:**
- Check `onShow` in `TripReportPage.jsx` (line 113-126). It sets `setLoading(true)` then `setLoading(false)` in `finally`. If the fetch throws, `useCatchCallback` catches it and dispatches the error, but `setLoading(false)` still runs in `finally`.
- Verify the API call `/api/reports/trips?...` returns 200 (check Network tab).

**If `from`/`to` are not in URL params:**
- Check `showReport()` in `ReportFilter.jsx` (line 109-147). It sets `from` and `to` via `setSearchParams`. Verify this runs when "Show" is clicked.

- [ ] **Step 2: Apply the fix based on root cause**

The fix depends on what Step 1 reveals. Common scenarios:

**Scenario A: `useCatchCallback` deps issue**
If `onShow` is recreated every render but `useEffect` deps include `onShow` causing infinite re-renders or stale closures:
- Check `TripReportPage.jsx` line 113: `useCatchCallback(async (...) => {...}, [])` — deps are `[]`.
- Check `ReportFilter.jsx` line 107: `useEffect(..., [deviceIds, groupIds, from, to, onShow])`.
- If `onShow` identity changes but the effect doesn't re-fire correctly, the data may not load.
- Fix: ensure `onShow` has stable identity (deps `[]` is correct if it doesn't capture changing state).

**Scenario B: `loaded` logic edge case**
If `from`/`to` are ISO strings (truthy) and `loading` is `false`, but `loaded` is still false:
- Check for a typo or override of `loaded` in a fork-specific change.
- Verify `const loaded = from && to && !loading;` (line 84) is present and not modified.

**Scenario C: `evaluateOptions` not called or `onExport` falsy**
- Verify `onExport` prop is passed: `TripReportPage.jsx` line 249: `onExport={onExport}`.
- Verify `formats` prop: line 253: `formats={['xlsx']}`.

Document the root cause found, then apply the minimal fix.

- [ ] **Step 3: Remove temporary debugging code**

Remove any `console.log` statements added in Step 1.

- [ ] **Step 4: Run lint**

Run (in `traccar-web/`):
```bash
npm run lint
```
Expected: PASS (0 warnings).

- [ ] **Step 5: Manual test**

1. Go to Trips report (`/reports/trips`).
2. Select a device, pick a period, click Show.
3. Verify the button becomes a SplitButton dropdown with arrow.
4. Click dropdown — verify options: "Show", "Export (XLSX)", "Print".
5. Select "Export (XLSX)" → click the button.
6. Verify `trips.xlsx` downloads.
7. Open in Excel: one sheet per device, columns match selected columns, values formatted.

- [ ] **Step 6: Commit**

```bash
cd traccar-web
git add src/reports/TripReportPage.jsx src/reports/components/ReportFilter.jsx
git commit -m "fix: Trips report export button not rendering"
```

---

### Task 5: Final Verification & Cleanup

**Files:**
- All files from Tasks 1-4.

- [ ] **Step 1: Full lint pass**

Run (in `traccar-web/`):
```bash
npm run lint
```
Expected: PASS (0 warnings). Fix any remaining issues.

- [ ] **Step 2: Full manual regression test**

Start dev server (`npm start` in `traccar-web/`).

**Trips report:**
1. Select device(s) + period → Show → verify SplitButton with XLSX option.
2. Export XLSX → verify `trips.xlsx` downloads with correct content.

**Positions report:**
1. Select device + period → Show → verify SplitButton with XLSX + CSV + GPX + KML + KMZ options.
2. Export XLSX → verify `positions.xlsx` downloads.
3. Export CSV → verify `positions.csv` downloads (backend, unchanged).
4. Export GPX → verify download (backend, unchanged).

**PositionValue regression:**
1. Positions report table → verify all values render identically (address, speed, distance, coordinates, booleans).
2. Position detail page → verify values render.
3. Main map → click device → verify popup values.

- [ ] **Step 3: Commit any final fixes (if needed)**

If lint or manual tests required fixes:
```bash
cd traccar-web
git add -A
git commit -m "fix: final cleanup for Excel export feature"
```

- [ ] **Step 4: Update the parent repo submodule pointer**

From the root `traccar/` repo:
```bash
cd D:\Kerjaan\Project\pst-traccar-fork\traccar
git add traccar-web
git commit -m "feat: Excel export for Trips & Positions reports (submodule update)"
```

Only do this if the user asks for a commit.

---

## Self-Review Notes

**Spec coverage:**
- Section 2 (Trips fix) → Task 4.
- Section 3 (Positions xlsx) → Task 3.
- Section 4 (formatPositionValue extraction) → Tasks 1 & 2.
- Section 5 (File inventory) → matches the 4 files in Tasks 1-4.
- Section 7 (Testing) → manual test steps embedded in each task + Task 5.
- Section 9 (Implementation order: extract → positions → trips → lint) → Tasks 1-5 in order.

**Placeholder scan:** Task 4 Step 2 is intentionally investigative (the fix depends on root cause found in Step 1). This is not a placeholder — it documents the specific scenarios to check and how to fix each. The engineer runs Step 1 first, identifies which scenario applies, then applies the corresponding fix from Step 2.

**Type consistency:** `formatPositionValue(position, key, options)` signature is consistent across Task 1 (definition), Task 2 (refactor), and Task 3 (Positions export). `options` shape is consistent.
