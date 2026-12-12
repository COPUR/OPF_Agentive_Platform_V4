package com.xbank.opf.patterns.fte.web.websocket;

import tools.jackson.databind.ObjectMapper;
import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.config.AiPatternsModuleProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Component
public class AgentFteWebSocketHandler extends TextWebSocketHandler implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(AgentFteWebSocketHandler.class);
    private static final int DEFAULT_MAX_CONCURRENT_TASKS = 16;

    private final FteHarnessCoordinator coordinator;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final int maxConcurrentTasks;
    private final Semaphore concurrencyBulkhead;
    private final ExecutorService dispatchExecutor = Executors.newVirtualThreadPerTaskExecutor();

    // Track active sessions
    private final Map<String, WebSocketSession> activeSessions = new ConcurrentHashMap<>();

    public AgentFteWebSocketHandler(FteHarnessCoordinator coordinator) {
        this(coordinator, DEFAULT_MAX_CONCURRENT_TASKS);
    }

    @Autowired
    public AgentFteWebSocketHandler(
            FteHarnessCoordinator coordinator,
            AiPatternsModuleProperties properties
    ) {
        this(coordinator, properties.getFte().getCapacity().getWebsocketMaxConcurrentTasks());
    }

    public AgentFteWebSocketHandler(
            FteHarnessCoordinator coordinator,
            int maxConcurrentTasks
    ) {
        if (maxConcurrentTasks < 1) {
            throw new IllegalArgumentException("maxConcurrentTasks must be >= 1");
        }
        this.coordinator = coordinator;
        this.maxConcurrentTasks = maxConcurrentTasks;
        this.concurrencyBulkhead = new Semaphore(maxConcurrentTasks);
    }

    public int activeSessionCount() {
        return activeSessions.size();
    }

    private void sendFrame(WebSocketSession session, Map<String, Object> frame) throws Exception {
        String json = objectMapper.writeValueAsString(frame);
        synchronized (session) {
            session.sendMessage(new TextMessage(json));
        }
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        activeSessions.put(session.getId(), session);
        log.info("WebSocket connected sessionId={} activeSessions={}", session.getId(), activeSessions.size());

        // Send welcome message
        sendFrame(session, Map.of(
                "type", "SYSTEM",
                "message", "Connected to OpenFinance Agent-FTE Core."
        ));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        try {
            Map<String, String> payload = objectMapper.readValue(message.getPayload(), Map.class);
            String userPrompt = payload.get("prompt");
            String roleStr = payload.getOrDefault("role", "ARCHITECTURE");

            AgentFteRole role = AgentFteRole.valueOf(roleStr.toUpperCase());

            if (!concurrencyBulkhead.tryAcquire()) {
                log.warn("WebSocket dispatch rejected due to backpressure sessionId={} maxConcurrentTasks={}",
                        session.getId(), maxConcurrentTasks);
                sendFrame(session, Map.of(
                        "type", "BACKPRESSURE",
                        "message", "Agent-FTE concurrency bulkhead saturated (limit=" + maxConcurrentTasks + "). Retry later."
                ));
                return;
            }

            // Dispatch on managed virtual-thread executor with bounded bulkhead
            dispatchExecutor.submit(() -> {
                try {
                    // Send typing indicator
                    sendFrame(session, Map.of(
                            "type", "STATUS",
                            "message", "Agent " + role.name() + " is processing..."
                    ));

                    // Delegate to the FteHarnessCoordinator
                    String response = coordinator.dispatchTask(role, userPrompt);

                    // Send response back
                    sendFrame(session, Map.of(
                            "type", "AGENT_RESPONSE",
                            "role", role.name(),
                            "message", response
                    ));
                } catch (Exception e) {
                    log.error("Agent execution failed sessionId={} role={}", session.getId(), role, e);
                    try {
                        sendFrame(session, Map.of(
                                "type", "ERROR",
                                "message", "Agent execution failed: " + e.getMessage()
                        ));
                    } catch (Exception ex) {
                        log.warn("Failed to deliver WebSocket error frame sessionId={}", session.getId(), ex);
                    }
                } finally {
                    concurrencyBulkhead.release();
                }
            });

        } catch (Exception e) {
            log.warn("Rejected invalid WebSocket payload sessionId={}", session.getId(), e);
            sendFrame(session, Map.of(
                    "type", "ERROR",
                    "message", "Invalid payload format."
            ));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        activeSessions.remove(session.getId());
        log.info("WebSocket disconnected sessionId={} status={} activeSessions={}",
                session.getId(), status, activeSessions.size());
    }

    @Override
    public void destroy() {
        dispatchExecutor.shutdown();
        try {
            if (!dispatchExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                dispatchExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            dispatchExecutor.shutdownNow();
        }
    }
}
