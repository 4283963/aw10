package com.container.audit.controller;

import com.container.audit.entity.Whitelist;
import com.container.audit.service.WhitelistService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/whitelist")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class WhitelistController {

    private final WhitelistService whitelistService;

    @GetMapping
    public ResponseEntity<List<Whitelist>> getAllWhitelists() {
        return ResponseEntity.ok(whitelistService.getAllWhitelists());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Whitelist> getWhitelistById(@PathVariable Long id) {
        return whitelistService.getWhitelistById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/container/{containerId}")
    public ResponseEntity<List<Whitelist>> getWhitelistsByContainer(@PathVariable String containerId) {
        return ResponseEntity.ok(whitelistService.getWhitelistsByContainer(containerId));
    }

    @PostMapping
    public ResponseEntity<Whitelist> createWhitelist(@RequestBody Whitelist whitelist) {
        return ResponseEntity.ok(whitelistService.createWhitelist(whitelist));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Whitelist> updateWhitelist(@PathVariable Long id, @RequestBody Whitelist whitelist) {
        return ResponseEntity.ok(whitelistService.updateWhitelist(id, whitelist));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteWhitelist(@PathVariable Long id) {
        whitelistService.deleteWhitelist(id);
        return ResponseEntity.ok().build();
    }
}
