package com.container.audit.repository;

import com.container.audit.entity.BlockRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BlockRuleRepository extends JpaRepository<BlockRule, Long> {
    Optional<BlockRule> findByInstructionId(String instructionId);

    List<BlockRule> findByContainerId(String containerId);

    List<BlockRule> findByContainerIdAndDestIp(String containerId, String destIp);

    List<BlockRule> findByStatus(String status);

    List<BlockRule> findByContainerIdAndDestIpAndDestPortAndStatus(
            String containerId, String destIp, Integer destPort, String status);
}
