# PST Traccar (server) — Development & Maintenance Guide

This is a **customized fork of upstream [traccar/traccar](https://github.com/traccar/traccar)**, structured as a thin layer of PST changes on top of upstream so we can keep pulling upstream updates indefinitely.

Read this before making changes or pulling upstream. The whole scheme only keeps working if every contributor follows the layering rules below.

---

## 1. How this repo is structured

| Branch | What it is | Never do |
|--------|-----------|----------|
| `master` | A clean mirror of `origin/master` (github.com/traccar/traccar). Tracks upstream. | Never commit PST code here. It stays a pristine upstream mirror. |
| `pst` | The fork. Upstream history + PST's customizations layered on top. **This is what we build, run, and develop on.** | Never rebase away the merge history. |

- **Upstream remote:** `origin` → `https://github.com/traccar/traccar.git`
- **Fork base commit:** `c37f4f380` (upstream, 2026-02-22) — the commit PST originally forked from. The `pst` layer was reconstructed on top of it, then merged forward to `master`.
- **Toolchain:** JDK **21** required (upstream moved 17→21). Gradle wrapper (`./gradlew`).

### What PST actually customizes (the entire layer)

Keep this list current — it is the definition of "our layer". As of the last upstream merge:

- **New feature — tracker-proxy** (a Traccar-to-Traccar API client): `src/main/java/org/traccar/api/resource/tracker/` (whole package) + tests in `src/test/java/org/traccar/api/resource/tracker/`
- **New feature — tasks (incl. driver links):**
  - `src/main/java/org/traccar/model/Task.java`
  - `src/main/java/org/traccar/api/resource/TaskResource.java` (authenticated CRUD + lifecycle) and `src/main/java/org/traccar/api/resource/TaskLinkResource.java` (public `@PermitAll` `GET /api/tasklinks/{token}` driver view)
  - package `src/main/java/org/traccar/task/` (`TaskService`, `TaskProgressManager`, `TaskWaypoints`, `TaskTokens`, `TaskLinkView`)
  - schema migrations `schema/changelog-7.0.xml` (creates `tc_tasks` + `tc_user_task`) and `schema/changelog-pst-task-driver.xml` (CLOB waypoint columns + unique `drivertoken`), both registered in `schema/changelog-master.xml`
  - notification templates `templates/notifications/{en,id}/task*.vm`
  - tests in `src/test/java/org/traccar/task/` and `src/test/java/org/traccar/api/resource/Task*Test.java`
- **Modified upstream Java files** (the only ones — keep edits minimal and additive):
  - `src/main/java/org/traccar/config/Keys.java` — appends 3 config keys (`tracker.proxy.baseUrl`, `tracker.proxy.username`, `tracker.proxy.password`)
  - `src/main/java/org/traccar/model/Event.java` — 4 task event type constants
  - `src/main/java/org/traccar/ProcessingHandler.java` — task progress hook (`TaskProgressManager`)
  - `src/main/java/org/traccar/session/ConnectionManager.java` — task push/remove to user sockets
  - `src/main/java/org/traccar/api/AsyncSocket.java` — `tasks` / `removedTasks` socket message keys
- **Modified upstream non-Java file:** `schema/changelog-master.xml` — includes for the PST changelogs
- **Dev tooling:** `tools/seed-dummy-data.sh` (seeds an admin + devices + positions into a local H2 run)

**Note — the layer is not only `src/`.** PST customizations also live in `schema/` (Liquibase changelogs), `schema/changelog-master.xml` (the include list), and `tools/`. Any parity check between a PST deployment and this branch must cover the **whole tree**, not just `src/`.

---

## 2. The layering technique (follow this for ALL new work)

The reason upstream merges are cheap is that **our changes barely overlap upstream's**. Preserve that property:

### Rule 1 — Prefer *additive* changes over *modifying* upstream files
A brand-new file at a new path **can never conflict** with an upstream edit. A modified upstream file might. So:
- New feature → new class / new package (like `tracker/`, `Task.java`). ✅
- Need behavior that upstream already has a class for → **extend/subclass** or add a sibling, don't edit the original.

### Rule 2 — When you MUST touch an upstream file, keep it minimal and localized
- Append at the end rather than editing the middle (like the 3 keys at the tail of `Keys.java`) — the end of a file is the lowest-conflict zone.
- Change the fewest lines possible. Every line you change in an upstream file is a line that can conflict on the next update.
- Never reformat or re-order an upstream file — a whitespace/import churn turns a 1-line change into a whole-file conflict.

### Rule 2.5 — A new entity needs a schema migration, not just a model
Traccar creates **no** tables automatically. A new persisted model (like `Task`) needs a Liquibase changelog under `schema/` that `createTable`s it (and its `tc_user_<entity>` permission link table), **registered in `schema/changelog-master.xml`**. A model + resource without a changelog compiles, passes tests, and then 500s (`Table not found`) on the first real database. Model the changelog on an existing entity (e.g. `tc_orders` in `changelog-4.15.xml`).

### Rule 3 — Keep the layer identifiable
- New code lives in clearly-named packages (`tracker`, task-related classes). A future maintainer must be able to answer "is this ours or upstream's?" at a glance.
- Match upstream's code style (checkstyle enforces it) so PST files don't stand out as lint failures after an upgrade.

### Rule 4 — Commit PST work in labeled, self-contained commits on `pst`
- Use conventional-commit prefixes (`feat:`, `fix:`). One logical change per commit.
- This keeps our layer legible against the upstream history it sits on.

### Anti-patterns that will make future merges painful
- ❌ Editing many upstream files to thread through a feature (do it additively instead).
- ❌ Sweeping renames/reformats of upstream code.
- ❌ Committing PST changes onto `master`.
- ❌ "Fixing" an upstream file in place when you could override it.

---

## 3. Maintenance — pulling updates from upstream

Do this on a **regular cadence** (ideally every upstream release). The longer you wait, the larger the conflict surface grows — that is the single biggest cost driver.

### The update loop

```bash
# 1. Refresh the upstream mirror
git checkout master
git fetch origin
git merge --ff-only origin/master        # master stays a pure mirror

# 2. Merge upstream into our layer
git checkout pst
git merge master                          # 3-way merge; conflicts only where we overlap upstream

# 3. Resolve conflicts (see below), then GATE with a real build — do not trust a clean merge
./gradlew assemble                        # compile + checkstyle  (JDK 21)
./gradlew checkstyleMain checkstyleTest   # (also covered by assemble/build)
./gradlew test                            # full unit suite

# 4. Commit the merge once all gates are green
```

### Resolving conflicts
- `git diff --name-only --diff-filter=U` lists conflicted files. Because our layer is tiny, this is usually **0–1 files** (most likely `Keys.java`, if upstream also appended keys — keep both sides).
- Resolve by keeping **upstream's structural change** as the base and **re-applying PST's intent** on top.

### ⚠️ The critical lesson: a clean merge is NOT a working merge
Git merges *text*. It cannot see when upstream changed an **API** our code calls. Only compiling catches that. Real examples from the last upgrade:
- Upstream added a `List<String> searchColumns` parameter to `ExtendedObjectResource`'s constructor. `TaskResource` still called the old 2-arg form. **Zero merge conflicts, but the build failed.** Fix was one line.
- Expect this class of break in **`tracker/` and `TaskResource`** whenever upstream touches `ExtendedObjectResource`, `BaseObjectResource`, storage/query APIs, or the `Position`/`Device` models. Always run `./gradlew assemble && ./gradlew test` after a merge and fix what the compiler/tests flag.

### After a successful merge
- Update the "What PST customizes" list in §1 if the layer changed.
- Note the upstream commit/tag you merged to (keep a one-line log at the bottom of this file).

---

## 4. Build & run quick reference

```bash
./gradlew assemble        # compile + checkstyle
./gradlew test            # unit tests
./gradlew build           # everything (assemble + test + checks)
```
- JDK 21 on PATH is mandatory.
- Runtime/deploy files (`conf/`, `data/`, `logs/`, etc.) are gitignored and local — never commit them into the layer.
- The web client is a separate repo/submodule (`traccar-web`) with its own `DEV_GUIDE.md` — read that one before touching the UI.

---

## Upstream merge log
- Base fork point: `c37f4f380` (2026-02-22).
- _(append one line per upstream catch-up merge: date — merged to `<upstream ref>` — notes)_
