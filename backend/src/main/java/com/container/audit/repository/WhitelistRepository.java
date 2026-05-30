package com.container.audit.repository;

import com.container.audit.entity.Whitelist;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WhitelistRepository extends JpaRepository<Whitelist, Long> {
    List<Whitelist> findByContainerId(String containerId);

    List<Whitelist> findByDestIp(String destIp);

    boolean existsByContainerIdAndDestIpAndDestPort(String containerId, String destIp, Integer destPort);

    boolean existsByContainerIdAndDestIp(String containerId, String destIp);
}
