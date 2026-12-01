# Reset Total Distance for Maintenance — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a "Reset Distance" button to the Accumulators page that resets a vehicle's `totalDistance` to 0 for maintenance tracking purposes.

**Architecture:** Frontend-only change. A new button in `AccumulatorsPage.jsx` calls the existing `PUT /api/devices/{id}/accumulators` endpoint with `totalDistance: 0`. No backend changes. Two new translation keys added to `en.json`.

**Tech Stack:** React, Material-UI (MUI), Vite, ESLint. No frontend test framework exists (only `lint`).

## Global Constraints

- No backend changes — the `PUT /devices/{id}/accumulators` endpoint already handles reset.
- Follow existing patterns in `AccumulatorsPage.jsx` (use `useCatch`, `fetchOrThrow`, `navigate(-1)`).
- `totalDistance` is in meters (server-side). The reset sends `0`.
- `hours` must be preserved during reset (not zeroed).
- Traccar's `LocalizationProvider` falls back to `en.json` for missing keys, so only `en.json` needs updating for functionality.
- ESLint must pass with zero warnings: `npm run lint` (run from `traccar-web/`).

---

### Task 1: Add translation keys to en.json

**Files:**
- Modify: `traccar-web/src/resources/l10n/en.json` (insert after line 14, the `sharedRemoveConfirm` entry)

**Interfaces:**
- Produces: `sharedResetDistance` (button label) and `sharedResetDistanceConfirm` (confirmation dialog text) translation keys, consumed by Task 2.

- [ ] **Step 1: Read the target area of en.json**

Read `traccar-web/src/resources/l10n/en.json` lines 1-20 to confirm the insertion point (after `sharedRemoveConfirm` on line 14).

Expected: see `"sharedRemoveConfirm": "Remove item?",` followed by `"sharedNoData": "No data",`.

- [ ] **Step 2: Add the two new translation keys**

Insert these two lines after line 14 (`"sharedRemoveConfirm": "Remove item?",`), before `"sharedNoData"`:

```json
    "sharedResetDistance": "Reset Distance",
    "sharedResetDistanceConfirm": "Are you sure you want to reset the total distance to zero?",
```

The result should look like:

```json
    "sharedRemoveConfirm": "Remove item?",
    "sharedResetDistance": "Reset Distance",
    "sharedResetDistanceConfirm": "Are you sure you want to reset the total distance to zero?",
    "sharedNoData": "No data",
```

- [ ] **Step 3: Verify JSON is valid**

Run from `traccar-web/`:

```bash
node -e "JSON.parse(require('fs').readFileSync('src/resources/l10n/en.json','utf8')); console.log('valid')"
```

Expected output: `valid`

- [ ] **Step 4: Commit**

```bash
git add traccar-web/src/resources/l10n/en.json
git commit -m "Add reset distance translation keys to en.json"
```

---

### Task 2: Add reset handler and button to AccumulatorsPage

**Files:**
- Modify: `traccar-web/src/settings/AccumulatorsPage.jsx` (add `handleReset` after `handleSave` at line 52; add button in the button group at lines 84-91)

**Interfaces:**
- Consumes: `sharedResetDistance` and `sharedResetDistanceConfirm` translation keys from Task 1.
- Consumes: existing `item` state, `deviceId`, `fetchOrThrow`, `useCatch`, `navigate`, `t` — all already in scope.
- Produces: a "Reset Distance" button that calls `PUT /api/devices/{id}/accumulators` with `totalDistance: 0`.

- [ ] **Step 1: Add the `handleReset` function**

In `traccar-web/src/settings/AccumulatorsPage.jsx`, insert this function after the `handleSave` function (after line 52, before the `return` on line 54):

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

- [ ] **Step 2: Add the "Reset Distance" button**

In the same file, locate the button group (`<div className={classes.buttons}>` around line 84). Insert the new button between the Cancel button and the Save button. The block should look like:

```jsx
          <div className={classes.buttons}>
            <Button type="button" color="primary" variant="outlined" onClick={() => navigate(-1)}>
              {t('sharedCancel')}
            </Button>
            <Button type="button" color="secondary" variant="outlined" onClick={handleReset}>
              {t('sharedResetDistance')}
            </Button>
            <Button type="button" color="primary" variant="contained" onClick={handleSave}>
              {t('sharedSave')}
            </Button>
          </div>
```

- [ ] **Step 3: Run ESLint to verify no errors**

Run from `traccar-web/`:

```bash
npm run lint
```

Expected: exits with code 0, no output (zero warnings policy).

- [ ] **Step 4: Verify the build compiles**

Run from `traccar-web/`:

```bash
npm run build
```

Expected: build completes without errors.

- [ ] **Step 5: Commit**

```bash
git add traccar-web/src/settings/AccumulatorsPage.jsx
git commit -m "Add reset distance button to accumulators page"
```

---

### Task 3: Manual verification

**Files:**
- None (verification only)

- [ ] **Step 1: Start the dev server**

Run from `traccar-web/`:

```bash
npm start
```

- [ ] **Step 2: Verify the UI**

1. Log in to the Traccar web UI
2. Navigate to Settings → Accumulators for any device (URL: `/settings/accumulators/<deviceId>`)
3. Confirm: three buttons are visible — "Cancel", "Reset Distance", "Save"
4. Confirm: the "Reset Distance" button uses `outlined` + `secondary` color (distinct from Save which is `contained` + `primary`)
5. Confirm: the "Reset Distance" button label reads "Reset Distance" (not a raw key like `sharedResetDistance`)

- [ ] **Step 3: Test the reset functionality**

1. Note the current `totalDistance` value displayed in the text field
2. Click "Reset Distance"
3. Confirm: a browser confirmation dialog appears with text "Are you sure you want to reset the total distance to zero?"
4. Click "OK"
5. Confirm: page navigates back to the previous page
6. Navigate back to the Accumulators page for the same device
7. Confirm: `totalDistance` field now shows `0`

- [ ] **Step 4: Test the cancel path**

1. Navigate back to the Accumulators page
2. Click "Reset Distance"
3. Click "Cancel" in the confirmation dialog
4. Confirm: no API call is made, `totalDistance` value is unchanged, page stays on Accumulators page

- [ ] **Step 5: Verify accumulation continues**

1. After reset, wait for the device to send a new position (or send a test position)
2. Navigate back to the Accumulators page
3. Confirm: `totalDistance` now shows a small non-zero value (the distance delta from the new position), proving accumulation restarted from 0
