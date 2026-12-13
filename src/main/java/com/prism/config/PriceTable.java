package com.prism.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Optional;

/**
 * Price table loaded from data/model_pricing.json (USD per 1M tokens).
 * Cost is always computed from provider-reported token usage, never client-declared values.
 */
public final class PriceTable {

    /** Costs are stored and reported with 12 decimal places (NUMERIC(18,12) in the database). */
    public static final int COST_SCALE = 12;
    private static final BigDecimal ONE_MILLION = BigDecimal.valueOf(1_000_000);

    private final Map<String, ModelPrice> prices;

    public PriceTable(Map<String, ModelPrice> prices) {
        this.prices = Map.copyOf(prices);
    }

    public boolean has(String model) {
        return model != null && prices.containsKey(model);
    }

    public Optional<ModelPrice> price(String model) {
        return Optional.ofNullable(prices.get(model));
    }

    public Map<String, ModelPrice> all() {
        return prices;
    }

    public BigDecimal cost(String model, long promptTokens, long completionTokens) {
        if (promptTokens < 0 || completionTokens < 0) {
            throw new IllegalArgumentException("Token counts cannot be negative");
        }
        ModelPrice price = prices.get(model);
        if (price == null) {
            throw new IllegalArgumentException("No price configured for model: " + model);
        }
        BigDecimal input = BigDecimal.valueOf(promptTokens).multiply(price.inputPer1m());
        BigDecimal output = BigDecimal.valueOf(completionTokens).multiply(price.outputPer1m());
        return input.add(output).divide(ONE_MILLION, COST_SCALE, RoundingMode.HALF_UP);
    }

    /** Formats a cost for the x-prism-cost-usd header, e.g. 0.0000135 or 0. */
    public static String format(BigDecimal cost) {
        if (cost == null || cost.signum() == 0) {
            return "0";
        }
        return cost.setScale(COST_SCALE, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    public record ModelPrice(BigDecimal inputPer1m, BigDecimal outputPer1m) {
    }
}
