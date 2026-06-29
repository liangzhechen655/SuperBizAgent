package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.agent.tool.BusinessSystemSignalTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

@Service
public class BusinessAnalysisSnapshotService {

    private static final Logger logger = LoggerFactory.getLogger(BusinessAnalysisSnapshotService.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final BusinessConfigService businessConfigService;
    private final BusinessDataRepository businessDataRepository;
    private final BusinessSystemSignalTools businessSystemSignalTools;

    public BusinessAnalysisSnapshotService(BusinessConfigService businessConfigService,
                                           BusinessDataRepository businessDataRepository,
                                           BusinessSystemSignalTools businessSystemSignalTools) {
        this.businessConfigService = businessConfigService;
        this.businessDataRepository = businessDataRepository;
        this.businessSystemSignalTools = businessSystemSignalTools;
    }

    public Snapshot createSnapshot(String reportText) {
        Optional<BusinessConfigService.BusinessProfile> profileOptional = businessConfigService.loadDefaultBusinessProfile();
        String dateRange = profileOptional
                .map(BusinessConfigService.BusinessProfile::defaultDateRange)
                .filter(value -> !value.isBlank())
                .orElse("today");

        List<Map<String, Object>> metrics = safeRows(() -> businessDataRepository.querySalesMetrics(dateRange), "metrics");
        List<Map<String, Object>> regions = safeRows(() -> businessDataRepository.queryRegionSales(dateRange), "regions");
        List<Map<String, Object>> products = safeRows(() -> businessDataRepository.queryProductPerformance(dateRange), "products");
        List<Map<String, Object>> channels = safeRows(() -> businessDataRepository.queryChannelPerformance(dateRange), "channels");
        List<Map<String, Object>> anomalies = safeRows(() -> businessDataRepository.queryBusinessAnomalies(dateRange), "anomalies");

        String inventoryTarget = firstText(products, "product_name", "Smart Office Suite");
        List<Map<String, Object>> inventory = safeRows(
                () -> businessDataRepository.queryInventoryStatus(inventoryTarget), "inventory");
        List<Map<String, Object>> refunds = safeRows(
                () -> businessDataRepository.queryRefundStats(inventoryTarget), "refunds");

        JsonNode reliability = readToolJson(
                () -> businessSystemSignalTools.checkAnalysisReliability(dateRange), "checkAnalysisReliability");
        JsonNode systemSignals = readToolJson(
                () -> businessSystemSignalTools.queryBusinessSystemSignals("gmv", dateRange), "queryBusinessSystemSignals");

        return new Snapshot(
                profileOptional.orElse(null),
                dateRange,
                reportText == null ? "" : reportText,
                metrics,
                regions,
                products,
                inventory,
                channels,
                refunds,
                anomalies,
                reliability,
                systemSignals,
                LocalDateTime.now()
        );
    }

    private List<Map<String, Object>> safeRows(Supplier<List<Map<String, Object>>> supplier, String label) {
        try {
            return supplier.get();
        } catch (Exception e) {
            logger.warn("Failed to load business analysis PPT rows: {}", label, e);
            return List.of();
        }
    }

    private JsonNode readToolJson(Supplier<String> supplier, String label) {
        try {
            return objectMapper.readTree(supplier.get());
        } catch (Exception e) {
            logger.warn("Failed to load business analysis PPT signal: {}", label, e);
            return objectMapper.createObjectNode();
        }
    }

    private String firstText(List<Map<String, Object>> rows, String key, String fallback) {
        return rows.stream()
                .map(row -> row.get(key))
                .filter(value -> value != null && !value.toString().isBlank())
                .map(Object::toString)
                .findFirst()
                .orElse(fallback);
    }

    public record Snapshot(
            BusinessConfigService.BusinessProfile profile,
            String dateRange,
            String reportText,
            List<Map<String, Object>> metrics,
            List<Map<String, Object>> regions,
            List<Map<String, Object>> products,
            List<Map<String, Object>> inventory,
            List<Map<String, Object>> channels,
            List<Map<String, Object>> refunds,
            List<Map<String, Object>> anomalies,
            JsonNode reliability,
            JsonNode systemSignals,
            LocalDateTime generatedAt
    ) {
    }
}
