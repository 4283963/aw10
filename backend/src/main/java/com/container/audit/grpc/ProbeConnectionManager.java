package com.container.audit.grpc;

import com.container.audit.proto.BlockInstruction;
import com.container.audit.proto.ConnectionResponse;
import io.grpc.stub.StreamObserver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
public class ProbeConnectionManager {

    private final Map<String, StreamObserver<ConnectionResponse>> probeStreams = new ConcurrentHashMap<>();
    private final Map<String, String> containerToProbe = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> probeContainers = new ConcurrentHashMap<>();

    public void registerProbe(String probeId, StreamObserver<ConnectionResponse> stream) {
        probeStreams.put(probeId, stream);
        log.info("Probe registered: {}, total probes: {}", probeId, probeStreams.size());
    }

    public void unregisterProbe(String probeId) {
        probeStreams.remove(probeId);
        Set<String> containers = probeContainers.remove(probeId);
        if (containers != null) {
            containers.forEach(containerToProbe::remove);
        }
        log.info("Probe unregistered: {}, total probes: {}", probeId, probeStreams.size());
    }

    public void registerContainer(String probeId, String containerId, String containerName) {
        containerToProbe.put(containerId, probeId);
        probeContainers.computeIfAbsent(probeId, k -> ConcurrentHashMap.newKeySet()).add(containerId);
    }

    public String getProbeForContainer(String containerId) {
        return containerToProbe.get(containerId);
    }

    public boolean sendBlockInstruction(String containerId, BlockInstruction instruction) {
        String probeId = getProbeForContainer(containerId);
        if (probeId == null) {
            log.warn("No probe found for container: {}", containerId);
            return false;
        }

        StreamObserver<ConnectionResponse> stream = probeStreams.get(probeId);
        if (stream == null) {
            log.warn("No stream found for probe: {}", probeId);
            return false;
        }

        try {
            ConnectionResponse response = ConnectionResponse.newBuilder()
                    .setAllowed(true)
                    .setMessage("Block instruction")
                    .setBlock(instruction)
                    .build();
            stream.onNext(response);
            log.info("Block instruction sent to probe {}: container={}, dest={}",
                    probeId, containerId, instruction.getDestIp());
            return true;
        } catch (Exception e) {
            log.error("Failed to send block instruction to probe {}: {}", probeId, e.getMessage());
            unregisterProbe(probeId);
            return false;
        }
    }

    public boolean sendBatchBlockInstruction(String containerId, List<BlockInstruction> instructions) {
        String probeId = getProbeForContainer(containerId);
        if (probeId == null) {
            return false;
        }

        StreamObserver<ConnectionResponse> stream = probeStreams.get(probeId);
        if (stream == null) {
            return false;
        }

        try {
            for (BlockInstruction instruction : instructions) {
                ConnectionResponse response = ConnectionResponse.newBuilder()
                        .setAllowed(true)
                        .setBlock(instruction)
                        .build();
                stream.onNext(response);
            }
            return true;
        } catch (Exception e) {
            log.error("Failed to send batch block instructions: {}", e.getMessage());
            return false;
        }
    }

    public int getConnectedProbeCount() {
        return probeStreams.size();
    }

    public Map<String, Object> getStatus() {
        return Map.of(
                "probeCount", probeStreams.size(),
                "containerCount", containerToProbe.size(),
                "probes", probeContainers.entrySet().stream()
                        .map(e -> Map.of(
                                "probeId", e.getKey(),
                                "containerCount", e.getValue().size(),
                                "containers", e.getValue()
                        ))
                        .toList()
        );
    }
}
