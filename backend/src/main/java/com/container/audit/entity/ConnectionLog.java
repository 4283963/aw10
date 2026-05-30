package com.container.audit.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "connection_logs")
public class ConnectionLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "container_id")
    private String containerId;

    @Column(name = "container_name")
    private String containerName;

    @Column(name = "src_ip")
    private String srcIp;

    @Column(name = "src_port")
    private Integer srcPort;

    @Column(name = "dest_ip")
    private String destIp;

    @Column(name = "dest_port")
    private Integer destPort;

    @Column(name = "protocol")
    private String protocol;

    @Column(name = "pid")
    private Integer pid;

    @Column(name = "comm")
    private String comm;

    @Column(name = "allowed")
    private Boolean allowed;

    @Column(name = "timestamp")
    private LocalDateTime timestamp;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
