package com.xbank.opf.patterns.fte.web.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.config.FteCapacityConfig;
import com.xbank.opf.patterns.fte.web.KubernetesHealthProbesController;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.net.InetSocketAddress;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentFteWebSocketHandlerBackpressureTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    static class BlockingCoordinator extends FteHarnessCoordinator {
        final CountDownLatch started = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);

        BlockingCoordinator() {
            super(null, null, null, null, null);
        }

        @Override
        public String dispatchTask(AgentFteRole role, String taskPrompt) {
            started.countDown();
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "OK:" + role.name();
        }
    }

    static class RecordingSession implements WebSocketSession {
        final List<String> sent = new CopyOnWriteArrayList<>();
        final CountDownLatch completionLatch;
        volatile boolean open = true;
        private final String id;

        RecordingSession(String id, int expectedMessages) {
            this.id = id;
            this.completionLatch = new CountDownLatch(expectedMessages);
        }

        @Override public String getId() { return id; }
        @Override public URI getUri() { return null; }
        @Override public HttpHeaders getHandshakeHeaders() { return HttpHeaders.EMPTY; }
        @Override public Map<String, Object> getAttributes() { return Map.of(); }
        @Override public Principal getPrincipal() { return null; }
        @Override public InetSocketAddress getLocalAddress() { return null; }
        @Override public InetSocketAddress getRemoteAddress() { return null; }
        @Override public String getAcceptedProtocol() { return null; }
        @Override public void setTextMessageSizeLimit(int messageSizeLimit) {}
        @Override public int getTextMessageSizeLimit() { return 0; }
        @Override public void setBinaryMessageSizeLimit(int messageSizeLimit) {}
        @Override public int getBinaryMessageSizeLimit() { return 0; }
        @Override public List<WebSocketExtension> getExtensions() { return List.of(); }
        @Override public void sendMessage(WebSocketMessage<?> message) {
            sent.add(((TextMessage) message).getPayload());
            completionLatch.countDown();
        }
        @Override public boolean isOpen() { return open; }
        @Override public void close() { open = false; }
        @Override public void close(CloseStatus status) { open = false; }
    }

    @Test
    void enforcesMaxConcurrentTasksAndEmitsDeterministicBackpressure() throws Exception {
        BlockingCoordinator coordinator = new BlockingCoordinator();
        AgentFteWebSocketHandler handler = new AgentFteWebSocketHandler(coordinator, 2);

        RecordingSession s1 = new RecordingSession("s-1", 3);
        RecordingSession s2 = new RecordingSession("s-2", 3);
        RecordingSession s3 = new RecordingSession("s-3", 2);

        handler.afterConnectionEstablished(s1);
        handler.afterConnectionEstablished(s2);
        handler.afterConnectionEstablished(s3);
        assertEquals(3, handler.activeSessionCount());

        String payload = OBJECT_MAPPER.writeValueAsString(Map.of("role", "SRE_ARCHITECT", "prompt", "check capacity"));
        handler.handleTextMessage(s1, new TextMessage(payload));
        handler.handleTextMessage(s2, new TextMessage(payload));
        assertTrue(coordinator.started.await(2, TimeUnit.SECONDS));

        handler.handleTextMessage(s3, new TextMessage(payload));
        assertTrue(s3.completionLatch.await(2, TimeUnit.SECONDS));
        Map<?, ?> backpressureMsg = OBJECT_MAPPER.readValue(s3.sent.get(s3.sent.size() - 1), Map.class);
        assertEquals("BACKPRESSURE", backpressureMsg.get("type"));

        coordinator.release.countDown();
        assertTrue(s1.completionLatch.await(2, TimeUnit.SECONDS));
        assertTrue(s2.completionLatch.await(2, TimeUnit.SECONDS));

        handler.afterConnectionClosed(s1, CloseStatus.NORMAL);
        handler.afterConnectionClosed(s2, CloseStatus.NORMAL);
        handler.afterConnectionClosed(s3, CloseStatus.NORMAL);
        assertEquals(0, handler.activeSessionCount());
        handler.destroy();

        FteCapacityConfig fteCapacityConfig = new FteCapacityConfig();
        Semaphore activityBulkhead = fteCapacityConfig.fteTemporalActivityBulkhead(10);
        assertEquals(10, activityBulkhead.availablePermits());
        assertThrows(IllegalArgumentException.class, () -> fteCapacityConfig.fteTemporalActivityBulkhead(0));

        KubernetesHealthProbesController probes = new KubernetesHealthProbesController("ai-patterns");
        assertEquals("UP", probes.health().get("status"));
        assertEquals("liveness", probes.liveness().get("probe"));
        assertEquals("readiness", probes.readiness().get("probe"));
    }
}
