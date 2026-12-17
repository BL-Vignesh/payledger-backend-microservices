package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.events.KycApprovedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class KycEventsListener {

    private static final Logger log = LoggerFactory.getLogger(KycEventsListener.class);

    @KafkaListener(topics = "payledger.kyc-events", groupId = "dashboard-kyc-sync")
    @CacheEvict(value = "walletSummary", key = "#event.userId()", condition = "#event.userId() != null")
    public void onKycApproved(KycApprovedEvent event) {
        log.info("KYC event received in dashboard-service: userId={}, status={}, tier={}",
                event.userId(), event.kycStatus(), event.tierCode());
    }
}
