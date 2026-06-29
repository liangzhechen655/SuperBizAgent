# MySQL 业务配置化说明

业务分析数据和业务配置已经从 Java 代码中拆出，改为从 MySQL 读取。

初始化方式：

```bash
mysql -u root -p < src/main/resources/db/business-config.sql
```

默认连接配置在 `src/main/resources/application.yml`：

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/super_biz_agent
    username: root
    password: root
```

如果你的本机 MySQL 密码不是 `root`，修改 `application.yml` 里的 `spring.datasource.password` 即可。

核心配置表：

- `agent_business_config`：业务类型、分析目标、默认时间范围、最大工具调用次数
- `agent_metric_config`：指标配置
- `agent_dimension_config`：分析维度和对应工具
- `agent_report_section_config`：报告章节模板

核心业务数据表：

- `biz_sales_metrics`
- `biz_region_sales`
- `biz_product_performance`
- `biz_inventory_status`
- `biz_channel_performance`
- `biz_refund_stats`
- `biz_refund_reason`

辅助分析能力：

- `BusinessSystemSignalTools#checkAnalysisReliability`：分析前检查 MySQL、Milvus、订单同步、支付指标、报表缓存等数据可信度信号。
- `BusinessSystemSignalTools#queryBusinessSystemSignals`：把支付成功率、订单创建错误率、库存同步延迟、推荐服务延迟等系统信号转成业务影响证据。

这部分不是独立的运维 Agent，而是业务分析报告里的“数据可信度与系统信号”证据来源。

以后要换业务场景，优先改这些 MySQL 表里的配置和数据，不需要改 `BusinessAnalysisTools` 的 Java 固定数据。
