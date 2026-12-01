package org.traccar.api.resource.tracker;

import org.traccar.api.resource.tracker.TrackerGpsService.RateLimitDecision;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/kendaraan-tracker-gps/tracking-gps")
@Produces(MediaType.APPLICATION_JSON)
public class TrackerGpsResource {

    private final TrackerGpsService service;

    @Inject
    public TrackerGpsResource(TrackerGpsService service) {
        this.service = service;
    }

    @GET
    public Response get(
            @QueryParam("gps_ids") String gpsIds,
            @QueryParam("start_dt") String startDt,
            @QueryParam("end_dt") String endDt,
            @QueryParam("is_realtime") String isRealtime,
            @QueryParam("poi_lat") String poiLat,
            @QueryParam("poi_long") String poiLong,
            @QueryParam("poi_radius") String poiRadius,
            @QueryParam("stats") String stats,
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Forwarded-For") String forwardedFor,
            @HeaderParam("X-Real-IP") String realIp) {
        return handleTracking(authorization, gpsIds, startDt, endDt, isRealtime,
                poiLat, poiLong, poiRadius, forwardedFor, realIp);
    }

    @GET
    @Path("/gps/{gpsId}")
    public Response getByGpsId(
            @PathParam("gpsId") String gpsId,
            @QueryParam("start_dt") String startDt,
            @QueryParam("end_dt") String endDt,
            @QueryParam("is_realtime") String isRealtime,
            @QueryParam("poi_lat") String poiLat,
            @QueryParam("poi_long") String poiLong,
            @QueryParam("poi_radius") String poiRadius,
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Forwarded-For") String forwardedFor,
            @HeaderParam("X-Real-IP") String realIp) {
        return handleTracking(authorization, gpsId, startDt, endDt, isRealtime,
                poiLat, poiLong, poiRadius, forwardedFor, realIp);
    }

    @GET
    @Path("/gps/{gpsId}/history")
    public Response getHistory(
            @PathParam("gpsId") String gpsId,
            @QueryParam("start_dt") String startDt,
            @QueryParam("end_dt") String endDt,
            @QueryParam("poi_lat") String poiLat,
            @QueryParam("poi_long") String poiLong,
            @QueryParam("poi_radius") String poiRadius,
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Forwarded-For") String forwardedFor,
            @HeaderParam("X-Real-IP") String realIp) {
        String clientKey = realIp != null ? realIp
                : (forwardedFor != null ? forwardedFor.split(",")[0].trim() : "anonymous");
        TrackerGpsService.TrackerResult result = service.fetchHistory(
                authorization, gpsId, startDt, endDt, clientKey, poiLat, poiLong, poiRadius);
        return TrackerHttpSupport.buildResponse(
                result.getHttpStatus(), result.getBody(), result.getRateDecision(), service);
    }

    @GET
    @Path("/stats")
    public Response getStats(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Forwarded-For") String forwardedFor,
            @HeaderParam("X-Real-IP") String realIp) {
        String clientKey = realIp != null ? realIp
                : (forwardedFor != null ? forwardedFor.split(",")[0].trim() : "anonymous");
        TrackerGpsService.TrackerStatsResult result = service.fetchStats(authorization, clientKey);
        return TrackerHttpSupport.buildResponse(
                result.getHttpStatus(), result.getBody(), result.getRateDecision(), service);
    }

    private Response handleTracking(
            String authorization, String gpsIds, String startDt, String endDt, String isRealtime,
            String poiLat, String poiLong, String poiRadius, String forwardedFor, String realIp) {

        boolean realtime = isRealtime != null
                && (isRealtime.equalsIgnoreCase("true") || isRealtime.equals("1"));

        String clientKey = realIp != null ? realIp
                : (forwardedFor != null ? forwardedFor.split(",")[0].trim() : "anonymous");

        TrackerGpsResult result = service.fetch(
                authorization, gpsIds, startDt, endDt, realtime, poiLat, poiLong, poiRadius, clientKey);
        RateLimitDecision rateDecision = result.getRateDecision();
        return TrackerHttpSupport.buildResponse(result, rateDecision, service);
    }
}
