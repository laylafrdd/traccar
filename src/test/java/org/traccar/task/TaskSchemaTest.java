package org.traccar.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.traccar.model.Task;
import org.traccar.storage.DatabaseStorage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;

import com.fasterxml.jackson.databind.ObjectMapper;

class TaskSchemaTest {

    private static String largeWaypoints() throws Exception {
        List<Map<String, Object>> waypoints = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            waypoints.add(Map.of(
                    "latitude", -6.2 + i * 0.001,
                    "longitude", 106.8 + i * 0.001,
                    "label", String.valueOf((char) ('a' + i % 26)).repeat(128),
                    "note", "n".repeat(500)));
        }
        String json = new ObjectMapper().writeValueAsString(waypoints);
        assert json.length() > 20_000;
        return json;
    }

    private static Task task(long deviceId, String waypoints, String driverToken) {
        Task task = new Task();
        task.setName("Delivery");
        task.setDeviceId(deviceId);
        task.setWaypoints(waypoints);
        task.setWaypointStatus("[]");
        task.setDriverToken(driverToken);
        return task;
    }

    private static long insert(DatabaseStorage storage, Task task) throws StorageException {
        return storage.addObject(task, new Request(new Columns.Exclude("id")));
    }

    private static void assertLargeTaskRoundTrips(DataSource dataSource) throws Exception {
        DatabaseStorage storage = TaskTestDatabase.storage(dataSource);
        long deviceId = TaskTestDatabase.addDevice(storage, "dev-" + System.nanoTime());
        String waypoints = largeWaypoints();
        String token = TaskTokens.generate();
        long id = insert(storage, task(deviceId, waypoints, token));

        Task stored = storage.getObject(Task.class, new Request(
                new Columns.All(), new Condition.Equals("id", id)));
        assertEquals(waypoints, stored.getWaypoints());
        assertEquals(token, stored.getDriverToken());
    }

    @Test
    void freshMigrationStoresLargeWaypointsAndToken() throws Exception {
        assertLargeTaskRoundTrips(TaskTestDatabase.create());
    }

    @Test
    void driverTokenIsUniqueButNullable() throws Exception {
        DatabaseStorage storage = TaskTestDatabase.storage(TaskTestDatabase.create());
        long deviceId = TaskTestDatabase.addDevice(storage, "dev-1");

        insert(storage, task(deviceId, "[]", null));
        insert(storage, task(deviceId, "[]", null));

        String token = TaskTokens.generate();
        insert(storage, task(deviceId, "[]", token));
        assertThrows(StorageException.class, () -> insert(storage, task(deviceId, "[]", token)));
    }

    @Test
    void migratesHandCreatedTableWithoutPstChanges() throws Exception {
        DataSource dataSource = TaskTestDatabase.create();
        TaskTestDatabase.sql(dataSource, "DROP INDEX idx_tasks_drivertoken");
        TaskTestDatabase.sql(dataSource, "ALTER TABLE tc_tasks DROP COLUMN drivertoken");
        TaskTestDatabase.sql(dataSource, "ALTER TABLE tc_tasks ALTER COLUMN waypoints SET DATA TYPE VARCHAR(4000)");
        TaskTestDatabase.sql(dataSource,
                "ALTER TABLE tc_tasks ALTER COLUMN waypointstatus SET DATA TYPE VARCHAR(4000)");
        TaskTestDatabase.sql(dataSource,
                "DELETE FROM DATABASECHANGELOG WHERE FILENAME = 'changelog-pst-task-driver'");

        TaskTestDatabase.migrate(dataSource);

        assertLargeTaskRoundTrips(dataSource);
    }

    @Test
    void skipsChangesAlreadyPresent() throws Exception {
        DataSource dataSource = TaskTestDatabase.create();
        TaskTestDatabase.sql(dataSource,
                "DELETE FROM DATABASECHANGELOG WHERE FILENAME = 'changelog-pst-task-driver'");

        TaskTestDatabase.migrate(dataSource);

        assertLargeTaskRoundTrips(dataSource);
    }

}
