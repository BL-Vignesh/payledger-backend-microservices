package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.events.PinOtpEmailRequestedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PinOtpNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(PinOtpNotificationListener.class);
    private final OtpEmailService otpEmailService;

    public PinOtpNotificationListener(OtpEmailService otpEmailService) {
        this.otpEmailService = otpEmailService;
    }

    @KafkaListener(topics = "payledger.notifications", groupId = "user-kyc-notifications")
    public void onPinOtpRequested(PinOtpEmailRequestedEvent event) {
        log.info("Received PinOtpEmailRequestedEvent for userId={}, purpose={}", event.userId(), event.purpose());
        otpEmailService.sendPinVerificationOtp(
                event.recipientEmail(),
                event.recipientName(),
                event.otpCode(),
                event.expiryMinutes() * 60,
                event.purpose()
        );
    }
}
