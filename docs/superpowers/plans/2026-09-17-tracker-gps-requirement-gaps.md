# Tracker GPS Requirement Gaps Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the 3 requirement gaps in the tracker GPS proxy: history `points` with attributes, POI params on get-by-id, and realtime hardening (select-latest, no-position 404, POI annotation instead of filtering), plus POI validation hardening found by audit.

**Architecture:** Additive changes across the tracker package: a new `TrackerHistoryPoint` DTO, new optional fields on `TrackerGpsAttributes`, a `selectLatest` + annotation pipeline in `TrackerGpsService`, and pass-through query params in `TrackerGpsResource`. Non-realtime POI filtering is untouched.

**Tech Stack:** Java 21, JUnit 6 (jupiter), Mockito, Jackson annotations, Gradle (`gradlew.bat` on Windows/PowerShell).

**Spec:** `docs/superpowers/specs/2026-09-17-tracker-gps-requirement-gaps-design.md`

## Global Constraints

- Build/test command: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.<TestClass>"` (PowerShell; red JVM warning `Sharing is only supported...` is benign).
- JSON keys are snake_case via `@JsonProperty` on fields/getters; assertions use `json.contains(...)` (no strict property-order assertions).
- No code comments in new/edited code (repo style).
- `tracker_battery: null` MUST stay serialized (existing contract, `TrackerGpsAttributesTest.serializesSnakeCaseKeys`). Only the new POI fields get `@JsonInclude(NON_NULL)`.
- `poi_inside` is computed from the UNROUNDED haversine distance; `poi_distance` is `(int) Math.round(rawDistance)`.
- POI distance uses raw upstream doubles (`position.getLatitude()`), never the 6-decimal formatted strings.
- Realtime never applies the radius filter; range/history filtering is unchanged.
- Commit style: `feat:` / `fix:` / `test:` / `docs:` prefixes, one commit per task.
- Files are under `src/main/java/org/traccar/api/resource/tracker/` and `src/test/java/org/traccar/api/resource/tracker/` (referred to below as `main/` and `test/`).

## Contract Changes (Intentional, F-10)

These observable behavior changes are deliberate. Reviewers must not treat them as accidental regressions:

1. **Realtime no-position**: previously `200 []`; now **404** (`get-by-id`) / device skipped with 404 only when no device has data (`get-all`). Reason: the original requirement mandates realtime return exactly 1 index per device; the old empty result violated it.
2. **Realtime + POI**: previously the radius filter could drop the last position (result `[]`); now POI never filters in realtime — the latest position is always returned with `poi_distance`/`poi_inside` annotation. Reason: same requirement mandate.
3. **History ordering**: `path`/`points` are now explicitly sorted chronologically regardless of upstream ordering (F-03). For an upstream that already returns chronological data (this fork's `PositionUtil` orders by `fixTime`), output is unchanged; for an unordered upstream, `path` order may differ from before.
4. **POI validation**: `poi_radius` without coordinates was silently ignored; now 400. `NaN`/`Infinity` coordinates/radius previously passed validation; now 400.

If known API consumers exist, compatibility validation for items 1-2 belongs outside these tasks and must complete before rollout.

## Attribute Missing-Source Semantics (F-09)

History inherits the exact get-all/get-by-id transformer contract — no history-only fallbacks. Observed existing behavior (pinned by `TrackerGpsAttributesTest`):

| Field | Missing source value | Result |
|-------|---------------------|--------|
| `device_name` | device `name` null | `null` (serialized as JSON null — existing test asserts `"tracker_battery":null` analog; name null serializes as `"device_name":null`) |
| `gps_valid` | `valid` flag missing | `false` (primitive; unknown GPS fix = not valid) |
| `tracker_battery` | no `batteryLevel` in position attributes | `null` (serialized as JSON null) |
| `is_parking` | no `motion` attribute | falls back to `speed <= 0`; speed 0 → `true` (parking) |

These match the existing `TrackerGpsAttributesTest.buildsCuratedAttributesFromPositionAndDevice` and `batteryNullWhenAbsentAndParkingFallsBackToSpeed` tests. Do not introduce history-specific nullability changes.

---

### Task 1: POI validation hardening (radius-only → 400, NaN/Infinity → 400)

**Files:**
- Modify: `main/org/traccar/api/resource/tracker/TrackerGpsService.java` (`resolvePoi`, ~line 265)
- Test: `test/org/traccar/api/resource/tracker/TrackerGpsServicePoiFilterTest.java`

**Interfaces:**
- Consumes: existing `PoiResolution` / `PoiFilter` inner classes (unchanged signatures).
- Produces: `resolvePoi` now rejects radius-only, `NaN`, and `±Infinity` with 400. `TrackerGpsService.fetch(...)` signature unchanged.

- [ ] **Step 1: Update the existing radius-only test to expect 400, and add NaN/Infinity tests**

POI validation matrix coverage (F-08) — audit A-11 closure. Existing tests already cover: lat-only → 400 and long-only → 400 (`onlyOneCoordReturns400AndDoesNotCallTraccar`), non-numeric coordinate → 400 (`nonNumericCoordReturns400`), lat out of range → 400 (`outOfRangeCoordReturns400`), radius ≤ 0 → 400 (`nonPositiveRadiusReturns400`, covers both zero and negative), default radius 500 accepted (`keepsInsideDropsOutsideAtDefaultRadius`), finite decimal radius accepted (`explicitRadiusKeepsFartherPoint`). Only the three gaps below are new; do not duplicate existing cases.

In `TrackerGpsServicePoiFilterTest.java`, replace the test `radiusWithoutCenterIsIgnored` with:

```java
    @Test
    void radiusWithoutCenterReturns400() throws Exception {
        TrackerGpsService svc = newService(clientWithThreePoints());
        TrackerGpsResult r = svc.fetch(AUTH, IMEI, START, END, false, null, null, "100", "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void nanCoordinateReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false, "NaN", "0.0", null, "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void infiniteRadiusReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false, "0.0", "0.0", "Infinity", "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServicePoiFilterTest"`
Expected: FAIL — `radiusWithoutCenterReturns400` gets 200; `nanCoordinateReturns400` gets 200 (NaN passes the current range comparisons); `infiniteRadiusReturns400` gets 200.

- [ ] **Step 3: Harden `resolvePoi`**

In `TrackerGpsService.java`, replace the whole `resolvePoi` method with:

```java
    private PoiResolution resolvePoi(String poiLat, String poiLong, String poiRadius) {
        boolean hasLat = poiLat != null && !poiLat.trim().isEmpty();
        boolean hasLong = poiLong != null && !poiLong.trim().isEmpty();
        boolean hasRadius = poiRadius != null && !poiRadius.trim().isEmpty();
        if (!hasLat && !hasLong && !hasRadius) {
            return PoiResolution.none();
        }
        if (hasLat != hasLong) {
            return PoiResolution.invalid("Parameter 'poi_lat' dan 'poi_long' harus diisi keduanya");
        }
        if (!hasLat && hasRadius) {
            return PoiResolution.invalid("Parameter 'poi_radius' memerlukan 'poi_lat' dan 'poi_long'");
        }
        double lat;
        double lon;
        try {
            lat = Double.parseDouble(poiLat.trim());
            lon = Double.parseDouble(poiLong.trim());
        } catch (NumberFormatException e) {
            return PoiResolution.invalid("Koordinat POI ('poi_lat'/'poi_long') tidak valid");
        }
        if (!Double.isFinite(lat) || lat < -90 || lat > 90
                || !Double.isFinite(lon) || lon < -180 || lon > 180) {
            return PoiResolution.invalid("Koordinat POI ('poi_lat'/'poi_long') tidak valid");
        }
        double radius = DEFAULT_POI_RADIUS_METERS;
        if (hasRadius) {
            try {
                radius = Double.parseDouble(poiRadius.trim());
            } catch (NumberFormatException e) {
                return PoiResolution.invalid("Parameter 'poi_radius' harus berupa angka lebih besar dari 0");
            }
            if (!Double.isFinite(radius) || radius <= 0) {
                return PoiResolution.invalid("Parameter 'poi_radius' harus berupa angka lebih besar dari 0");
            }
        }
        return PoiResolution.of(new PoiFilter(lat, lon, radius));
    }
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServicePoiFilterTest"`
Expected: PASS (all tests in class, including the pre-existing ones).

- [ ] **Step 5: Commit**

```powershell
git add src/main/java/org/traccar/api/resource/tracker/TrackerGpsService.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsServicePoiFilterTest.java
git commit -m "fix: poi validation rejects radius-only, NaN, and Infinity"
```

---

### Task 2: `poi_distance` / `poi_inside` fields on `TrackerGpsAttributes`

**Files:**
- Modify: `main/org/traccar/api/resource/tracker/TrackerGpsAttributes.java`
- Test: `test/org/traccar/api/resource/tracker/TrackerGpsAttributesTest.java`

**Interfaces:**
- Consumes: nothing.
- Produces: `getPoiDistance()` → `Integer`, `getPoiInside()` → `Boolean`, `setPoiDistance(Integer)`, `setPoiInside(Boolean)` on `TrackerGpsAttributes`. Both omitted from JSON when null; serialized (including `false`/`0`) when set. Task 4 uses these setters.

- [ ] **Step 1: Write failing tests**

Add to `TrackerGpsAttributesTest.java`:

```java
    @Test
    void poiFieldsOmittedWhenNotSet() throws Exception {
        TraccarPositionDto p = pos(true, 0.0, Map.of());
        TrackerGpsPosition out = TrackerPositionTransformer.transform(p, "IMEI-1", "Truk 1");

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(out.getAttributes());

        assertTrue(json.indexOf("poi_distance") < 0, json);
        assertTrue(json.indexOf("poi_inside") < 0, json);
    }

    @Test
    void poiFieldsSerializedWhenSet() throws Exception {
        TraccarPositionDto p = pos(true, 0.0, Map.of());
        TrackerGpsPosition out = TrackerPositionTransformer.transform(p, "IMEI-1", "Truk 1");
        out.getAttributes().setPoiDistance(500);
        out.getAttributes().setPoiInside(false);

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(out.getAttributes());

        assertTrue(json.contains("\"poi_distance\":500"), json);
        assertTrue(json.contains("\"poi_inside\":false"), json);
    }
```

Add imports at top of the test file if missing: `import static org.junit.jupiter.api.Assertions.assertTrue;` (already present).

- [ ] **Step 2: Run tests to verify they fail**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsAttributesTest"`
Expected: COMPILATION FAIL — `setPoiDistance`/`setPoiInside` do not exist.

- [ ] **Step 3: Add the fields**

In `TrackerGpsAttributes.java`, add field-level `@JsonInclude` imports and the two fields plus accessors. Full file after edit:

```java
package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"device_name", "gps_valid", "tracker_battery", "is_parking", "poi_distance", "poi_inside"})
public class TrackerGpsAttributes {

    @JsonProperty("device_name")
    private String deviceName;
    @JsonProperty("gps_valid")
    private boolean gpsValid;
    @JsonProperty("tracker_battery")
    private Integer trackerBattery;
    @JsonProperty("is_parking")
    private boolean parking;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("poi_distance")
    private Integer poiDistance;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("poi_inside")
    private Boolean poiInside;

    @JsonProperty("device_name")
    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String deviceName) {
        this.deviceName = deviceName;
    }

    @JsonProperty("gps_valid")
    public boolean isGpsValid() {
        return gpsValid;
    }

    public void setGpsValid(boolean gpsValid) {
        this.gpsValid = gpsValid;
    }

    @JsonProperty("tracker_battery")
    public Integer getTrackerBattery() {
        return trackerBattery;
    }

    public void setTrackerBattery(Integer trackerBattery) {
        this.trackerBattery = trackerBattery;
    }

    @JsonProperty("is_parking")
    public boolean isParking() {
        return parking;
    }

    public void setParking(boolean parking) {
        this.parking = parking;
    }

    @JsonProperty("poi_distance")
    public Integer getPoiDistance() {
        return poiDistance;
    }

    public void setPoiDistance(Integer poiDistance) {
        this.poiDistance = poiDistance;
    }

    @JsonProperty("poi_inside")
    public Boolean getPoiInside() {
        return poiInside;
    }

    public void setPoiInside(Boolean poiInside) {
        this.poiInside = poiInside;
    }
}
```

Do NOT put `@JsonInclude(NON_NULL)` at class level — that would drop the existing `tracker_battery: null` contract.

- [ ] **Step 4: Run tests to verify they pass**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsAttributesTest"`
Expected: PASS (all, including `serializesSnakeCaseKeys` still asserting `"tracker_battery":null`).

- [ ] **Step 5: Commit**

```powershell
git add src/main/java/org/traccar/api/resource/tracker/TrackerGpsAttributes.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsAttributesTest.java
git commit -m "feat: optional poi_distance and poi_inside attribute fields"
```

---

### Task 3: Realtime select-latest + no-position 404 contract

**Files:**
- Modify: `main/org/traccar/api/resource/tracker/TrackerGpsService.java` (the `fetch` loop, ~lines 79-104, plus new private helpers)
- Test: `test/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeTest.java`

**Interfaces:**
- Consumes: `TraccarPositionDto#getFixTime()` (String ISO-8601, nullable), `#getId()` (long), `TrackerPositionTransformer.transform(source, gpsId, deviceName)`.
- Produces: private `selectLatest(List<TraccarPositionDto>)` → `TraccarPositionDto` (nullable), `isAfterCandidate(TraccarPositionDto, TraccarPositionDto)` → boolean, `parseFixTime(String)` → `Instant` (nullable), `buildNoDataMessage(List<String>, List<String>)` → String. **Latest-position contract (deterministic, order-independent):** (1) parsed `fixTime` beats null/malformed; (2) greater `fixTime` wins; (3) equal `fixTime` → greater position `id` wins; (4) both null/malformed → greater position `id` wins. Realtime loop behavior: one position per device; devices without positions are skipped into `noPosition`; 404 when `all` empty and (`missing` or `noPosition` non-empty). Task 4 builds on this loop.

- [ ] **Step 1: Write failing tests**

Add to `TrackerGpsServiceRealtimeTest.java`:

```java
    private TraccarPositionDto posWithTime(long id, double lat, double lon, String fixTime) {
        TraccarPositionDto p = pos(lat, lon);
        p.setId(id);
        p.setFixTime(fixTime);
        return p;
    }

    @Test
    void multipleUpstreamPositionsReturnSingleLatest() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(10, -7.0, 110.0, "2026-06-01T01:00:00Z"),
                posWithTime(11, -7.1, 110.1, "2026-06-01T03:00:00Z"),
                posWithTime(12, -7.2, 110.2, "2026-06-01T02:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void staleLatestStillReturned() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(10, -7.0, 110.0, "2020-01-01T00:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("2020-01-01 07:00:00+07:00", r.getBody().getData().get(0).getTime());
    }

    @Test
    void nullFixTimeSkippedWhenAlternativeExists() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(10, -7.0, 110.0, null),
                posWithTime(11, -7.1, 110.1, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void allNullFixTimeHigherIdWinsRegardlessOfOrder() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(10, -7.0, 110.0, null),
                posWithTime(11, -7.1, 110.1, null)));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void allNullFixTimeReversedOrderStillPicksHigherId() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(11, -7.1, 110.1, null),
                posWithTime(10, -7.0, 110.0, null)));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void equalFixTimeHigherIdWins() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(100, -7.0, 110.0, "2026-06-01T03:00:00Z"),
                posWithTime(200, -7.1, 110.1, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void realtimeSingleDeviceWithoutPositionReturns404() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(404, r.getHttpStatus());
    }
```

Create a new test class `test/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeGetAllTest.java`:

```java
package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TrackerGpsServiceRealtimeGetAllTest {

    private static final String AUTH = "Bearer test-token";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id, String uniqueId) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        d.setUniqueId(uniqueId);
        return d;
    }

    private TraccarPositionDto pos(double lat, double lon) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setLatitude(lat);
        p.setLongitude(lon);
        return p;
    }

    @Test
    void getRealtimeAllReturnsOnePerDeviceSkippingEmpty() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-A"), eq(AUTH))).thenReturn(List.of(device(1, "IMEI-A")));
        when(client.findDevicesByUniqueId(eq("IMEI-B"), eq(AUTH))).thenReturn(List.of(device(2, "IMEI-B")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0)));
        when(client.findPositions(eq(2L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A,IMEI-B", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("IMEI-A", r.getBody().getData().get(0).getGpsId());
    }

    @Test
    void getRealtimeAllMissingDeviceMixedWithValidReturnsPartial() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-A"), eq(AUTH))).thenReturn(List.of(device(1, "IMEI-A")));
        when(client.findDevicesByUniqueId(eq("IMEI-MISSING"), eq(AUTH))).thenReturn(List.of());
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0)));

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A,IMEI-MISSING", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("IMEI-A", r.getBody().getData().get(0).getGpsId());
    }

    @Test
    void getRealtimeAllAllWithoutPositionsReturns404() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-A"), eq(AUTH))).thenReturn(List.of(device(1, "IMEI-A")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(404, r.getHttpStatus());
    }

    @Test
    void getRealtimeAllAllMissingDevicesReturns404() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-MISSING"), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-MISSING", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(404, r.getHttpStatus());
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimeTest" --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimeGetAllTest"`
Expected: FAIL — 404 cases return 200; latest-selection cases return the wrong element (current code keeps all upstream rows) or fail size assertions.

- [ ] **Step 3: Implement select-latest and no-position handling**

In `TrackerGpsService.java`, add import `java.time.OffsetDateTime;` (keep existing imports).

Replace the loop body block in `fetch` (from `List<TrackerGpsPosition> all = new ArrayList<>();` through the `if (!missing.isEmpty() && all.isEmpty())` block) with:

```java
            List<TrackerGpsPosition> all = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            List<String> noPosition = new ArrayList<>();

            for (String imei : parseImeis(gpsIds)) {
                List<TraccarDeviceDto> devices = traccarApiClient.findDevicesByUniqueId(imei, authorization);
                if (devices.isEmpty()) {
                    missing.add(imei);
                    continue;
                }
                TraccarDeviceDto device = devices.get(0);
                long deviceId = device.getId();
                List<TraccarPositionDto> positions = realtime
                        ? traccarApiClient.findPositions(deviceId, null, null, authorization)
                        : traccarApiClient.findPositions(deviceId, fromIso, toIso, authorization);
                if (realtime) {
                    TraccarPositionDto latest = selectLatest(positions);
                    if (latest == null) {
                        noPosition.add(imei);
                        continue;
                    }
                    all.addAll(TrackerPositionTransformer.transformAll(List.of(latest), imei, device.getName()));
                } else {
                    if (poiFilter != null) {
                        positions = filterByRadius(positions, poiFilter);
                    }
                    all.addAll(TrackerPositionTransformer.transformAll(positions, imei, device.getName()));
                }
            }

            if (all.isEmpty() && (!missing.isEmpty() || !noPosition.isEmpty())) {
                return TrackerGpsResult.error(404, buildNoDataMessage(missing, noPosition));
            }
```

Note: the POI filter moved into the `else` (non-realtime) branch — realtime never filters (Task 4 adds the annotation).

Add the private helpers below `filterByRadius`:

```java
    private TraccarPositionDto selectLatest(List<TraccarPositionDto> positions) {
        TraccarPositionDto latest = null;
        for (TraccarPositionDto candidate : positions) {
            if (latest == null || isAfterCandidate(candidate, latest)) {
                latest = candidate;
            }
        }
        return latest;
    }

    private boolean isAfterCandidate(TraccarPositionDto candidate, TraccarPositionDto current) {
        Instant candidateTime = parseFixTime(candidate.getFixTime());
        Instant currentTime = parseFixTime(current.getFixTime());
        if (candidateTime != null && currentTime != null) {
            if (!candidateTime.equals(currentTime)) {
                return candidateTime.isAfter(currentTime);
            }
            return candidate.getId() >= current.getId();
        }
        if (candidateTime == null && currentTime == null) {
            return candidate.getId() >= current.getId();
        }
        return candidateTime != null;
    }

    private Instant parseFixTime(String fixTime) {
        if (fixTime == null || fixTime.trim().isEmpty()) {
            return null;
        }
        try {
            return Instant.parse(fixTime);
        } catch (Exception ignored) {
        }
        try {
            return OffsetDateTime.parse(fixTime).toInstant();
        } catch (Exception ignored) {
        }
        return null;
    }

    private String buildNoDataMessage(List<String> missing, List<String> noPosition) {
        if (missing.isEmpty()) {
            return "Device belum memiliki data posisi: " + String.join(", ", noPosition);
        }
        if (noPosition.isEmpty()) {
            return "Device tidak ditemukan: " + String.join(", ", missing);
        }
        return "Device tidak ditemukan: " + String.join(", ", missing)
                + "; belum memiliki data posisi: " + String.join(", ", noPosition);
    }
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimeTest" --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimeGetAllTest" --tests "org.traccar.api.resource.tracker.TrackerGpsServicePoiFilterTest"`
Expected: PASS — including the POI filter tests (range mode still filters) and `realtimeFetchesLatestWithNullDates` / `realtimeIgnoresMalformedDates`.

- [ ] **Step 5: Commit**

```powershell
git add src/main/java/org/traccar/api/resource/tracker/TrackerGpsService.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeTest.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeGetAllTest.java
git commit -m "feat: realtime select-latest and no-position 404 contract"
```

---

### Task 4: Realtime + POI annotation (raw distance, no filtering)

**Files:**
- Modify: `main/org/traccar/api/resource/tracker/TrackerGpsService.java` (realtime branch of the `fetch` loop + new `transformRealtime`)
- Test: `test/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimePoiTest.java` (new)

**Interfaces:**
- Consumes: `selectLatest` (Task 3), `TrackerGpsAttributes.setPoiDistance(Integer)` / `setPoiInside(Boolean)` (Task 2), `haversineMeters(lat1, lon1, lat2, lon2)` (existing), `PoiFilter.getLat()/getLon()/getRadius()` (existing).
- Produces: private `transformRealtime(TraccarPositionDto latest, String imei, String deviceName, PoiFilter poiFilter)` → `TrackerGpsPosition` with POI attributes set iff `poiFilter != null`.

- [ ] **Step 1: Write failing tests**

Create `test/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimePoiTest.java`:

```java
package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TrackerGpsServiceRealtimePoiTest {

    private static final String AUTH = "Bearer test-token";
    private static final String IMEI = "860350042979672";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        return d;
    }

    private TraccarPositionDto posWithTime(long id, double lat, double lon, String fixTime) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setId(id);
        p.setLatitude(lat);
        p.setLongitude(lon);
        p.setFixTime(fixTime);
        return p;
    }

    @Test
    void realtimePoiInsideAnnotatesLatestPosition() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        TrackerGpsPosition position = r.getBody().getData().get(0);
        assertEquals(Integer.valueOf(0), position.getAttributes().getPoiDistance());
        assertEquals(Boolean.TRUE, position.getAttributes().getPoiInside());
    }

    @Test
    void realtimePoiOutsideStillReturnsLatestWithInsideFalse() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "1.0", "0.0", null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        TrackerGpsPosition position = r.getBody().getData().get(0);
        assertEquals(Integer.valueOf(111195), position.getAttributes().getPoiDistance());
        assertEquals(Boolean.FALSE, position.getAttributes().getPoiInside());
    }

    @Test
    void realtimePoiBoundaryRoundingUsesRawDistance() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0045, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", "500", "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        TrackerGpsPosition position = r.getBody().getData().get(0);
        assertEquals(Integer.valueOf(500), position.getAttributes().getPoiDistance());
        assertEquals(Boolean.FALSE, position.getAttributes().getPoiInside());
    }

    @Test
    void realtimeWithoutPoiLeavesPoiFieldsAbsentInJson() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        String json = new ObjectMapper().writeValueAsString(r.getBody());
        assertTrue(json.indexOf("poi_distance") < 0, json);
        assertTrue(json.indexOf("poi_inside") < 0, json);
    }

    @Test
    void realtimeInvalidPoiStillReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", "0", "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void realtimePoiDoesNotFilterOlderPositionsSelection() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(1, 0.0, 0.0, "2026-06-01T01:00:00Z"),
                posWithTime(2, 1.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", "500", "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("1.000000", r.getBody().getData().get(0).getLatitude());
        assertEquals(Boolean.FALSE, r.getBody().getData().get(0).getAttributes().getPoiInside());
    }
}
```

Boundary math note: `0.0045` degrees latitude ≈ 500.38 m raw → `poi_distance` rounds to `500` but raw distance > 500 m radius → `poi_inside=false`. This is the exact A-03 regression guard.

- [ ] **Step 2: Run tests to verify they fail**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimePoiTest"`
Expected: FAIL — POI attributes are null (`realtimePoiInsideAnnotatesLatestPosition`), and/or size 0 where the radius filter removed the latest position.

- [ ] **Step 3: Implement annotation in the realtime branch**

In `TrackerGpsService.java`, replace the realtime branch inside the `fetch` loop:

```java
                if (realtime) {
                    TraccarPositionDto latest = selectLatest(positions);
                    if (latest == null) {
                        noPosition.add(imei);
                        continue;
                    }
                    all.add(transformRealtime(latest, imei, device.getName(), poiFilter));
                } else {
```

Add the helper below `buildNoDataMessage`:

```java
    private TrackerGpsPosition transformRealtime(
            TraccarPositionDto latest, String imei, String deviceName, PoiFilter poiFilter) {
        TrackerGpsPosition transformed = TrackerPositionTransformer.transform(latest, imei, deviceName);
        if (poiFilter != null) {
            double rawDistance = haversineMeters(
                    poiFilter.getLat(), poiFilter.getLon(), latest.getLatitude(), latest.getLongitude());
            transformed.getAttributes().setPoiDistance((int) Math.round(rawDistance));
            transformed.getAttributes().setPoiInside(rawDistance <= poiFilter.getRadius());
        }
        return transformed;
    }
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimePoiTest" --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimeTest" --tests "org.traccar.api.resource.tracker.TrackerGpsServiceRealtimeGetAllTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add src/main/java/org/traccar/api/resource/tracker/TrackerGpsService.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimePoiTest.java
git commit -m "feat: realtime poi annotates latest position with raw distance"
```

---

### Task 5: History `points` with curated attributes

**Files:**
- Create: `main/org/traccar/api/resource/tracker/TrackerHistoryPoint.java`
- Modify: `main/org/traccar/api/resource/tracker/TrackerHistory.java`
- Modify: `main/org/traccar/api/resource/tracker/TrackerGpsService.java` (`buildHistory` signature + body, `fetchHistory` call site)
- Test: `test/org/traccar/api/resource/tracker/TrackerGpsServiceHistoryTest.java`, `test/org/traccar/api/resource/tracker/TrackerHistorySerializationTest.java`

**Interfaces:**
- Consumes: `TrackerPositionTransformer.transform(source, gpsId, deviceName)` → `TrackerGpsPosition` (provides formatted time/lat/lon/attributes).
- Produces: `TrackerHistoryPoint` with `getTime()/getLatitude()/getLongitude()/getAttributes()` and matching setters; `TrackerHistory.getPoints()` → `List<TrackerHistoryPoint>` (never null, defaults to empty list); `buildHistory(List<TraccarPositionDto> positions, String imei, String deviceName)`.

- [ ] **Step 1: Write failing tests**

Add to `TrackerGpsServiceHistoryTest.java` (add imports `java.util.Map`, `static org.junit.jupiter.api.Assertions.assertFalse`, and `static org.junit.jupiter.api.Assertions.assertTrue` if missing):

```java
    private TraccarDeviceDto namedDevice(long id) {
        TraccarDeviceDto d = device(id);
        d.setName("Armada 7");
        return d;
    }

    private TraccarPositionDto posWithMeta(double lon, double lat, String fixTime, boolean valid, Map<String, Object> attrs) {
        TraccarPositionDto p = pos(lon, lat);
        p.setFixTime(fixTime);
        p.setValid(valid);
        p.setAttributes(attrs);
        return p;
    }

    @Test
    void fetchHistoryBuildsPointsMatchingPath() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(namedDevice(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of(
                posWithMeta(110.771138, -7.027128, "2026-06-01T01:00:00Z", true, Map.of("batteryLevel", 80)),
                posWithMeta(110.769000, -7.024000, "2026-06-01T02:00:00Z", true, Map.of()),
                posWithMeta(110.766691, -7.020135, "2026-06-01T03:00:00Z", false, Map.of("motion", true))));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4");

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(3, history.getPoints().size());
        assertEquals(3, history.getPath().getCoordinates().size());
        TrackerHistoryPoint first = history.getPoints().get(0);
        assertEquals("2026-06-01 08:00:00+07:00", first.getTime());
        assertEquals("-7.027128", first.getLatitude());
        assertEquals("110.771138", first.getLongitude());
        assertEquals("Armada 7", first.getAttributes().getDeviceName());
        assertEquals(Integer.valueOf(80), first.getAttributes().getTrackerBattery());
        assertTrue(first.getAttributes().isGpsValid());
        TrackerHistoryPoint last = history.getPoints().get(2);
        assertFalse(last.getAttributes().isParking());
    }

    @Test
    void fetchHistoryLargePositionCountIsHandled() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        List<TraccarPositionDto> positions = new java.util.ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            positions.add(posWithMeta(110.0 + i * 0.00001, -7.0 + i * 0.00001,
                    String.format("2026-06-01T%02d:%02d:00Z", i / 60 % 24, i % 60), true, Map.of()));
        }
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(positions);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-08", "1.2.3.4");

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(5000, history.getPoints().size());
        assertEquals(5000, history.getPath().getCoordinates().size());
    }

    @Test
    void fetchHistoryEmptyPositionsYieldsEmptyPoints() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of());

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4");

        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(0, history.getPoints().size());
    }

    @Test
    void fetchHistoryOutOfOrderUpstreamStillChronological() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of(
                posWithMeta(110.766691, -7.020135, "2026-06-01T03:00:00Z", true, Map.of()),
                posWithMeta(110.771138, -7.027128, "2026-06-01T01:00:00Z", true, Map.of()),
                posWithMeta(110.769000, -7.024000, "2026-06-01T02:00:00Z", true, Map.of())));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4");

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals("2026-06-01 08:00:00+07:00", history.getPoints().get(0).getTime());
        assertEquals("2026-06-01 10:00:00+07:00", history.getPoints().get(2).getTime());
        assertEquals(new BigDecimal("-7.027128"), history.getPath().getCoordinates().get(0)[1]);
        assertEquals(new BigDecimal("-7.020135"), history.getPath().getCoordinates().get(2)[1]);
        assertEquals(new BigDecimal("-7.027128"), history.getStartPoint().getCoordinates()[1]);
        assertEquals(new BigDecimal("-7.020135"), history.getEndPoint().getCoordinates()[1]);
        assertEquals("-7.027128", history.getPoints().get(0).getLatitude());
        assertEquals("-7.020135", history.getPoints().get(2).getLatitude());
    }
```

Range note: `2026-06-01` → `2026-06-08` is a valid ≤ 7-day range (the service enforces `MAX_RANGE_DAYS` before the upstream call; the mock supplies the 5000 positions regardless of the range).

Add to `TrackerHistorySerializationTest.java`:

Empty-history contract (F-04): `start_point` and `end_point` are ABSENT from the JSON (omitted via class-level `@JsonInclude(NON_NULL)`), `path` serializes as `"coordinates":[]`, and `points` serializes as `"points":[]`. This matches the existing verified contract (`emptyPathOmitsPoints`); the new assertions below pin it together with `points`.

```java
    @Test
    void pointsAppearAfterGeometryAndEmptyPointsSerializeAsArray() throws Exception {
        TrackerHistory history = new TrackerHistory();
        history.setPath(new GeoLineString(List.of()));

        String json = new ObjectMapper().writeValueAsString(
                TrackerHistoryResponse.success("m", history));

        assertTrue(json.contains("\"coordinates\":[]"), json);
        assertTrue(json.contains("\"points\":[]"), json);
        assertTrue(json.indexOf("start_point") < 0, json);
        assertTrue(json.indexOf("end_point") < 0, json);
    }
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServiceHistoryTest" --tests "org.traccar.api.resource.tracker.TrackerHistorySerializationTest"`
Expected: COMPILATION FAIL — `TrackerHistoryPoint` and `getPoints()` do not exist.

- [ ] **Step 3: Create `TrackerHistoryPoint` and extend `TrackerHistory`**

Create `main/org/traccar/api/resource/tracker/TrackerHistoryPoint.java`:

```java
package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"time", "latitude", "longitude", "attributes"})
public class TrackerHistoryPoint {

    private String time;
    private String latitude;
    private String longitude;
    private TrackerGpsAttributes attributes;

    public String getTime() {
        return time;
    }

    public void setTime(String time) {
        this.time = time;
    }

    public String getLatitude() {
        return latitude;
    }

    public void setLatitude(String latitude) {
        this.latitude = latitude;
    }

    public String getLongitude() {
        return longitude;
    }

    public void setLongitude(String longitude) {
        this.longitude = longitude;
    }

    public TrackerGpsAttributes getAttributes() {
        return attributes;
    }

    public void setAttributes(TrackerGpsAttributes attributes) {
        this.attributes = attributes;
    }
}
```

In `TrackerHistory.java`, update the class to:

```java
package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.ArrayList;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"path", "start_point", "end_point", "points"})
public class TrackerHistory {

    private GeoLineString path;

    @JsonProperty("start_point")
    private GeoPoint startPoint;

    @JsonProperty("end_point")
    private GeoPoint endPoint;

    private List<TrackerHistoryPoint> points = new ArrayList<>();

    public GeoLineString getPath() {
        return path;
    }

    public void setPath(GeoLineString path) {
        this.path = path;
    }

    public GeoPoint getStartPoint() {
        return startPoint;
    }

    public void setStartPoint(GeoPoint startPoint) {
        this.startPoint = startPoint;
    }

    public GeoPoint getEndPoint() {
        return endPoint;
    }

    public void setEndPoint(GeoPoint endPoint) {
        this.endPoint = endPoint;
    }

    public List<TrackerHistoryPoint> getPoints() {
        return points;
    }

    public void setPoints(List<TrackerHistoryPoint> points) {
        this.points = points != null ? points : new ArrayList<>();
    }
}
```

- [ ] **Step 4: Fill points in `buildHistory`**

In `TrackerGpsService.java`, change `buildHistory` to (and update its single call site in `fetchHistory` to `buildHistory(positions, imeiTrimmed, devices.get(0).getName())`):

```java
    private TrackerHistory buildHistory(
            List<TraccarPositionDto> positions, String imei, String deviceName) {
        List<TraccarPositionDto> sorted = new ArrayList<>(positions);
        sorted.sort((a, b) -> {
            Instant ta = parseFixTime(a.getFixTime());
            Instant tb = parseFixTime(b.getFixTime());
            if (ta != null && tb != null && !ta.equals(tb)) {
                return ta.compareTo(tb);
            }
            return Long.compare(a.getId(), b.getId());
        });
        List<BigDecimal[]> coordinates = new ArrayList<>(sorted.size());
        List<TrackerHistoryPoint> points = new ArrayList<>(sorted.size());
        for (TraccarPositionDto position : sorted) {
            coordinates.add(new BigDecimal[]{coord(position.getLongitude()), coord(position.getLatitude())});
            TrackerGpsPosition transformed = TrackerPositionTransformer.transform(position, imei, deviceName);
            TrackerHistoryPoint point = new TrackerHistoryPoint();
            point.setTime(transformed.getTime());
            point.setLatitude(transformed.getLatitude());
            point.setLongitude(transformed.getLongitude());
            point.setAttributes(transformed.getAttributes());
            points.add(point);
        }
        TrackerHistory history = new TrackerHistory();
        history.setPath(new GeoLineString(coordinates));
        if (!coordinates.isEmpty()) {
            history.setStartPoint(new GeoPoint(coordinates.get(0)));
            history.setEndPoint(new GeoPoint(coordinates.get(coordinates.size() - 1)));
        }
        history.setPoints(points);
        return history;
    }
```

`path` and `points` are built from the same sorted list, so `points[i]` ↔ `path.coordinates[i]` correspond by construction. Sorting comparator reuses `parseFixTime` with the agreed tie-break (equal/null timestamps → greater `id` later in order).

**Chronological ordering is an explicit contract (intentional contract change):** the resulting position set is sorted ascending by `fixTime` (parsed, same tie-break rules as `selectLatest`: greater `id` on equal/null timestamps) before building BOTH `path` and `points` from that same sorted list. Do not rely on upstream ordering — `TRACKER_PROXY_BASE_URL` may point to a server that returns unordered results (this fork's own `PositionUtil` orders by `fixTime`, but that is not a contract). This can change `path` order vs the old behavior for unordered upstreams; record it as an intentional change, not a regression.

- [ ] **Step 5: Run tests to verify they pass**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsServiceHistoryTest" --tests "org.traccar.api.resource.tracker.TrackerHistorySerializationTest"`
Expected: PASS.

- [ ] **Step 6: Commit**

```powershell
git add src/main/java/org/traccar/api/resource/tracker/TrackerHistoryPoint.java src/main/java/org/traccar/api/resource/tracker/TrackerHistory.java src/main/java/org/traccar/api/resource/tracker/TrackerGpsService.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsServiceHistoryTest.java src/test/java/org/traccar/api/resource/tracker/TrackerHistorySerializationTest.java
git commit -m "feat: history points with curated position attributes"
```

---

### Task 6: POI params on get-by-id endpoint

**Files:**
- Modify: `main/org/traccar/api/resource/tracker/TrackerGpsResource.java` (`getByGpsId`)
- Test: `test/org/traccar/api/resource/tracker/TrackerGpsResourceByGpsIdTest.java`

**Interfaces:**
- Consumes: `service.fetch(...)` (unchanged signature).
- Produces: `getByGpsId(String gpsId, String startDt, String endDt, String isRealtime, String poiLat, String poiLong, String poiRadius, String authorization, String forwardedFor, String realIp)` — new method signature (query params added after `isRealtime`).

- [ ] **Step 1: Update existing tests and add pass-through test**

Replace the contents of `TrackerGpsResourceByGpsIdTest.java` with:

```java
package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import jakarta.ws.rs.core.Response;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TrackerGpsResourceByGpsIdTest {

    private static final String IMEI = "860350042979672";
    private static final String AUTH = "Bearer test-token";

    @Test
    void getByGpsIdWithoutRealtimeDelegatesAsRangeMode() {
        TrackerGpsService service = mock(TrackerGpsService.class);
        TrackerGpsResult ok = TrackerGpsResult.ok(
                List.of(), TrackerGpsService.RateLimitDecision.allowed(9, 0L));
        when(service.fetch(eq(AUTH), eq(IMEI), eq("2026-06-01"), eq("2026-06-02"),
                eq(false), any(), any(), any(), any())).thenReturn(ok);

        TrackerGpsResource resource = new TrackerGpsResource(service);

        Response response = resource.getByGpsId(IMEI, "2026-06-01", "2026-06-02", null,
                null, null, null, AUTH, null, null);

        assertEquals(200, response.getStatus());
        verify(service).fetch(eq(AUTH), eq(IMEI), eq("2026-06-01"), eq("2026-06-02"),
                eq(false), isNull(), isNull(), isNull(), eq("anonymous"));
    }

    @Test
    void getByGpsIdRealtimeDelegatesToFetch() {
        TrackerGpsService service = mock(TrackerGpsService.class);
        TrackerGpsResult ok = TrackerGpsResult.ok(
                List.of(), TrackerGpsService.RateLimitDecision.allowed(9, 0L));
        when(service.fetch(eq(AUTH), eq(IMEI), any(), any(),
                eq(true), any(), any(), any(), any())).thenReturn(ok);

        TrackerGpsResource resource = new TrackerGpsResource(service);

        Response response = resource.getByGpsId(IMEI, null, null, "true",
                null, null, null, AUTH, null, null);

        assertEquals(200, response.getStatus());
        verify(service).fetch(eq(AUTH), eq(IMEI), isNull(), isNull(),
                eq(true), isNull(), isNull(), isNull(), eq("anonymous"));
    }

    @Test
    void getByGpsIdForwardsPoiParams() {
        TrackerGpsService service = mock(TrackerGpsService.class);
        TrackerGpsResult ok = TrackerGpsResult.ok(
                List.of(), TrackerGpsService.RateLimitDecision.allowed(9, 0L));
        when(service.fetch(eq(AUTH), eq(IMEI), isNull(), isNull(),
                eq(true), eq("-7.0"), eq("110.0"), eq("300"), any())).thenReturn(ok);

        TrackerGpsResource resource = new TrackerGpsResource(service);

        Response response = resource.getByGpsId(IMEI, null, null, "true",
                "-7.0", "110.0", "300", AUTH, null, null);

        assertEquals(200, response.getStatus());
        verify(service).fetch(eq(AUTH), eq(IMEI), isNull(), isNull(),
                eq(true), eq("-7.0"), eq("110.0"), eq("300"), eq("anonymous"));
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsResourceByGpsIdTest"`
Expected: COMPILATION FAIL — `getByGpsId` has 7 parameters, tests pass 10.

- [ ] **Step 3: Add the query params**

In `TrackerGpsResource.java`, replace `getByGpsId` with:

```java
    @GET
    @Path("/gps/{gpsId}")
    public Response getByGpsId(
            @PathParam("gpsId") String gpsId,
            @QueryParam("start_dt") String startDt,
            @QueryParam("end_dt") String endDt,
            @QueryParam("is_realtime") String isRealtime,
            @QueryParam("poi_lat") String poiLat,
            @QueryParam("poi_long") String poiLong,
            @QueryParam("poi_radius") String poiRadius,
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Forwarded-For") String forwardedFor,
            @HeaderParam("X-Real-IP") String realIp) {
        return handleTracking(authorization, gpsId, startDt, endDt, isRealtime,
                poiLat, poiLong, poiRadius, forwardedFor, realIp);
    }
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.TrackerGpsResourceByGpsIdTest" --tests "org.traccar.api.resource.tracker.TrackerGpsResourcePoiParamTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add src/main/java/org/traccar/api/resource/tracker/TrackerGpsResource.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsResourceByGpsIdTest.java
git commit -m "feat: poi params on get-by-id tracking endpoint"
```

---

### Task 7: Regression guards + full suite

**Files:**
- Test: `test/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeTest.java` (append), `test/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeGetAllTest.java` (append)

**Interfaces:**
- Consumes: everything built in Tasks 1-6.
- Produces: regression assertions only (no production changes).

- [ ] **Step 1: Add regression tests**

Append to `TrackerGpsServiceRealtimeTest.java` (helpers `posWithTime`, `device` already exist there):

```java
    @Test
    void requiredAttributesPresentOnRealtimePosition() throws Exception {
        TraccarPositionDto p = posWithTime(10, -7.0, 110.0, "2026-06-01T03:00:00Z");
        p.setValid(true);
        p.setAttributes(java.util.Map.of("batteryLevel", 80, "motion", false));
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(p));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        TrackerGpsAttributes a = r.getBody().getData().get(0).getAttributes();
        assertEquals("Truk 1", a.getDeviceName());
        assertTrue(a.isGpsValid());
        assertEquals(Integer.valueOf(80), a.getTrackerBattery());
        assertTrue(a.isParking());
    }
```

Add `import static org.junit.jupiter.api.Assertions.assertTrue;` to the class imports if missing.

Append to `TrackerGpsServiceRealtimeGetAllTest.java`:

```java
    @Test
    void realtimeRangeModeStillValidatesDates() {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A", null, null, false, null, null, null, "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }
```

`poi_id` contract note (F-05): the original requirement only states `poi_id` is replaced by `poi_lat`/`poi_long`; it does not specify that a legacy `poi_id` query param must be rejected or ignored with a specific status. The resource declares no `poi_id` parameter, so JAX-RS silently drops unknown query params — that is the current contract and it is unchanged by this plan. Do NOT encode a fake 404 by passing `poi_id=123` as an IMEI. Contract documentation: `poi_id` is no longer consumed by any endpoint; no legacy-compat behavior is specified; if product later wants an explicit 400 for unknown legacy params, that is a new contract decision requiring its own spec.

- [ ] **Step 2: Run the full tracker test suite**

Run: `.\gradlew.bat test --tests "org.traccar.api.resource.tracker.*"`
Expected: PASS — all 11 test classes green (10 existing classes incl. new `TrackerGpsServiceRealtimeGetAllTest` and `TrackerGpsServiceRealtimePoiTest`).

- [ ] **Step 3: Commit**

```powershell
git add src/test/java/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeTest.java src/test/java/org/traccar/api/resource/tracker/TrackerGpsServiceRealtimeGetAllTest.java
git commit -m "test: requirement regression guards for tracker gps api"
```

---

## Task Dependency Notes

- Task 2 (POI fields) must precede Task 4 (annotation uses the setters).
- Task 3 (select-latest, loop restructure) must precede Task 4 (annotation hooks into the realtime branch).
- Tasks 1, 5, 6 are independent of each other but Tasks 5/6 touch `TrackerGpsService.java`/tests also touched elsewhere — execute sequentially in numbered order to avoid conflicts.
- Final verification (Task 7 Step 2) must run the whole `org.traccar.api.resource.tracker.*` suite.
