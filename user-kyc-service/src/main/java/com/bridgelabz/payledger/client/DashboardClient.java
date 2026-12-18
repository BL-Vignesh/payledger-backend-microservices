package com.bridgelabz.payledger.client;

import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "dashboard-service", url = "${app.clients.dashboard-service-url:}")
public interface DashboardClient {

    @GetMapping("/api/v1/wallet")
    WalletSummaryResponse getWalletSummary();
}
