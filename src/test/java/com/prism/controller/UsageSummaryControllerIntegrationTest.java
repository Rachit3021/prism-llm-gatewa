
package com.prism.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.TenantRepository;
import com.prism.persistence.repository.VirtualKeyRepository;

import com.prism.metering.UsageRecordService;

import com.prism.security.VirtualKeyHasher;
import com.prism.security.VirtualKeyAuthenticationService;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class UsageSummaryControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private VirtualKeyRepository virtualKeyRepository;

    @Autowired
    private UsageRecordService usageRecordService;

    @Autowired
    private VirtualKeyHasher virtualKeyHasher;

    @Autowired
    private VirtualKeyAuthenticationService virtualKeyAuthenticationService;


    // Test 1: Verify the authenticated usage summary API.
    @Test
    void shouldReturnUsageSummaryForAuthenticatedVirtualKey() throws Exception {

        // Create and save a tenant.
        Tenant tenant = new Tenant(
                "Usage API Test Tenant",
                new BigDecimal("100.00")
        );

        tenant = tenantRepository.save(tenant);

        // Create a raw API key for authentication.
        String rawApiKey = "prism_integration_test_api_key";

        // Store only its hash in the database.
        VirtualKey virtualKey = new VirtualKey(
                tenant,
                "Usage API Test Key",
                virtualKeyHasher.hash(rawApiKey),
                new BigDecimal("50.00"),
                100,
                null
        );

        virtualKey = virtualKeyRepository.save(virtualKey);

        // Record two GPT-5 Mini requests.
        usageRecordService.recordUsage(
                virtualKey,
                "openai/gpt-5-mini",
                1000,
                500
        );

        usageRecordService.recordUsage(
                virtualKey,
                "openai/gpt-5-mini",
                2000,
                1000
        );

        // Record one Gemini Flash request.
        usageRecordService.recordUsage(
                virtualKey,
                "google/gemini-2.5-flash",
                3000,
                1500
        );

        // Send an authenticated HTTP GET request.
        MvcResult result = mockMvc.perform(
                        get("/v1/usage/summary")
                                .header(
                                        "Authorization",
                                        "Bearer " + rawApiKey
                                )
                                .accept(MediaType.APPLICATION_JSON)
                )
                .andReturn();

        // Print the HTTP response status.
        System.out.println(
                "HTTP STATUS: " + result.getResponse().getStatus()
        );

        // Print the response body.
        System.out.println(
                "HTTP BODY: " + result.getResponse().getContentAsString()
        );

        // Print the response headers.
        System.out.println(
                "HTTP HEADERS: " + result.getResponse().getHeaderNames()
        );

        // Verify that the response is successful.
        assertEquals(200, result.getResponse().getStatus());

        // Retrieve the response body.
        String responseBody = result.getResponse().getContentAsString();

        // Parse the returned JSON.
        JsonNode response = objectMapper.readTree(responseBody);

        // Verify overall usage totals.
        assertEquals(3, response.get("totalRequests").asLong());
        assertEquals(6000, response.get("totalInputTokens").asLong());
        assertEquals(3000, response.get("totalOutputTokens").asLong());

        // Verify total cost.
        assertEquals(
                0,
                new BigDecimal("0.00840").compareTo(
                        response.get("totalCostUsd").decimalValue()
                )
        );

        // Verify that the response contains two model summaries.
        assertEquals(2, response.get("models").size());
    }


    // Test 2: Verify that unauthenticated requests are rejected.
    @Test
    void shouldRejectRequestWithoutAuthentication() throws Exception {

        mockMvc.perform(
                        get("/v1/usage/summary")
                                .accept(MediaType.APPLICATION_JSON)
                )
                .andExpect(status().isUnauthorized());
    }


    // Test 3: Verify authentication directly, without HTTP security filters.
    @Test
    void shouldAuthenticateSavedVirtualKeyDirectly() {

        // Create and save a tenant.
        Tenant tenant = tenantRepository.save(
                new Tenant(
                        "Direct Authentication Test Tenant",
                        new BigDecimal("100.00")
                )
        );

        // Create a raw API key.
        String rawApiKey = "prism_direct_auth_test_key";

        // Save the virtual key using its hash.
        VirtualKey virtualKey = virtualKeyRepository.save(
                new VirtualKey(
                        tenant,
                        "Direct Authentication Test Key",
                        virtualKeyHasher.hash(rawApiKey),
                        new BigDecimal("50.00"),
                        100,
                        null
                )
        );

        // Verify that the saved key is active.
        assertTrue(virtualKey.isActive());

        // Verify that the repository can find the active key.
        assertTrue(
                virtualKeyRepository
                        .findByKeyHashAndActiveTrue(
                                virtualKeyHasher.hash(rawApiKey)
                        )
                        .isPresent()
        );

        // Verify that the complete authentication service accepts the key.
        assertTrue(
                virtualKeyAuthenticationService
                        .authenticate(rawApiKey)
                        .isPresent()
        );
    }
}
