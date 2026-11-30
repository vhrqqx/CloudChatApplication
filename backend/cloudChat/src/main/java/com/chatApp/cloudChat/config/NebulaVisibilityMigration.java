package com.chatApp.cloudChat.config;

import com.chatApp.cloudChat.service.NebulaService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public record NebulaVisibilityMigration(NebulaService nebula) implements ApplicationRunner {
    @Override
    public void run(ApplicationArguments args) {
        while (nebula.indexLegacyBatch()) {
            // Continue until all stored room links are searchable.
        }
    }
}
