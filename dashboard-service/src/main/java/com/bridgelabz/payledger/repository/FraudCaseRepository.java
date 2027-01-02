package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.FraudCase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Persistence operations for {@code payledger.fraud_case}.
 */
public interface FraudCaseRepository extends JpaRepository<FraudCase, Long> {

    long countByStatusIgnoreCase(String status);

    List<FraudCase> findAllByOrderByCreatedAtDescIdDesc();
}
