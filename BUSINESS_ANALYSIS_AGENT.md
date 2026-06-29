# Business Analysis Agent 改造说明

## 项目定位

当前项目主线不再是运维 Oncall Agent，而是企业经营分析 Agent。

它面向销售经营场景，基于 MySQL 读取业务指标和分析配置，基于 Milvus 检索内部制度与业务文档，通过 Planner / Executor / Supervisor 多 Agent 编排生成经营分析报告。

原先的运维类能力不作为独立 Agent 暴露，而是沉淀为业务分析中的两个辅助能力：

- 数据可信度校验：判断本次分析依赖的数据源、同步链路、报表缓存是否可靠。
- 业务系统信号：把支付成功率、订单创建错误率、库存同步延迟、推荐服务延迟等系统信号转译成对 GMV、订单数、转化率和退款率的业务影响。

这样项目叙事会更统一：不是“业务助手 + 运维助手”拼在一起，而是一个更接近真实企业场景的经营分析系统。

## 新增能力

新增工具类：

```text
src/main/java/org/example/agent/tool/BusinessSystemSignalTools.java
```

提供两个工具：

```text
checkAnalysisReliability(dateRange)
```

用于检查分析前的数据可信度，例如：

- MySQL 业务库是否可读
- Milvus 内部文档检索是否可用
- 订单聚合任务是否延迟
- 支付指标是否异常
- 报表缓存是否在 SLA 内刷新

```text
queryBusinessSystemSignals(businessArea, dateRange)
```

用于查询和业务结果相关的系统信号，例如：

- payment_success_rate
- order_create_error_rate
- inventory_sync_lag
- recommendation_latency_p95
- campaign_attribution_delay

这些信号不会让 Agent 切换成运维事故分析，而是作为经营分析报告里的证据。

## Agent 编排变化

`AiOpsService` 仍保留类名，主要是为了减少重构范围和兼容旧前端接口。但语义已经调整为业务分析编排服务。

多 Agent 流程现在是：

```text
用户问题
  -> Planner Agent 读取业务配置
  -> Executor Agent 查询核心业务指标
  -> Executor Agent 查询维度数据：区域、商品、库存、渠道、退款
  -> Executor Agent 校验数据可信度和业务系统信号
  -> Planner Agent 汇总证据并输出经营分析报告
```

最终报告可以解释：

- 业务指标发生了什么变化
- 哪些区域、商品、渠道或库存数据异常
- 当前数据是否足够可信
- 系统侧信号是否可能影响 GMV、订单数、转化率或退款
- 下一步应该由业务、供应链、渠道或技术团队分别做什么

## API 变化

保留旧接口：

```http
POST /api/ai_ops
```

新增更符合当前定位的接口别名：

```http
POST /api/business_analysis
```

两个接口当前复用同一套业务分析流程。

## 面试讲法

可以这样介绍：

> 这个项目最初有 AIOps 方向的工具能力，但我后来把主线收敛成企业经营分析 Agent。运维能力没有删掉，而是改造成数据可信度和业务系统信号模块。比如 GMV 下滑时，Agent 不只查销售、区域、商品、库存和渠道数据，还会检查支付成功率、订单创建错误率、库存同步延迟等系统信号，避免把技术链路导致的转化损失误判为纯业务问题。

这个说法比“我做了两个 Agent”更真实，也更像企业内部会落地的系统。
