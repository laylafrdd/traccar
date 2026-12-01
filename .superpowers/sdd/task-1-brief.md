# Task 1: Add translation keys to en.json

**Files:**
- Modify: `traccar-web/src/resources/l10n/en.json` (insert after the `sharedRemoveConfirm` entry)

**Interfaces:**
- Produces: `sharedResetDistance` (button label) and `sharedResetDistanceConfirm` (confirmation dialog text), consumed by Task 2.

1. Insert these two lines after `"sharedRemoveConfirm": "Remove item?",`, before `"sharedNoData"`:

```json
    "sharedResetDistance": "Reset Distance",
    "sharedResetDistanceConfirm": "Are you sure you want to reset the total distance to zero?",
```

2. Verify JSON is valid from `traccar-web/`:

```bash
node -e "JSON.parse(require('fs').readFileSync('src/resources/l10n/en.json','utf8')); console.log('valid')"
```

3. Commit only the requested source file:

```bash
git add traccar-web/src/resources/l10n/en.json
git commit -m "Add reset distance translation keys to en.json"
```
