package com.bridgelabz.payledger.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({RazorpayProperties.class, StatementProperties.class})
public class DashboardPropertiesConfig {
}
