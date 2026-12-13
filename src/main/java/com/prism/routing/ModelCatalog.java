package com.prism.routing;

import com.prism.config.GatewayConfig;
import com.prism.config.PriceTable;
import com.prism.provider.ProviderRegistry;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Resolves what a caller asked for ("fast", "smart", "auto", or a concrete model name) into an
 * ordered model chain. Concrete models are callable only when priced and served by a provider.
 */
@Component
public class ModelCatalog {

    public static final String AUTO = "auto";

    private final GatewayConfig config;
    private final PriceTable prices;
    private final ProviderRegistry providers;

    public ModelCatalog(GatewayConfig config, PriceTable prices, ProviderRegistry providers) {
        this.config = config;
        this.prices = prices;
        this.providers = providers;
    }

    public boolean isAuto(String requested) {
        return AUTO.equals(requested) && !config.autoRouteByDifficulty().isEmpty();
    }

    public boolean exists(String requested) {
        return isAuto(requested) || chainFor(requested).isPresent();
    }

    /** Ordered chain for an alias or a concrete model; empty if unknown. */
    public Optional<List<String>> chainFor(String requested) {
        if (requested == null || requested.isBlank()) {
            return Optional.empty();
        }
        GatewayConfig.AliasSpec alias = config.aliases().get(requested);
        if (alias != null) {
            return Optional.of(alias.chain());
        }
        if (prices.has(requested) && providers.isServed(requested)) {
            return Optional.of(List.of(requested));
        }
        return Optional.empty();
    }

    /** Maps a difficulty ("simple"/"complex") to a tier alias using model_aliases.auto.route_by_difficulty. */
    public String tierFor(String difficulty) {
        String tier = config.autoRouteByDifficulty().get(difficulty);
        if (tier == null) {
            throw new IllegalStateException("No auto route for difficulty " + difficulty);
        }
        return tier;
    }
}
