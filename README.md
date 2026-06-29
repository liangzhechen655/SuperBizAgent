# SuperBizAgent

> 基于 Spring Boot + Spring AI Agent 的企业智能助手示例项目

## 项目简介

SuperBizAgent 面向企业内部业务场景，提供知识库问答、自然语言对话和业务经营分析三类能力。

当前包含三个核心 Agent/能力：

### 1. 企业知识库问答

集成 Milvus 向量数据库和阿里云 DashScope，提供基于检索增强生成的智能问答能力，支持多轮对话和流式输出。

### 2. 普通对话 Agent

基于 ReactAgent 封装通用对话能力，可自动调用时间、知识库和业务数据工具。

### 3. 业务分析 Agent

完全沿用原运维 Agent 的 Plan-Execute-Replan 技术栈和创建方式：

- 使用 `ReactAgent` 创建 `planner_agent`
- 使用 `ReactAgent` 创建 `executor_agent`
- 使用 `SupervisorAgent` 调度 Planner 与 Executor
- 使用 `outputKey("planner_plan")` 和 `outputKey("executor_feedback")` 在多 Agent 流程中传递状态

业务分析 Agent 会自动查询销售、区域、商品、库存、渠道、退款等模拟业务数据，根据执行结果动态调整分析计划，并最终输出《业务经营分析报告》。

## 核心特性

- 企业内部知识库问答：向量检索 + 多轮对话 + 流式输出
- 文件上传入库：支持上传 `txt`、`md`、`markdown` 文档并自动向量化
- 业务经营分析：Plan-Execute-Replan 多 Agent 协作 + 业务数据工具调用 + 自动报告生成
- 会话管理：支持上下文保留、历史对话管理和会话清理
- Web 界面：提供可直接演示的前端页面和 RESTful API

## 技术栈

| 技术 | 版本 | 说明 |
|------|------|------|
| Java | 17 | 开发语言 |
| Spring Boot | 3.2.0 | 应用框架 |
| Spring AI | - | AI Agent 框架 |
| DashScope | 2.17.0 | 阿里云 AI 服务 |
| Milvus | 2.6.10 | 向量数据库 |

## 目录结构

```text
SuperBizAgent/
├── src/main/java/org/example/
│   ├── controller/
│   │   └── ChatController.java
│   ├── service/
│   │   ├── ChatService.java
│   │   ├── AiOpsService.java
│   │   ├── RagService.java
│   │   └── Vector*.java
│   ├── agent/tool/
│   │   ├── DateTimeTools.java
│   │   ├── InternalDocsTools.java
│   │   └── BusinessAnalysisTools.java
│   └── config/
├── src/main/resources/
│   ├── static/
│   └── application.yml
├── internal-docs/
├── vector-database.yml
└── Makefile
```

说明：

- `AiOpsService.java` 当前已被改造成业务分析 Agent，保留原类名是为了减少重构范围。
- `BusinessAnalysisTools.java` 提供模拟销售、区域、商品、库存、渠道和退款数据。
- `internal-docs/` 提供企业内部知识库示例文档，方便直接导入测试。

## 核心接口

### 1. 普通对话

`POST /api/chat`

请求示例：

```json
{
  "Id": "session-123",
  "Question": "今天销售额为什么下降？"
}
```

### 2. 流式对话

`POST /api/chat_stream`

支持 SSE 流式输出，适合 Web 聊天界面。

### 3. 业务分析

`POST /api/ai_ops`

说明：

- 当前接口路径仍然保留为 `/api/ai_ops`，这是为了兼容现有前端代码。
- 接口行为已经改为业务经营分析，不再执行运维告警分析，也不再执行知识库巡检。
- 该接口会启动 Plan-Execute-Replan 多 Agent 流程，最终输出《业务经营分析报告》。

### 4. 文件上传

`POST /api/file/upload`

支持上传 `txt`、`md`、`markdown` 文件并写入向量库。

## 业务分析 Agent 工作流

```text
用户目标：分析今日销售额下滑原因
        ↓
planner_agent：生成初始分析计划
        ↓
executor_agent：执行计划第一步，例如 querySalesMetrics(today)
        ↓
planner_agent / replanner：根据 executor_feedback 判断是否调整计划
        ↓
executor_agent：继续执行下一步，例如 queryRegionSales(today)
        ↓
planner_agent：确认根因后输出业务经营分析报告
```

示例工具链：

1. `querySalesMetrics`：查询销售额、订单数、客单价、转化率
2. `queryRegionSales`：定位异常区域
3. `queryProductPerformance`：定位异常商品
4. `queryInventoryStatus`：检查库存不足
5. `queryChannelPerformance`：检查渠道转化
6. `queryRefundStats`：检查退款和售后原因
7. `queryInternalDocs`：查询内部经营规则、促销策略或库存调拨文档

## 示例问题

- 今天销售额为什么下降？
- 华东区域订单量有什么异常？
- 哪个商品拖累了今日 GMV？
- 抖音渠道转化率是否下降？
- 公司报销流程是什么？
- 新员工入职要完成哪些事项？

## 说明

- 业务数据工具当前使用 deterministic mock 数据，便于演示和答辩。
- 后续如需接真实数据库，可以将 `BusinessAnalysisTools` 内部实现替换为 JDBC、ORM 或业务 API 调用，Agent 创建方式无需改变。
