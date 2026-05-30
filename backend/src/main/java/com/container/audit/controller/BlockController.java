package com.container.audit.controller;

import com.container.audit.entity.BlockRule;
import com.container.audit.grpc.ProbeConnectionManager;
import com.container.audit.service.BlockService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/block")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class BlockController {

    private final BlockService blockService;
    private final ProbeConnectionManager probeConnectionManager;

    @Data
    public static class BlockRequest {
        private String containerId;
        private String containerName;
        private String destIp;
        private Integer destPort;
        private String protocol;
        private String reason;
        private Integer ttlSeconds;
    }

    @PostMapping
    public ResponseEntity<BlockRule> blockConnection(@RequestBody BlockRequest request) {
        BlockRule rule = blockService.blockConnection(
                request.getContainerId(),
                request.getContainerName(),
                request.getDestIp(),
                request.getDestPort(),
                request.getProtocol(),
                request.getReason(),
                request.getTtlSeconds() != null ? request.getTtlSeconds() : 0
        );
        return ResponseEntity.ok(rule);
    }

    @PostMapping("/{id}/unblock")
    public ResponseEntity<BlockRule> unblockConnection(@PathVariable Long id) {
        return ResponseEntity.ok(blockService.unblockConnection(id));
    }

    @GetMapping
    public ResponseEntity<List<BlockRule>> getAllBlockRules() {
        return ResponseEntity.ok(blockService.getAllBlockRules());
    }

    @GetMapping("/active")
    public ResponseEntity<List<BlockRule>> getActiveBlockRules() {
        return ResponseEntity.ok(blockService.getActiveBlockRules());
    }

    @GetMapping("/container/{containerId}")
    public ResponseEntity<List<BlockRule>> getBlockRulesByContainer(@PathVariable String containerId) {
        return ResponseEntity.ok(blockService.getBlockRulesByContainer(containerId));
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getProbeStatus() {
        return ResponseEntity.ok(probeConnectionManager.getStatus());
    }
}
