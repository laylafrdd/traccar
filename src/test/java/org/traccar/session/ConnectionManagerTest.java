package org.traccar.session;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.traccar.broadcast.BroadcastService;
import org.traccar.config.Config;
import org.traccar.database.DeviceLookupService;
import org.traccar.database.NotificationManager;
import org.traccar.model.Task;
import org.traccar.session.cache.CacheManager;
import org.traccar.storage.Storage;

class ConnectionManagerTest {

    private ConnectionManager connectionManager;
    private ConnectionManager.UpdateListener listener1;
    private ConnectionManager.UpdateListener listener2;
    private ConnectionManager.UpdateListener listener3;

    @BeforeEach
    void setUp() throws Exception {
        connectionManager = new ConnectionManager(
                new Config(), mock(CacheManager.class), mock(Storage.class),
                mock(NotificationManager.class), mock(BroadcastService.class), mock(DeviceLookupService.class));
        listener1 = mock(ConnectionManager.UpdateListener.class);
        listener2 = mock(ConnectionManager.UpdateListener.class);
        listener3 = mock(ConnectionManager.UpdateListener.class);
        connectionManager.addListener(1L, listener1);
        connectionManager.addListener(2L, listener2);
        connectionManager.addListener(3L, listener3);
    }

    @Test
    void updateTaskReachesGivenUsersWithoutDeviceLink() {
        Task task = new Task();
        task.setId(5);
        task.setDeviceId(77);

        connectionManager.updateTask(Set.of(1L, 2L), task);

        verify(listener1).onUpdateTask(task);
        verify(listener2).onUpdateTask(task);
        verify(listener3, never()).onUpdateTask(any());
    }

    @Test
    void removeTaskReachesOnlyGivenUsers() {
        connectionManager.removeTask(List.of(2L), 9L);

        verify(listener2).onRemoveTask(9L);
        verify(listener1, never()).onRemoveTask(anyLong());
        verify(listener3, never()).onRemoveTask(anyLong());
    }

    @Test
    void userWithoutListenerIsIgnored() {
        Task task = new Task();
        task.setId(5);

        connectionManager.updateTask(List.of(42L, 1L), task);
        connectionManager.removeTask(List.of(42L), 9L);

        verify(listener1).onUpdateTask(task);
        verify(listener1, never()).onRemoveTask(anyLong());
    }
}
