package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.traccar.config.Config;
import org.traccar.config.Keys;

import jakarta.inject.Singleton;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Singleton
public class TraccarApiClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(TraccarApiClient.class);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final int timeoutMs;

    @Inject
    public TraccarApiClient(Config config, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.baseUrl = resolveBaseUrl(config);
        Long webTimeout = config.getLong(Keys.WEB_TIMEOUT);
        this.timeoutMs = webTimeout != null ? webTimeout.intValue() : 30000;

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    private String resolveBaseUrl(Config config) {
        String configured = config.getString(Keys.TRACKER_PROXY_BASE_URL);
        if (configured != null && !configured.isEmpty()) {
            return configured.endsWith("/") ? configured.substring(0, configured.length() - 1) : configured;
        }
        String address = config.getString(Keys.WEB_ADDRESS);
        int port = config.getInteger(Keys.WEB_PORT);
        String host = address == null || address.isEmpty() ? "localhost" : address;
        return "http://" + host + ":" + port;
    }

    private void requireAuthorization(String authorization) throws TraccarApiException {
        if (authorization == null || authorization.isBlank()) {
            throw new TraccarApiException("Autentikasi diperlukan", 401);
        }
    }

    public List<TraccarDeviceDto> findDevicesByUniqueId(String uniqueId, String authorization)
            throws TraccarApiException {
        requireAuthorization(authorization);
        String url = baseUrl + "/api/devices?uniqueId="
                + URLEncoder.encode(uniqueId, StandardCharsets.UTF_8);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", authorization)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new TraccarApiException("Traccar auth gagal: HTTP " + response.statusCode(), 502);
            }
            if (response.statusCode() >= 400) {
                throw new TraccarApiException(
                        "Traccar error saat lookup device: HTTP " + response.statusCode(), 502);
            }
            List<TraccarDeviceDto> devices = objectMapper.readValue(
                    response.body(), new TypeReference<List<TraccarDeviceDto>>() { });
            return devices != null ? devices : new ArrayList<>();
        } catch (TraccarApiException e) {
            throw e;
        } catch (Exception e) {
            LOGGER.warn("Gagal hit Traccar devices API: {}", e.getMessage());
            throw new TraccarApiException("Traccar server tidak dapat dihubungi: " + e.getMessage(), 503);
        }
    }

    public List<TraccarPositionDto> findPositions(long deviceId, String fromIso, String toIso, String authorization)
            throws TraccarApiException {
        requireAuthorization(authorization);
        StringBuilder url = new StringBuilder(baseUrl).append("/api/positions")
                .append("?deviceId=").append(deviceId);
        if (fromIso != null) {
            url.append("&from=").append(URLEncoder.encode(fromIso, StandardCharsets.UTF_8));
        }
        if (toIso != null) {
            url.append("&to=").append(URLEncoder.encode(toIso, StandardCharsets.UTF_8));
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url.toString()))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", authorization)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new TraccarApiException(
                        "Traccar error saat ambil posisi: HTTP " + response.statusCode(), 502);
            }
            List<TraccarPositionDto> positions = objectMapper.readValue(
                    response.body(), new TypeReference<List<TraccarPositionDto>>() { });
            return positions != null ? positions : new ArrayList<>();
        } catch (TraccarApiException e) {
            throw e;
        } catch (Exception e) {
            LOGGER.warn("Gagal hit Traccar positions API: {}", e.getMessage());
            throw new TraccarApiException("Traccar server tidak dapat dihubungi: " + e.getMessage(), 503);
        }
    }

    public List<TraccarDeviceDto> findAllDevices(String authorization) throws TraccarApiException {
        requireAuthorization(authorization);
        String url = baseUrl + "/api/devices";
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", authorization)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new TraccarApiException("Traccar auth gagal: HTTP " + response.statusCode(), 502);
            }
            if (response.statusCode() >= 400) {
                throw new TraccarApiException(
                        "Traccar error saat lookup devices: HTTP " + response.statusCode(), 502);
            }
            List<TraccarDeviceDto> devices = objectMapper.readValue(
                    response.body(), new TypeReference<List<TraccarDeviceDto>>() { });
            return devices != null ? devices : new ArrayList<>();
        } catch (TraccarApiException e) {
            throw e;
        } catch (Exception e) {
            LOGGER.warn("Gagal hit Traccar devices API: {}", e.getMessage());
            throw new TraccarApiException("Traccar server tidak dapat dihubungi: " + e.getMessage(), 503);
        }
    }

    public List<TraccarPositionDto> findLatestPositions(String authorization) throws TraccarApiException {
        requireAuthorization(authorization);
        String url = baseUrl + "/api/positions";
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", authorization)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new TraccarApiException(
                        "Traccar error saat ambil posisi: HTTP " + response.statusCode(), 502);
            }
            List<TraccarPositionDto> positions = objectMapper.readValue(
                    response.body(), new TypeReference<List<TraccarPositionDto>>() { });
            return positions != null ? positions : new ArrayList<>();
        } catch (TraccarApiException e) {
            throw e;
        } catch (Exception e) {
            LOGGER.warn("Gagal hit Traccar positions API: {}", e.getMessage());
            throw new TraccarApiException("Traccar server tidak dapat dihubungi: " + e.getMessage(), 503);
        }
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public static class TraccarApiException extends Exception {
        private final int httpStatus;

        public TraccarApiException(String message, int httpStatus) {
            super(message);
            this.httpStatus = httpStatus;
        }

        public int getHttpStatus() {
            return httpStatus;
        }
    }
}
