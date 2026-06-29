package org.example.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Repository
public class BusinessDataRepository {

    private final JdbcTemplate jdbcTemplate;
    private final BusinessConfigService businessConfigService;

    public BusinessDataRepository(JdbcTemplate jdbcTemplate, BusinessConfigService businessConfigService) {
        this.jdbcTemplate = jdbcTemplate;
        this.businessConfigService = businessConfigService;
    }

    public List<Map<String, Object>> querySalesMetrics(String dateRange) {
        String businessCode = businessConfigService.defaultBusinessCode();
        return jdbcTemplate.queryForList("""
                select metric_key, metric_name, current_value, compare_value, change_rate, judgement
                from biz_sales_metrics
                where business_code = ? and date_range = ?
                order by sort_order, id
                """, businessCode, dateRange);
    }

    public List<Map<String, Object>> queryRegionSales(String dateRange) {
        String businessCode = businessConfigService.defaultBusinessCode();
        return jdbcTemplate.queryForList("""
                select region_name, gmv, order_count, order_change_rate, main_signal
                from biz_region_sales
                where business_code = ? and date_range = ?
                order by sort_order, id
                """, businessCode, dateRange);
    }

    public List<Map<String, Object>> queryProductPerformance(String dateRange) {
        String businessCode = businessConfigService.defaultBusinessCode();
        return jdbcTemplate.queryForList("""
                select product_name, gmv, gmv_change_rate, order_count, signal_text
                from biz_product_performance
                where business_code = ? and date_range = ?
                order by sort_order, id
                """, businessCode, dateRange);
    }

    public List<Map<String, Object>> queryInventoryStatus(String target) {
        String businessCode = businessConfigService.defaultBusinessCode();
        return jdbcTemplate.queryForList("""
                select warehouse, product_name, available_stock, safety_stock, status, estimated_lost_orders
                from biz_inventory_status
                where business_code = ?
                  and (target = ? or product_name = ? or warehouse = ?)
                order by sort_order, id
                """, businessCode, target, target, target);
    }

    public List<Map<String, Object>> queryChannelPerformance(String dateRange) {
        String businessCode = businessConfigService.defaultBusinessCode();
        return jdbcTemplate.queryForList("""
                select channel, visitors, visitor_change_rate, conversion_rate, conversion_rate_compare, signal_text
                from biz_channel_performance
                where business_code = ? and date_range = ?
                order by sort_order, id
                """, businessCode, dateRange);
    }

    public List<Map<String, Object>> queryRefundStats(String productName) {
        String businessCode = businessConfigService.defaultBusinessCode();
        return jdbcTemplate.queryForList("""
                select s.product_name, s.refund_rate, s.refund_rate_compare, r.reason, r.reason_count, r.ratio
                from biz_refund_stats s
                left join biz_refund_reason r on r.refund_stats_id = s.id
                where s.business_code = ? and s.product_name = ?
                order by r.sort_order, r.id
                """, businessCode, productName);
    }

    public List<Map<String, Object>> queryBusinessAnomalies(String dateRange) {
        String businessCode = businessConfigService.defaultBusinessCode();
        List<Map<String, Object>> anomalies = new ArrayList<>();
        anomalies.addAll(jdbcTemplate.queryForList("""
                select 'biz_sales_metrics' as source_table,
                       metric_name as item_name,
                       current_value as current_value,
                       compare_value as compare_value,
                       change_rate as change_value,
                       judgement as anomaly_reason
                from biz_sales_metrics
                where business_code = ? and date_range = ?
                  and (judgement <> '正常' or change_rate like '-%')
                """, businessCode, dateRange));
        anomalies.addAll(jdbcTemplate.queryForList("""
                select 'biz_region_sales' as source_table,
                       region_name as item_name,
                       cast(order_count as char) as current_value,
                       cast(gmv as char) as compare_value,
                       order_change_rate as change_value,
                       main_signal as anomaly_reason
                from biz_region_sales
                where business_code = ? and date_range = ?
                  and (order_change_rate like '-%' or main_signal not like '%稳定%')
                """, businessCode, dateRange));
        anomalies.addAll(jdbcTemplate.queryForList("""
                select 'biz_product_performance' as source_table,
                       product_name as item_name,
                       cast(order_count as char) as current_value,
                       cast(gmv as char) as compare_value,
                       gmv_change_rate as change_value,
                       signal_text as anomaly_reason
                from biz_product_performance
                where business_code = ? and date_range = ?
                  and (gmv_change_rate like '-%' or signal_text not like '%稳定%' and signal_text not like '%健康%')
                """, businessCode, dateRange));
        anomalies.addAll(jdbcTemplate.queryForList("""
                select 'biz_inventory_status' as source_table,
                       concat(warehouse, ' - ', product_name) as item_name,
                       cast(available_stock as char) as current_value,
                       cast(safety_stock as char) as compare_value,
                       status as change_value,
                       concat('available_stock=', available_stock, ', safety_stock=', safety_stock, ', lost_orders=', estimated_lost_orders) as anomaly_reason
                from biz_inventory_status
                where business_code = ?
                  and (status <> 'NORMAL' or available_stock < safety_stock)
                """, businessCode));
        anomalies.addAll(jdbcTemplate.queryForList("""
                select 'biz_channel_performance' as source_table,
                       channel as item_name,
                       conversion_rate as current_value,
                       conversion_rate_compare as compare_value,
                       visitor_change_rate as change_value,
                       signal_text as anomaly_reason
                from biz_channel_performance
                where business_code = ? and date_range = ?
                  and signal_text not like '%稳定%'
                """, businessCode, dateRange));
        anomalies.addAll(jdbcTemplate.queryForList("""
                select 'biz_refund_stats' as source_table,
                       product_name as item_name,
                       refund_rate as current_value,
                       refund_rate_compare as compare_value,
                       '' as change_value,
                       'refund rate differs from comparison value' as anomaly_reason
                from biz_refund_stats
                where business_code = ?
                  and refund_rate <> refund_rate_compare
                """, businessCode));
        return anomalies;
    }
}
