package com.container.audit.controller;

import com.container.audit.entity.ConnectionLog;
import com.container.audit.service.AuditService;
import com.container.audit.service.BlockService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class AuditController {

    private final AuditService auditService;
    private final BlockService blockService;

    @GetMapping("/connections")
    public ResponseEntity<List<ConnectionLog>> getAllConnections() {
        return ResponseEntity.ok(auditService.getAllConnectionLogs());
    }

    @GetMapping("/connections/illegal")
    public ResponseEntity<List<ConnectionLog>> getIllegalConnections() {
        return ResponseEntity.ok(auditService.getIllegalConnections());
    }

    @GetMapping("/connections/container/{containerId}")
    public ResponseEntity<List<ConnectionLog>> getConnectionsByContainer(@PathVariable String containerId) {
        return ResponseEntity.ok(auditService.getConnectionsByContainer(containerId));
    }

    @GetMapping("/topology")
    public ResponseEntity<Map<String, Object>> getTopology() {
        return ResponseEntity.ok(auditService.getTopologyWithBlocks(blockService));
    }

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> getQueueMetrics() {
        return ResponseEntity.ok(auditService.getQueueMetrics());
    }
}
