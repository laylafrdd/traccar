# Driving task

The admin plans a trip for one vehicle as an ordered list of named stops. The admin sends the driver a read-only link, follows progress live, and gets bell notifications. The vehicle's hardware GPS tracker drives progress; drivers have no account.

Work: server branch `feature/driving-task` (`82175fdf7..`), web submodule `traccar-web` branch `feature/driving-task` (`eb169e1f..`).

## Decisions

- **Driver link is a dedicated public endpoint, not upstream sharing.** `GET /api/tasklinks/{token}` (`TaskLinkResource`) plus the web route `/driver/:token`. Upstream `ShareResource` was rejected: its token logs the holder into the whole admin app and creates a user per share.
- **Token:** 32 random bytes from `SecureRandom`, Base64url (43 chars), stored in `tc_tasks.drivertoken`. Created with the task; legacy tasks get one when the admin first copies the link. Regenerating replaces it, and the old link stops working at once.
- **Public response is a whitelist** (`TaskLinkView`): name, status and stops (label, note, coordinates, reached). Finished or cancelled tasks return only name and status. No device ids, vehicle position or user data.
- **Error codes on the public endpoint:** malformed, unknown and revoked tokens get 404 from our code. A storage failure returns 503 so the driver page shows "offline" and keeps polling instead of declaring the link invalid. The driver page treats only 404 as invalid.
- **One writer for task rows.** `TaskService` does every change under a per-task lock (64 stripes), re-reads the row and writes only its own columns with `WHERE id = ? AND status = <status read under the lock>`. This stops a GPS update from undoing a manual cancel and a manual change from erasing GPS progress. Deletion runs under the same lock.
- **Edit rules:** PENDING tasks are fully editable except the vehicle. IN_PROGRESS tasks keep their reached stops unchanged; the rest can change. COMPLETED and CANCELLED are read-only.
- **Live updates go to users linked to the task** (`tc_user_task`), not to users linked to the vehicle. The old device-based filter skipped admins without a direct device link.
- **Bell uses Traccar's standard event pipeline:** event types `taskStarted`, `taskWaypointReached`, `taskCompleted`, `taskCancelled`, raised after the write and outside the lock; a failed event never undoes the change. The admin creates a `web` notification rule for these types once.
- **Waypoint columns moved to CLOB** in a new changelog `schema/changelog-pst-task-driver.xml`, so stops can carry labels and notes (up to 50 stops). `changelog-7.0.xml` was not edited because production already ran or marked it.
- **Driver page polls every 30 s** and on tab focus; an unauthenticated page cannot use the WebSocket. "Open whole route" covers at most the next 4 stops, because Google Maps URLs allow 3 waypoints in mobile browsers.

## Traps

- **Bell needs a vehicle link.** Traccar's `CacheManager.getNotificationUsers` only notifies users linked to the device. An admin linked only to the task gets live Tasks-page updates but no bell entry.
- **404 bodies are not byte-identical.** Our code returns an empty 404, and Jetty's default error page fills it in and echoes the request URI. Responses differ only by that URI and its length, which reveals nothing. Tokens containing `%00` are rejected by Jetty with 400 before the app runs. Accepted as is.
- **Request logs:** if Jetty request logging (`web.requestLog.path`) is turned on, driver-link tokens appear in the access log.
- **Single server node assumed:** the per-task lock is in-JVM. The status-guarded write still stops a stale write from overwriting a final status, but publish and events are not deduplicated across nodes.
- **Production database:** the CLOB change is tested on H2 only. Production `tc_tasks` was created by hand. Dry-run the migration on a copy of the production PostgreSQL database first (`HOW_TO_RUN.md`, "Running against a live PostgreSQL database").
- **Other notification channels:** task digests carry no time, because the web bell adds it. SMS, Telegram or push channels, if enabled later, will send task messages without a time.

## Open follow-ups

- White stop numbers on the reached-stop green circle are about 3.8:1 contrast, below WCAG AA for small text.
- `TaskNotificationTemplatesTest` uses a time regex without a word boundary; a task or vehicle name like "Cat 5" could trip it.
- The task editor shows only the first validation error at a time.
