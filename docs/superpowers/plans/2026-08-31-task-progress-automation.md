# Task Progress Automation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Automatically advance active vehicle Tasks through sequential waypoints from incoming GPS positions and show persisted progress in the Task page in realtime.

**Architecture:** Keep `TaskResource` responsible for authenticated API operations and add a focused `TaskProgressManager` to the existing per-device position pipeline. Persist `waypointStatus` before publishing a `taskUpdate` through the existing `ConnectionManager` WebSocket listener path; the Task page consumes those events and performs a full fetch after socket reconnect.

**Tech Stack:** Java 21 backend, Traccar `Storage`/Guice/Netty processing pipeline, Jackson JSON, JUnit 5 and Mockito, React 19, Redux Toolkit, existing Jetty WebSocket client/server path, ESLint/Vite.

## Global Constraints

- Waypoints are processed sequentially; unordered/flexible mode is out of scope.
- GPS monitoring applies only to Tasks with status `IN_PROGRESS`.
- `COMPLETED` and `CANCELLED` are final states.
- Backend validation and permission checks are authoritative.
- `DistanceCalculator.distance` is the distance implementation.
- External notifications are out of scope.
- Do not introduce a second WebSocket connection or a scheduler for GPS evaluation.
- Do not modify unrelated existing worktree changes.

---

## File Map

- Create: `src/main/java/org/traccar/task/TaskProgressManager.java` — parse, validate, evaluate, persist, and publish progress for one incoming `Position`.
- Create: `src/test/java/org/traccar/task/TaskProgressManagerTest.java` — isolated sequential-distance and completion tests.
- Modify: `src/main/java/org/traccar/ProcessingHandler.java` — invoke progress processing in the existing position pipeline after valid handlers run.
- Modify: `src/main/java/org/traccar/api/resource/TaskResource.java` — validation, state transitions, permission checks, waypoint initialization, and shared update behavior.
- Modify: `src/main/java/org/traccar/api/AsyncSocket.java` — serialize and send authorized Task updates.
- Modify: `src/main/java/org/traccar/session/ConnectionManager.java` — expose Task update delivery through the existing per-user listener mechanism.
- Modify: `src/main/java/org/traccar/api/AsyncSocketServlet.java` — no new endpoint; verify existing authenticated socket construction remains the sole socket path.
- Modify: `traccar-web/src/SocketController.jsx` — dispatch incoming `tasks` payloads and resync Task data after reconnect.
- Modify: `traccar-web/src/store/tasks.js` — normalize Task collection and expose event update/remove/refresh reducers while preserving waypoint-edit state.
- Modify: `traccar-web/src/tasks/TasksPage.jsx` — use Task store or synchronized local state, render progress, and add Cancel action.
- Modify: `traccar-web/src/tasks/TaskDialog.jsx` — client validation and payload filtering for editable fields.
- Modify: `traccar-web/src/settings/components/CollectionActions.jsx` or its call site — ensure delete receives a defined reload callback.
- Modify: `traccar-web/src/resources/l10n/en.json` and applicable locale files — add labels for cancel and waypoint progress if the project requires translated strings.

## Interfaces

The backend manager will expose one injected entry point:

```java
public void process(Position position) throws StorageException;
```

The WebSocket update contract will be a top-level collection matching existing socket messages:

```json
{
  "tasks": [
    {
      "id": 15,
      "deviceId": 8,
      "status": "IN_PROGRESS",
      "waypointStatus": "[{\"reached\":true,\"reachedAt\":1756632000000}]"
    }
  ]
}
```

Sending the complete persisted Task avoids divergent frontend state and lets the existing Redux `update` reducer handle both manual and automatic updates. Only users with permission for that Task receive the event.

### Task 1: Define Testable Progress Rules

**Files:**
- Create: `src/test/java/org/traccar/task/TaskProgressManagerTest.java`
- Create: `src/main/java/org/traccar/task/TaskProgressManager.java`

**Interfaces:**
- Consumes: `Storage`, `Position`, `Task`, `ObjectMapper`, and a Task-update publisher abstraction.
- Produces: `TaskProgressManager.process(Position)` and small package-private parsing/evaluation methods that can be tested without a live database.

- [ ] **Step 1: Inspect test/build conventions and choose the existing injectable publisher type.**

Run:

```powershell
rg "interface UpdateListener|onUpdate.*\(" src/main/java/org/traccar/session/ConnectionManager.java src/main/java/org/traccar
rg "testImplementation|mockito|junit" build.gradle* gradle
```

Expected: confirm the existing `ConnectionManager.UpdateListener` shape and available Mockito/JUnit dependencies before writing constructor signatures.

- [ ] **Step 2: Write failing tests for sequential evaluation.**

Tests must create a Task with two waypoints and assert:

```java
assertFalse(status(task, 0).reached());
assertFalse(status(task, 1).reached());

// Position is inside waypoint 2 but not waypoint 1.
manager.evaluate(task, positionNearSecond);
assertFalse(status(task, 0).reached());
assertFalse(status(task, 1).reached());

manager.evaluate(task, positionNearFirst);
assertTrue(status(task, 0).reached());
assertFalse(status(task, 1).reached());
```

Also cover outside-radius, final-waypoint completion, non-`IN_PROGRESS` ignore, invalid coordinates, and preservation of `reachedAt`.

- [ ] **Step 3: Run the focused test and verify it fails for the intended missing behavior.**

Run:

```powershell
./gradlew test --tests org.traccar.task.TaskProgressManagerTest
```

Expected: FAIL because `TaskProgressManager` and its evaluation contract are not implemented.

- [ ] **Step 4: Implement the minimal pure sequential evaluator.**

Use `DistanceCalculator.distance(latitude, longitude, waypointLatitude, waypointLongitude)`, select only the first unreached entry, require `distance <= reachRadius`, and transition to `COMPLETED` only when the newly reached entry is the final one. Reject malformed coordinates and non-positive radius without mutating the Task.

- [ ] **Step 5: Run the focused test and verify it passes.**

Run:

```powershell
./gradlew test --tests org.traccar.task.TaskProgressManagerTest
```

Expected: PASS for all pure evaluation cases.

- [ ] **Step 6: Commit the isolated progress rules.**

```powershell
git add src/main/java/org/traccar/task/TaskProgressManager.java src/test/java/org/traccar/task/TaskProgressManagerTest.java
git commit -m "feat: add sequential task progress rules"
```

### Task 2: Integrate GPS Processing and Persistence

**Files:**
- Modify: `src/main/java/org/traccar/ProcessingHandler.java`
- Modify: `src/main/java/org/traccar/task/TaskProgressManager.java`
- Test: `src/test/java/org/traccar/task/TaskProgressManagerTest.java`

**Interfaces:**
- Consumes: `TaskProgressManager.process(Position)` from Task 1.
- Produces: one progress evaluation for each unfiltered, fully processed position; persistence occurs before publication.

- [ ] **Step 1: Add failing persistence tests with mocked Storage.**

Verify that a matching `IN_PROGRESS` Task is queried by `deviceId`, updated once when its active waypoint is reached, and not updated for an outside-radius position or a non-active Task. Verify that an update failure does not invoke the publisher.

- [ ] **Step 2: Run the focused test and verify the persistence assertions fail.**

```powershell
./gradlew test --tests org.traccar.task.TaskProgressManagerTest
```

Expected: FAIL on missing storage integration.

- [ ] **Step 3: Implement Task lookup and normalization.**

Query Tasks with `Condition.Equals("deviceId", position.getDeviceId())`, filter `IN_PROGRESS`, parse `waypoints`, normalize a missing or mismatched `waypointStatus` to one false entry per coordinate, and update only the changed Task columns. Preserve already reached entries when lengths match. Use the existing storage API and log malformed persisted rows without aborting other processing.

- [ ] **Step 4: Integrate the manager into `ProcessingHandler`.**

Inject `TaskProgressManager`, invoke it after position handlers complete and before event/post-processing continues, and ensure a `StorageException` is logged rather than stopping the per-device position queue. Keep the existing ordering and callback continuation intact.

- [ ] **Step 5: Run backend tests and compile.**

```powershell
./gradlew test --tests org.traccar.task.TaskProgressManagerTest
./gradlew compileJava
```

Expected: focused tests PASS and Java compilation PASS.

- [ ] **Step 6: Commit GPS integration.**

```powershell
git add src/main/java/org/traccar/ProcessingHandler.java src/main/java/org/traccar/task/TaskProgressManager.java src/test/java/org/traccar/task/TaskProgressManagerTest.java
git commit -m "feat: advance tasks from incoming positions"
```

### Task 3: Harden Task API, Validation, and State Transitions

**Files:**
- Modify: `src/main/java/org/traccar/api/resource/TaskResource.java`
- Modify: `src/main/java/org/traccar/model/Task.java` only if reusable validation/status helpers belong there.
- Create or modify: `src/test/java/org/traccar/api/resource/TaskResourceTest.java` according to existing API test conventions.

**Interfaces:**
- Consumes: existing `PermissionsService`, `Storage`, and Task model.
- Produces: validated CRUD/custom Task operations with explicit permission checks and sequential manual waypoint advancement.

- [ ] **Step 1: Write failing API tests for permissions and transitions.**

Cover these exact cases:

```text
start: PENDING -> IN_PROGRESS succeeds
start: IN_PROGRESS/COMPLETED/CANCELLED fails
complete: IN_PROGRESS -> COMPLETED succeeds
cancel: PENDING or IN_PROGRESS -> CANCELLED succeeds
complete/cancel: COMPLETED or CANCELLED fails
manual reached: only first unreached index succeeds
manual reached: later index fails
unauthorized custom operation fails
```

Add input tests for empty waypoint arrays, malformed JSON, invalid latitude/longitude, non-positive radius, unsupported status, and attempts to overwrite `createdBy`, `createdAt`, or `completedAt`.

- [ ] **Step 2: Run the API test and verify it fails against current behavior.**

```powershell
./gradlew test --tests org.traccar.api.resource.TaskResourceTest
```

Expected: FAIL because current custom methods load Tasks without permission checks and allow invalid transitions/indices.

- [ ] **Step 3: Implement shared resource validation and permission checks.**

Call `permissionsService.checkPermission(Task.class, getUserId(), id)` before every custom operation. Validate device access using the repository's existing `ExtendedObjectResource`/permission pattern. Restrict editable fields to name, device, waypoints, radius, and permitted status behavior; set creator/time fields server-side on create and prevent client data from changing them on update.

- [ ] **Step 4: Implement waypoint initialization and sequential manual update.**

Initialize one `{"reached":false}` status object per valid waypoint on create. When waypoints change, preserve reached entries by index only where the coordinate remains valid; otherwise initialize false. Manual reached must require the first unreached index and must never mark an already final Task as active again.

- [ ] **Step 5: Run API tests and full backend test suite.**

```powershell
./gradlew test --tests org.traccar.api.resource.TaskResourceTest
./gradlew test
```

Expected: API tests and the existing suite PASS.

- [ ] **Step 6: Commit API hardening.**

```powershell
git add src/main/java/org/traccar/api/resource/TaskResource.java src/main/java/org/traccar/model/Task.java src/test/java/org/traccar/api/resource/TaskResourceTest.java
git commit -m "fix: validate and secure task operations"
```

### Task 4: Add Authorized Task WebSocket Updates

**Files:**
- Modify: `src/main/java/org/traccar/session/ConnectionManager.java`
- Modify: `src/main/java/org/traccar/api/AsyncSocket.java`
- Modify: `src/main/java/org/traccar/task/TaskProgressManager.java`
- Test: backend WebSocket/manager tests using the existing Mockito style.

**Interfaces:**
- Consumes: persisted `Task` updates from Task Progress Manager and existing user/device permission maps.
- Produces: `ConnectionManager.updateTask(Task)` and socket payload `{ "tasks": [task] }` to authorized clients.

- [ ] **Step 1: Write failing tests for authorized delivery.**

Register two listeners with different Task visibility, invoke `updateTask`, and assert only the authorized listener receives it. Assert `AsyncSocket` serializes a `tasks` collection and does not send after close.

- [ ] **Step 2: Run focused tests and verify they fail.**

```powershell
./gradlew test --tests org.traccar.api.AsyncSocketTest --tests org.traccar.session.ConnectionManagerTest
```

Expected: FAIL until Task listener methods and payload keys exist. If these test classes do not exist, create them following the existing JUnit/Mockito conventions.

- [ ] **Step 3: Add the Task update listener contract.**

Extend the existing listener interface with `onUpdateTask(Task task)`. Add `KEY_TASKS = "tasks"` and serialize `List.of(task)` in `AsyncSocket`.

- [ ] **Step 4: Route only authorized updates.**

Use the existing permission relationship/cache rather than broadcasting all Tasks to every socket. If the current listener cache does not expose Task ownership, perform a permission query for the Task owner links before delivery and document the query shape in code. Ensure a Task created/updated by a user is visible only according to the same permission rules as `GET /api/tasks`.

- [ ] **Step 5: Publish only after persistence succeeds.**

Inject the publisher into `TaskProgressManager`; call it only after `storage.updateObject` completes successfully. Do not publish for distance misses, invalid input, or failed writes.

- [ ] **Step 6: Run focused tests and compile.**

```powershell
./gradlew test --tests org.traccar.api.AsyncSocketTest --tests org.traccar.session.ConnectionManagerTest --tests org.traccar.task.TaskProgressManagerTest
./gradlew compileJava
```

Expected: PASS and successful compilation.

- [ ] **Step 7: Commit WebSocket delivery.**

```powershell
git add src/main/java/org/traccar/session/ConnectionManager.java src/main/java/org/traccar/api/AsyncSocket.java src/main/java/org/traccar/task/TaskProgressManager.java src/test/java/org/traccar/api/AsyncSocketTest.java src/test/java/org/traccar/session/ConnectionManagerTest.java src/test/java/org/traccar/task/TaskProgressManagerTest.java
git commit -m "feat: publish task progress over websocket"
```

### Task 5: Synchronize Frontend Task State

**Files:**
- Modify: `traccar-web/src/SocketController.jsx`
- Modify: `traccar-web/src/store/tasks.js`
- Modify: `traccar-web/src/tasks/TasksPage.jsx`
- Modify: `traccar-web/src/tasks/TaskDialog.jsx`
- Test: existing frontend test location if present; otherwise verify with lint/build and a manual browser flow.

**Interfaces:**
- Consumes: socket message `{ tasks: Task[] }` and `GET /api/tasks`.
- Produces: Redux task collection updates, progress text, reached markers from `waypointStatus`, and reconnect resync.

- [ ] **Step 1: Add reducer behavior for server Task updates.**

Make `tasks.update` merge complete Task objects by ID, `tasks.refresh` replace the collection, and preserve `editingWaypoints`/`editMode`. Keep the existing public action names where possible so Task page changes remain minimal.

- [ ] **Step 2: Add socket dispatch for Task payloads.**

In `SocketController`, when `data.tasks` exists, dispatch `tasksActions.update(data.tasks)`. On socket close/reconnect, fetch `/api/tasks` and dispatch `tasksActions.refresh(...)` or expose a reload signal consumed by `TasksPage`; do not create a second WebSocket.

- [ ] **Step 3: Make `TasksPage` use synchronized Task data.**

Replace duplicate local Task state with the Redux collection, or explicitly synchronize the existing local state on socket updates. Parse `waypointStatus` safely and merge it by index with coordinates for rendering. Display `reachedCount / totalCount` and retain manual refresh after create/edit/start/complete/cancel/delete.

- [ ] **Step 4: Add Cancel and enforce visible action rules.**

Show Cancel only for `PENDING` and `IN_PROGRESS`, call `POST /api/tasks/{id}/cancel`, then refresh/update the item. Do not show Start/Complete actions for final states. Add translated strings using the repository's existing l10n conventions.

- [ ] **Step 5: Add client validation and filter editable payloads.**

Before create/update, reject blank name, missing device, empty/malformed waypoints, invalid coordinate ranges, and non-positive radius. Send only editable fields; do not spread server-managed fields such as status timestamps into the update payload.

- [ ] **Step 6: Fix delete reload callback.**

Pass a defined `onReload={() => setTimestamp(Date.now())}` or equivalent store refresh callback into `CollectionActions`, matching its existing callback invocation contract.

- [ ] **Step 7: Run frontend verification.**

```powershell
npm --prefix traccar-web run lint
npm --prefix traccar-web run build
```

Expected: zero lint warnings/errors and a successful Vite production build.

- [ ] **Step 8: Commit frontend synchronization.**

```powershell
git add traccar-web/src/SocketController.jsx traccar-web/src/store/tasks.js traccar-web/src/tasks/TasksPage.jsx traccar-web/src/tasks/TaskDialog.jsx traccar-web/src/settings/components/CollectionActions.jsx traccar-web/src/resources/l10n
git commit -m "feat: show task progress in realtime"
```

### Task 6: End-to-End Verification and Documentation

**Files:**
- Modify: `docs/superpowers/specs/2026-08-31-task-progress-design.md` only if implementation decisions materially differ from the approved spec.
- Modify: `HOW_TO_RUN.md` or `DEV_GUIDE.md` only if manual Task verification needs a durable operator procedure.

- [ ] **Step 1: Run complete backend verification.**

```powershell
./gradlew assemble
./gradlew test
```

Expected: assemble and all tests PASS.

- [ ] **Step 2: Run complete frontend verification.**

```powershell
npm --prefix traccar-web run lint
npm --prefix traccar-web run build
```

Expected: lint and production build PASS.

- [ ] **Step 3: Execute the manual acceptance flow.**

1. Create a Task with at least two valid waypoints and confirm `PENDING` plus one false status entry per waypoint.
2. Start the Task and confirm it becomes `IN_PROGRESS`.
3. Submit a position near waypoint 2 while waypoint 1 is unreached; confirm no progress change.
4. Submit a position within waypoint 1 radius; confirm progress becomes `1 / 2` without a manual browser refresh.
5. Submit a position within waypoint 2 radius; confirm status becomes `COMPLETED` and `completedAt` is set.
6. Create another Task and cancel it from the UI; confirm `CANCELLED` and no later GPS update changes it.
7. Disconnect/reconnect the browser socket; confirm Task data resynchronizes.
8. Delete a Task; confirm the card disappears and no undefined callback error appears.

- [ ] **Step 4: Inspect the final diff and status.**

```powershell
git status --short
```

Expected: only intended Task implementation/docs files are included in the feature commits; unrelated pre-existing worktree changes remain untouched and `git diff --check` reports no whitespace errors.

- [ ] **Step 5: Commit any required operator documentation.**

```powershell
git add HOW_TO_RUN.md DEV_GUIDE.md docs/superpowers/specs/2026-08-31-task-progress-design.md
git commit -m "docs: document task progress verification"
```
