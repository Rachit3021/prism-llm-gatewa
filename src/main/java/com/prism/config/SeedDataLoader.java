package com.prism.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.TenantRepository;
import com.prism.persistence.repository.VirtualKeyRepository;
import com.prism.security.ApiKeyPrincipal;
import com.prism.security.VirtualKeyHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds tenants and virtual keys from data/seed_keys.json on startup.
 *
 * <p>Idempotent: each team becomes one tenant with one virtual key. Re-running updates
 * budgets, limits, allowlists and cache settings to match the file. Seed key values are
 * preserved (the demo and scripts use them) but only their SHA-256 hash is stored.
 */
@Component
public class SeedDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedDataLoader.class);

    private final ObjectMapper mapper;
    private final TenantRepository tenantRepository;
    private final VirtualKeyRepository virtualKeyRepository;
    private final VirtualKeyHasher hasher;
    private final TransactionTemplate tx;
    private final String dataDir;
    private final boolean enabled;

    public SeedDataLoader(ObjectMapper mapper,
                          TenantRepository tenantRepository,
                          VirtualKeyRepository virtualKeyRepository,
                          VirtualKeyHasher hasher,
                          TransactionTemplate tx,
                          @Value("${prism.data-dir:data}") String dataDir,
                          @Value("${prism.seed.enabled:true}") boolean enabled) {
        this.mapper = mapper;
        this.tenantRepository = tenantRepository;
        this.virtualKeyRepository = virtualKeyRepository;
        this.hasher = hasher;
        this.tx = tx;
        this.dataDir = dataDir;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) {
            return;
        }
        Path path = Path.of(dataDir, "seed_keys.json");
        if (!Files.exists(path)) {
            log.warn("Seed file {} not found; skipping key seeding", path.toAbsolutePath());
            return;
        }
        JsonNode root = mapper.readTree(path.toFile());
        int count = 0;
        for (JsonNode t : root.path("tenants")) {
            tx.executeWithoutResult(status -> seedTenant(t));
            count++;
        }
        log.info("Seeded {} tenants/virtual keys from {}", count, path);
    }

    private void seedTenant(JsonNode t) {
        String team = t.path("team").asText();
        String rawKey = t.path("virtual_key").asText();
        BigDecimal budget = new BigDecimal(t.path("monthly_budget_usd").asText("0"));
        JsonNode rl = t.path("rate_limit");
        int rpm = rl.path("requests_per_minute").asInt(60);
        Integer tpm = rl.has("tokens_per_minute") ? rl.path("tokens_per_minute").asInt() : null;
        List<String> allowlist = new ArrayList<>();
        t.path("model_allowlist").forEach(m -> allowlist.add(m.asText()));
        JsonNode cache = t.path("semantic_cache");
        boolean cacheEnabled = cache.path("enabled").asBoolean(false);
        BigDecimal threshold = cache.has("similarity_threshold")
                ? new BigDecimal(cache.path("similarity_threshold").asText())
                : null;

        Tenant tenant = tenantRepository.findFirstByName(team)
                .orElseGet(() -> tenantRepository.save(new Tenant(team, budget)));
        tenant.setMonthlyBudgetUsd(budget);

        String hash = hasher.hash(rawKey);
        VirtualKey key = virtualKeyRepository.findByKeyHash(hash)
                .orElseGet(() -> new VirtualKey(tenant, team, hash, budget, rpm, null));
        key.applyPolicy(ApiKeyPrincipal.hint(rawKey), budget, rpm, tpm, allowlist, cacheEnabled, threshold);
        virtualKeyRepository.save(key);
    }
}
