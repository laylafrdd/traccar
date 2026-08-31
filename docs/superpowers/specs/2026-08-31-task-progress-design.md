# Design Spec: Task Progress Automation

**Date:** 2026-08-31
**Status:** Approved (pending user spec review)
**Approach:** Backend position processing with WebSocket updates and frontend resync

## 1. Goal

Complete the existing Task feature so active tasks automatically progress when their assigned vehicle reaches its next waypoint. The backend remains the source of truth; the frontend displays progress in realtime and resynchronizes after connection changes.

## 2. Scope

### In scope

- Validate Task data on the backend and frontend.
- Enforce permission checks on custom Task endpoints.
- Initialize and maintain `waypointStatus`.
- Process waypoints sequentially.
- Process only tasks with status `IN_PROGRESS`.
- Calculate distance using the existing `DistanceCalculator`.
- Automatically complete a task after its final waypoint is reached.
- Add a Cancel action to the frontend.
- Publish Task progress changes through the existing WebSocket infrastructure.
- Update the Task page from WebSocket events and resync with `GET /api/tasks` after reconnect.
- Fix the delete refresh callback.
- Add backend tests for validation, permissions, distance, ordering, and status transitions.

### Out of scope

- Flexible or unordered waypoint mode.
- External notifications such as email, WhatsApp, Telegram, or SMS.
- Road routing through a routing provider.
- Assignment of Tasks to additional users/operators.
- Historical audit tables for every position evaluation.

## 3. Status Rules

Allowed transitions are:

```text
PENDING -> IN_PROGRESS
PENDING -> CANCELLED
IN_PROGRESS -> COMPLETED
IN_PROGRESS -> CANCELLED
```

`COMPLETED` and `CANCELLED` are final states. GPS monitoring applies only to `IN_PROGRESS` tasks. Start, complete, cancel, and waypoint operations must verify both Task permission and a valid state transition.

## 4. Data Model

`waypoints` remains the JSON array of coordinates. `waypointStatus` becomes a JSON array with one entry per waypoint, initialized when a Task is created or its waypoint list changes:

```json
[
  {"reached": false},
  {"reached": false}
]
```

When a waypoint is reached, its entry becomes:

```json
{"reached": true, "reachedAt": 1756632000000}
```

Existing reached entries must be preserved when updating a Task where possible. Invalid or mismatched persisted status data must be normalized safely before processing. The active waypoint is the first status entry whose `reached` value is false.

## 5. Backend Architecture

Create a focused `TaskProgressManager` service and invoke it from the existing position-processing pipeline after a valid position is available. Do not put continuous GPS processing in `TaskResource`.

```text
Position received
  -> existing position pipeline
  -> TaskProgressManager
  -> find active Task by deviceId
  -> filter IN_PROGRESS
  -> find first unreached waypoint
  -> DistanceCalculator.distance
  -> update status and persist
  -> publish taskUpdate event
```

For each position, the manager will:

1. Ignore invalid coordinates and tasks without usable waypoints.
2. Find active Tasks for the position's device.
3. Read the first unreached waypoint only.
4. Mark it reached when distance is less than or equal to `reachRadius`.
5. Store the position time, or the server time when position time is unavailable, as `reachedAt`.
6. Set `COMPLETED` and `completedAt` when the final waypoint is reached.
7. Persist the complete Task update before publishing an event.

Updates must avoid duplicate advancement when position processing overlaps. The implementation should use the repository's existing storage/update or synchronization patterns rather than introducing a separate database technology.

## 6. API and Security

Keep the existing CRUD endpoints and custom endpoints, adding validation and explicit permission checks to:

```text
POST /api/tasks/{id}/start
POST /api/tasks/{id}/complete
POST /api/tasks/{id}/cancel
POST /api/tasks/{id}/waypoints/{index}/reached
```

The manual waypoint endpoint must enforce sequential order, so an index other than the first unreached waypoint is rejected. Task creation and updates must reject invalid device access, malformed waypoint JSON, empty waypoint lists, invalid coordinates, non-positive radius, and unsupported statuses. Client-supplied server-managed fields such as creator and completion timestamps must not override backend state.

## 7. WebSocket Events

After a successful persisted progress update, publish a Task event through the existing WebSocket delivery mechanism:

```json
{
  "type": "taskUpdate",
  "taskId": 15,
  "deviceId": 8,
  "status": "IN_PROGRESS",
  "waypointIndex": 1,
  "waypointsReached": 2,
  "waypointsTotal": 4,
  "reachedAt": 1756632000000
}
```

The event must be delivered only to clients authorized to view the Task. The event is an optimization, not the durable source of truth.

## 8. Frontend Behavior

`TasksPage` will subscribe to Task update events using the existing WebSocket client pattern. On an authorized `taskUpdate`, it will update the matching Task card and display progress such as `2 / 4 waypoint tercapai`. On initial load, after create/edit/status actions, and after WebSocket reconnect, it will fetch `GET /api/tasks`.

The UI will add Cancel for `PENDING` and `IN_PROGRESS` Tasks. Completed and cancelled Tasks will not expose actions that create an invalid transition. Waypoint rendering will combine `waypoints` with `waypointStatus` so the displayed reached state is consistent with backend data.

`CollectionActions` will receive the reload callback required after deletion.

## 9. Error Handling

- Invalid API input returns the repository's standard client error response.
- Permission failures remain indistinguishable from other unauthorized object operations according to existing API conventions.
- A failed Task update must not publish a WebSocket event.
- A dropped WebSocket connection triggers a full Task resync on reconnect.
- GPS positions with invalid or missing coordinates are ignored for progress.
- A missing device, malformed persisted waypoint data, or invalid radius is logged according to existing server logging conventions and does not interrupt position processing for other devices.

## 10. Testing and Acceptance Criteria

Backend tests must cover:

- New Tasks initialize one status entry per waypoint.
- Positions outside the radius do not change progress.
- Positions inside the radius mark only the active waypoint.
- A later waypoint cannot be reached before an earlier one.
- The final waypoint sets `COMPLETED` and `completedAt`.
- Non-`IN_PROGRESS` Tasks are ignored by GPS processing.
- Invalid coordinates, radius, waypoint JSON, and status transitions are rejected.
- Unauthorized users cannot invoke custom Task operations.
- Events are published only after persistence succeeds.

Frontend verification must cover:

- Cancel action calls the correct endpoint and refreshes the list.
- Task cards update from a `taskUpdate` event.
- Reconnect triggers a full Task fetch.
- Progress and reached markers use `waypointStatus`.
- Delete refreshes the list without an undefined callback error.

The implementation is accepted when an active Task advances one waypoint at a time from incoming GPS positions, reaches `COMPLETED` automatically at the final waypoint, and authorized operators see the update without manually refreshing the page.
