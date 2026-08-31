#!/usr/bin/env bash
#
# Seed dummy data into a locally-running Traccar (run-local.xml / H2).
#
#   1. Start the server first:  java -jar target/tracker-server.jar run-local.xml
#   2. Then run this script:    tools/seed-dummy-data.sh
#
# Creates an admin account, 16 devices, and injects positions via the OsmAnd
# protocol so the kendaraan-tracker-gps endpoints return realistic data:
#   total 16 / online 15 / offline 1 / moving 1 / parking 15,
#   and a multi-point route today for the moving device (for /history).
#
set -euo pipefail

BASE="${BASE:-http://localhost:8082}"
OSMAND="${OSMAND:-http://localhost:5055}"
ADMIN_EMAIL="${ADMIN_EMAIL:-admin@local}"
ADMIN_PASS="${ADMIN_PASS:-admin123}"

# Semarang-ish origin (matches the API doc examples).
LAT0="-7.027128"
LON0="110.771138"

echo "==> Registering admin ($ADMIN_EMAIL) — first user on an empty DB becomes administrator"
curl -fsS -X POST "$BASE/api/users" \
  -H 'Content-Type: application/json' \
  -d "{\"name\":\"Admin\",\"email\":\"$ADMIN_EMAIL\",\"password\":\"$ADMIN_PASS\"}" >/dev/null \
  && echo "    admin created" \
  || echo "    admin may already exist — continuing"

AUTH=(-u "$ADMIN_EMAIL:$ADMIN_PASS")

echo "==> Creating 16 devices"
IMEIS=()
for i in $(seq 1 16); do
  imei="8603500429700$(printf '%02d' "$i")"   # 15-digit pseudo-IMEI
  IMEIS+=("$imei")
  name="Vehicle $(printf '%02d' "$i")"
  curl -fsS "${AUTH[@]}" -X POST "$BASE/api/devices" \
    -H 'Content-Type: application/json' \
    -d "{\"name\":\"$name\",\"uniqueId\":\"$imei\"}" >/dev/null \
    && echo "    $name  ($imei)" \
    || echo "    $imei may already exist — continuing"
done

now=$(date -u +%s)

# OsmAnd protocol: a position is one HTTP GET. speed is illustrative (>0 = moving).
send_pos() { # imei lat lon speed course ts
  curl -fsS "$OSMAND/?id=$1&lat=$2&lon=$3&speed=$4&bearing=$5&altitude=37&hdop=0.8&timestamp=$6" >/dev/null
}

echo "==> Device 01: moving — 5-point track over the last ~40 min (last fix speed > 0)"
for k in 0 1 2 3 4; do
  ts=$((now - (4 - k) * 600))
  lat=$(awk "BEGIN{printf \"%.6f\", $LAT0 + $k*0.0015}")
  lon=$(awk "BEGIN{printf \"%.6f\", $LON0 - $k*0.0012}")
  send_pos "${IMEIS[0]}" "$lat" "$lon" 16 303 "$ts"
done

echo "==> Devices 02-15: parked (single recent fix, speed 0) — online but not moving"
for idx in $(seq 1 14); do
  lat=$(awk "BEGIN{printf \"%.6f\", $LAT0 + $idx*0.002}")
  lon=$(awk "BEGIN{printf \"%.6f\", $LON0 + $idx*0.002}")
  send_pos "${IMEIS[$idx]}" "$lat" "$lon" 0 0 "$now"
done

echo "==> Device 16: no position sent — stays offline (and counts as parking)"

echo
echo "Done. Expected /stats: total_gps 16, online 15, offline 1, moving 1, parking 15."
echo "Try it:"
echo "  curl -u $ADMIN_EMAIL:$ADMIN_PASS \"$BASE/api/kendaraan-tracker-gps/tracking-gps/stats\""
echo "  curl -u $ADMIN_EMAIL:$ADMIN_PASS \"$BASE/api/kendaraan-tracker-gps/tracking-gps/gps/${IMEIS[0]}/history?start_dt=&end_dt=\""
