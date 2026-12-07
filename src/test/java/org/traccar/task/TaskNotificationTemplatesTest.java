package org.traccar.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Properties;
import java.util.TimeZone;

import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.tools.generic.DateTool;
import org.apache.velocity.tools.generic.EscapeTool;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.traccar.model.Device;
import org.traccar.model.Event;

class TaskNotificationTemplatesTest {

    private static VelocityEngine velocityEngine;

    @BeforeAll
    static void setUpEngine() {
        Properties properties = new Properties();
        properties.setProperty("resource.loader.file.path", "templates/");
        properties.setProperty("web.url", "http://localhost");
        velocityEngine = new VelocityEngine();
        velocityEngine.init(properties);
    }

    private record Rendered(String subject, String digest, String body) {
    }

    private static Rendered render(String language, Event event) {
        Device device = new Device();
        device.setName("Truck <1>");
        VelocityContext context = new VelocityContext();
        context.put("device", device);
        context.put("event", event);
        context.put("dateTool", new DateTool());
        context.put("esc", new EscapeTool());
        context.put("locale", Locale.getDefault());
        context.put("timezone", TimeZone.getTimeZone("UTC"));
        context.put("webUrl", velocityEngine.getProperty("web.url"));
        context.put("token", "t");
        StringWriter writer = new StringWriter();
        velocityEngine.getTemplate("notifications/" + language + "/" + event.getType() + ".vm",
                StandardCharsets.UTF_8.name()).merge(context, writer);
        return new Rendered((String) context.get("subject"), (String) context.get("digest"), writer.toString());
    }

    private static Event event(String type) {
        Event event = new Event(type, 1);
        event.set("taskId", 7L);
        event.set("taskName", "Morning run");
        if (Event.TYPE_TASK_WAYPOINT_REACHED.equals(type)) {
            event.set("waypointNumber", 2);
            event.set("waypointLabel", "Warehouse");
        }
        return event;
    }

    @ParameterizedTest
    @CsvSource({
            "en, taskStarted", "en, taskWaypointReached", "en, taskCompleted", "en, taskCancelled",
            "id, taskStarted", "id, taskWaypointReached", "id, taskCompleted", "id, taskCancelled"})
    void rendersDeviceTaskAndEscapedBody(String language, String type) {
        Rendered rendered = render(language, event(type));

        assertTrue(rendered.subject().contains("Truck &lt;1&gt;"), rendered.subject());
        assertTrue(rendered.digest().contains("Truck <1>"), rendered.digest());
        assertTrue(rendered.digest().contains("Morning run"), rendered.digest());
        assertTrue(rendered.body().contains("Truck &lt;1&gt;"), rendered.body());
        assertTrue(rendered.body().contains("Morning run"), rendered.body());
        assertTrue(rendered.body().contains("http://localhost/tasks"), rendered.body());
        assertFalse(rendered.body().contains("Truck <1>"), rendered.body());
        assertFalse(rendered.digest().contains("$"), rendered.digest());
        assertFalse(rendered.digest().matches("(?s).*(at|pada) [0-9:\\-/ ,]+.*"), rendered.digest());
        if (Event.TYPE_TASK_WAYPOINT_REACHED.equals(type)) {
            assertTrue(rendered.digest().contains("Warehouse"), rendered.digest());
            assertTrue(rendered.body().contains("Warehouse"), rendered.body());
        }
    }

    @ParameterizedTest
    @CsvSource({
            "en, reached stop 2 of, Stop: 2<br>",
            "id, mencapai titik 2 pada, Titik: 2<br>"})
    void missingWaypointLabelFallsBackToStopNumber(String language, String digest, String body) {
        Event event = event(Event.TYPE_TASK_WAYPOINT_REACHED);
        event.removeAttribute("waypointLabel");

        Rendered rendered = render(language, event);

        assertTrue(rendered.digest().contains(digest), rendered.digest());
        assertTrue(rendered.body().contains(body), rendered.body());
    }

    @ParameterizedTest
    @CsvSource({
            "en, taskStarted, 'Truck &lt;1&gt;: task started'",
            "id, taskCancelled, 'Truck &lt;1&gt;: tugas dibatalkan'"})
    void usesLocalizedSubject(String language, String type, String subject) {
        assertEquals(subject, render(language, event(type)).subject());
    }

}
