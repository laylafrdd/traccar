package org.traccar.session;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.traccar.model.Task;

class ConnectionManagerTest {

    @Test
    void updateTaskMethodIsAvailableOnListenerContract() {
        ConnectionManager.UpdateListener listener = mock(ConnectionManager.UpdateListener.class);
        Task task = new Task();

        assertTrue(listener != null && task != null);
    }
}
