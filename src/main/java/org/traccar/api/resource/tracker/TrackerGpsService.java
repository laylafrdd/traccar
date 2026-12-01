package org.traccar.api.resource.tracker;

import com.google.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.traccar.api.resource.tracker.TraccarApiClient.TraccarApiException;

import jakarta.inject.Singleton;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Singleton
public class TrackerGpsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(TrackerGpsService.class);

    private static final int MAX_RANGE_DAYS = 7;
    private static final int RATE_LIMIT_PER_MINUTE = 10;
    private static final Duration RATE_WINDOW = Duration.ofMinutes(1);
    private static final double DEFAULT_POI_RADIUS_METERS = 500.0;
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private final TraccarApiClient traccarApiClient;
    private final Map<String, Bucket> rateBuckets = new ConcurrentHashMap<>();

    @Inject
    public TrackerGpsService(TraccarApiClient traccarApiClient) {
        this.traccarApiClient = traccarApiClient;
    }

    public TrackerGpsResult fetch(String authorization, String gpsIds, String startDt, String endDt,
            boolean realtime, String poiLat, String poiLong, String poiRadius, String clientKey) {
        if (isBlank(authorization)) {
            return TrackerGpsResult.error(401, "Autentikasi diperlukan");
        }
        ValidationResult gpsIdsValidation = validateGpsIds(gpsIds);
        if (!gpsIdsValidation.isValid()) {
            return TrackerGpsResult.error(400, gpsIdsValidation.getError());
        }
        if (!realtime) {
            ValidationResult dateValidation = validateDateRange(startDt, endDt);
            if (!dateValidation.isValid()) {
                return TrackerGpsResult.error(400, dateValidation.getError());
            }
        }

        PoiResolution poi = resolvePoi(poiLat, poiLong, poiRadius);
        if (poi.getError() != null) {
            return TrackerGpsResult.error(400, poi.getError());
        }
        PoiFilter poiFilter = poi.getFilter();

        RateLimitDecision rateDecision = checkRateLimit(clientKey);
        if (!rateDecision.isAllowed()) {
            return TrackerGpsResult.error(429, "Rate limit exceeded. Coba lagi dalam "
                    + rateDecision.getResetEpoch() + " detik.");
        }

        try {
            String fromIso = null;
            String toIso = null;
            if (!realtime) {
                fromIso = toIso(startDt);
                toIso = toIso(endDt);
            }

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
                    all.add(transformRealtime(latest, imei, device.getName(), poiFilter));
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

            return TrackerGpsResult.ok(all, rateDecision);

        } catch (TraccarApiException e) {
            LOGGER.warn("Traccar API error: {}", e.getMessage());
            return TrackerGpsResult.error(e.getHttpStatus(), e.getMessage());
        } catch (Exception e) {
            LOGGER.error("Unexpected error pada TrackerGpsService", e);
            return TrackerGpsResult.error(500, "Internal error: " + e.getMessage());
        }
    }

    public TrackerStatsResult fetchStats(String authorization, String clientKey) {
        if (isBlank(authorization)) {
            return TrackerStatsResult.error(401, "Autentikasi diperlukan");
        }
        RateLimitDecision rateDecision = checkRateLimit(clientKey);
        if (!rateDecision.isAllowed()) {
            return TrackerStatsResult.error(429, "Rate limit exceeded. Coba lagi dalam "
                    + rateDecision.getResetEpoch() + " detik.");
        }

        try {
            List<TraccarDeviceDto> devices = traccarApiClient.findAllDevices(authorization);
            List<TraccarPositionDto> positions = traccarApiClient.findLatestPositions(authorization);

            int total = devices.size();
            int online = 0;
            for (TraccarDeviceDto device : devices) {
                if ("online".equalsIgnoreCase(device.getStatus())) {
                    online++;
                }
            }
            int moving = 0;
            for (TraccarPositionDto position : positions) {
                if (isMoving(position)) {
                    moving++;
                }
            }

            TrackerStats stats = new TrackerStats();
            stats.setTotalGps(String.valueOf(total));
            stats.setOnline(String.valueOf(online));
            stats.setOffline(String.valueOf(total - online));
            stats.setMoving(String.valueOf(moving));
            stats.setParking(String.valueOf(total - moving));

            return TrackerStatsResult.ok(stats, rateDecision);

        } catch (TraccarApiException e) {
            LOGGER.warn("Traccar API error: {}", e.getMessage());
            return TrackerStatsResult.error(e.getHttpStatus(), e.getMessage());
        } catch (Exception e) {
            LOGGER.error("Unexpected error pada TrackerGpsService.fetchStats", e);
            return TrackerStatsResult.error(500, "Internal error: " + e.getMessage());
        }
    }

    public TrackerResult fetchHistory(
            String authorization, String imei, String startDt, String endDt, String clientKey,
            String poiLat, String poiLong, String poiRadius) {
        if (isBlank(authorization)) {
            return TrackerResult.error(401, "Autentikasi diperlukan");
        }
        if (imei == null || imei.trim().isEmpty()) {
            return TrackerResult.error(400, "Parameter 'gps_id' wajib diisi");
        }

        PoiResolution poi = resolvePoi(poiLat, poiLong, poiRadius);
        if (poi.getError() != null) {
            return TrackerResult.error(400, poi.getError());
        }
        PoiFilter poiFilter = poi.getFilter();

        RateLimitDecision rateDecision = checkRateLimit(clientKey);
        if (!rateDecision.isAllowed()) {
            return TrackerResult.error(429, "Rate limit exceeded. Coba lagi dalam "
                    + rateDecision.getResetEpoch() + " detik.");
        }

        ZoneId zone = ZoneId.of("Asia/Jakarta");
        Instant from;
        Instant to;
        try {
            from = (startDt == null || startDt.trim().isEmpty())
                    ? LocalDate.now(zone).atStartOfDay(zone).toInstant()
                    : parseDate(startDt);
            to = (endDt == null || endDt.trim().isEmpty())
                    ? LocalDate.now(zone).atTime(23, 59, 59).atZone(zone).toInstant()
                    : parseDate(endDt);
        } catch (Exception e) {
            return TrackerResult.error(400,
                    "Format 'start_dt' atau 'end_dt' tidak valid. Gunakan ISO 8601 atau 'yyyy-MM-dd HH:mm:ss'");
        }
        if (from.isAfter(to)) {
            return TrackerResult.error(400, "'start_dt' tidak boleh setelah 'end_dt'");
        }
        if (Duration.between(from, to).toDays() > MAX_RANGE_DAYS) {
            return TrackerResult.error(400, "Range tanggal tidak boleh lebih dari " + MAX_RANGE_DAYS + " hari");
        }

        String fromIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME
                .format(from.atOffset(ZoneOffset.UTC));
        String toIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME
                .format(to.atOffset(ZoneOffset.UTC));

        try {
            String imeiTrimmed = imei.trim();
            List<TraccarDeviceDto> devices = traccarApiClient.findDevicesByUniqueId(imeiTrimmed, authorization);
            if (devices.isEmpty()) {
                return TrackerResult.error(404, "Device tidak ditemukan: " + imeiTrimmed);
            }
            long deviceId = devices.get(0).getId();
            List<TraccarPositionDto> positions =
                    traccarApiClient.findPositions(deviceId, fromIso, toIso, authorization);
            if (poiFilter != null) {
                positions = filterByRadius(positions, poiFilter);
            }

            TrackerHistory history = buildHistory(positions, imeiTrimmed, devices.get(0).getName());
            return TrackerResult.ok(
                    TrackerHistoryResponse.success("Data riwayat rute GPS berhasil diambil", history),
                    rateDecision);

        } catch (TraccarApiException e) {
            LOGGER.warn("Traccar API error: {}", e.getMessage());
            return TrackerResult.error(e.getHttpStatus(), e.getMessage());
        } catch (Exception e) {
            LOGGER.error("Unexpected error pada TrackerGpsService.fetchHistory", e);
            return TrackerResult.error(500, "Internal error: " + e.getMessage());
        }
    }

    private TrackerHistory buildHistory(
            List<TraccarPositionDto> positions, String imei, String deviceName) {
        List<TraccarPositionDto> sorted = new ArrayList<>(positions);
        sorted.sort((a, b) -> {
            Instant ta = parseFixTime(a.getFixTime());
            Instant tb = parseFixTime(b.getFixTime());
            if ((ta == null) != (tb == null)) {
                return ta == null ? -1 : 1;
            }
            if (ta != null) {
                int byTime = ta.compareTo(tb);
                if (byTime != 0) {
                    return byTime;
                }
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

    private BigDecimal coord(double value) {
        return new BigDecimal(Double.toString(value)).setScale(6, RoundingMode.HALF_UP);
    }

    private List<TraccarPositionDto> filterByRadius(List<TraccarPositionDto> positions, PoiFilter filter) {
        List<TraccarPositionDto> result = new ArrayList<>(positions.size());
        for (TraccarPositionDto p : positions) {
            double distance = haversineMeters(
                    filter.getLat(), filter.getLon(), p.getLatitude(), p.getLongitude());
            if (distance <= filter.getRadius()) {
                result.add(p);
            }
        }
        return result;
    }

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
            return false;
        }
        return candidateTime != null;
    }

    private Instant parseFixTime(String fixTime) {
        if (fixTime == null || fixTime.trim().isEmpty()) {
            return null;
        }
        String value = fixTime.trim();
        try {
            return Instant.parse(value);
        } catch (Exception ignored) {
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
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

    private double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        a = Math.min(1.0, a);
        return EARTH_RADIUS_METERS * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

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

    private boolean isMoving(TraccarPositionDto position) {
        Object motion = position.getAttributes() != null ? position.getAttributes().get("motion") : null;
        if (motion instanceof Boolean) {
            return (Boolean) motion;
        }
        return position.getSpeed() > 0;
    }

    private ValidationResult validateGpsIds(String gpsIds) {
        if (gpsIds == null || gpsIds.trim().isEmpty()) {
            return ValidationResult.invalid("Parameter 'gps_ids' wajib diisi");
        }
        if (parseImeis(gpsIds).isEmpty()) {
            return ValidationResult.invalid("Parameter 'gps_ids' tidak valid");
        }
        return ValidationResult.valid();
    }

    private ValidationResult validateDateRange(String startDt, String endDt) {
        if (startDt == null || startDt.trim().isEmpty()) {
            return ValidationResult.invalid("Parameter 'start_dt' wajib diisi");
        }
        if (endDt == null || endDt.trim().isEmpty()) {
            return ValidationResult.invalid("Parameter 'end_dt' wajib diisi");
        }
        Instant from;
        Instant to;
        try {
            from = parseDate(startDt);
            to = parseDate(endDt);
        } catch (Exception e) {
            return ValidationResult.invalid(
                    "Format 'start_dt' atau 'end_dt' tidak valid. Gunakan ISO 8601 atau 'yyyy-MM-dd HH:mm:ss'");
        }
        if (from.isAfter(to)) {
            return ValidationResult.invalid("'start_dt' tidak boleh setelah 'end_dt'");
        }
        if (Duration.between(from, to).toDays() > MAX_RANGE_DAYS) {
            return ValidationResult.invalid("Range tanggal tidak boleh lebih dari " + MAX_RANGE_DAYS + " hari");
        }
        return ValidationResult.valid();
    }

    private List<String> parseImeis(String gpsIds) {
        List<String> result = new ArrayList<>();
        for (String token : gpsIds.split(",")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private String toIso(String input) {
        Instant instant = parseDate(input);
        return java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME
                .format(instant.atZone(java.time.ZoneOffset.UTC));
    }

    private Instant parseDate(String input) {
        String value = input.trim();
        try {
            return Instant.parse(value);
        } catch (Exception ignored) {
        }
        try {
            return java.time.OffsetDateTime.parse(value).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return java.time.LocalDateTime.parse(value, java.time.format.DateTimeFormatter
                            .ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT))
                    .atZone(java.time.ZoneId.of("Asia/Jakarta"))
                    .toInstant();
        } catch (Exception ignored) {
        }
        try {
            return java.time.LocalDateTime.parse(value, java.time.format.DateTimeFormatter
                            .ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT))
                    .atZone(java.time.ZoneId.of("Asia/Jakarta"))
                    .toInstant();
        } catch (Exception ignored) {
        }
        try {
            return java.time.LocalDate.parse(value, java.time.format.DateTimeFormatter
                            .ofPattern("yyyy-MM-dd", Locale.ROOT))
                    .atStartOfDay(java.time.ZoneId.of("Asia/Jakarta"))
                    .toInstant();
        } catch (Exception ignored) {
        }
        throw new IllegalArgumentException("Format tanggal tidak dikenali: " + input);
    }

    private RateLimitDecision checkRateLimit(String clientKey) {
        String key = clientKey == null || clientKey.isEmpty() ? "anonymous" : clientKey;
        Instant now = Instant.now();
        Bucket bucket = rateBuckets.computeIfAbsent(key, k -> new Bucket(now));
        synchronized (bucket) {
            if (Duration.between(bucket.windowStart, now).compareTo(RATE_WINDOW) >= 0) {
                bucket.windowStart = now;
                bucket.count = 0;
            }
            if (bucket.count >= RATE_LIMIT_PER_MINUTE) {
                long resetEpoch = bucket.windowStart.plus(RATE_WINDOW).getEpochSecond();
                return RateLimitDecision.denied(resetEpoch);
            }
            bucket.count++;
            int remaining = RATE_LIMIT_PER_MINUTE - bucket.count;
            long resetEpoch = bucket.windowStart.plus(RATE_WINDOW).getEpochSecond();
            return RateLimitDecision.allowed(remaining, resetEpoch);
        }
    }

    public Map<String, String> buildRateLimitHeaders(RateLimitDecision decision) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Ratelimit-Limit", String.valueOf(RATE_LIMIT_PER_MINUTE));
        headers.put("X-Ratelimit-Remaining", String.valueOf(Math.max(0, decision.getRemaining())));
        headers.put("X-Ratelimit-Reset", String.valueOf(decision.getResetEpoch()));
        return headers;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static class Bucket {
        private Instant windowStart;
        private int count;

        Bucket(Instant start) {
            this.windowStart = start;
            this.count = 0;
        }
    }

    private static final class ValidationResult {
        private final boolean valid;
        private final String error;

        private ValidationResult(boolean valid, String error) {
            this.valid = valid;
            this.error = error;
        }

        static ValidationResult valid() {
            return new ValidationResult(true, null);
        }

        static ValidationResult invalid(String error) {
            return new ValidationResult(false, error);
        }

        boolean isValid() {
            return valid;
        }

        String getError() {
            return error;
        }
    }

    private static final class PoiFilter {
        private final double lat;
        private final double lon;
        private final double radius;

        private PoiFilter(double lat, double lon, double radius) {
            this.lat = lat;
            this.lon = lon;
            this.radius = radius;
        }

        double getLat() {
            return lat;
        }

        double getLon() {
            return lon;
        }

        double getRadius() {
            return radius;
        }
    }

    private static final class PoiResolution {
        private final String error;
        private final PoiFilter filter;

        private PoiResolution(String error, PoiFilter filter) {
            this.error = error;
            this.filter = filter;
        }

        static PoiResolution none() {
            return new PoiResolution(null, null);
        }

        static PoiResolution of(PoiFilter filter) {
            return new PoiResolution(null, filter);
        }

        static PoiResolution invalid(String error) {
            return new PoiResolution(error, null);
        }

        String getError() {
            return error;
        }

        PoiFilter getFilter() {
            return filter;
        }
    }

    public static final class RateLimitDecision {
        private final boolean allowed;
        private final int remaining;
        private final long resetEpoch;

        private RateLimitDecision(boolean allowed, int remaining, long resetEpoch) {
            this.allowed = allowed;
            this.remaining = remaining;
            this.resetEpoch = resetEpoch;
        }

        static RateLimitDecision allowed(int remaining, long resetEpoch) {
            return new RateLimitDecision(true, remaining, resetEpoch);
        }

        static RateLimitDecision denied(long resetEpoch) {
            return new RateLimitDecision(false, 0, resetEpoch);
        }

        public boolean isAllowed() {
            return allowed;
        }

        public int getRemaining() {
            return remaining;
        }

        public long getResetEpoch() {
            return resetEpoch;
        }
    }

    public static final class TrackerGpsResult {
        private final int httpStatus;
        private final TrackerGpsResponse body;
        private final RateLimitDecision rateDecision;

        private TrackerGpsResult(int httpStatus, TrackerGpsResponse body, RateLimitDecision rateDecision) {
            this.httpStatus = httpStatus;
            this.body = body;
            this.rateDecision = rateDecision;
        }

        static TrackerGpsResult ok(List<TrackerGpsPosition> positions, RateLimitDecision rateDecision) {
            TrackerGpsResponse response = TrackerGpsResponse.success(
                    "Data GPS positions berhasil diambil", positions);
            return new TrackerGpsResult(200, response, rateDecision);
        }

        static TrackerGpsResult error(int httpStatus, String message) {
            return new TrackerGpsResult(httpStatus, TrackerGpsResponse.error(message), null);
        }

        public int getHttpStatus() {
            return httpStatus;
        }

        public TrackerGpsResponse getBody() {
            return body;
        }

        public RateLimitDecision getRateDecision() {
            return rateDecision;
        }
    }

    public static final class TrackerStatsResult {
        private final int httpStatus;
        private final Object body;
        private final RateLimitDecision rateDecision;

        private TrackerStatsResult(int httpStatus, Object body, RateLimitDecision rateDecision) {
            this.httpStatus = httpStatus;
            this.body = body;
            this.rateDecision = rateDecision;
        }

        static TrackerStatsResult ok(TrackerStats stats, RateLimitDecision rateDecision) {
            TrackerStatsResponse response = TrackerStatsResponse.success(
                    "Data statistik GPS berhasil diambil", stats);
            return new TrackerStatsResult(200, response, rateDecision);
        }

        static TrackerStatsResult error(int httpStatus, String message) {
            return new TrackerStatsResult(httpStatus, TrackerGpsResponse.error(message), null);
        }

        public int getHttpStatus() {
            return httpStatus;
        }

        public Object getBody() {
            return body;
        }

        public RateLimitDecision getRateDecision() {
            return rateDecision;
        }
    }

    public static final class TrackerResult {
        private final int httpStatus;
        private final Object body;
        private final RateLimitDecision rateDecision;

        private TrackerResult(int httpStatus, Object body, RateLimitDecision rateDecision) {
            this.httpStatus = httpStatus;
            this.body = body;
            this.rateDecision = rateDecision;
        }

        static TrackerResult ok(Object body, RateLimitDecision rateDecision) {
            return new TrackerResult(200, body, rateDecision);
        }

        static TrackerResult error(int httpStatus, String message) {
            return new TrackerResult(httpStatus, TrackerGpsResponse.error(message), null);
        }

        public int getHttpStatus() {
            return httpStatus;
        }

        public Object getBody() {
            return body;
        }

        public RateLimitDecision getRateDecision() {
            return rateDecision;
        }
    }
}
