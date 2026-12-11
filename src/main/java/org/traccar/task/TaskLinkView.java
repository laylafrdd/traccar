package org.traccar.task;

import java.util.ArrayList;
import java.util.List;

import org.traccar.model.Task;
import org.traccar.model.Task.TaskStatus;
import org.traccar.task.TaskWaypoints.Waypoint;
import org.traccar.task.TaskWaypoints.WaypointStatus;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Public driver-link projection of a task: only what the driver needs, never identifiers, tokens or timestamps.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TaskLinkView(String name, String status, List<Stop> waypoints) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Stop(String label, String note, double latitude, double longitude, boolean reached) {
    }

    public static TaskLinkView from(Task task) {
        String status = task.getStatus();
        if (!TaskStatus.PENDING.name().equals(status) && !TaskStatus.IN_PROGRESS.name().equals(status)) {
            return new TaskLinkView(task.getName(), status, null);
        }
        List<Waypoint> waypoints = TaskWaypoints.canonicalize(TaskWaypoints.readWaypoints(task.getWaypoints()));
        List<WaypointStatus> statuses = TaskWaypoints.readStatuses(task.getWaypointStatus(), waypoints.size());
        List<Stop> stops = new ArrayList<>(waypoints.size());
        for (int i = 0; i < waypoints.size(); i++) {
            Waypoint waypoint = waypoints.get(i);
            stops.add(new Stop(waypoint.label(), waypoint.note(),
                    waypoint.latitude(), waypoint.longitude(), statuses.get(i).reached()));
        }
        return new TaskLinkView(task.getName(), status, stops);
    }

}
