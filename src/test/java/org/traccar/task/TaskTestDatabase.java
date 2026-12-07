package org.traccar.task;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.UUID;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.traccar.config.Config;
import org.traccar.model.Device;
import org.traccar.model.User;
import org.traccar.storage.DatabaseStorage;
import org.traccar.storage.Storage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Request;

import com.fasterxml.jackson.databind.ObjectMapper;

import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.resource.DirectoryResourceAccessor;
import liquibase.resource.ResourceAccessor;

/**
 * Fresh in-memory H2 database migrated with the real {@code schema/changelog-master.xml}.
 */
public final class TaskTestDatabase {

    private static final String USER = "sa";
    private static final String PASSWORD = "";

    private TaskTestDatabase() {
    }

    public static DataSource create() {
        String url = "jdbc:h2:mem:task_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        migrate(url);
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(url);
        dataSource.setUser(USER);
        dataSource.setPassword(PASSWORD);
        return dataSource;
    }

    /** Runs the master changelog against the database at {@code url}, as {@code DatabaseModule} does. */
    static void migrate(String url) {
        System.setProperty("liquibase.analytics.enabled", "false");
        System.setProperty("liquibase.changelogLockWaitTimeInMinutes", "1");
        try {
            ResourceAccessor accessor = new DirectoryResourceAccessor(Path.of("schema").toAbsolutePath());
            Database database = DatabaseFactory.getInstance().openDatabase(
                    url, USER, PASSWORD, "org.h2.Driver", null, null, null, accessor);
            try (Liquibase liquibase = new Liquibase("changelog-master.xml", accessor, database)) {
                liquibase.update(new Contexts());
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void migrate(DataSource dataSource) {
        migrate(((JdbcDataSource) dataSource).getURL());
    }

    public static DatabaseStorage storage(DataSource dataSource) {
        return new DatabaseStorage(new Config(), dataSource, new ObjectMapper());
    }

    public static long addDevice(Storage storage, String uniqueId) throws StorageException {
        Device device = new Device();
        device.setName(uniqueId);
        device.setUniqueId(uniqueId);
        return storage.addObject(device, new Request(new Columns.Exclude("id")));
    }

    static long addUser(Storage storage, String email, boolean admin) throws StorageException {
        User user = new User();
        user.setName(email);
        user.setEmail(email);
        user.setAdministrator(admin);
        return storage.addObject(user, new Request(new Columns.Exclude("id")));
    }

    static String sql(DataSource dataSource, String statement) {
        try (var connection = dataSource.getConnection(); var jdbc = connection.createStatement()) {
            jdbc.execute(statement);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return null;
    }

}
