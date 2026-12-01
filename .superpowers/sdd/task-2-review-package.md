# Review package: Task 2

Base: `382b3d34`
Head: `1e311d35`

## Commits

`1e311d35 Add reset distance button to accumulators page`

## Stat

`src/settings/AccumulatorsPage.jsx | 16 insertions(+)`

## Diff

```diff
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
