create database if not exists super_biz_agent
  default character set utf8mb4
  collate utf8mb4_unicode_ci;

use super_biz_agent;

create table if not exists agent_business_config (
  id bigint primary key auto_increment,
  business_code varchar(64) not null unique,
  business_name varchar(128) not null,
  analysis_goal varchar(512) not null,
  default_date_range varchar(64) not null default 'today',
  max_tool_calls int not null default 3,
  enabled tinyint not null default 1,
  created_at timestamp not null default current_timestamp,
  updated_at timestamp not null default current_timestamp on update current_timestamp
);

create table if not exists agent_metric_config (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  metric_key varchar(64) not null,
  metric_name varchar(128) not null,
  metric_desc varchar(512) null,
  sort_order int not null default 0,
  enabled tinyint not null default 1,
  unique key uk_metric (business_code, metric_key)
);

create table if not exists agent_dimension_config (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  dimension_key varchar(64) not null,
  dimension_name varchar(128) not null,
  query_tool varchar(128) not null,
  sort_order int not null default 0,
  enabled tinyint not null default 1,
  unique key uk_dimension (business_code, dimension_key)
);

create table if not exists agent_report_section_config (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  section_key varchar(64) not null,
  section_title varchar(128) not null,
  sort_order int not null default 0,
  enabled tinyint not null default 1,
  unique key uk_report_section (business_code, section_key)
);

create table if not exists biz_sales_metrics (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  date_range varchar(64) not null,
  report_date date not null,
  metric_key varchar(64) not null,
  metric_name varchar(128) not null,
  current_value varchar(64) not null,
  compare_value varchar(64) not null,
  change_rate varchar(64) not null,
  judgement varchar(64) not null,
  sort_order int not null default 0
);

create table if not exists biz_region_sales (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  date_range varchar(64) not null,
  region_name varchar(128) not null,
  gmv decimal(12, 2) not null,
  order_count int not null,
  order_change_rate varchar(64) not null,
  main_signal varchar(512) not null,
  sort_order int not null default 0
);

create table if not exists biz_product_performance (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  date_range varchar(64) not null,
  product_name varchar(128) not null,
  gmv decimal(12, 2) not null,
  gmv_change_rate varchar(64) not null,
  order_count int not null,
  signal_text varchar(512) not null,
  sort_order int not null default 0
);

create table if not exists biz_inventory_status (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  target varchar(128) not null,
  warehouse varchar(128) not null,
  product_name varchar(128) not null,
  available_stock int not null,
  safety_stock int not null,
  status varchar(64) not null,
  estimated_lost_orders int not null,
  sort_order int not null default 0
);

create table if not exists biz_channel_performance (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  date_range varchar(64) not null,
  channel varchar(128) not null,
  visitors int not null,
  visitor_change_rate varchar(64) not null,
  conversion_rate varchar(64) not null,
  conversion_rate_compare varchar(64) not null,
  signal_text varchar(512) not null,
  sort_order int not null default 0
);

create table if not exists biz_refund_stats (
  id bigint primary key auto_increment,
  business_code varchar(64) not null,
  product_name varchar(128) not null,
  refund_rate varchar(64) not null,
  refund_rate_compare varchar(64) not null
);

create table if not exists biz_refund_reason (
  id bigint primary key auto_increment,
  refund_stats_id bigint not null,
  reason varchar(256) not null,
  reason_count int not null,
  ratio varchar(64) not null,
  sort_order int not null default 0
);

delete from biz_refund_reason;
delete from biz_refund_stats;
delete from biz_channel_performance;
delete from biz_inventory_status;
delete from biz_product_performance;
delete from biz_region_sales;
delete from biz_sales_metrics;
delete from agent_report_section_config;
delete from agent_dimension_config;
delete from agent_metric_config;
delete from agent_business_config;

insert into agent_business_config
(business_code, business_name, analysis_goal, default_date_range, max_tool_calls, enabled)
values
('sales', '销售经营分析', '分析今日销售额下滑原因，并输出业务经营分析报告', 'today', 3, 1);

insert into agent_metric_config
(business_code, metric_key, metric_name, metric_desc, sort_order, enabled)
values
('sales', 'gmv', '销售额', '核心成交金额', 1, 1),
('sales', 'order_count', '订单数', '已支付订单数量', 2, 1),
('sales', 'average_order_value', '客单价', '平均每笔订单金额', 3, 1),
('sales', 'conversion_rate', '转化率', '访问到下单的转化比例', 4, 1);

insert into agent_dimension_config
(business_code, dimension_key, dimension_name, query_tool, sort_order, enabled)
values
('sales', 'region', '区域', 'queryRegionSales', 1, 1),
('sales', 'product', '商品', 'queryProductPerformance', 2, 1),
('sales', 'inventory', '库存', 'queryInventoryStatus', 3, 1),
('sales', 'channel', '渠道', 'queryChannelPerformance', 4, 1),
('sales', 'refund', '退款售后', 'queryRefundStats', 5, 1);

insert into agent_report_section_config
(business_code, section_key, section_title, sort_order, enabled)
values
('sales', 'summary', '核心指标概览', 1, 1),
('sales', 'process', '分析过程', 2, 1),
('sales', 'anomaly', '异常定位', 3, 1),
('sales', 'suggestions', '处理建议', 4, 1),
('sales', 'risk', '风险与后续跟踪', 5, 1);

insert into biz_sales_metrics
(business_code, date_range, report_date, metric_key, metric_name, current_value, compare_value, change_rate, judgement, sort_order)
values
('sales', 'today', current_date, 'gmv', '销售额', '128600元', '146800元', '-12.4%', '异常', 1),
('sales', 'today', current_date, 'order_count', '订单数', '842单', '916单', '-8.1%', '异常', 2),
('sales', 'today', current_date, 'average_order_value', '客单价', '152.7元', '160.4元', '-4.8%', '轻微下降', 3),
('sales', 'today', current_date, 'conversion_rate', '转化率', '3.2%', '3.9%', '-0.7pct', '异常', 4);

insert into biz_region_sales
(business_code, date_range, region_name, gmv, order_count, order_change_rate, main_signal, sort_order)
values
('sales', 'today', '华东', 43800, 286, '-21.6%', '订单数下降最明显，是销售额下滑的主要区域来源', 1),
('sales', 'today', '华南', 31800, 211, '-3.4%', '基本稳定', 2),
('sales', 'today', '华北', 27400, 178, '-2.1%', '基本稳定', 3),
('sales', 'today', '西部', 25600, 167, '+1.8%', '轻微增长', 4);

insert into biz_product_performance
(business_code, date_range, product_name, gmv, gmv_change_rate, order_count, signal_text, sort_order)
values
('sales', 'today', 'Smart Office Suite', 28600, '-35.2%', 136, '在华东区域下降最明显', 1),
('sales', 'today', 'AI Meeting Recorder', 24400, '+8.6%', 122, '增长健康', 2),
('sales', 'today', 'Cloud Storage Annual Plan', 21800, '-4.3%', 94, '小幅波动', 3),
('sales', 'today', 'Enterprise Collaboration Pack', 19600, '+2.2%', 88, '基本稳定', 4);

insert into biz_inventory_status
(business_code, target, warehouse, product_name, available_stock, safety_stock, status, estimated_lost_orders, sort_order)
values
('sales', '华东', '华东仓', 'Smart Office Suite', 12, 80, 'LOW_STOCK', 96, 1),
('sales', 'Smart Office Suite', '华东仓', 'Smart Office Suite', 12, 80, 'LOW_STOCK', 96, 2),
('sales', '华东', '华东仓', 'AI Meeting Recorder', 146, 60, 'NORMAL', 0, 3),
('sales', 'Smart Office Suite', '华南仓', 'Smart Office Suite', 132, 80, 'NORMAL', 0, 4);

insert into biz_channel_performance
(business_code, date_range, channel, visitors, visitor_change_rate, conversion_rate, conversion_rate_compare, signal_text, sort_order)
values
('sales', 'today', '抖音', 38800, '-1.2%', '3.1%', '4.8%', '流量稳定但转化率下降', 1),
('sales', 'today', '官网', 25600, '+0.8%', '3.6%', '3.7%', '基本稳定', 2),
('sales', 'today', '微信小程序', 18400, '+2.3%', '4.1%', '4.0%', '基本稳定', 3),
('sales', 'today', '天猫', 14300, '-3.5%', '3.3%', '3.4%', '小幅波动', 4);

insert into biz_refund_stats
(business_code, product_name, refund_rate, refund_rate_compare)
values
('sales', 'Smart Office Suite', '6.8%', '4.1%');

insert into biz_refund_reason
(refund_stats_id, reason, reason_count, ratio, sort_order)
select id, '华东配送延迟', 18, '42%', 1
from biz_refund_stats
where business_code = 'sales' and product_name = 'Smart Office Suite';

insert into biz_refund_reason
(refund_stats_id, reason, reason_count, ratio, sort_order)
select id, '促销价格不一致', 11, '26%', 2
from biz_refund_stats
where business_code = 'sales' and product_name = 'Smart Office Suite';

insert into biz_refund_reason
(refund_stats_id, reason, reason_count, ratio, sort_order)
select id, '产品配置咨询', 8, '19%', 3
from biz_refund_stats
where business_code = 'sales' and product_name = 'Smart Office Suite';
