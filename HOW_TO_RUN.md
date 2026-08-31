# How to Run PST Traccar Locally (with dummy data)

Runs the merged server + the **autotrack** web UI together on one machine, backed by an
embedded H2 database, seeded with dummy devices/positions. No external database or
MySQL required. These are the exact steps verified against the `pst` branch.

> For how the fork is structured and how to pull upstream updates, see `DEV_GUIDE.md`
> (and `traccar-web/DEV_GUIDE.md`).

## Prerequisites

- **JDK 21** on `PATH` (`java -version` must report 21 — current upstream is Java 21).
- **Node 20+** and npm (`node -v`).
- You are on the `pst` branch in both the server repo and the `traccar-web` submodule.

```bash
git -C . rev-parse --abbrev-ref HEAD              # -> pst
git -C traccar-web rev-parse --abbrev-ref HEAD    # -> pst
```

## 1. One-time build

Build the server jar and the web UI. Re-run these after pulling changes.

```bash
# server -> target/tracker-server.jar (+ target/lib/)
./gradlew assemble

# web UI -> traccar-web/build/
cd traccar-web
npm ci            # first time (or after dependency changes); otherwise: npm install
npm run build
cd ..
```

## 2. Create the local run config

Create `run-local.xml` in the repo root (this file is **gitignored** — it's local/dev only,
holds a throwaway password, and points at an embedded H2 DB):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE properties SYSTEM 'http://java.sun.com/dtd/properties.dtd'>
<properties>
    <entry key='web.port'>8082</entry>
    <entry key='web.path'>./traccar-web/build</entry>

    <entry key='database.driver'>org.h2.Driver</entry>
    <entry key='database.url'>jdbc:h2:./target/local-db</entry>
    <entry key='database.user'>sa</entry>
    <entry key='database.password' />

    <entry key='logger.console'>true</entry>
    <entry key='geocoder.enable'>false</entry>
    <entry key='osmand.port'>5055</entry>

    <!-- tracker-proxy feature points back at this same server for local testing -->
    <entry key='tracker.proxy.baseUrl'>http://localhost:8082</entry>
    <entry key='tracker.proxy.username'>admin@local</entry>
    <entry key='tracker.proxy.password'>admin123</entry>
</properties>
```

- `web.path` → `./traccar-web/build` serves the full autotrack UI. (Use `./traccar-web/simple`
  for the lightweight client instead.)
- On first start, Liquibase auto-creates the whole schema (incl. the `tc_tasks` tables) in the
  H2 file under `./target/local-db*`.

## 3. Start the server

```bash
java -jar target/tracker-server.jar run-local.xml
```

Wait for `Started ... ServerConnector ... 0.0.0.0:8082` in the log. The API + UI are now at
**http://localhost:8082**.

## 4. Seed dummy data

With the server running, in another terminal:

```bash
tools/seed-dummy-data.sh
```

This registers an admin (**`admin@local`** / **`admin123`** — the first user on an empty DB
becomes administrator automatically), creates 16 devices, and injects positions via the OsmAnd
protocol (1 moving with a short track, 14 parked, 1 offline).

Manual minimal seed (if you prefer / for a quick check):

```bash
# first user -> auto-admin
curl -s -X POST http://localhost:8082/api/users -H 'Content-Type: application/json' \
  -d '{"name":"Admin","email":"admin@local","password":"admin123"}'
# login (save cookie)
curl -s -c cookies.txt -X POST http://localhost:8082/api/session \
  -d 'email=admin@local&password=admin123'
# a device
curl -s -b cookies.txt -X POST http://localhost:8082/api/devices \
  -H 'Content-Type: application/json' -d '{"name":"Demo Truck 01","uniqueId":"DEMO001"}'
# a position (OsmAnd protocol = one HTTP GET on port 5055)
curl -s "http://localhost:5055/?id=DEMO001&lat=-6.2000&lon=106.8160&speed=25&bearing=45"
```

## 5. Open the app

Browse to **http://localhost:8082**, log in with **`admin@local` / `admin123`**. You should
land on the autotrack dashboard with the seeded devices and a live map.

## 6. Stop the server

`Ctrl-C` in the server terminal, or:

```bash
# kill whatever is bound to 8082 (avoids matching this command's own text)
kill "$(ss -ltnp | grep ':8082' | grep -oE 'pid=[0-9]+' | head -1 | cut -d= -f2)"
```

## 7. Reset to a clean database

```bash
rm -f target/local-db*      # next start re-runs all migrations on an empty DB
```

---

## Running against a live PostgreSQL database

> ⚠️ **This modifies a real database.** On boot, Traccar runs Liquibase migrations against
> whatever DB you point it at. This fork is at **current upstream** schema, while PST's
> production DB is at the **fork-base era** (~`changelog-6.11.0`). Booting the merged server
> against it will apply every intervening migration. **This is effectively one-way** — once
> migrated forward, the old PST server can no longer use that database. Do not point the
> merged server at production until you have done the dry run below.

### What will migrate

Their DB's `DATABASECHANGELOG` already has changesets through the fork-base era. The merged
`schema/changelog-master.xml` adds two that will run:

- **`changelog-6.13.0`** — a normal upstream migration (between the fork base and now).
- **`changelog-7.0`** — the task tables. This is now guarded: if `tc_tasks` **already exists**
  (PST hand-created it in production), the changeset is marked as run and **skipped**, so it
  won't fail with "table already exists". ⚠️ But skipping means Liquibase does **not** verify
  columns — you must confirm the existing `tc_tasks` / `tc_user_task` columns match
  `schema/changelog-7.0.xml` (the app maps the `Task` model to those columns). If they differ,
  reconcile the columns before going live.

### Step 1 — Back up, always

```bash
pg_dump -h <host> -U <user> -d <dbname> -F c -f traccar-preupgrade.dump
```

### Step 2 — Dry run on a COPY (never test on production first)

```bash
createdb -h <host> -U <user> traccar_upgrade_test
pg_restore -h <host> -U <user> -d traccar_upgrade_test traccar-preupgrade.dump
```

Point a run config at the **copy** and boot (see Step 3, using `traccar_upgrade_test`). Watch the
log: every migration should end with `Update command completed successfully` and no exceptions.
Then log in and spot-check real data (devices, positions, reports, tasks). Only proceed to
production once the copy is clean.

### Step 3 — Postgres run config

Create `run-pg.xml` (gitignored like `run-local.xml` — it holds DB credentials):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE properties SYSTEM 'http://java.sun.com/dtd/properties.dtd'>
<properties>
    <entry key='web.port'>8082</entry>
    <entry key='web.path'>./traccar-web/build</entry>

    <entry key='database.driver'>org.postgresql.Driver</entry>
    <entry key='database.url'>jdbc:postgresql://<host>:5432/<dbname></entry>
    <entry key='database.user'><user></entry>
    <entry key='database.password'><password></entry>

    <entry key='osmand.port'>5055</entry>
    <!-- carry over the rest of PST's real production config: protocol ports,
         geocoder, mail, tracker.proxy.*, etc. from their existing traccar.xml -->
</properties>
```

The Postgres JDBC driver (`postgresql-42.7.11`) is already bundled in `target/lib/` — no extra
install.

### Step 4 — Boot and watch the migration

```bash
java -jar target/tracker-server.jar run-pg.xml 2>&1 | tee upgrade.log
```

Confirm in the log: the new changesets run, `Update command completed successfully`, and the
server reaches `Started ... 0.0.0.0:8082` with no `SQLException` / `Liquibase` errors.

### Step 5 — Verify, then rollback plan

- Log in, confirm devices/positions/reports/tasks look right.
- **If anything is wrong:** stop the server and restore — Liquibase may have partially applied,
  so restore from the dump rather than trying to hand-undo:
  ```bash
  dropdb <dbname> && createdb <dbname>
  pg_restore -h <host> -U <user> -d <dbname> traccar-preupgrade.dump
  ```

### Production notes

- Do it in a maintenance window — the DB schema changes and the old server can't run against the
  upgraded DB.
- In a real deployment you'd run via the packaged service (systemd/init) using the installed
  `traccar.xml`, not `java -jar` by hand — just point that config's `database.*` at Postgres and
  ensure the deployed jar is this fork's build.

## Frontend development mode (hot reload)

For UI work, run the Vite dev server (instant reload, unminified React errors) against the
running Java server. Vite proxies `/api` — point it at the server's port:

```bash
# with the Java server running on 8082, edit traccar-web/vite.config.js proxy target
# to http://localhost:8082 (default is :5000), then:
cd traccar-web
npm start            # dev server on http://localhost:3000
```

Open http://localhost:3000. **Remember to revert the vite.config.js proxy edit before committing**
(`git checkout vite.config.js`). This mode is also the fastest way to reproduce runtime UI bugs
with readable stack traces (see `traccar-web/DEV_GUIDE.md` §4).

## Ports

| Port | Purpose |
|------|---------|
| 8082 | Web UI + REST API |
| 5055 | OsmAnd protocol (dummy position injection) |
| 3000 | Vite dev server (frontend dev mode only) |

## Troubleshooting

- **`java -version` isn't 21** → the build/run fails; install/select JDK 21.
- **Port 8082 in use** → an old server is still running; stop it (§6) before restarting.
- **UI blank / login crash** → make sure `traccar-web/build` is a fresh `npm run build` from the
  `pst` branch (a stale build from before the stylis fix will crash on login — see
  `traccar-web/DEV_GUIDE.md`).
- **`npm ci` fails on lockfile** → run `npm install` to reconcile, then retry.
