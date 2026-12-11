package org.traccar.task;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.traccar.task.TaskWaypoints.Waypoint;
import org.traccar.task.TaskWaypoints.WaypointStatus;

class TaskWaypointsTest {

    private static Waypoint stop(String label) {
        return new Waypoint(-6.2, 106.8, label, null);
    }

    private static List<Waypoint> stops(int count) {
        return new ArrayList<>(Collections.nCopies(count, stop("Stop")));
    }

    private static void assertRejected(String message, List<Waypoint> waypoints, int lockedPrefix) {
        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class, () -> TaskWaypoints.validate(waypoints, lockedPrefix));
        assertEquals(message, e.getMessage());
    }

    @Test
    void readsLegacyWaypointsAndDropsUnknownKeysOnWrite() {
        List<Waypoint> waypoints = TaskWaypoints.readWaypoints("[{\"latitude\":1,\"longitude\":2,\"reached\":false}]");

        assertEquals(List.of(new Waypoint(1.0, 2.0, null, null)), waypoints);
        assertEquals("[{\"latitude\":1.0,\"longitude\":2.0}]", TaskWaypoints.write(waypoints));
    }

    @Test
    void readsBlankWaypointsAsEmptyAndRejectsMalformed() {
        assertEquals(List.of(), TaskWaypoints.readWaypoints(null));
        assertEquals(List.of(), TaskWaypoints.readWaypoints(" "));
        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class, () -> TaskWaypoints.readWaypoints("[{"));
        assertEquals("Invalid waypoints", e.getMessage());
    }

    @Test
    void normalizesStatusesToWaypointCount() {
        assertEquals(Collections.nCopies(3, WaypointStatus.unreached()), TaskWaypoints.readStatuses(null, 3));

        assertEquals(
                List.of(new WaypointStatus(true, 5L)),
                TaskWaypoints.readStatuses("[{\"reached\":true,\"reachedAt\":5},{\"reached\":false}]", 1));

        assertEquals(
                List.of(new WaypointStatus(true, 5L), WaypointStatus.unreached(), WaypointStatus.unreached()),
                TaskWaypoints.readStatuses("[{\"reached\":true,\"reachedAt\":5},null]", 3));
    }

    @Test
    void writesStatusesInStoredShape() {
        assertEquals(
                "[{\"reached\":false},{\"reached\":true,\"reachedAt\":7}]",
                TaskWaypoints.write(List.of(WaypointStatus.unreached(), new WaypointStatus(true, 7L))));
    }

    @Test
    void canonicalizeTrimsAndNullsBlanks() {
        List<Waypoint> canonical = TaskWaypoints.canonicalize(List.of(
                new Waypoint(1.0, 2.0, "  Gudang  ", " \t "),
                new Waypoint(3.0, 4.0, "   ", " ring bell ")));

        assertEquals(List.of(
                new Waypoint(1.0, 2.0, "Gudang", null),
                new Waypoint(3.0, 4.0, null, "ring bell")), canonical);
    }

    @Test
    void validateRejectsWaypointCountOutsideLimits() {
        assertRejected("Task must have between 1 and 50 waypoints", List.of(), 0);
        assertRejected("Task must have between 1 and 50 waypoints", stops(51), 0);
        assertDoesNotThrow(() -> TaskWaypoints.validate(stops(50), 0));
    }

    @Test
    void validateRejectsInvalidCoordinates() {
        assertRejected("Invalid waypoint coordinates", List.of(new Waypoint(Double.NaN, 1.0, "A", null)), 0);
        assertRejected("Invalid waypoint coordinates", List.of(new Waypoint(91.0, 1.0, "A", null)), 0);
        assertRejected("Invalid waypoint coordinates", List.of(new Waypoint(1.0, -181.0, "A", null)), 0);
        assertRejected("Invalid waypoint coordinates", List.of(new Waypoint(null, 1.0, "A", null)), 0);
    }

    @Test
    void validateRequiresLabelsFromLockedPrefix() {
        assertRejected("Waypoint label is required", List.of(stop("A"), stop(null)), 1);
        assertDoesNotThrow(() -> TaskWaypoints.validate(List.of(stop(null), stop("B")), 1));
    }

    @Test
    void validateRejectsLongLabelAndNote() {
        assertRejected("Waypoint label is too long", List.of(stop("x".repeat(129))), 0);
        assertDoesNotThrow(() -> TaskWaypoints.validate(List.of(stop("x".repeat(128))), 0));
        assertRejected("Waypoint note is too long",
                List.of(new Waypoint(1.0, 1.0, "A", "n".repeat(501))), 0);
        assertDoesNotThrow(() -> TaskWaypoints.validate(List.of(new Waypoint(1.0, 1.0, "A", "n".repeat(500))), 0));
    }

    @Test
    void reachedPrefixCountsLeadingReached() {
        WaypointStatus reached = new WaypointStatus(true, 1L);
        assertEquals(2, TaskWaypoints.reachedPrefix(
                List.of(reached, reached, WaypointStatus.unreached(), reached)));
    }

    @Test
    void withinComparesDistanceToRadius() {
        Waypoint waypoint = new Waypoint(0.0, 0.0, "A", null);
        assertTrue(TaskWaypoints.within(waypoint, 0.0005, 0.0, 100));
        assertFalse(TaskWaypoints.within(waypoint, 0.01, 0.0, 100));
    }

    @Test
    void tokensAreRandomAndWellFormed() {
        String first = TaskTokens.generate();
        String second = TaskTokens.generate();

        assertEquals(43, first.length());
        assertTrue(TaskTokens.isWellFormed(first));
        assertNotEquals(first, second);
    }

    @Test
    void isWellFormedRejectsMalformedTokens() {
        assertFalse(TaskTokens.isWellFormed(null));
        assertFalse(TaskTokens.isWellFormed("abc"));
        assertFalse(TaskTokens.isWellFormed("a".repeat(42) + "."));
    }

}
