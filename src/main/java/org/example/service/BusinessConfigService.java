package org.example.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class BusinessConfigService {

    private static final Logger logger = LoggerFactory.getLogger(BusinessConfigService.class);

    private final JdbcTemplate jdbcTemplate;

    public BusinessConfigService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<BusinessProfile> loadDefaultBusinessProfile() {
        try {
            List<Map<String, Object>> businesses = jdbcTemplate.queryForList("""
                    select business_code, business_name, analysis_goal, default_date_range, max_tool_calls
                    from agent_business_config
                    where enabled = 1
                    order by id
                    limit 1
                    """);
            if (businesses.isEmpty()) {
                return Optional.empty();
            }

            Map<String, Object> business = businesses.get(0);
            String businessCode = stringValue(business.get("business_code"));
            List<String> metrics = queryNames("agent_metric_config", "metric_name", businessCode);
            List<String> dimensions = queryNames("agent_dimension_config", "dimension_name", businessCode);
            List<String> sections = queryNames("agent_report_section_config", "section_title", businessCode);

            return Optional.of(new BusinessProfile(
                    businessCode,
                    stringValue(business.get("business_name")),
                    stringValue(business.get("analysis_goal")),
                    stringValue(business.get("default_date_range")),
                    numberValue(business.get("max_tool_calls"), 3),
                    metrics,
                    dimensions,
                    sections
            ));
        } catch (DataAccessException e) {
            logger.warn("Failed to load business profile from database", e);
            return Optional.empty();
        }
    }

    public String buildPromptContext() {
        return loadDefaultBusinessProfile()
                .map(profile -> """
                        Business code: %s
                        Business name: %s
                        Analysis goal: %s
                        Default date range: %s
                        Max tool calls: %d
                        Metrics: %s
                        Dimensions: %s
                        Report sections: %s
                        """.formatted(
                        profile.businessCode(),
                        profile.businessName(),
                        profile.analysisGoal(),
                        profile.defaultDateRange(),
                        profile.maxToolCalls(),
                        String.join(", ", profile.metrics()),
                        String.join(", ", profile.dimensions()),
                        String.join(", ", profile.reportSections())
                ))
                .orElse("""
                        Business configuration is not available in MySQL.
                        Stop analysis and tell the user to initialize src/main/resources/db/business-config.sql.
                        """);
    }

    public String defaultBusinessCode() {
        return loadDefaultBusinessProfile()
                .map(BusinessProfile::businessCode)
                .orElse("sales");
    }

    private List<String> queryNames(String tableName, String columnName, String businessCode) {
        return jdbcTemplate.queryForList("""
                select %s
                from %s
                where business_code = ? and enabled = 1
                order by sort_order, id
                """.formatted(columnName, tableName), String.class, businessCode);
    }

    private String stringValue(Object value) {
        return value == null ? "" : value.toString();
    }

    private int numberValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(stringValue(value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public record BusinessProfile(
            String businessCode,
            String businessName,
            String analysisGoal,
            String defaultDateRange,
            int maxToolCalls,
            List<String> metrics,
            List<String> dimensions,
            List<String> reportSections
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "business_code", businessCode,
                    "business_name", businessName,
                    "analysis_goal", analysisGoal,
                    "default_date_range", defaultDateRange,
                    "max_tool_calls", maxToolCalls,
                    "metrics", metrics,
                    "dimensions", dimensions,
                    "report_sections", reportSections
            );
        }

        @Override
        public String toString() {
            return toMap().entrySet().stream()
                    .map(entry -> entry.getKey() + "=" + entry.getValue())
                    .collect(Collectors.joining(", "));
        }
    }
}
