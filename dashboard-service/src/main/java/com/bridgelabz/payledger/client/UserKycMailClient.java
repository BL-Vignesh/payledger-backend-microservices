package com.bridgelabz.payledger.client;

import com.bridgelabz.payledger.events.PinOtpEmailRequestedEvent;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "user-kyc-service", url = "${app.clients.user-kyc-service-url:}")
public interface UserKycMailClient {

    @PostMapping("/internal/mail/otp")
    void sendPinOtpEmail(@RequestBody PinOtpEmailRequestedEvent request);
}
