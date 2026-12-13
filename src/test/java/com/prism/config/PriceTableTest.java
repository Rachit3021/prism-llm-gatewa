package com.prism.config;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PriceTableTest {

    private final PriceTable prices = new PriceTable(Map.of(
            "alpha-small", new PriceTable.ModelPrice(new BigDecimal("0.15"), new BigDecimal("0.60")),
            "alpha-large", new PriceTable.ModelPrice(new BigDecimal("3.00"), new BigDecimal("15.00"))));

    @Test
    void costIsInputPlusOutputPerMillion() {
        // 12 * 0.15/1M + 25 * 0.60/1M = 0.0000018 + 0.000015 = 0.0000168
        assertEquals(0, new BigDecimal("0.0000168").compareTo(prices.cost("alpha-small", 12, 25)));
        // 1M in + 1M out on the large model = $18
        assertEquals(0, new BigDecimal("18").compareTo(prices.cost("alpha-large", 1_000_000, 1_000_000)));
    }

    @Test
    void zeroTokensCostNothing() {
        assertEquals(0, BigDecimal.ZERO.compareTo(prices.cost("alpha-small", 0, 0)));
    }

    @Test
    void costIsComputedAtTwelveDecimalPlaces() {
        assertEquals(PriceTable.COST_SCALE, prices.cost("alpha-small", 1, 1).scale());
    }

    @Test
    void unknownModelAndNegativeTokensAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> prices.cost("nope", 1, 1));
        assertThrows(IllegalArgumentException.class, () -> prices.cost("alpha-small", -1, 1));
    }

    @Test
    void headerFormattingIsPlainAndTrimmed() {
        assertEquals("0", PriceTable.format(BigDecimal.ZERO));
        assertEquals("0.0000168", PriceTable.format(prices.cost("alpha-small", 12, 25)));
        assertEquals("18", PriceTable.format(prices.cost("alpha-large", 1_000_000, 1_000_000)));
    }

    @Test
    void sumOfFormattedCostsReconcilesWithStoredSum() {
        // The load test sums x-prism-cost-usd headers; the usage API sums stored costs. They must match.
        BigDecimal stored = BigDecimal.ZERO;
        BigDecimal fromHeaders = BigDecimal.ZERO;
        for (int i = 1; i <= 50; i++) {
            BigDecimal c = prices.cost("alpha-small", 10 + i, 20 + 3 * i);
            stored = stored.add(c);
            fromHeaders = fromHeaders.add(new BigDecimal(PriceTable.format(c)));
        }
        assertEquals(0, stored.compareTo(fromHeaders));
    }
}
