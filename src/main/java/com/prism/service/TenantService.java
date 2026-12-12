package com.prism.service;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.repository.TenantRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service // Registers this class as a Spring-managed service
public class TenantService {

    private final TenantRepository tenantRepository;

    // Constructor injection: Spring provides TenantRepository automatically
    public TenantService(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    // Creates a new tenant after validating the supplied information
    public Tenant createTenant(String name, BigDecimal monthlyBudgetUsd) {

        // Reject a missing or empty tenant name
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Tenant name cannot be empty");
        }

        // Reject a missing monthly budget
        if (monthlyBudgetUsd == null) {
            throw new IllegalArgumentException("Monthly budget is required");
        }

        // Reject a negative monthly budget
        if (monthlyBudgetUsd.signum() < 0) {
            throw new IllegalArgumentException("Monthly budget cannot be negative");
        }

        // Remove unnecessary spaces from the tenant name
        String cleanedName = name.trim();

        // Create a Tenant entity using its constructor
        Tenant tenant = new Tenant(cleanedName, monthlyBudgetUsd);

        // Save the tenant in PostgreSQL and return the saved entity
        return tenantRepository.save(tenant);
    }
}