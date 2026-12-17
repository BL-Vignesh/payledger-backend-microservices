package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.events.PinOtpEmailRequestedEvent;
import com.bridgelabz.payledger.service.OtpEmailService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/mail")
public class InternalMailController {

    private final OtpEmailService otpEmailService;

    public InternalMailController(OtpEmailService otpEmailService) {
        this.otpEmailService = otpEmailService;
    }

    @PostMapping("/otp")
    public ResponseEntity<Void> sendOtp(@RequestBody PinOtpEmailRequestedEvent request) {
        otpEmailService.sendPinVerificationOtp(
                request.recipientEmail(),
                request.recipientName(),
                request.otpCode(),
                request.expiryMinutes() * 60,
                request.purpose()
        );
        return ResponseEntity.noContent().build();
    }
}
