package org.traccar.api.resource.tracker;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class TrackerPositionTransformer {

    private static final double KNOTS_TO_KMH = 1.852;
    private static final ZoneId CLIENT_ZONE = ZoneId.of("Asia/Jakarta");
    private static final DateTimeFormatter OUTPUT_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssxxx", Locale.ROOT);

    private TrackerPositionTransformer() {
    }

    public static TrackerGpsPosition transform(
            TraccarPositionDto source, String gpsId, String deviceName) {

        TrackerGpsPosition target = new TrackerGpsPosition();
        target.setTime(formatTime(source.getFixTime()));
        target.setGpsId(gpsId);
        target.setLatitude(formatCoordinate(source.getLatitude()));
        target.setLongitude(formatCoordinate(source.getLongitude()));
        target.setAltitude(formatInteger(source.getAltitude()));
        target.setSpeed(formatInteger(source.getSpeed() * KNOTS_TO_KMH));
        target.setCourse(formatInteger(source.getCourse()));
        target.setAttributes(buildAttributes(source, deviceName));
        return target;
    }

    public static List<TrackerGpsPosition> transformAll(
            List<TraccarPositionDto> sources, String gpsId, String deviceName) {
        List<TrackerGpsPosition> result = new ArrayList<>(sources.size());
        for (TraccarPositionDto source : sources) {
            result.add(transform(source, gpsId, deviceName));
        }
        return result;
    }

    private static TrackerGpsAttributes buildAttributes(TraccarPositionDto source, String deviceName) {
        TrackerGpsAttributes attributes = new TrackerGpsAttributes();
        attributes.setDeviceName(deviceName);
        attributes.setGpsValid(source.isValid());
        attributes.setTrackerBattery(extractBattery(source.getAttributes()));
        attributes.setParking(computeParking(source));
        return attributes;
    }

    private static Integer extractBattery(Map<String, Object> attributes) {
        if (attributes == null) {
            return null;
        }
        Object value = attributes.get("batteryLevel");
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        return null;
    }

    private static boolean computeParking(TraccarPositionDto source) {
        Object motion = source.getAttributes() != null ? source.getAttributes().get("motion") : null;
        if (motion instanceof Boolean) {
            return !((Boolean) motion);
        }
        return source.getSpeed() <= 0;
    }

    private static String formatTime(String iso) {
        if (iso == null || iso.isEmpty()) {
            return null;
        }
        try {
            OffsetDateTime parsed = parseFlexible(iso);
            return parsed.atZoneSameInstant(CLIENT_ZONE).format(OUTPUT_FORMAT);
        } catch (DateTimeParseException e) {
            return iso;
        }
    }

    private static OffsetDateTime parseFlexible(String iso) {
        try {
            return OffsetDateTime.parse(iso);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(iso, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        } catch (DateTimeParseException ignored) {
        }
        return OffsetDateTime.parse(iso + "Z");
    }

    private static String formatCoordinate(double value) {
        return new BigDecimal(Double.toString(value))
                .setScale(6, RoundingMode.HALF_UP)
                .toPlainString();
    }

    private static String formatInteger(double value) {
        return Long.toString(Math.round(value));
    }

}
