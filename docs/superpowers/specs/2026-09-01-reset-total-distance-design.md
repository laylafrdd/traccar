# Design: Reset Total Distance for Maintenance

**Date:** 2026-09-01
**Status:** Approved (pending implementation)
**Approach:** A — Frontend-only, reuse existing backend endpoint

## Problem

Vehicles require periodic service every 20,000 km. Traccar's built-in Maintenance feature (`MaintenanceEventHandler`) triggers maintenance events based on `totalDistance` crossing a configured threshold. After a vehicle is serviced, the `totalDistance` accumulator must be reset to 0 so the next maintenance event triggers at the correct interval.

Currently, resetting requires manually editing the `totalDistance` field on the Accumulators page and typing `0` — error-prone and not obvious as a maintenance workflow.

## Solution

Add a "Reset Distance" button to the existing `AccumulatorsPage.jsx` that calls the existing `PUT /api/devices/{id}/accumulators` endpoint with `totalDistance: 0`.

### Why this approach

- The backend already fully supports this operation via `DeviceResource.updateAccumulators` (`DeviceResource.java:149-188`):
  - Creates a new latest position carrying the reset `totalDistance` value
  - Updates `Device.positionId` to point to the new position
  - Refreshes `CacheManager` so `DistanceHandler` continues accumulating from 0
  - Pushes update to live connections via `ConnectionManager`
  - Logs the action via `LogAction.resetAccumulators` (`ACTION_ACCUMULATORS`)
- `DistanceHandler.onPosition` (`DistanceHandler.java:52`) reads the previous total from the cached last position — since the cache is refreshed by the endpoint, the next incoming position accumulates from 0 automatically.
- `MaintenanceEventHandler` reads `Position.KEY_TOTAL_DISTANCE` from the latest position, so once reset, the next maintenance threshold (e.g. 20,000 km) triggers correctly.
- Zero backend changes = zero risk to position processing, trip detection, or maintenance event logic.

## Scope

### In scope
- Add "Reset Distance" button to `AccumulatorsPage.jsx`

### Out of scope
- Backend changes (no new endpoint, no new DTO, no schema changes)
- Audit log differentiation between "reset" and "manual correction" (logged as same `ACTION_ACCUMULATORS`)
- Rewriting historical positions (past positions keep their original `totalDistance`)
- Resetting engine hours (`hours` value is preserved)
- Bulk reset for multiple devices

## Design — Backend

**No changes.** The existing endpoint handles everything:

```
PUT /api/devices/{deviceId}/accumulators
Body: { "deviceId": <id>, "hours": <current hours>, "totalDistance": 0 }
```

Flow executed by `DeviceResource.updateAccumulators`:
1. Loads latest position for device (`Condition.LatestPositions(deviceId)`)
2. Overwrites `position.attributes.totalDistance` with 0
3. Preserves `hours` (passed through from request body)
4. Creates a new Position row via `storage.addObject`
5. Updates `Device.positionId` to the new position
6. Refreshes `CacheManager` (`cacheManager.updatePosition`)
7. Pushes to live connections (`connectionManager.updatePosition`)
8. Logs action (`actionLogger.resetAccumulators`)

## Design — Frontend

**File:** `traccar-web/src/settings/AccumulatorsPage.jsx`

### Changes

1. Add a `handleReset` function (mirrors `handleSave` pattern):
   ```jsx
   const handleReset = useCatch(async () => {
     if (!window.confirm(t('sharedResetDistanceConfirm'))) {
       return;
     }
     const resetItem = { ...item, totalDistance: 0 };
     await fetchOrThrow(`/api/devices/${deviceId}/accumulators`, {
       method: 'PUT',
       headers: { 'Content-Type': 'application/json' },
       body: JSON.stringify(resetItem),
     });
     navigate(-1);
   });
   ```

2. Add a "Reset Distance" button in the button group (alongside Cancel and Save):
   ```jsx
   <Button
     type="button"
     color="secondary"
     variant="outlined"
     onClick={handleReset}
   >
     {t('sharedResetDistance')}
   </Button>
   ```

### Design decisions

- **`totalDistance: 0` hardcoded** — the use case is specifically reset-to-zero for maintenance. A general "set to value" already exists via the Save button.
- **`hours` preserved** — reset is distance-only; engine hours are unrelated to the maintenance-by-distance use case.
- **`window.confirm` guard** — reset is destructive (sets accumulator to 0); user must confirm. Uses existing `sharedResetConfirm` translation key if available, otherwise a simple inline message.
- **Button styling** — `outlined` + `secondary` color to visually distinguish from `Save` (`contained` + `primary`) and prevent accidental clicks.
- **`navigate(-1)` after reset** — same pattern as `handleSave`; returns to previous page, user sees updated value.

### Translation keys

Neither `sharedReset` nor `sharedResetConfirm` exist in Traccar currently. Two new keys must be added to `traccar-web/src/resources/l10n/en.json` (and ideally other locale files):

- `sharedResetDistance` → `"Reset Distance"` (button label)
- `sharedResetDistanceConfirm` → `"Are you sure you want to reset the total distance to zero?"` (confirmation dialog)

Other locale files can be updated later; Traccar's `LocalizationProvider` falls back to `en.json` for missing keys, so adding to `en.json` is sufficient for functionality.

## Risks and mitigations

| Risk | Mitigation |
|------|------------|
| User clicks Reset accidentally | `window.confirm` guard before execution |
| Reset mid-trip corrupts `MotionProcessor` state | Acceptable — MotionProcessor handles totalDistance deltas; a reset just means the current trip's distance baseline shifts. Not worse than the existing manual accumulators edit. |
| Reset does not differentiate from manual correction in audit log | Accepted for now. Logged as `ACTION_ACCUMULATORS` — same as manual edit. Can be upgraded later without breaking changes. |
| Historical reports show inconsistent totals after reset | By design. Reports querying a time range spanning the reset will show the jump. This is expected behavior (odometer reset). |

## Files to modify

| File | Change |
|------|--------|
| `traccar-web/src/settings/AccumulatorsPage.jsx` | Add `handleReset` function + "Reset Distance" button |
| `traccar-web/src/resources/l10n/en.json` | Add `sharedResetDistance` and `sharedResetDistanceConfirm` translation keys |

## Verification

After implementation:
1. Navigate to a device's Accumulators page
2. Note current `totalDistance`
3. Click "Reset Distance" button
4. Confirm in dialog
5. Verify: navigates back, latest position shows `totalDistance: 0`
6. Send a test position → verify `totalDistance` accumulates from 0 (small delta)
7. Check Maintenance: if threshold is 20000 km, no event until totalDistance crosses 20000 again
8. Check Action log: `ACTION_ACCUMULATORS` entry exists for the reset
