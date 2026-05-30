package com.container.audit;

import com.container.audit.service.WhitelistService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@RequiredArgsConstructor
public class AuditApplication {

    private final WhitelistService whitelistService;

    public static void main(String[] args) {
        SpringApplication.run(AuditApplication.class, args);
    }

    @Bean
    public CommandLineRunner initData() {
        return args -> {
            whitelistService.addDefaultWhitelists();
        };
    }
}
