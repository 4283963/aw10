package com.container.audit.service;

import com.container.audit.entity.BlockRule;
import com.container.audit.grpc.ProbeConnectionManager;
import com.container.audit.proto.BlockInstruction;
import com.container.audit.repository.BlockRuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class BlockService {

    private final BlockRuleRepository blockRuleRepository;
    private final ProbeConnectionManager probeConnectionManager;
    private final SimpMessagingTemplate messagingTemplate;

    public BlockRule blockConnection(String containerId, String containerName,
                                     String destIp, Integer destPort,
                                     String protocol, String reason, int ttlSeconds) {
        List<BlockRule> existing = blockRuleRepository
                .findByContainerIdAndDestIpAndDestPortAndStatus(
                        containerId, destIp, destPort, "ACTIVE");
        if (!existing.isEmpty()) {
            return existing.get(0);
        }

        String instructionId = UUID.randomUUID().toString();

        BlockRule rule = new BlockRule();
        rule.setInstructionId(instructionId);
        rule.setContainerId(containerId);
        rule.setContainerName(containerName);
        rule.setDestIp(destIp);
        rule.setDestPort(destPort);
        rule.setProtocol(protocol != null ? protocol : "TCP");
        rule.setReason(reason);
        rule.setStatus("PENDING");

        if (ttlSeconds > 0) {
            rule.setExpireAt(LocalDateTime.now().plusSeconds(ttlSeconds));
        }

        rule = blockRuleRepository.save(rule);

        BlockInstruction instruction = BlockInstruction.newBuilder()
                .setInstructionId(instructionId)
                .setContainerId(containerId)
                .setDestIp(destIp)
                .setDestPort(destPort != null ? destPort : 0)
                .setProtocol(protocol != null ? protocol : "TCP")
                .setAction("BLOCK")
                .setExpireAt(ttlSeconds > 0 ?
                        LocalDateTime.now().plusSeconds(ttlSeconds)
                                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() : 0)
                .setReason(reason != null ? reason : "Security policy")
                .build();

        boolean sent = probeConnectionManager.sendBlockInstruction(containerId, instruction);

        if (sent) {
            rule.setStatus("SENT");
            rule = blockRuleRepository.save(rule);
        } else {
            rule.setStatus("FAILED");
            rule.setResultMessage("Probe not connected");
            rule = blockRuleRepository.save(rule);
        }

        broadcastBlockStatus(rule);
        return rule;
    }

    public BlockRule unblockConnection(Long id) {
        return blockRuleRepository.findById(id)
                .map(rule -> {
                    if ("ACTIVE".equals(rule.getStatus()) || "SENT".equals(rule.getStatus())) {
                        String instructionId = UUID.randomUUID().toString();

                        BlockInstruction instruction = BlockInstruction.newBuilder()
                                .setInstructionId(instructionId)
                                .setContainerId(rule.getContainerId())
                                .setDestIp(rule.getDestIp())
                                .setDestPort(rule.getDestPort() != null ? rule.getDestPort() : 0)
                                .setProtocol(rule.getProtocol())
                                .setAction("UNBLOCK")
                                .setReason("Manual unblock")
                                .build();

                        probeConnectionManager.sendBlockInstruction(rule.getContainerId(), instruction);

                        rule.setStatus("UNBLOCKED");
                        rule = blockRuleRepository.save(rule);
                        broadcastBlockStatus(rule);
                    }
                    return rule;
                })
                .orElseThrow(() -> new RuntimeException("Block rule not found"));
    }

    public List<BlockRule> getAllBlockRules() {
        return blockRuleRepository.findAll();
    }

    public List<BlockRule> getActiveBlockRules() {
        return blockRuleRepository.findByStatus("ACTIVE");
    }

    public List<BlockRule> getBlockRulesByContainer(String containerId) {
        return blockRuleRepository.findByContainerId(containerId);
    }

    public void updateBlockResult(String instructionId, boolean success, String message) {
        blockRuleRepository.findByInstructionId(instructionId)
                .ifPresent(rule -> {
                    rule.setStatus(success ? "ACTIVE" : "FAILED");
                    rule.setResultMessage(message);
                    if (success) {
                        rule.setExecutedAt(LocalDateTime.now());
                    }
                    blockRuleRepository.save(rule);
                    broadcastBlockStatus(rule);
                    log.info("Block result updated: instructionId={}, success={}, message={}",
                            instructionId, success, message);
                });
    }

    private void broadcastBlockStatus(BlockRule rule) {
        Map<String, Object> message = new HashMap<>();
        message.put("id", rule.getId());
        message.put("instructionId", rule.getInstructionId());
        message.put("containerId", rule.getContainerId());
        message.put("containerName", rule.getContainerName());
        message.put("destIp", rule.getDestIp());
        message.put("destPort", rule.getDestPort());
        message.put("protocol", rule.getProtocol());
        message.put("status", rule.getStatus());
        message.put("reason", rule.getReason());
        message.put("createdAt", rule.getCreatedAt().toString());
        if (rule.getExecutedAt() != null) {
            message.put("executedAt", rule.getExecutedAt().toString());
        }

        messagingTemplate.convertAndSend("/topic/blocks", message);
    }

    public Set<String> getBlockedDestinations(String containerId) {
        Set<String> blocked = new HashSet<>();
        for (BlockRule rule : getActiveBlockRules()) {
            if (rule.getContainerId().equals(containerId)) {
                String key = rule.getDestIp() + ":" + rule.getDestPort();
                blocked.add(key);
            }
        }
        return blocked;
    }
}
