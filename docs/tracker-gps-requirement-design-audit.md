# Audit — Tracker GPS Requirement & Design Review

**Source reviewed:** `2026-09-17-tracker-gps-requirement-gaps-design.md`  
**Review scope:** Requirement/design only. No codebase inspection was performed.  
**Review date:** 2026-09-17

## Summary

The proposed design is directionally reasonable, but it is not fully implementation-ready yet.

The main concerns are API-contract semantics rather than implementation structure:

1. The design claims to be backward compatible, but it introduces observable behavior changes.
2. POI has different semantics between realtime and non-realtime flows.
3. `poi_inside` can be misclassified if it is calculated from the rounded `poi_distance`.
4. "Latest realtime position" is underspecified.
5. No-position semantics are clear for a single device, but unclear for get-all realtime.
6. History `points` lacks explicit ordering, empty-result, and correspondence invariants.
7. Some original requirements are not represented in the proposed regression tests.

The first four items should be resolved before implementation.

---

## Findings

### A-01 — "Backward compatible" is not fully accurate

**Severity:** High

The design describes the change as:

> additive, minimal, backward compatible

However, at least two externally observable behaviors change:

- realtime with no position changes from an empty result to HTTP 404;
- realtime + POI no longer filters out an outside-radius position, and instead always returns the latest position with POI metadata.

These may be desirable changes, but they are still contract changes.

### Recommendation

Change the wording to something like:

> Additive where possible, with two intentional realtime behavior changes:
> 1. no-position realtime requests return 404;
> 2. realtime POI is informational rather than filtering.

Also ensure consumers are known to tolerate these changes.

---

### A-02 — POI means different things in realtime and non-realtime modes

**Severity:** High

Current proposed semantics:

- non-realtime + POI: POI acts as a spatial filter;
- realtime + POI: POI does **not** filter; instead it annotates the latest position using `poi_distance` and `poi_inside`.

This means the same query parameters have two different meanings depending on `is_realtime`.

That can be acceptable, but it must be treated as an explicit API contract decision rather than an implementation detail.

### Recommendation

Document the behavior directly:

| Mode | POI behavior |
|---|---|
| `is_realtime=false` | Filter positions by radius |
| `is_realtime=true` | Do not filter; annotate latest position with POI relationship |

Add contract tests for both modes.

---

### A-03 — `poi_inside` can be wrong at the boundary

**Severity:** High

The design says:

- `poi_distance` is an integer meter value obtained by rounding haversine distance;
- `poi_inside = poi_distance <= radius`.

If the true distance is `500.49 m` and the radius is `500 m`, rounding produces `500`, causing the point to be incorrectly classified as inside.

### Recommendation

Keep raw and presentation values separate:

```text
rawDistanceMeters = haversine(...)
poi_inside = rawDistanceMeters <= radius
poi_distance = round(rawDistanceMeters)
```

`poi_inside` must be computed from the unrounded distance.

---

### A-04 — Definition of "latest position" is incomplete

**Severity:** High

The design says realtime positions will be sorted by `fixTime` ascending and the last item selected.

Missing contract details:

- Is `fixTime` definitively the field that represents "latest"?
- What happens when `fixTime` is null?
- What happens when multiple positions have the same `fixTime`?
- Is there a deterministic tie-breaker?
- Could another timestamp represent arrival time or device time differently?

The requirement is "posisi terakhir", while the design silently equates that with maximum `fixTime`.

### Recommendation

Define this as a contract invariant, for example:

> Latest realtime position is the valid position with the greatest `fixTime`. Positions without `fixTime` are handled as `<defined behavior>`. Equal timestamps are resolved using `<defined tie-breaker>`.

Also describe the operation as "select latest position" rather than "sort then take last". Sorting is an implementation choice.

---

### A-05 — Get-all realtime no-position behavior is unclear

**Severity:** High

The original requirement applies to get-all and get-by-id.

The design defines:

> Device belum memiliki data posisi: `<imei>`

for realtime requests with no position.

That maps naturally to a single-device endpoint, but not necessarily to get-all.

Unclear cases include:

- get-all realtime where no devices have positions;
- get-all realtime where some devices have positions and others do not;
- whether the expected "1 index array" applies globally or per requested device.

### Recommendation

Define the response semantics separately for:

1. realtime get-by-id;
2. realtime get-all.

For get-all, specify whether the response represents:

- one latest position globally;
- one latest position per device;
- or something else.

Then define partial/no-data behavior explicitly.

---

### A-06 — History `points` ordering is not defined

**Severity:** Medium

The design specifies JSON property order:

```text
path, start_point, end_point, points
```

but does not define the ordering of `points` themselves.

The chronological ordering is more important than JSON property order.

### Recommendation

Define invariants such as:

- `points` are ordered ascending by the authoritative position timestamp;
- `start_point` corresponds to the first resulting position;
- `end_point` corresponds to the last resulting position;
- if `path` and `points` represent the same filtered position set, their indexes correspond.

---

### A-07 — Empty history behavior is incomplete

**Severity:** Medium

The design explicitly says `points` may be empty, but does not define the complete empty-history representation.

Undefined:

- `path`
- `start_point`
- `end_point`
- `points`

### Recommendation

Specify an explicit empty-result contract.

Example:

```json
{
  "path": [],
  "start_point": null,
  "end_point": null,
  "points": []
}
```

The exact representation should follow the existing public contract, but it needs to be written down.

---

### A-08 — History response size may increase substantially

**Severity:** Medium

History currently exposes geometric information. The new design adds a full `points` entry per historical position containing:

- timestamp;
- latitude;
- longitude;
- attributes.

If `path` still represents every position, much of the positional information is effectively duplicated.

Long time ranges or high-frequency devices may therefore produce significantly larger responses.

### Recommendation

Confirm at least one of the following:

- expected history ranges are naturally bounded;
- there is already an upstream/downstream position limit;
- payload growth is acceptable;
- a point/range limit is required.

At minimum, add a large-history test or document the accepted constraint.

---

### A-09 — "Minimal attributes" and transformer reuse may conflict

**Severity:** Medium

The requirement says history should include, at minimum:

- `device_name`
- `gps_valid`
- `tracker_battery`
- `is_parking`

The design proposes reusing the existing position transformer so attributes become identical to get-all/get-by-id.

If that transformer produces substantially more fields than these four, history payload growth may exceed the stated "seminimal mungkin" goal.

### Recommendation

Clarify whether the contract is:

1. "at least these four fields, full existing attributes are acceptable", or
2. "only these fields should be exposed for history unless required otherwise".

If full transformer reuse is intentional, document it as a deliberate consistency tradeoff.

---

### A-10 — Missing/null behavior is only defined for battery

**Severity:** Medium

The design says `tracker_battery` may be null when the upstream system does not provide a battery level.

Equivalent behavior is not defined for:

- `device_name`
- `gps_valid`
- `is_parking`

This matters especially for booleans, where `false` and "unknown" are semantically different.

### Recommendation

Define nullability/serialization rules for every required attribute.

Example matrix:

| Field | Missing source value |
|---|---|
| `device_name` | null / omitted / fallback |
| `gps_valid` | null / false / omitted |
| `tracker_battery` | null |
| `is_parking` | null / false / omitted |

Do not silently convert unknown booleans to `false` unless that is the intended domain meaning.

---

### A-11 — POI validation matrix is incomplete

**Severity:** Medium

The design defines:

- `poi_lat` and `poi_long` must be supplied together;
- radius must be numeric and `> 0`;
- default radius is `500 m`.

Cases not explicitly documented:

- `poi_radius` supplied without coordinates;
- valid latitude range;
- valid longitude range;
- `NaN`;
- positive/negative infinity;
- whether decimal radii are accepted;
- zero;
- extreme but syntactically valid radius values.

### Recommendation

Add a POI validation truth table or acceptance-test matrix.

At minimum:

```text
lat only                 -> 400
long only                -> 400
radius only              -> defined behavior
lat + long               -> radius defaults to 500
lat + long + valid radius-> accepted
radius <= 0              -> 400
lat outside range        -> 400
long outside range       -> 400
NaN / infinity           -> 400
```

---

### A-12 — Error-handling wording contradicts other rules

**Severity:** Medium

The document states:

> Realtime + POI: ... selalu 200 dengan 1 index

but elsewhere it says:

- invalid POI is 400;
- device without a position is 404.

Therefore realtime + POI is not literally always 200.

### Recommendation

Replace with precise wording:

> Given valid POI parameters and an existing realtime position, being outside the POI radius does not cause filtering or a 404; the endpoint returns the one latest position with `poi_inside=false`.

---

### A-13 — Original requirement coverage is incomplete in testing

**Severity:** Medium

The source requirement includes:

- `poi_id` replaced by `poi_lat` and `poi_long`;
- `start_dt` and `end_dt` optional when `is_realtime=true`;
- realtime may return an old last-known position;
- realtime must return one index;
- required attributes.

The proposed tests focus primarily on the newly identified implementation gaps.

Missing explicit regression coverage includes:

- `start_dt` and `end_dt` omitted for realtime;
- date validation retained for non-realtime;
- stale realtime position still returned;
- `poi_id` no longer used/accepted according to the intended public contract;
- required standard attributes remain present on get-all/get-by-id.

### Recommendation

Add a "requirements regression" test group distinct from the new-gap tests.

---

### A-14 — Stale realtime behavior deserves an explicit test

**Severity:** Medium

The requirement explicitly says realtime means "last known position", which may be several seconds or even an hour old.

That means realtime does **not** imply freshness.

A future developer may otherwise introduce a freshness cutoff and accidentally violate the requirement.

### Recommendation

Add a test:

> Given the latest position is old but still the most recent known position, realtime returns it successfully.

If age/freshness metadata exists, it may be exposed separately, but it should not silently cause filtering unless the requirement changes.

---

### A-15 — Coordinate precision used for POI calculation is unspecified

**Severity:** Medium

Serialized coordinates are documented as six-decimal strings.

It is unclear whether POI distance should be computed using:

- raw upstream coordinate precision; or
- the six-decimal serialized coordinates.

Using serialized values introduces unnecessary quantization before the haversine calculation.

### Recommendation

Specify:

> Distance calculations use raw numeric upstream coordinates. Formatting to six decimal places is presentation-only.

---

### A-16 — JSON property ordering test may be unnecessarily brittle

**Severity:** Low

The design requires testing property order:

```text
path, start_point, end_point, points
```

Unless a known consumer relies on textual JSON ordering, this is usually not semantically meaningful.

It may turn harmless serializer/DTO changes into failing tests.

### Recommendation

Only retain the property-order requirement if there is a concrete consumer dependency.

Otherwise test field presence and semantics instead.

---

## Recommended Realtime + POI Pipeline

To prevent accidental filtering before the latest-position selection, define the flow explicitly:

1. Validate POI parameters.
2. Fetch realtime positions without applying the POI radius filter.
3. Select exactly one latest position using the documented timestamp rule.
4. If no position exists, apply the endpoint-specific no-position contract.
5. Calculate the raw haversine distance from the selected position to the POI center.
6. Set:
   - `poi_inside = rawDistance <= radius`
   - `poi_distance = round(rawDistance)`
7. Return the one-element response array.

This ordering should be represented in tests.

---

## Recommended History Invariants

The design should explicitly state:

1. `points` uses the same filtered source position set as the corresponding history geometry.
2. `points` is ordered chronologically.
3. If index correspondence is intended, `points[i]` and `path[i]` represent the same source position.
4. `start_point` represents the first resulting source position.
5. `end_point` represents the last resulting source position.
6. Empty history representation is explicitly defined.
7. Attribute nullability is explicitly defined.
8. Coordinate formatting is presentation-only; calculations use raw numeric values.

---

## Recommended Requirement Traceability Section

Add a section such as:

### Existing behavior verified and must not regress

- `poi_id` has been replaced according to the agreed API contract.
- `poi_lat` + `poi_long` already work on get-all.
- `start_dt` and `end_dt` are optional when `is_realtime=true`.
- non-realtime requests retain the existing date-range validation.
- get-all/get-by-id expose the required standard attributes.
- realtime returns the last known position even when it is stale.
- non-realtime/history POI filtering behavior remains unchanged.

This makes it clear which requirements are newly implemented and which were already satisfied but require regression protection.

---

## Blocking Decisions Before Implementation

The following questions should be answered before coding:

### 1. What exactly defines "latest"?

Specify:

- authoritative timestamp field;
- null handling;
- duplicate timestamp behavior;
- deterministic tie-breaker.

### 2. What is the realtime get-all response model?

Clarify whether "1 index array" means:

- one position globally;
- one per device;
- or another aggregation.

Also define partial/no-position behavior.

### 3. Is dual POI semantics intentional?

Confirm explicitly:

- non-realtime POI = filter;
- realtime POI = annotation only.

### 4. How is POI boundary classification calculated?

`poi_inside` should use unrounded distance.

### 5. What are history ordering and empty-result invariants?

Define these before DTO/service behavior is implemented.

### 6. Is history payload growth acceptable?

Confirm expected maximum history volume or existing constraints.

---

## Suggested Test Additions

### Realtime

- multiple upstream positions -> exactly one latest position;
- equal latest timestamps -> deterministic tie-break behavior;
- null timestamp -> defined behavior;
- stale latest position -> still returned;
- no position on get-by-id -> agreed 404 contract;
- get-all with zero positions -> explicitly defined behavior;
- get-all with some devices missing positions -> explicitly defined behavior.

### Realtime + POI

- inside radius;
- outside radius;
- exactly on radius;
- raw distance just above radius but rounded down -> `poi_inside=false`;
- invalid POI -> 400;
- valid POI + no position -> agreed no-position behavior;
- confirms radius filtering is not applied before latest-position selection.

### POI validation

- lat only;
- long only;
- radius only;
- lat + long with default radius;
- zero radius;
- negative radius;
- invalid coordinate ranges;
- NaN/infinity;
- decimal radius if supported.

### History

- `points` count matches intended resulting position set;
- chronological ordering;
- `path`/`points` correspondence if guaranteed;
- `start_point`/`end_point` consistency;
- empty history contract;
- required attribute nullability;
- large result/payload behavior.

### Requirement regression

- realtime works without `start_dt` and `end_dt`;
- non-realtime still enforces expected range rules;
- old last-known realtime position is returned;
- required standard attributes remain present;
- `poi_id` replacement remains consistent with the agreed public API.

---

## Final Assessment

The core design is viable, but several behaviors are currently implicit or internally inconsistent.

The main issues to resolve before implementation are:

1. define "latest" precisely;
2. define realtime get-all cardinality/no-position behavior;
3. explicitly approve the different POI semantics between realtime and non-realtime;
4. calculate `poi_inside` using unrounded distance;
5. define history ordering and empty-result invariants.

Once those are settled, the remaining findings are mostly specification hardening and regression-test coverage rather than architectural blockers.
