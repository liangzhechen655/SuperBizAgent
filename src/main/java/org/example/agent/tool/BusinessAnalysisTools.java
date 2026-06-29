package org.example.agent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.service.BusinessConfigService;
import org.example.service.BusinessDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Business data query tools used by the business analysis Agent.
 * Business rules and demo data are read from MySQL instead of Java constants.
 */
@Component
public class BusinessAnalysisTools {

    private static final Logger logger = LoggerFactory.getLogger(BusinessAnalysisTools.class);

    public static final String TOOL_QUERY_BUSINESS_PROFILE = "queryBusinessProfile";
    public static final String TOOL_QUERY_SALES_METRICS = "querySalesMetrics";
    public static final String TOOL_QUERY_REGION_SALES = "queryRegionSales";
    public static final String TOOL_QUERY_PRODUCT_PERFORMANCE = "queryProductPerformance";
    public static final String TOOL_QUERY_INVENTORY_STATUS = "queryInventoryStatus";
    public static final String TOOL_QUERY_CHANNEL_PERFORMANCE = "queryChannelPerformance";
    public static final String TOOL_QUERY_REFUND_STATS = "queryRefundStats";
    public static final String TOOL_QUERY_BUSINESS_ANOMALIES = "queryBusinessAnomalies";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final BusinessConfigService businessConfigService;
    private final BusinessDataRepository businessDataRepository;

    public BusinessAnalysisTools(BusinessConfigService businessConfigService,
                                 BusinessDataRepository businessDataRepository) {
        this.businessConfigService = businessConfigService;
        this.businessDataRepository = businessDataRepository;
    }

    @Tool(description = "Query current business analysis profile from MySQL, including business type, goal, metrics, dimensions, and report sections.")
    public String queryBusinessProfile() {
        logger.info("Query business profile from MySQL");
        return businessConfigService.loadDefaultBusinessProfile()
                .map(profile -> toJson(Map.of("success", true, "profile", profile.toMap())))
                .orElseGet(() -> toJson(Map.of(
                        "success", false,
                        "message", "No enabled business profile found in MySQL. Initialize src/main/resources/db/business-config.sql first."
                )));
    }

    @Tool(description = "Query core business sales metrics from MySQL. Use this as the first step when diagnosing business performance anomalies.")
    public String querySalesMetrics(
            @ToolParam(description = "Date range to query, for example today, yesterday, last_7_days, or 2026-04-25")
            String dateRange) {
        String normalizedDateRange = normalize(dateRange, "today");
        logger.info("Query sales metrics from MySQL, dateRange={}", normalizedDateRange);
        return queryRows("metrics", normalizedDateRange, () -> businessDataRepository.querySalesMetrics(normalizedDateRange));
    }

    @Tool(description = "Query regional sales performance from MySQL. Use this after core metrics show a decline.")
    public String queryRegionSales(
            @ToolParam(description = "Date range to query, for example today or last_7_days")
            String dateRange) {
        String normalizedDateRange = normalize(dateRange, "today");
        logger.info("Query region sales from MySQL, dateRange={}", normalizedDateRange);
        return queryRows("regions", normalizedDateRange, () -> businessDataRepository.queryRegionSales(normalizedDateRange));
    }

    @Tool(description = "Query product sales ranking and product-level anomalies from MySQL.")
    public String queryProductPerformance(
            @ToolParam(description = "Date range to query, for example today or last_7_days")
            String dateRange) {
        String normalizedDateRange = normalize(dateRange, "today");
        logger.info("Query product performance from MySQL, dateRange={}", normalizedDateRange);
        return queryRows("products", normalizedDateRange, () -> businessDataRepository.queryProductPerformance(normalizedDateRange));
    }

    @Tool(description = "Query inventory status by region, warehouse, or product from MySQL.")
    public String queryInventoryStatus(
            @ToolParam(description = "Region name, warehouse name, or product name, for example 华东 or Smart Office Suite")
            String target) {
        String normalizedTarget = normalize(target, "华东");
        logger.info("Query inventory status from MySQL, target={}", normalizedTarget);
        return queryRows("inventory", normalizedTarget, () -> businessDataRepository.queryInventoryStatus(normalizedTarget));
    }

    @Tool(description = "Query channel traffic and conversion performance from MySQL.")
    public String queryChannelPerformance(
            @ToolParam(description = "Date range to query, for example today or last_7_days")
            String dateRange) {
        String normalizedDateRange = normalize(dateRange, "today");
        logger.info("Query channel performance from MySQL, dateRange={}", normalizedDateRange);
        return queryRows("channels", normalizedDateRange, () -> businessDataRepository.queryChannelPerformance(normalizedDateRange));
    }

    @Tool(description = "Query refund and after-sales statistics for a product from MySQL.")
    public String queryRefundStats(
            @ToolParam(description = "Product name, for example Smart Office Suite")
            String productName) {
        String normalizedProductName = normalize(productName, "Smart Office Suite");
        logger.info("Query refund stats from MySQL, productName={}", normalizedProductName);
        return queryRows("refunds", normalizedProductName, () -> businessDataRepository.queryRefundStats(normalizedProductName));
    }

    @Tool(description = "Scan MySQL business tables and return abnormal rows, including abnormal metrics, negative changes, low stock, channel issues, and refund changes. Use this when the user asks which business data is abnormal.")
    public String queryBusinessAnomalies(
            @ToolParam(description = "Date range to scan, for example today or last_7_days")
            String dateRange) {
        String normalizedDateRange = normalize(dateRange, "today");
        logger.info("Query business anomalies from MySQL, dateRange={}", normalizedDateRange);
        return queryRows("anomalies", normalizedDateRange, () -> businessDataRepository.queryBusinessAnomalies(normalizedDateRange));
    }

    private String queryRows(String dataKey, String queryValue, RowSupplier supplier) {
        try {
            List<Map<String, Object>> rows = supplier.get();
            return toJson(Map.of(
                    "success", !rows.isEmpty(),
                    "query_value", queryValue,
                    "report_date", LocalDate.now().toString(),
                    dataKey, rows,
                    "message", rows.isEmpty()
                            ? "No rows found in MySQL for this query."
                            : "Data loaded from MySQL."
            ));
        } catch (DataAccessException e) {
            logger.warn("Failed to query business data from MySQL", e);
            return toJson(Map.of(
                    "success", false,
                    "query_value", queryValue,
                    "message", "Failed to query MySQL. Please check datasource settings and initialize src/main/resources/db/business-config.sql.",
                    "error", e.getMostSpecificCause().getMessage()
            ));
        }
    }

    private String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception e) {
            logger.error("Failed to serialize business tool response", e);
            return "{\"success\":false,\"message\":\"Failed to serialize business tool response\"}";
        }
    }

    @FunctionalInterface
    private interface RowSupplier {
        List<Map<String, Object>> get();
    }
}
