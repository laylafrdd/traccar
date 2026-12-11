package org.traccar.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.eclipse.jetty.websocket.api.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.traccar.model.Task;
import org.traccar.session.ConnectionManager;
import org.traccar.storage.Storage;

class AsyncSocketTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Session session;
    private AsyncSocket socket;

    @BeforeEach
    void setUp() {
        session = mock(Session.class);
        when(session.isOpen()).thenReturn(true);
        socket = new AsyncSocket(objectMapper, mock(ConnectionManager.class), mock(Storage.class), 1L);
        socket.onWebSocketOpen(session);
    }

    private JsonNode lastPayload() throws Exception {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(session, atLeastOnce()).sendText(captor.capture(), any());
        List<String> values = captor.getAllValues();
        return objectMapper.readTree(values.get(values.size() - 1));
    }

    @Test
    void updateTaskSendsTasksCollection() throws Exception {
        Task task = new Task();
        task.setId(5);

        socket.onUpdateTask(task);

        assertEquals(5, lastPayload().get("tasks").get(0).get("id").asLong());
    }

    @Test
    void removeTaskSendsRemovedTaskIds() throws Exception {
        socket.onRemoveTask(9);

        assertEquals(objectMapper.readTree("{\"removedTasks\":[9]}"), lastPayload());
    }
}
