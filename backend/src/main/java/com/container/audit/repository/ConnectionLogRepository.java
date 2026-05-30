package com.container.audit.repository;

import com.container.audit.entity.ConnectionLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ConnectionLogRepository extends JpaRepository<ConnectionLog, Long> {
    List<ConnectionLog> findByContainerId(String containerId);

    List<ConnectionLog> findByAllowedFalse();

    List<ConnectionLog> findByTimestampAfter(LocalDateTime timestamp);

    @Query("SELECT DISTINCT c.containerId FROM ConnectionLog c")
    List<String> findDistinctContainerIds();

    @Query("SELECT DISTINCT c.destIp FROM ConnectionLog c")
    List<String> findDistinctDestIps();

    List<ConnectionLog> findByContainerIdAndDestIp(String containerId, String destIp);

    List<ConnectionLog> findTop100ByOrderByTimestampDesc();
}
