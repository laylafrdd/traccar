# Final review package: Reset total distance

Source repository: `traccar-web`
Base: `ec037530`
Head: `1e311d35`

## Commits

```text
1e311d35 Add reset distance button to accumulators page
382b3d34 Add reset distance translation keys to en.json
```

## Stat

```text
src/resources/l10n/en.json            | 3 ++-
src/settings/AccumulatorsPage.jsx     | 16 ++++++++++++++++
2 files changed, 18 insertions(+), 1 deletion(-)
```

## Full diff

```diff
diff --git a/src/resources/l10n/en.json b/src/resources/l10n/en.json
index 7fda8cb..d0f0a48 100644
--- a/src/resources/l10n/en.json
+++ b/src/resources/l10n/en.json
@@ -11,6 +11,8 @@
     "sharedAdd": "Add",
     "sharedEdit": "Edit",
     "sharedRemove": "Remove",
     "sharedRemoveConfirm": "Remove item?",
+    "sharedResetDistance": "Reset Distance",
+    "sharedResetDistanceConfirm": "Are you sure you want to reset the total distance to zero?",
     "sharedNoData": "No data",
     "sharedSubject": "Subject",
     "sharedYes": "Yes",
@@ -671,4 +673,4 @@
     "eventAlarmVibration": "Vibration Alarm",
     "eventAlarmOverSpeeding": "Over Speeding",
     "eventAlarmPowerOn": "Power On"
-}
+}
\ No newline at end of file
diff --git a/src/settings/AccumulatorsPage.jsx b/src/settings/AccumulatorsPage.jsx
index 22b305e..c0fddf4 100644
--- a/src/settings/AccumulatorsPage.jsx
+++ b/src/settings/AccumulatorsPage.jsx
@@ -43,6 +43,18 @@ const AccumulatorsPage = () => {
     navigate(-1);
   });
 
+  const handleReset = useCatch(async () => {
+    if (!window.confirm(t('sharedResetDistanceConfirm'))) {
+      return;
+    }
+    const resetItem = { ...item, totalDistance: 0 };
+    await fetchOrThrow(`/api/devices/${deviceId}/accumulators`, {
+      method: 'PUT',
+      headers: { 'Content-Type': 'application/json' },
+      body: JSON.stringify(resetItem),
+    });
+    navigate(-1);
+  });
+
   return (
@@ -85,6 +97,9 @@ const AccumulatorsPage = () => {
             <Button type="button" color="primary" variant="outlined" onClick={() => navigate(-1)}>
               {t('sharedCancel')}
             </Button>
+            <Button type="button" color="secondary" variant="outlined" onClick={handleReset}>
+              {t('sharedResetDistance')}
+            </Button>
             <Button type="button" color="primary" variant="contained" onClick={handleSave}>
               {t('sharedSave')}
             </Button>
```
