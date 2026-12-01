# Live Map Console Warning Remediation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove application-originated Live Map console warnings while retaining existing Nominatim search and Traccar business behavior.

**Architecture:** Keep browser-side Nominatim lookup but prevent empty requests and surface failed requests through the existing Redux error flow. Put coordinate validation in a DOM-independent map-core module, re-export it from `mapUtil`, and apply it at each Live Map boundary before MapLibre receives coordinate values. Complete the MUI 9 slot migration across all remaining usages without changing form data or endpoints.

**Tech Stack:** React 19, React-Redux 9, Redux Toolkit 2, MUI 9, MapLibre GL 5, Vite 8, Node built-in test runner.

## Global Constraints

- Preserve browser-side Nominatim search for non-empty input; do not add a backend proxy or endpoint.
- Do not change backend APIs, persisted device/task data, permissions, reports, or accumulator logic.
- Treat `0` as a valid individual coordinate; only automatic camera fitting retains `(0, 0)` as the existing no-location sentinel.
- Do not add dependencies or a new frontend test framework; use `node --test` for pure utility coverage.
- Use MUI 9 `slotProps` rather than legacy `primaryTypographyProps`, `InputProps`, or `InputLabelProps`.
- Do not alter React DevTools advice or MapLibre's unavailable-browser-geolocation notice.

---

## File Structure

| File | Responsibility |
| --- | --- |
| `traccar-web/src/map/core/coordinates.js` | Pure geographic coordinate validation without map or DOM dependencies. |
| `traccar-web/src/map/core/coordinates.test.js` | Node tests for coordinate validation boundaries. |
| `traccar-web/src/map/core/mapUtil.js` | Re-export the validation helper for existing map consumers. |
| `traccar-web/src/map/control/MapGeocoder.jsx` | Avoid empty searches, validate Nominatim responses, and use stable list keys. |
| `traccar-web/src/map/MapPositions.js` | Stabilize position derivation and omit invalid marker coordinates. |
| `traccar-web/src/map/main/MapDefaultCamera.js` | Validate coordinate inputs before camera operations. |
| `traccar-web/src/map/main/MapSelectedDevice.js` | Guard selected-device camera movements. |
| `traccar-web/src/map/main/MapStatusCard.jsx` | Guard MapLibre popup placement. |
| `traccar-web/src/tasks/TaskDialog.jsx` | Stabilize device selector derivation, normalize unavailable values, and migrate list slots. |
| `traccar-web/src/tasks/TasksPage.jsx` | Stabilize task derivation and migrate TextField input slot. |
| `traccar-web/src/{main,settings,other,tasks}/**` | Migrate the remaining MUI 9 legacy props and correct invalid Typography container semantics. |

### Task 1: Add Pure Coordinate Validation

**Files:**
- Create: `traccar-web/src/map/core/coordinates.js`
- Create: `traccar-web/src/map/core/coordinates.test.js`
- Modify: `traccar-web/src/map/core/mapUtil.js:1-24`

**Interfaces:**
- Produces: `hasValidCoordinates(position)` where `position` has `latitude` and `longitude`; returns a boolean.
- Produces: `isUsableMapPosition(position)`; returns true only for valid coordinates other than `(0, 0)`.
- Consumed by: map marker, camera, and popup components in Tasks 2 and 3.

- [ ] **Step 1: Write failing coordinate-boundary tests**

Create `traccar-web/src/map/core/coordinates.test.js`:

```js
import assert from 'node:assert/strict';
import test from 'node:test';
import { hasValidCoordinates, isUsableMapPosition } from './coordinates.js';

test('accepts finite coordinates within geographic bounds, including zero', () => {
  assert.equal(hasValidCoordinates({ latitude: 0, longitude: 0 }), true);
  assert.equal(hasValidCoordinates({ latitude: -90, longitude: -180 }), true);
  assert.equal(hasValidCoordinates({ latitude: 90, longitude: 180 }), true);
});

test('rejects null, non-finite, and out-of-range coordinates', () => {
  assert.equal(hasValidCoordinates({ latitude: null, longitude: 106 }), false);
  assert.equal(hasValidCoordinates({ latitude: -6, longitude: undefined }), false);
  assert.equal(hasValidCoordinates({ latitude: Number.NaN, longitude: 106 }), false);
  assert.equal(hasValidCoordinates({ latitude: 91, longitude: 106 }), false);
  assert.equal(hasValidCoordinates({ latitude: -6, longitude: 181 }), false);
});

test('retains the automatic-camera sentinel only in usable map positions', () => {
  assert.equal(isUsableMapPosition({ latitude: 0, longitude: 0 }), false);
  assert.equal(isUsableMapPosition({ latitude: 0, longitude: 106 }), true);
});
```

- [ ] **Step 2: Run the test and verify it fails because the module does not exist**

Run: `node --test src/map/core/coordinates.test.js`

Expected: FAIL with `ERR_MODULE_NOT_FOUND` for `coordinates.js`.

- [ ] **Step 3: Implement the pure validation module and re-export it from mapUtil**

Create `traccar-web/src/map/core/coordinates.js`:

```js
export const hasValidCoordinates = ({ latitude, longitude } = {}) =>
  Number.isFinite(latitude) &&
  Number.isFinite(longitude) &&
  latitude >= -90 &&
  latitude <= 90 &&
  longitude >= -180 &&
  longitude <= 180;

export const isUsableMapPosition = (position) =>
  hasValidCoordinates(position) && (position.latitude !== 0 || position.longitude !== 0);
```

Add this re-export immediately after the imports in `traccar-web/src/map/core/mapUtil.js`:

```js
export { hasValidCoordinates, isUsableMapPosition } from './coordinates';
```

- [ ] **Step 4: Run the coordinate tests and lint**

Run: `node --test src/map/core/coordinates.test.js`

Expected: all three subtests PASS.

Run: `npm run lint -- src/map/core/coordinates.js src/map/core/coordinates.test.js src/map/core/mapUtil.js`

Expected: exit code 0.

- [ ] **Step 5: Commit the isolated validation utility**

```bash
git add traccar-web/src/map/core/coordinates.js traccar-web/src/map/core/coordinates.test.js traccar-web/src/map/core/mapUtil.js
git commit -m "fix: validate map coordinates"
```

### Task 2: Guard Live Map Data Boundaries

**Files:**
- Modify: `traccar-web/src/map/MapPositions.js:1-35,304-341`
- Modify: `traccar-web/src/map/main/MapDefaultCamera.js:1-76`
- Modify: `traccar-web/src/map/main/MapSelectedDevice.js:1-50`
- Modify: `traccar-web/src/map/main/MapStatusCard.jsx:1-96`

**Interfaces:**
- Consumes: `hasValidCoordinates(position)` and `isUsableMapPosition(position)` from `../core/mapUtil`.
- Produces: GeoJSON, camera moves, and popup placement that never contain invalid coordinate numbers.

- [ ] **Step 1: Write the expected integration checks before editing**

Add the following assertions to `traccar-web/src/map/core/coordinates.test.js` so the required consumer semantics are explicit:

```js
test('does not treat a single zero coordinate as missing', () => {
  assert.equal(hasValidCoordinates({ latitude: -6.2, longitude: 0 }), true);
  assert.equal(isUsableMapPosition({ latitude: -6.2, longitude: 0 }), true);
});
```

- [ ] **Step 2: Run the test and verify it passes before consumer changes**

Run: `node --test src/map/core/coordinates.test.js`

Expected: PASS. This documents the zero-coordinate behavior the MapLibre guards must preserve.

- [ ] **Step 3: Stabilize MapPositions and filter invalid marker data**

In `MapPositions.js`, import `useMemo` and `hasValidCoordinates`:

```js
import { useId, useCallback, useEffect, useMemo, useRef } from 'react';
import { findFonts, fromMapCoordinates, hasValidCoordinates, toMapCoordinates } from './core/mapUtil';
```

Replace the selector-created array with a stable selection plus derivation:

```js
const positionsByDevice = useSelector((state) => state.session.positions);
const storePositions = useMemo(() => Object.values(positionsByDevice || {}), [positionsByDevice]);
```

Replace the exact-null marker filter with:

```js
.filter(hasValidCoordinates)
```

This must remain after the device existence filter and before `toMapCoordinates`.

- [ ] **Step 4: Add camera and popup guards without coercing coordinates**

In `MapDefaultCamera.js`, import both helpers:

```js
import { hasValidCoordinates, isUsableMapPosition, toMapCoordinates } from '../core/mapUtil';
```

Apply `isUsableMapPosition(position)` for the selected-device camera condition. For preference coordinates, pass an object to `hasValidCoordinates`:

```js
if (hasValidCoordinates({ latitude: defaultLatitude, longitude: defaultLongitude })) {
```

Build fallback coordinates only from usable positions:

```js
const coordinates = (filteredPositions || Object.values(positions))
  .filter(isUsableMapPosition)
  .map((item) => toMapCoordinates(item.longitude, item.latitude));
```

In `MapSelectedDevice.js`, import `hasValidCoordinates` and require it in the camera condition:

```js
if (
  (currentId !== previousId || currentTime !== previousTime || (mapFollow && positionChanged)) &&
  hasValidCoordinates(position)
) {
```

In `MapStatusCard.jsx`, import `hasValidCoordinates` and replace every paired `latitude !== null` / `longitude !== null` condition with `hasValidCoordinates(selectedPosition)`. Retain the existing `selectedDeviceId`, `selectedPosition`, and `desktop` checks.

- [ ] **Step 5: Run targeted tests and lint**

Run: `node --test src/map/core/coordinates.test.js`

Expected: all four subtests PASS.

Run: `npm run lint -- src/map/MapPositions.js src/map/main/MapDefaultCamera.js src/map/main/MapSelectedDevice.js src/map/main/MapStatusCard.jsx`

Expected: exit code 0.

- [ ] **Step 6: Commit MapLibre boundary hardening**

```bash
git add traccar-web/src/map/MapPositions.js traccar-web/src/map/main/MapDefaultCamera.js traccar-web/src/map/main/MapSelectedDevice.js traccar-web/src/map/main/MapStatusCard.jsx traccar-web/src/map/core/coordinates.test.js
git commit -m "fix: guard map operations from invalid coordinates"
```

### Task 3: Make Geocoder Requests Safe and Keys Stable

**Files:**
- Modify: `traccar-web/src/map/control/MapGeocoder.jsx:44-145`

**Interfaces:**
- Consumes: the existing `errorsActions.push(message)` Redux action.
- Produces: no Nominatim request for blank input, controlled errors for failed non-empty requests, and deterministic result keys.


- [ ] **Step 1: Add a deterministic feature-key helper**

Add this named export above `MapGeocoder`:

```js
export const geocoderFeatureKey = (feature) =>
  feature.id ??
  feature.properties?.place_id ??
  `${feature.properties?.osm_type ?? 'unknown'}-${feature.properties?.osm_id ?? feature.geometry?.coordinates?.join(',')}`;
```

This stays in the JSX component because it is used only by its render list. Do not add a test file or a compiler dependency solely for this helper; the Vite build and browser smoke test verify it.

- [ ] **Step 2: Implement the blank-query guard and response validation**

At the start of the query effect, replace the existing empty-query block with:

```js
const trimmedQuery = query.trim();
if (!trimmedQuery) {
  setResults([]);
  setLoading(false);
  return undefined;
}
```

Use `trimmedQuery` when constructing the request URL. After `fetch`, reject non-success responses before calling `json`:

```js
if (!response.ok) {
  throw new Error(`${response.status} ${response.statusText}`);
}
const data = await response.json();
setResults(data.features || []);
```

Keep the existing `AbortError` branch. The existing `errorsActions.push(e.message)` branch must handle all other failures. Do not add `console.error`.

- [ ] **Step 3: Use the key helper in the result list**

Replace the result list key with:

```jsx
<ListItemButton key={geocoderFeatureKey(feature)} onClick={() => onSelect(feature)}>
```

- [ ] **Step 4: Lint the component and build the frontend**

Run: `npm run lint`

Expected: exit code 0.

Run: `npm run build`

Expected: Vite completes successfully. The build and browser smoke test are the project-supported verification for this JSX component.

- [ ] **Step 5: Commit the geocoder change**

```bash
git add traccar-web/src/map/control/MapGeocoder.jsx
git commit -m "fix: avoid empty geocoder requests"
```

### Task 4: Stabilize Task Redux Derivations and Select Values

**Files:**
- Modify: `traccar-web/src/tasks/TaskDialog.jsx:1-77,210-224,264-298`
- Modify: `traccar-web/src/tasks/TasksPage.jsx:1-60,328-347`

**Interfaces:**
- Consumes: stable Redux maps `state.devices.items` and `state.tasks.items`.
- Produces: memoized sorted devices, memoized task list, and a Select value that is always `''` or a rendered option value.

- [ ] **Step 1: Write a failing device-id normalization test**

Create `traccar-web/src/tasks/taskDeviceValue.test.js`:

```js
import assert from 'node:assert/strict';
import test from 'node:test';
import { taskDeviceValue } from './taskDeviceValue.js';

test('preserves a loaded device ID and clears an unavailable one', () => {
  const devices = [{ id: 0 }, { id: 6 }];
  assert.equal(taskDeviceValue(0, devices), 0);
  assert.equal(taskDeviceValue(6, devices), 6);
  assert.equal(taskDeviceValue(null, devices), '');
  assert.equal(taskDeviceValue(99, devices), '');
});
```

- [ ] **Step 2: Run the test and verify it fails**

Run: `node --test src/tasks/taskDeviceValue.test.js`

Expected: FAIL with `ERR_MODULE_NOT_FOUND` for `taskDeviceValue.js`.

- [ ] **Step 3: Implement the helper, memoize selectors, and migrate ListItemText slots**

Create `traccar-web/src/tasks/taskDeviceValue.js`:

```js
export const taskDeviceValue = (deviceId, devices) =>
  devices.some((device) => device.id === deviceId) ? deviceId : '';
```

In `TaskDialog.jsx`, import `useMemo` and the helper:

```js
import { useState, useEffect, useCallback, useMemo } from 'react';
import { taskDeviceValue } from './taskDeviceValue';
```

Replace the derived selector with:

```js
const devicesById = useSelector((state) => state.devices.items);
const devices = useMemo(
  () => Object.values(devicesById).sort((a, b) => a.name.localeCompare(b.name)),
  [devicesById],
);
const selectedDeviceValue = taskDeviceValue(item.deviceId, devices);
```

Replace the Select value and add an explicit empty option:

```jsx
<Select
  value={selectedDeviceValue}
  onChange={(e) => setItem({ ...item, deviceId: e.target.value })}
  label="Vehicle"
  disabled={!!taskId}
>
  <MenuItem value="">Select vehicle</MenuItem>
  {devices.map((device) => (
    <MenuItem key={device.id} value={device.id} sx={{ fontFamily: 'Poppins' }}>
      {device.name}
    </MenuItem>
  ))}
</Select>
```

Replace each `primaryTypographyProps` in this file with MUI 9 slots while retaining the existing secondary typography prop until it is separately confirmed deprecated:

```jsx
slotProps={{ primary: { sx: { fontSize: '0.8rem', fontWeight: 600 } } }}
```

and:

```jsx
slotProps={{ primary: { sx: { fontSize: '0.8rem', color: '#999' } } }}
```

In `TasksPage.jsx`, import `useMemo`, select the tasks map directly, and derive the existing array as:

```js
const taskItems = useSelector((state) => state.tasks.items);
const synchronizedItems = useMemo(() => Object.values(taskItems), [taskItems]);
```

Replace its TextField input prop with:

```jsx
slotProps={{
  input: {
    startAdornment: (
      <InputAdornment position="start">
        <SearchIcon sx={{ color: '#0F4F48' }} />
      </InputAdornment>
    ),
  },
}}
```

- [ ] **Step 4: Run unit tests and lint**

Run: `node --test src/tasks/taskDeviceValue.test.js`

Expected: PASS.

Run: `npm run lint -- src/tasks/TaskDialog.jsx src/tasks/TasksPage.jsx src/tasks/taskDeviceValue.js`

Expected: exit code 0.

- [ ] **Step 5: Commit task UI warning fixes**

```bash
git add traccar-web/src/tasks/TaskDialog.jsx traccar-web/src/tasks/TasksPage.jsx traccar-web/src/tasks/taskDeviceValue.js traccar-web/src/tasks/taskDeviceValue.test.js
git commit -m "fix: stabilize task selectors and device selection"
```

### Task 5: Complete MUI 9 Slot Migration and Fix Typography Containers

**Files:**
- Modify: `traccar-web/src/main/Header.jsx:125-161`
- Modify: `traccar-web/src/main/Sidebar.jsx:253-321`
- Modify: `traccar-web/src/main/AddDeviceModal.jsx:410-419`
- Modify: `traccar-web/src/other/ReplayPage.jsx:720-739`
- Modify: `traccar-web/src/settings/DevicesPage.jsx:275-309`
- Modify: `traccar-web/src/settings/GroupsPage.jsx:162-184`
- Modify: `traccar-web/src/settings/DriversPage.jsx:135-157`
- Modify: `traccar-web/src/settings/UsersPage.jsx:196-218`
- Modify: `traccar-web/src/settings/SharePage.jsx:175-323`
- Modify: `traccar-web/src/settings/components/AddAttributeDialog.jsx:102-112`
- Modify: `traccar-web/src/settings/components/UserDialog.jsx:502-516`
- Modify: `traccar-web/src/settings/components/{DeviceDialog,DriverDialog,GroupDialog,UserDialog,UserConnectionsDialog,GroupConnectionsDialog}.jsx` at headings where a `Typography` directly contains a `Box` accent.

**Interfaces:**
- Consumes: MUI 9 `slotProps` APIs.
- Produces: the same visual styles and field behavior without custom props reaching DOM nodes or a `<p>` containing a `<div>`.

- [ ] **Step 1: Capture the complete legacy-prop inventory before editing**

Run: `rg -n "primaryTypographyProps|InputProps|InputLabelProps" src`

Expected: exactly the 20 occurrences currently identified in `Header`, `Sidebar`, `AddDeviceModal`, `ReplayPage`, `TasksPage`, `TaskDialog`, `DevicesPage`, `GroupsPage`, `DriversPage`, `UsersPage`, `SharePage`, `AddAttributeDialog`, and `UserDialog`. Task 4 will already remove three of them.

- [ ] **Step 2: Replace all remaining legacy MUI props with equivalent slots**

For `ListItemText` in `Header.jsx` and `Sidebar.jsx`, replace each legacy prop with this shape, preserving its existing values:

```jsx
slotProps={{ primary: { sx: { fontSize: '0.9rem', fontWeight: 500 } } }}
```

For Sidebar values that currently omit `sx`, preserve the direct Typography props under `primary`:

```jsx
slotProps={{
  primary: {
    fontSize: '0.7rem',
    fontWeight: isSelected ? 600 : 400,
  },
}}
```

For every TextField search adornment in `DevicesPage.jsx`, `GroupsPage.jsx`, `DriversPage.jsx`, and `UsersPage.jsx`, replace:

```jsx
InputProps={{ startAdornment: <InputAdornment position="start">...</InputAdornment> }}
```

with:

```jsx
slotProps={{ input: { startAdornment: <InputAdornment position="start">...</InputAdornment> } }}
```

For `AddDeviceModal.jsx`, `ReplayPage.jsx`, and `UserDialog.jsx`, replace each `InputLabelProps={{ shrink: true }}` with:

```jsx
slotProps={{ inputLabel: { shrink: true } }}
```

In `SharePage.jsx`, combine each TextField's existing props into a single `slotProps` object. The date input becomes:

```jsx
slotProps={{
  inputLabel: { shrink: true },
  input: {
    startAdornment: (
      <InputAdornment position="start">
        <EventIcon fontSize="small" color="action" />
      </InputAdornment>
    ),
  },
}}
```

The generated-link field uses:

```jsx
slotProps={{
  input: {
    readOnly: true,
    startAdornment: (
      <InputAdornment position="start">
        <LinkIcon fontSize="small" sx={{ color: '#129661' }} />
      </InputAdornment>
    ),
    endAdornment: (
      <InputAdornment position="end">
        <Tooltip title={t('sharedCopy')}>
          <IconButton
            onClick={handleCopy}
            sx={{
              color: '#129661',
              '&:hover': { backgroundColor: 'rgba(18, 150, 97, 0.1)' },
            }}
          >
            <ContentCopyIcon fontSize="small" />
          </IconButton>
        </Tooltip>
      </InputAdornment>
    ),
  },
}}
```

In `AddAttributeDialog.jsx`, preserve Autocomplete-provided slots while adding local label styling:

```jsx
slotProps={{
  ...params.slotProps,
  inputLabel: {
    ...params.slotProps?.inputLabel,
    sx: { fontFamily: 'Poppins', fontSize: '0.9rem' },
  },
}}
```

- [ ] **Step 3: Correct all Typography elements that directly contain Box layout children**

For each identified heading, including `SharePage.jsx:176-191` and `SharePage.jsx:266-283`, add `component="div"` to the existing Typography:

```jsx
<Typography component="div" sx={{ display: 'flex', alignItems: 'center', gap: 1, ... }}>
  <Box sx={{ width: 4, height: 12, borderRadius: 1, backgroundColor: '#129661' }} />
  {heading}
</Typography>
```

Use the same `component="div"` correction in the settings dialog headings found by:

```bash
rg -l -U "<Typography[\\s\\S]{0,800}<Box sx=\\{\\{ width: 4, height: 12" src/settings/components
```

Do not change Typography components that contain only text, spans, links, or inline icons.

- [ ] **Step 4: Verify legacy props are gone and run lint**

Run: `rg -n "primaryTypographyProps|InputProps|InputLabelProps" src`

Expected: no output.

Run: `npm run lint`

Expected: exit code 0 with no warnings.

- [ ] **Step 5: Commit the MUI migration and DOM nesting corrections**

```bash
git add traccar-web/src/main/Header.jsx traccar-web/src/main/Sidebar.jsx traccar-web/src/main/AddDeviceModal.jsx traccar-web/src/other/ReplayPage.jsx traccar-web/src/settings/DevicesPage.jsx traccar-web/src/settings/GroupsPage.jsx traccar-web/src/settings/DriversPage.jsx traccar-web/src/settings/UsersPage.jsx traccar-web/src/settings/SharePage.jsx traccar-web/src/settings/components/AddAttributeDialog.jsx traccar-web/src/settings/components/UserDialog.jsx traccar-web/src/settings/components/DeviceDialog.jsx traccar-web/src/settings/components/DriverDialog.jsx traccar-web/src/settings/components/GroupDialog.jsx traccar-web/src/settings/components/UserConnectionsDialog.jsx traccar-web/src/settings/components/GroupConnectionsDialog.jsx
git commit -m "fix: migrate legacy MUI component props"
```

### Task 6: Full Verification and Browser Smoke Test

**Files:**
- Modify: none unless a verification failure identifies a concrete defect.

**Interfaces:**
- Verifies: all artifacts from Tasks 1 through 5 together.

- [ ] **Step 1: Run all pure utility tests**

Run: `node --test src/map/core/coordinates.test.js src/tasks/taskDeviceValue.test.js`

Expected: all tests PASS.

- [ ] **Step 2: Run the required static and production checks**

Run: `npm run lint`

Expected: exit code 0.

Run: `npm run build`

Expected: Vite production build completes successfully.

- [ ] **Step 3: Start the frontend and smoke-test the affected UI**

Run: `npm start`

Expected: Vite reports the LAN and local URLs. Open the configured application at the Live Map route and test:

1. Open the geocoder and leave its input blank for at least 300 ms. Network must show no Nominatim request with `q=`.
2. Search a non-empty valid place and select a result. The map must fit to it.
3. Temporarily inspect or select a device whose latest position has null/invalid coordinates. No MapLibre number/type warning may occur; the map must not move to an invalid location.
4. Select a device with valid latitude and longitude. Marker, camera, and status popup must behave as before.
5. Open the mobile header/sidebar and Add Device modal. Verify migrated MUI props no longer appear in the console and date labels/adornments retain styling.
6. Open a task containing an unavailable device ID. Its vehicle Select must render the empty option without MUI's out-of-range warning.

Ignore only React DevTools advice and MapLibre's browser-geolocation-unavailable notice. Investigate and fix every other warning before completing.

- [ ] **Step 4: Inspect the final diff and commit verification-ready work**

Run: `git status --short`

Run: `git diff --check`

Expected: no whitespace errors.

```bash
git add traccar-web
git commit -m "fix: remove live map console warnings"
```
