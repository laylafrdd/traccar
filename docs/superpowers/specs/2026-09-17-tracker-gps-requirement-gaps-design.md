# Tracker GPS API — Penyempurnaan Requirement (History Points, POI Get-by-Id, Realtime Hardening)

Tanggal: 2026-09-17 (rev 2, setelah audit `docs/tracker-gps-requirement-design-audit.md`)
Status: Disetujui (desain)

## Latar Belakang

Required spec API tracker GPS (`/kendaraan-tracker-gps/tracking-gps`):

1. `poi_id` diganti menjadi `poi_lat` dan `poi_long`.
2. Get all & get by id: `start_dt` dan `end_dt` jadi optional kalau `is_realtime=true`; realtime mengirimkan posisi terakhir (bisa 1 jam lalu atau beberapa detik lalu), dan return realtime adalah **1 index array saja**.
3. Get all / get by id / get history: bagian attributes ditambah seminimal mungkin `device_name`, `gps_valid`, `tracker_battery`, `is_parking` (bila memungkinkan).

Hasil code review menemukan tiga gap terhadap spec tersebut:

- **Gap 1**: Get history hanya mengembalikan geometri (`path`, `start_point`, `end_point`) — tidak ada attributes.
- **Gap 2**: POI (`poi_lat`/`poi_long`/`poi_radius`) hanya tersedia di get all; get by id hardcode `null`.
- **Gap 3**: Realtime bisa mengembalikan 0 index (melanggar "1 index array saja") pada dua kasus: device belum pernah melapor, dan realtime + POI ketika posisi terakhir di luar radius (terfilter habis).

## Keputusan Desain

Pendekatan **terarah** — reuse kode existing, tanpa refactor luas.

> **Catatan kompatibilitas (A-01):** Perubahan ini additive where possible, dengan DUA perubahan perilaku realtime yang disengaja:
> 1. Realtime tanpa posisi: sebelumnya `200 []`, menjadi **404**.
> 2. Realtime + POI: sebelumnya memfilter (posisi di luar radius → hilang), menjadi **informatif** (selalu return posisi terakhir + metadata POI).
>
> Kedua perubahan hanya terjadi pada state yang sebelumnya melanggar required spec ("realtime = 1 index array"), sehingga kontrak baru-lah yang sesuai spesifikasi.

## Kontrak API — Semantik POI per Mode (A-02)

| Mode | Perilaku POI |
|------|--------------|
| `is_realtime=false` (range) | **Filter spasial**: hanya posisi dalam radius yang dikembalikan |
| `is_realtime=true` | **Informatif**: TIDAK memfilter; posisi terakhir selalu dikembalikan, diberi anotasi `poi_distance` + `poi_inside` |
| History (non-realtime) | **Filter spasial**, sama dengan range mode |

Ini keputusan kontrak eksplisit, bukan detail implementasi.

## Kontrak API — Definisi "Posisi Terakhir" (A-04)

> *Latest realtime position* adalah posisi dengan nilai `fixTime` (ISO-8601 dari upstream Traccar) **terbesar**, dipilih dari posisi yang dikembalikan upstream untuk device tersebut.

- **`fixTime` null**: posisi tersebut dianggap tidak memiliki timestamp — diurutkan paling awal, sehingga tidak pernah terpilih selama ada posisi lain dengan `fixTime`. Jika SEMUA posisi null `fixTime`, pilih elemen pertama hasil upstream (deterministik: urutan array upstream dipertahankan).
- **Tie-breaker `fixTime` sama**: pilih yang `id` (position id upstream) terbesar; jika `id` juga sama, pilih kemunculan terakhir di array upstream (deterministik).
- Deskripsi operasi: **"select latest position"** — sort-then-take-last hanyalah salah satu implementasi.

## Kontrak API — Kardinalitas Realtime (A-05)

Keputusan: **1 posisi per device**.

- **Get by id realtime**: 0 atau 1 elemen. Device ada tapi belum pernah lapor → **404** `"Device belum memiliki data posisi: <imei>"`.
- **Get all realtime** (`gps_ids=A,B,C`): array berisi **maksimal satu posisi terakhir per device yang punya posisi** (3 device → maksimal 3 elemen). Device tanpa posisi di-skip dari array (tidak error, tidak menyebabkan 404 parsial). **404 hanya jika tidak ada satu pun device yang punya posisi** (atau tidak ada device ditemukan) — pesan menyebut daftar IMEI bermasalah.
- Jaminan "1 index array" pada spec asli dimaknai per-device: realtime tidak pernah mengembalikan lebih dari satu posisi untuk device yang sama.

## Bagian 1 — History: array `points`

`TrackerHistory` ditambah field `points` (array, bisa kosong). Urutan JSON property: `path`, `start_point`, `end_point`, `points`.

### Invariant history (A-06, A-07)

1. `points` memakai **set posisi hasil filter yang sama** dengan `path`/`start_point`/`end_point`.
2. `points` **terurut kronologis ascending** berdasarkan timestamp posisi (urutan natural hasil upstream, yang untuk query range sudah ascending by time).
3. **Korespondensi indeks**: `points[i]` dan `path.coordinates[i]` merepresentasikan posisi sumber yang sama.
4. `start_point` = posisi hasil pertama; `end_point` = posisi hasil terakhir.
5. **Kontrak hasil kosong** (mengikuti perilaku existing yang sudah teruji di `TrackerHistorySerializationTest`):
   ```json
   {
     "path": {"type": "LineString", "coordinates": []},
     "points": []
   }
   ```
   `start_point` dan `end_point` di-omit (`@JsonInclude(NON_NULL)`), `points` di-serialize sebagai array kosong.

### Elemen `points` (DTO baru `TrackerHistoryPoint`)

```json
{
  "time": "2026-09-17 14:30:05+07:00",
  "latitude": "-6.891200",
  "longitude": "107.610500",
  "attributes": {
    "device_name": "Avanza Operasional",
    "gps_valid": true,
    "tracker_battery": 85,
    "is_parking": false
  }
}
```

- Diisi di `TrackerGpsService.buildHistory()` dengan reuse `TrackerPositionTransformer.transform(...)` sehingga format waktu (Asia/Jakarta, `yyyy-MM-dd HH:mm:ssxxx`), koordinat (6 desimal), dan attributes identik dengan get all / get by id.
- Set attributes history = **tepat 4 field required** — `TrackerGpsAttributes` saat ini hanya berisi 4 field tersebut, jadi reuse transformer tidak menambah field lain dan tetap sesuai "seminimal mungkin" (A-09, terverifikasi). Konsistensi penuh dengan get-all/get-by-id adalah tradeoff yang disengaja.
- `path`/`start_point`/`end_point` tetap ada — additive.

### Ukuran payload (A-08)

- History dibatasi `MAX_RANGE_DAYS = 7` (existing, `TrackerGpsService.java`).
- Payload tumbuh ~proporsional dengan jumlah posisi (satu objek `points` per koordinat `path`).
- **Diterima**: pertumbuhan payload dianggap dapat diterima untuk range ≤ 7 hari; tidak ada limit point tambahan pada iterasi ini. Ditambahkan test payload besar (mis. 5.000 posisi) untuk memantau.

### Nullability attributes (A-10)

| Field | Sumber | Bila missing |
|-------|--------|--------------|
| `device_name` | `TraccarDeviceDto.name` | `null` (di-omit via NON_NULL) |
| `gps_valid` | `TraccarPositionDto.valid` | `false` (kontrak existing; unknown = tidak valid secara GPS fix) |
| `tracker_battery` | `attributes.batteryLevel` upstream | `null` (di-omit) |
| `is_parking` | `attributes.motion` / `speed` | `false` (kontrak existing: tanpa data motion & speed 0 → dianggap parkir) |

`gps_valid`/`is_parking` tetap primitive `boolean` — mengubahnya nullable akan menjadi breaking change pada flow get-all/get-by-id yang sudah jalan, sehingga out of scope. Perilaku existing didokumentasikan di sini.

## Bagian 2 — POI di get-by-id

`GET /kendaraan-tracker-gps/tracking-gps/gps/{gpsId}` ditambah query param `poi_lat`, `poi_long`, `poi_radius`.

- Diteruskan ke `TrackerGpsService.fetch(...)` yang sudah mendukung (resource berhenti passing `null`).
- Validasi & pesan error identik dengan get all (reuse `resolvePoi`).

### Matrix validasi POI (A-11) — berlaku untuk get all & get by id

| Input | Hasil |
|-------|-------|
| tanpa semua param POI | OK, tanpa filter (default) |
| `poi_radius` saja (tanpa koordinat) | **400** `"Parameter 'poi_radius' memerlukan 'poi_lat' dan 'poi_long'"` *(perubahan: sebelumnya silently ignored)* |
| `poi_lat` saja / `poi_long` saja | 400 (existing) |
| `poi_lat` + `poi_long` | OK, radius default 500 m |
| `poi_lat` + `poi_long` + `poi_radius` desimal > 0 | OK |
| `poi_radius` ≤ 0 | 400 (existing) |
| lat di luar [-90, 90] / long di luar [-180, 180] | 400 (existing) |
| **`NaN` / `Infinity` pada koordinat atau radius** | **400** *(fix bug existing: saat ini `Double.parseDouble("NaN")` lolos karena semua perbandingan range bernilai false terhadap NaN)* |

Implementasi validasi range: gunakan `Double.isFinite(v) && v >= min && v <= max` (bukan hanya perbandingan rentang).

## Bagian 3 — Realtime hardening

Pipeline realtime + POI (urutan wajib, A-12 + rekomendasi audit):

1. Validasi parameter POI (matrix di atas) → 400 bila invalid.
2. Fetch posisi realtime **tanpa** menerapkan filter radius.
3. **Select latest position** sesuai definisi "Posisi Terakhir" di atas.
4. Bila tidak ada posisi → kontrak no-position (404 get-by-id / skip + mungkin 404 get-all, lihat Kardinalitas).
5. Bila ada POI: hitung **raw** haversine distance (meter) dari posisi terpilih ke pusat POI, memakai **koordinat numerik raw upstream** — bukan koordinat hasil formatting 6 desimal (A-15; formatting adalah presentasi saja).
6. Set `poi_inside = rawDistance <= radius` (dari **unrounded** distance, A-03) dan `poi_distance = round(rawDistance)` (integer meter, presentasi).
7. Return array 1 elemen (per device).

Detail tambahan:

- **Trim defensif** tetap dilakukan (select-latest) sebagai safety net terlepas dari semantik upstream `TRACKER_PROXY_BASE_URL` (di fork ini `LatestPositions` sudah balikin ≤ 1 row; trim menjaga kontrak jika upstream versi lain).
- **Realtime + POI di luar radius**: tetap 200 dengan 1 elemen, `poi_inside=false`. Dengan kata lain: *dengan parameter POI valid dan posisi realtime tersedia, berada di luar radius tidak menyebabkan filtering maupun 404* — hanya batal-invalid (400) atau tanpa-posisi (404) yang bisa menggagalkan request (A-12).
- **Staleness**: realtime **tidak** menyaring posisi berdasarkan umur. Posisi terakhir walau 1 jam lalu tetap dikembalikan sesuai required spec (A-14).
- History dan query range (non-realtime): perilaku POI filter **tetap sama** (filter by radius), plus perubahan validasi matrix (radius-only → 400, NaN → 400) yang juga berlaku di sini.

## Field anotasi POI

`TrackerGpsAttributes` ditambah `poiDistance` (Integer) dan `poiInside` (Boolean), dengan `@JsonInclude(NON_NULL)`:

- Hanya muncul pada **realtime + POI**.
- Flow lain (non-POI, non-realtime, history) tidak menampilkan kedua field ini.

## Komponen yang Diubah

| File | Perubahan |
|------|-----------|
| `TrackerHistory.java` | Tambah field `points` (list `TrackerHistoryPoint`), update `@JsonPropertyOrder` |
| `TrackerHistoryPoint.java` (baru) | DTO time/latitude/longitude/attributes, snake_case via `@JsonProperty` |
| `TrackerGpsService.java` | `buildHistory` isi points; realtime select-latest + no-position 404/skip; realtime+POI anotasi (raw distance); validasi POI: radius-only 400, `Double.isFinite` untuk NaN/Infinity |
| `TrackerGpsAttributes.java` | Tambah `poiDistance`/`poiInside` opsional (`@JsonInclude(NON_NULL)`) |
| `TrackerGpsResource.java` | `getByGpsId` tambah param `poi_lat`/`poi_long`/`poi_radius`, teruskan ke service |

## Error Handling (ringkas)

- Realtime tanpa posisi: get-by-id → 404 `"Device belum memiliki data posisi: <imei>"`; get-all → skip device, 404 hanya bila tidak ada satupun device dengan posisi.
- Realtime + POI: tidak pernah gagal *karena radius*; selalu 200 dengan 1 elemen (per device) + anotasi.
- Validasi POI invalid (kedua mode, kedua endpoint): 400 dengan pesan matrix di atas.
- Validasi & error range-mode tidak berubah.

## Testing

Test baru mengikuti pola existing (mock `TraccarApiClient`, assertion `contains` pada JSON — bukan strict property order, A-16):

### Gap tests (fitur baru)
- History: `points` terisi sesuai jumlah posisi hasil filter; atribut per point benar; urutan kronologis; korespondensi `points[i]` ↔ `path[i]`; `start_point`/`end_point` konsisten; kontrak kosong; payload besar (~5.000 posisi) tetap tertangani.
- Get-by-id: POI param diteruskan; POI invalid → 400.
- Realtime: banyak posisi upstream → tepat 1 (terbaru); `fixTime` null → tidak terpilih bila ada alternatif; `fixTime` sama → tie-break `id` deterministik; realtime + POI luar radius → tetap 1 elemen + `poi_distance` > radius & `poi_inside=false`; di dalam radius → `poi_inside=true`; device tanpa posisi → 404 (by-id) / skip (get-all); boundary rounding: raw 500.49 m radius 500 → `poi_inside=false`, `poi_distance=500`.
- Validasi POI: matrix lengkap termasuk radius-only → 400, `NaN`/`Infinity` → 400, radius desimal OK.
- Serialization: `poi_distance`/`poi_inside` tidak muncul pada flow non-POI.

### Requirement regression tests (A-13, A-14) — perilaku existing yang wajib tidak regresi
- Realtime tanpa `start_dt`/`end_dt` → 200 (sudah ada: `realtimeFetchesLatestWithNullDates`).
- Non-realtime tanpa tanggal → 400 (sudah ada: `rangeModeMissingDatesReturns400`).
- Posisi terakhir yang **stale** tetap dikembalikan oleh realtime (baru — melindungi dari future freshness-cutoff).
- Attributes standar 4 field tetap ada di get-all/get-by-id.
- `poi_id` tidak lagi diterima/dipakai (kontrak publik yang disepakati).
- POI filter non-realtime tetap memfilter (tidak berubah oleh fitur anotasi realtime).

## Traceability — requirement asli

| Requirement | Status |
|-------------|--------|
| 1. `poi_id` → `poi_lat`/`poi_long` | Sudah terpenuhi (0 referensi `poi_id`); dilindungi regression test |
| 2. Realtime: tanggal optional, 1 index per device, posisi terakhir walau stale | Sebagian terpenuhi; dilengkapi bagian 3 |
| 3. Attributes 4 field di get-all/get-by-id/history | Get-all/get-by-id sudah; history dilengkapi bagian 1 |

## Out of Scope

- Rate limit hardening (header spoofing, evict bucket), pesan 429 yang salah hitung, dead `stats` param — dikerjakan terpisah.
- Menjadikan `gps_valid`/`is_parking` nullable (breaking change flow existing).
