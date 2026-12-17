package com.bridgelabz.payledger.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class MerchantStartupSyncRunner implements ApplicationRunner {

    private final MerchantDirectoryService merchantDirectoryService;

    public MerchantStartupSyncRunner(MerchantDirectoryService merchantDirectoryService) {
        this.merchantDirectoryService = merchantDirectoryService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            merchantDirectoryService.ensureMerchantsForActiveMerchantUsers();
        } catch (Exception ex) {
            log.warn("Could not ensure merchants on startup: {}", ex.getMessage());
        }
    }
}
