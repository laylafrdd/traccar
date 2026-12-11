package org.traccar.api.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.traccar.api.BaseResource;
import org.traccar.api.security.PermissionsService;
import org.traccar.api.security.UserPrincipal;
import org.traccar.model.Device;
import org.traccar.model.ObjectOperation;
import org.traccar.model.Task;
import org.traccar.helper.LogAction;
import org.traccar.session.cache.CacheManager;
import org.traccar.task.TaskService;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

class TaskResourceTest {

    private final PermissionsService permissionsService = mock(PermissionsService.class);
    private final TaskService taskService = mock(TaskService.class);
    private final TaskResource resource = new TaskResource();

    private static void inject(Object target, Class<?> owner, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @BeforeEach
    void setUp() throws Exception {
        SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.getUserPrincipal()).thenReturn(new UserPrincipal(7, null));
        inject(resource, BaseResource.class, "permissionsService", permissionsService);
        inject(resource, BaseResource.class, "securityContext", securityContext);
        inject(resource, TaskResource.class, "taskService", taskService);
    }

    @Test
    void waypointReachedWithoutPermissionIsRejectedBeforeAnyWork() throws Exception {
        SecurityException denied = new SecurityException("Denied");
        doThrow(denied).when(permissionsService).checkPermission(Task.class, 7, 3);

        SecurityException thrown = assertThrows(SecurityException.class,
                () -> resource.markWaypointReached(3, 0));

        assertSame(denied, thrown);
        verifyNoInteractions(taskService);
    }

    @Test
    void addRequiresDevicePermission() throws Exception {
        doThrow(new SecurityException("Denied")).when(permissionsService).checkPermission(Device.class, 7, 99);
        Task task = new Task();
        task.setDeviceId(99);

        assertThrows(SecurityException.class, () -> resource.add(task));

        verify(taskService, never()).prepareNew(any(Task.class), anyLong());
    }

    @Test
    void removeWithoutPermissionIsRejectedBeforeAnyWork() throws Exception {
        doThrow(new SecurityException("Denied")).when(permissionsService).checkPermission(Task.class, 7, 3);

        assertThrows(SecurityException.class, () -> resource.remove(3));

        verifyNoInteractions(taskService);
    }

    @Test
    void removeWithPermissionDeletesAndInvalidatesCache() throws Exception {
        CacheManager cacheManager = mock(CacheManager.class);
        inject(resource, TaskResource.class, "cacheManager", cacheManager);
        inject(resource, TaskResource.class, "actionLogger", mock(LogAction.class));

        Response response = resource.remove(3);

        verify(taskService).remove(3);
        verify(cacheManager).invalidateObject(true, Task.class, 3, ObjectOperation.DELETE);
        assertEquals(204, response.getStatus());
    }

}
