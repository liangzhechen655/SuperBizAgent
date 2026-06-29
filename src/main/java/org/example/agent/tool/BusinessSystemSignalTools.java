package org.example.agent.tool;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Business-facing system signal tools.
 *
 * <p>The project used to expose operations-style signals directly. For the
 * business analysis Agent, these signals are now modeled as evidence about
 * data freshness, transaction reliability, and customer-facing system impact.
 */
@Component
public class BusinessSystemSignalTools {

    private static final Logger logger = LoggerFactory.getLogger(BusinessSystemSignalTools.class);
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static final String TOOL_CHECK_ANALYSIS_RELIABILITY = "checkAnalysisReliability";
    public static final String TOOL_QUERY_BUSINESS_SYSTEM_SIGNALS = "queryBusinessSystemSignals";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Tool(description = "Check whether the data sources used by the business analysis are reliable enough. "
            + "Returns MySQL, vector database, data sync, payment, and reporting freshness signals. "
            + "Use this before producing a final business report when the user asks for root cause or anomaly analysis.")
    public String checkAnalysisReliability(
            @ToolParam(description = "Date range to validate, for example today, yesterday, or last_7_days")
            String dateRange) {
        String normalizedDateRange = normalize(dateRange, "today");
        logger.info("Check business analysis reliability, dateRange={}", normalizedDateRange);

        ReliabilityOutput output = new ReliabilityOutput();
        output.setSuccess(true);
        output.setDateRange(normalizedDateRange);
        output.setCheckedAt(LocalDateTime.now().format(FORMATTER));
        output.setOverallStatus("DEGRADED_BUT_USABLE");
        output.setConfidenceImpact("Business metrics are usable, but payment and inventory sync signals should be considered in root-cause analysis.");
        output.setSources(List.of(
                source("mysql_business_db", "OK", "Core sales, region, product, channel, inventory, and refund tables are readable.", 120),
                source("milvus_internal_docs", "OK", "Internal policy and runbook retrieval is available.", 80),
                source("order_sync_job", "WARN", "Order aggregation job has a 6 minute delay for East China warehouse updates.", 360),
                source("payment_gateway_metrics", "WARN", "Payment success rate dropped for a short window during the campaign peak.", 180),
                source("reporting_cache", "OK", "Dashboard cache was refreshed within the expected SLA.", 60)
        ));
        output.setSuggestedUsage(List.of(
                "Do not attribute GMV decline only to marketing or product issues.",
                "Cross-check payment success, inventory sync delay, and channel conversion before final conclusion.",
                "Mention data freshness risk if the report relies on East China warehouse inventory."
        ));
        return toJson(output);
    }

    @Tool(description = "Query customer-facing system signals that may explain business metric changes. "
            + "This is not an operations root-cause tool; it returns business impact evidence such as payment success rate, "
            + "order creation errors, inventory sync delay, recommendation latency, and campaign attribution delay.")
    public String queryBusinessSystemSignals(
            @ToolParam(description = "Business area or metric, for example gmv, order_count, conversion_rate, inventory, refund, or channel")
            String businessArea,
            @ToolParam(description = "Date range to query, for example today or last_7_days")
            String dateRange) {
        String normalizedArea = normalize(businessArea, "gmv").toLowerCase();
        String normalizedDateRange = normalize(dateRange, "today");
        logger.info("Query business system signals, businessArea={}, dateRange={}", normalizedArea, normalizedDateRange);

        SignalOutput output = new SignalOutput();
        output.setSuccess(true);
        output.setBusinessArea(normalizedArea);
        output.setDateRange(normalizedDateRange);
        output.setGeneratedAt(LocalDateTime.now().format(FORMATTER));
        output.setSignals(selectSignals(normalizedArea));
        output.setBusinessConclusion("System-side signals show that part of the business decline may come from payment friction, inventory sync delay, and recommendation latency, not only from demand weakness.");
        output.setRecommendedNextSteps(List.of(
                "Separate pure demand decline from technical conversion loss.",
                "Prioritize East China inventory sync and payment success-rate recovery before increasing campaign budget.",
                "Track GMV, paid order count, payment success rate, and stock availability in the next analysis window."
        ));
        return toJson(output);
    }

    private List<SystemSignal> selectSignals(String businessArea) {
        List<SystemSignal> baseSignals = List.of(
                signal("payment_success_rate", "WARN", "payment-service", "98.1%", "95.4%",
                        "-2.7pct", "Estimated 38 paid orders lost during the peak campaign window."),
                signal("order_create_error_rate", "WARN", "order-service", "0.3%", "1.4%",
                        "+1.1pct", "Order creation errors were concentrated in East China traffic."),
                signal("inventory_sync_lag", "WARN", "inventory-sync-job", "under 2 min", "6 min",
                        "+4 min", "Low-stock status for Smart Office Suite was delayed in the channel storefront."),
                signal("recommendation_latency_p95", "WARN", "recommendation-service", "420ms", "1260ms",
                        "+840ms", "Recommendation module latency may have reduced channel conversion."),
                signal("campaign_attribution_delay", "OK", "marketing-attribution-job", "under 5 min", "4 min",
                        "within SLA", "Campaign attribution delay is not the main cause.")
        );

        if (businessArea.contains("inventory")) {
            return baseSignals.stream()
                    .filter(signal -> signal.getSignalKey().contains("inventory") || signal.getSignalKey().contains("order"))
                    .toList();
        }
        if (businessArea.contains("conversion") || businessArea.contains("channel")) {
            return baseSignals.stream()
                    .filter(signal -> signal.getSignalKey().contains("payment")
                            || signal.getSignalKey().contains("recommendation")
                            || signal.getSignalKey().contains("campaign"))
                    .toList();
        }
        if (businessArea.contains("refund")) {
            return List.of(
                    signal("delivery_delay_complaints", "WARN", "logistics-callback", "18 cases", "31 cases",
                            "+72%", "Refund reasons are consistent with delayed East China delivery."),
                    signal("after_sales_ticket_backlog", "WARN", "customer-support", "42 tickets", "87 tickets",
                            "+107%", "After-sales backlog may amplify refund and complaint risk.")
            );
        }
        return baseSignals;
    }

    private ReliabilitySource source(String name, String status, String detail, int freshnessSeconds) {
        ReliabilitySource source = new ReliabilitySource();
        source.setName(name);
        source.setStatus(status);
        source.setDetail(detail);
        source.setFreshnessSeconds(freshnessSeconds);
        return source;
    }

    private SystemSignal signal(String key,
                                String severity,
                                String ownerSystem,
                                String baseline,
                                String current,
                                String change,
                                String businessImpact) {
        SystemSignal signal = new SystemSignal();
        signal.setSignalKey(key);
        signal.setSeverity(severity);
        signal.setOwnerSystem(ownerSystem);
        signal.setBaseline(baseline);
        signal.setCurrent(current);
        signal.setChange(change);
        signal.setBusinessImpact(businessImpact);
        return signal;
    }

    private String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception e) {
            logger.error("Failed to serialize business system signal response", e);
            return "{\"success\":false,\"message\":\"Failed to serialize business system signal response\"}";
        }
    }

    @Data
    public static class ReliabilityOutput {
        @JsonProperty("success")
        private boolean success;

        @JsonProperty("date_range")
        private String dateRange;

        @JsonProperty("checked_at")
        private String checkedAt;

        @JsonProperty("overall_status")
        private String overallStatus;

        @JsonProperty("confidence_impact")
        private String confidenceImpact;

        @JsonProperty("sources")
        private List<ReliabilitySource> sources;

        @JsonProperty("suggested_usage")
        private List<String> suggestedUsage;
    }

    @Data
    public static class ReliabilitySource {
        @JsonProperty("name")
        private String name;

        @JsonProperty("status")
        private String status;

        @JsonProperty("detail")
        private String detail;

        @JsonProperty("freshness_seconds")
        private int freshnessSeconds;
    }

    @Data
    public static class SignalOutput {
        @JsonProperty("success")
        private boolean success;

        @JsonProperty("business_area")
        private String businessArea;

        @JsonProperty("date_range")
        private String dateRange;

        @JsonProperty("generated_at")
        private String generatedAt;

        @JsonProperty("signals")
        private List<SystemSignal> signals;

        @JsonProperty("business_conclusion")
        private String businessConclusion;

        @JsonProperty("recommended_next_steps")
        private List<String> recommendedNextSteps;
    }

    @Data
    public static class SystemSignal {
        @JsonProperty("signal_key")
        private String signalKey;

        @JsonProperty("severity")
        private String severity;

        @JsonProperty("owner_system")
        private String ownerSystem;

        @JsonProperty("baseline")
        private String baseline;

        @JsonProperty("current")
        private String current;

        @JsonProperty("change")
        private String change;

        @JsonProperty("business_impact")
        private String businessImpact;
    }
}
