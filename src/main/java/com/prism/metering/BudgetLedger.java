package com.prism.metering;

import com.prism.api.exception.GatewayException;
import com.prism.security.ApiKeyPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Monthly spend per virtual key, kept in key_monthly_usage.
 *
 * <ul>
 *   <li>Reads are cheap: one primary-key row per key per month (no log scans).</li>
 *   <li>Increments are atomic: a single INSERT ... ON CONFLICT DO UPDATE SET x = x + ?,
 *       so concurrent requests are always both counted.</li>
 *   <li>Window: calendar month in UTC; a new month starts a new row (reset-on-read).</li>
 *   <li>Admission rule: a request is admitted while spend &lt; budget. Final cost is only known
 *       after the upstream call, so requests admitted concurrently (and in-flight streams) may
 *       overshoot the budget by at most their own cost each. See README "Budget accounting".</li>
 * </ul>
 */
@Service
public class BudgetLedger {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public BudgetLedger(JdbcTemplate jdbc) {
        this(jdbc, Clock.systemUTC());
    }

    BudgetLedger(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public LocalDate currentMonth() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC)).withDayOfMonth(1);
    }

    /** Rejects with budget_exceeded when the key's (or its tenant's) monthly spend has reached its budget. */
    public void checkBudget(ApiKeyPrincipal key) {
        Date month = Date.valueOf(currentMonth());
        BigDecimal keySpend = jdbc.queryForObject(
                "SELECT COALESCE(MAX(cost_usd), 0) FROM key_monthly_usage WHERE virtual_key_id = ? AND month = ?",
                BigDecimal.class, key.keyId(), month);
        if (keySpend.compareTo(key.monthlyBudgetUsd()) >= 0) {
            throw GatewayException.budgetExceeded("Monthly budget of $" + money(key.monthlyBudgetUsd())
                    + " exhausted for this key (spent $" + money(keySpend) + ")");
        }
        if (key.tenantMonthlyBudgetUsd() != null) {
            BigDecimal tenantSpend = jdbc.queryForObject("""
                            SELECT COALESCE(SUM(u.cost_usd), 0) FROM key_monthly_usage u
                            JOIN virtual_keys k ON k.id = u.virtual_key_id
                            WHERE k.tenant_id = ? AND u.month = ?
                            """,
                    BigDecimal.class, key.tenantId(), month);
            if (tenantSpend.compareTo(key.tenantMonthlyBudgetUsd()) >= 0) {
                throw GatewayException.budgetExceeded("Monthly budget of $" + money(key.tenantMonthlyBudgetUsd())
                        + " exhausted for team '" + key.team() + "'");
            }
        }
    }

    /** Atomically adds one request's usage to the key's monthly aggregate. */
    public void record(UUID keyId, long promptTokens, long completionTokens, BigDecimal cost) {
        jdbc.update("""
                        INSERT INTO key_monthly_usage (virtual_key_id, month, requests, prompt_tokens,
                                                       completion_tokens, cost_usd, updated_at)
                        VALUES (?, ?, 1, ?, ?, ?, now())
                        ON CONFLICT (virtual_key_id, month) DO UPDATE SET
                            requests = key_monthly_usage.requests + 1,
                            prompt_tokens = key_monthly_usage.prompt_tokens + EXCLUDED.prompt_tokens,
                            completion_tokens = key_monthly_usage.completion_tokens + EXCLUDED.completion_tokens,
                            cost_usd = key_monthly_usage.cost_usd + EXCLUDED.cost_usd,
                            updated_at = now()
                        """,
                keyId, Date.valueOf(currentMonth()), promptTokens, completionTokens, cost);
    }

    public BigDecimal currentSpend(UUID keyId) {
        return jdbc.queryForObject(
                "SELECT COALESCE(MAX(cost_usd), 0) FROM key_monthly_usage WHERE virtual_key_id = ? AND month = ?",
                BigDecimal.class, keyId, Date.valueOf(currentMonth()));
    }

    private static String money(BigDecimal v) {
        if (v.abs().compareTo(new BigDecimal("0.01")) < 0) {
            return v.stripTrailingZeros().toPlainString();
        }
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
