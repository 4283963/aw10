package com.container.audit.service;

import com.container.audit.entity.Whitelist;
import com.container.audit.repository.WhitelistRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class WhitelistService {

    private final WhitelistRepository whitelistRepository;
    private final AuditService auditService;

    public List<Whitelist> getAllWhitelists() {
        return whitelistRepository.findAll();
    }

    public Optional<Whitelist> getWhitelistById(Long id) {
        return whitelistRepository.findById(id);
    }

    public List<Whitelist> getWhitelistsByContainer(String containerId) {
        return whitelistRepository.findByContainerId(containerId);
    }

    public Whitelist createWhitelist(Whitelist whitelist) {
        Whitelist saved = whitelistRepository.save(whitelist);
        auditService.invalidateWhitelistCache();
        return saved;
    }

    public Whitelist updateWhitelist(Long id, Whitelist whitelistDetails) {
        return whitelistRepository.findById(id)
                .map(whitelist -> {
                    whitelist.setName(whitelistDetails.getName());
                    whitelist.setContainerId(whitelistDetails.getContainerId());
                    whitelist.setContainerName(whitelistDetails.getContainerName());
                    whitelist.setDestIp(whitelistDetails.getDestIp());
                    whitelist.setDestPort(whitelistDetails.getDestPort());
                    whitelist.setDescription(whitelistDetails.getDescription());
                    Whitelist saved = whitelistRepository.save(whitelist);
                    auditService.invalidateWhitelistCache();
                    return saved;
                })
                .orElseThrow(() -> new RuntimeException("Whitelist not found with id: " + id));
    }

    public void deleteWhitelist(Long id) {
        whitelistRepository.deleteById(id);
        auditService.invalidateWhitelistCache();
    }

    public void addDefaultWhitelists() {
        if (whitelistRepository.count() == 0) {
            Whitelist dns = new Whitelist();
            dns.setName("DNS Server");
            dns.setDestIp("8.8.8.8");
            dns.setDestPort(53);
            dns.setDescription("Google DNS");
            whitelistRepository.save(dns);

            Whitelist dns2 = new Whitelist();
            dns2.setName("DNS Server 2");
            dns2.setDestIp("8.8.4.4");
            dns2.setDestPort(53);
            dns2.setDescription("Google DNS 2");
            whitelistRepository.save(dns2);

            auditService.invalidateWhitelistCache();
        }
    }
}
