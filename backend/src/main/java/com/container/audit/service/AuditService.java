package com.container.audit.service;

import com.container.audit.entity.ConnectionLog;
import com.container.audit.entity.Whitelist;
import com.container.audit.repository.ConnectionLogRepository;
import com.container.audit.repository.WhitelistRepository;
import com.container.audit.proto.ConnectionRequest;
import com.container.audit.proto.ConnectionResponse;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
@EnableScheduling
@RequiredArgsConstructor
public class AuditService {

    private final ConnectionLogRepository connectionLogRepository;
    private final WhitelistRepository whitelistRepository;
    private final SimpMessagingTemplate messagingTemplate;

    @Value("${audit.queue.capacity:10000}")
    private int queueCapacity;

    @Value("${audit.queue.batch-size:500}")
    private int batchSize;

    @Value("${audit.queue.flush-interval-ms:500}")
    private int flushIntervalMs;

    @Value("${audit.whitelist.cache-ttl-seconds:60}")
    private long whitelistCacheTtl;

    private BlockingQueue<ConnectionLog> pendingQueue;

    private final AtomicLong droppedCount = new AtomicLong(0);
    private final AtomicLong processedCount = new AtomicLong(0);
    private final AtomicLong totalReceived = new AtomicLong(0);

    private volatile boolean overload = false;
    private volatile int suggestedRate = 20000;

    private final Map<String, Boolean> whitelistCache = new ConcurrentHashMap<>();
    private volatile long whitelistCacheTime = 0;

    private ScheduledExecutorService flushExecutor;

    @PostConstruct
    public void init() {
        pendingQueue = new LinkedBlockingQueue<>(queueCapacity);
        flushExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "audit-batch-flusher");
            t.setDaemon(true);
            return t;
        });
        flushExecutor.scheduleAtFixedRate(
                this::flushBatch,
                flushIntervalMs,
                flushIntervalMs,
                TimeUnit.MILLISECONDS
        );
        log.info("AuditService initialized: queueCapacity={}, batchSize={}, flushInterval={}ms",
                queueCapacity, batchSize, flushIntervalMs);
    }

    @PreDestroy
    public void destroy() {
        if (flushExecutor != null) {
            flushExecutor.shutdown();
            try {
                flushExecutor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        flushBatch();
        log.info("AuditService destroyed, final flush completed. Total: processed={}, dropped={}",
                processedCount.get(), droppedCount.get());
    }

    public ConnectionResponse auditConnection(ConnectionRequest request) {
        totalReceived.incrementAndGet();
        boolean allowed = checkWhitelistCached(request);

        ConnectionLog connectionLog = new ConnectionLog();
        connectionLog.setContainerId(request.getContainerId());
        connectionLog.setContainerName(request.getContainerName());
        connectionLog.setSrcIp(request.getSrcIp());
        connectionLog.setSrcPort((int) request.getSrcPort());
        connectionLog.setDestIp(request.getDestIp());
        connectionLog.setDestPort((int) request.getDestPort());
        connectionLog.setProtocol(request.getProtocol());
        connectionLog.setPid((int) request.getPid());
        connectionLog.setComm(request.getComm());
        connectionLog.setAllowed(allowed);
        connectionLog.setTimestamp(LocalDateTime.ofInstant(
                Instant.ofEpochSecond(request.getTimestamp() / 1_000_000_000,
                        (int) (request.getTimestamp() % 1_000_000_000)),
                ZoneId.systemDefault()));

        boolean queued = pendingQueue.offer(connectionLog);
        if (!queued) {
            long dropped = droppedCount.incrementAndGet();
            if (dropped % 1000 == 1) {
                log.warn("Queue full! Dropped {} events. Current queue size: {}",
                        dropped, pendingQueue.size());
            }
        }

        if (!allowed) {
            broadcastConnection(connectionLog);
        } else if (pendingQueue.size() < 100) {
            broadcastConnection(connectionLog);
        }

        return buildResponse(allowed);
    }

    public List<ConnectionLog> auditBatch(List<ConnectionRequest> requests) {
        List<ConnectionLog> logs = new ArrayList<>(requests.size());
        List<ConnectionLog> toBroadcast = new ArrayList<>();

        for (ConnectionRequest request : requests) {
            totalReceived.incrementAndGet();
            boolean allowed = checkWhitelistCached(request);

            ConnectionLog connectionLog = new ConnectionLog();
            connectionLog.setContainerId(request.getContainerId());
            connectionLog.setContainerName(request.getContainerName());
            connectionLog.setSrcIp(request.getSrcIp());
            connectionLog.setSrcPort((int) request.getSrcPort());
            connectionLog.setDestIp(request.getDestIp());
            connectionLog.setDestPort((int) request.getDestPort());
            connectionLog.setProtocol(request.getProtocol());
            connectionLog.setPid((int) request.getPid());
            connectionLog.setComm(request.getComm());
            connectionLog.setAllowed(allowed);
            connectionLog.setTimestamp(LocalDateTime.ofInstant(
                    Instant.ofEpochSecond(request.getTimestamp() / 1_000_000_000,
                            (int) (request.getTimestamp() % 1_000_000_000)),
                    ZoneId.systemDefault()));

            logs.add(connectionLog);

            if (!allowed || pendingQueue.size() < 100) {
                toBroadcast.add(connectionLog);
            }
        }

        int queued = 0;
        for (ConnectionLog log : logs) {
            if (pendingQueue.offer(log)) {
                queued++;
            } else {
                droppedCount.incrementAndGet();
            }
        }

        toBroadcast.forEach(this::broadcastConnection);

        if (queued < logs.size()) {
            log.warn("Batch partially queued: {}/{}", queued, logs.size());
        }

        return logs;
    }

    @Scheduled(fixedDelay = 1000)
    public void updateOverloadStatus() {
        int queueSize = pendingQueue.size();
        double usageRatio = (double) queueSize / queueCapacity;

        if (usageRatio > 0.8) {
            overload = true;
            suggestedRate = Math.max(1000, (int) (suggestedRate * 0.5));
            log.warn("System OVERLOAD: queue={}/{} ({}}%), suggestedRate={}/s",
                    queueSize, queueCapacity, String.format("%.0f", usageRatio * 100), suggestedRate);
        } else if (usageRatio > 0.5) {
            overload = true;
            suggestedRate = Math.max(2000, (int) (suggestedRate * 0.8));
        } else if (usageRatio < 0.3) {
            if (overload) {
                overload = false;
                suggestedRate = Math.min(20000, suggestedRate * 2);
                log.info("System recovered: queue={}/{}, suggestedRate={}/s",
                        queueSize, queueCapacity, suggestedRate);
            }
        }
    }

    private synchronized void flushBatch() {
        List<ConnectionLog> batch = new ArrayList<>(batchSize);
        pendingQueue.drainTo(batch, batchSize);

        if (batch.isEmpty()) {
            return;
        }

        try {
            connectionLogRepository.saveAll(batch);
            processedCount.addAndGet(batch.size());
        } catch (Exception e) {
            log.error("Failed to batch save {} connection logs: {}", batch.size(), e.getMessage());
            int half = batch.size() / 2;
            if (half > 0) {
                try {
                    connectionLogRepository.saveAll(batch.subList(0, half));
                    processedCount.addAndGet(half);
                    log.info("Partial save succeeded: {}/{}", half, batch.size());
                } catch (Exception e2) {
                    log.error("Even partial save failed, dropping {} events: {}", half, e2.getMessage());
                    droppedCount.addAndGet(batch.size());
                }
            }
        }
    }

    private boolean checkWhitelistCached(ConnectionRequest request) {
        String containerId = request.getContainerId();
        String destIp = request.getDestIp();
        int destPort = request.getDestPort();

        String exactKey = "exact:" + containerId + ":" + destIp + ":" + destPort;
        String ipKey = "ip:" + containerId + ":" + destIp;

        refreshWhitelistCacheIfNeeded();

        if (whitelistCache.containsKey(exactKey)) {
            return true;
        }
        if (whitelistCache.containsKey(ipKey)) {
            return true;
        }

        return false;
    }

    private void refreshWhitelistCacheIfNeeded() {
        long now = System.currentTimeMillis();
        if (now - whitelistCacheTime < whitelistCacheTtl * 1000 && !whitelistCache.isEmpty()) {
            return;
        }

        whitelistCacheTime = now;
        whitelistCache.clear();

        List<Whitelist> allWhitelists = whitelistRepository.findAll();
        for (Whitelist wl : allWhitelists) {
            String containerId = wl.getContainerId() != null ? wl.getContainerId() : "*";
            String destIp = wl.getDestIp();
            Integer destPort = wl.getDestPort();

            if (destPort != null) {
                String key = "exact:" + containerId + ":" + destIp + ":" + destPort;
                whitelistCache.put(key, true);
            } else {
                String key = "ip:" + containerId + ":" + destIp;
                whitelistCache.put(key, true);
            }
        }

        log.debug("Whitelist cache refreshed: {} entries", whitelistCache.size());
    }

    public void invalidateWhitelistCache() {
        whitelistCacheTime = 0;
        whitelistCache.clear();
    }

    private void broadcastConnection(ConnectionLog connLog) {
        Map<String, Object> message = new HashMap<>();
        message.put("containerId", connLog.getContainerId());
        message.put("containerName", connLog.getContainerName());
        message.put("srcIp", connLog.getSrcIp());
        message.put("destIp", connLog.getDestIp());
        message.put("destPort", connLog.getDestPort());
        message.put("protocol", connLog.getProtocol());
        message.put("comm", connLog.getComm());
        message.put("allowed", connLog.getAllowed());
        message.put("timestamp", connLog.getTimestamp().toString());

        messagingTemplate.convertAndSend("/topic/connections", message);
    }

    private ConnectionResponse buildResponse(boolean allowed) {
        return ConnectionResponse.newBuilder()
                .setAllowed(allowed)
                .setMessage(allowed ? "Connection allowed" : "Connection blocked - not in whitelist")
                .setReceivedAt(System.currentTimeMillis())
                .setOverload(overload)
                .setSuggestedRate(suggestedRate)
                .build();
    }

    public boolean isOverload() {
        return overload;
    }

    public int getSuggestedRate() {
        return suggestedRate;
    }

    public Map<String, Object> getQueueMetrics() {
        Map<String, Object> metrics = new HashMap<>();
        metrics.put("queueSize", pendingQueue.size());
        metrics.put("queueCapacity", queueCapacity);
        metrics.put("droppedTotal", droppedCount.get());
        metrics.put("processedTotal", processedCount.get());
        metrics.put("receivedTotal", totalReceived.get());
        metrics.put("overload", overload);
        metrics.put("suggestedRate", suggestedRate);
        return metrics;
    }

    public List<ConnectionLog> getAllConnectionLogs() {
        return connectionLogRepository.findTop100ByOrderByTimestampDesc();
    }

    public List<ConnectionLog> getIllegalConnections() {
        return connectionLogRepository.findByAllowedFalse();
    }

    public List<ConnectionLog> getConnectionsByContainer(String containerId) {
        return connectionLogRepository.findByContainerId(containerId);
    }

    public Map<String, Object> getTopology() {
        Map<String, Object> topology = new HashMap<>();

        List<String> containers = connectionLogRepository.findDistinctContainerIds();
        List<String> destIps = connectionLogRepository.findDistinctDestIps();

        topology.put("containers", containers);
        topology.put("destinations", destIps);
        topology.put("connections", connectionLogRepository.findTop100ByOrderByTimestampDesc());

        return topology;
    }

    public Map<String, Object> getTopologyWithBlocks(BlockService blockService) {
        Map<String, Object> topology = getTopology();

        List<Map<String, Object>> connections = (List<Map<String, Object>>) topology.get("connections");
        if (connections != null) {
            for (Map<String, Object> conn : connections) {
                String containerId = (String) conn.get("containerId");
                String destIp = (String) conn.get("destIp");
                Object destPortObj = conn.get("destPort");

                if (containerId != null && destIp != null && destPortObj != null) {
                    String blockKey = containerId + ":" + destIp + ":" + destPortObj;
                    boolean isBlocked = blockService.getBlockedDestinations(containerId)
                            .contains(destIp + ":" + destPortObj);
                    conn.put("blocked", isBlocked);
                }
            }
        }

        return topology;
    }
}
