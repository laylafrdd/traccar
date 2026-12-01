# Task 2: Add reset handler and button to AccumulatorsPage

**Files:**
- Modify: `traccar-web/src/settings/AccumulatorsPage.jsx`.

**Interfaces:**
- Consumes `sharedResetDistance` and `sharedResetDistanceConfirm` from Task 1.
- Uses existing `item` state, `deviceId`, `fetchOrThrow`, `useCatch`, `navigate`, and `t` already in scope.
- Produces a `Reset Distance` button that calls `PUT /api/devices/{id}/accumulators` with `totalDistance: 0`.

1. Insert this function after `handleSave` and before the component return:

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

2. Add this button between Cancel and Save in the existing button group:

```jsx
            <Button type="button" color="secondary" variant="outlined" onClick={handleReset}>
              {t('sharedResetDistance')}
            </Button>
```

3. Run from `traccar-web/`:

```bash
npm run lint
npm run build
```

Both must succeed with no lint warnings.

4. Commit only the requested source file:

```bash
git add traccar-web/src/settings/AccumulatorsPage.jsx
git commit -m "Add reset distance button to accumulators page"
```
