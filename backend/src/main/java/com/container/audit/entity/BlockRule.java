package com.container.audit.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "block_rules")
public class BlockRule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "instruction_id")
    private String instructionId;

    @Column(name = "container_id")
    private String containerId;

    @Column(name = "container_name")
    private String containerName;

    @Column(name = "dest_ip")
    private String destIp;

    @Column(name = "dest_port")
    private Integer destPort;

    @Column(name = "protocol")
    private String protocol;

    @Column(name = "reason")
    private String reason;

    @Column(name = "probe_id")
    private String probeId;

    @Column(name = "status")
    private String status;

    @Column(name = "result_message")
    private String resultMessage;

    @Column(name = "expire_at")
    private LocalDateTime expireAt;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
