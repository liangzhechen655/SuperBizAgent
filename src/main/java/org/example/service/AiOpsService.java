package org.example.service;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.flow.agent.SupervisorAgent;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.agent.tool.BusinessAnalysisTools;
import org.example.agent.tool.BusinessSystemSignalTools;
import org.example.agent.tool.DateTimeTools;
import org.example.agent.tool.InternalDocsTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class AiOpsService {

    private static final Logger logger = LoggerFactory.getLogger(AiOpsService.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DateTimeTools dateTimeTools;
    private final InternalDocsTools internalDocsTools;
    private final BusinessAnalysisTools businessAnalysisTools;
    private final BusinessSystemSignalTools businessSystemSignalTools;
    private final BusinessConfigService businessConfigService;

    public AiOpsService(DateTimeTools dateTimeTools,
                        InternalDocsTools internalDocsTools,
                        BusinessAnalysisTools businessAnalysisTools,
                        BusinessSystemSignalTools businessSystemSignalTools,
                        BusinessConfigService businessConfigService) {
        this.dateTimeTools = dateTimeTools;
        this.internalDocsTools = internalDocsTools;
        this.businessAnalysisTools = businessAnalysisTools;
        this.businessSystemSignalTools = businessSystemSignalTools;
        this.businessConfigService = businessConfigService;
    }

    public Optional<OverAllState> executeAiOpsAnalysis(DashScopeChatModel chatModel,
                                                       ToolCallback[] toolCallbacks) throws GraphRunnerException {
        // 兼容旧调用方：如果外面没有传用户问题，就把 userTask 当成空，让下面的方法使用默认分析任务。
        return executeAiOpsAnalysis(chatModel, toolCallbacks, null);
    }

    // 业务分析 Agent 的总入口：这里会创建 Planner、Executor，再交给 Supervisor 调度它们轮流工作。
    public Optional<OverAllState> executeAiOpsAnalysis(DashScopeChatModel chatModel,
                                                       ToolCallback[] toolCallbacks,
                                                       String userTask) throws GraphRunnerException {
        logger.info("Start configurable business analysis multi-agent flow");

        // 从 MySQL 读取业务配置，并拼成一段文本上下文，例如业务目标、指标、维度、报告模板、最大工具调用次数。
        String businessContext = businessConfigService.buildPromptContext();

        // 创建“规划员”：它不直接负责查全部数据，主要负责判断下一步该查什么、什么时候可以收尾写报告。
        ReactAgent plannerAgent = buildPlannerAgent(chatModel, toolCallbacks, businessContext);

        // 创建“执行员”：它只执行 Planner 给出的第一步计划，调用对应工具拿证据，再把结果反馈回去。
        ReactAgent executorAgent = buildExecutorAgent(chatModel, toolCallbacks, businessContext);

        // 创建“主管”：Supervisor 不做具体业务分析，它负责在 Planner 和 Executor 之间路由任务。
        SupervisorAgent supervisorAgent = SupervisorAgent.builder()
                // 这个名字用于框架内部识别当前总控 Agent。
                .name("business_analysis_supervisor")
                // 这句描述告诉框架：这个 Agent 的职责是调度业务分析任务。
                .description("Routes the configurable business analysis task between planner and executor.")
                // Planner、Executor、Supervisor 都共用同一个大模型实例。
                .model(chatModel)
                // 给 Supervisor 的系统提示词，规定它什么时候找 Planner、什么时候找 Executor、什么时候停。
                .systemPrompt(buildSupervisorSystemPrompt())
                // 把两个子 Agent 注册给 Supervisor，Supervisor 才能把任务转交给它们。
                .subAgents(List.of(plannerAgent, executorAgent))
                // 根据上面的配置真正构建出 SupervisorAgent 对象。
                .build();

        // 这段是“用户任务 + MySQL 配置 + 流程规则”的总提示词，会作为本轮任务发给 Supervisor。
        // 注意：不要在下面的文本块内部插 Java 注释，因为文本块内容会被模型真实看到。
        String taskPrompt = """
                You are running a configurable business analysis task.

                User question:
                %s

                Current business configuration loaded from MySQL:
                %s

                Follow a Plan-Execute-Replan flow. First understand the MySQL business profile, then query business data tools according to the configured goal, metrics, dimensions, and report sections.
                Before the final report, run a reliability and business-system signal check when the question asks for causes, anomalies, decline, or recommendations. Treat system signals as business evidence, not as a separate operations agent.
                If the user asks which data is abnormal, unusual, or suspicious, call queryBusinessAnomalies first and finish with a concise anomaly overview after evidence is available.
                Do not assume fixed business data from code. If MySQL is unavailable or has no rows, stop and explain that the database needs to be initialized.
                Limit core business data queries according to max_tool_calls in the profile. Reliability/signal checks may be used once each when they help explain the result. When enough evidence is collected, FINISH with a Chinese Markdown business analysis report.
                """.formatted(normalizeUserTask(userTask), businessContext);

        logger.info("Invoke Supervisor Agent for configurable business analysis orchestration...");
        // 启动多 Agent 流程；返回的 OverAllState 里面会保存 planner_plan、executor_feedback 等中间结果。
        return supervisorAgent.invoke(taskPrompt);
    }

    private String normalizeUserTask(String userTask) {
        if (userTask == null || userTask.isBlank()) {
            return "Analyze the configured business goal and generate a business analysis report.";
        }
        return userTask.trim();
    }

    public Optional<String> extractFinalReport(OverAllState state) {
        logger.info("Extract final business analysis report...");

        Optional<AssistantMessage> plannerFinalOutput = state.value("planner_plan")
                .filter(AssistantMessage.class::isInstance)
                .map(AssistantMessage.class::cast);

        if (plannerFinalOutput.isPresent()) {
            String reportText = plannerFinalOutput.get().getText();
            if (isIntermediatePlan(reportText)) {
                logger.warn("Planner output is still an intermediate plan; trying executor feedback");
                return extractExecutorFeedbackReport(state)
                        .or(() -> Optional.of(buildFallbackBusinessReport()));
            }
            return Optional.of(reportText);
        }

        return extractExecutorFeedbackReport(state);
    }

    private Optional<String> extractExecutorFeedbackReport(OverAllState state) {
        return state.value("executor_feedback")
                .filter(AssistantMessage.class::isInstance)
                .map(AssistantMessage.class::cast)
                .map(AssistantMessage::getText)
                .filter(text -> text != null && !text.isBlank())
                .map(this::formatExecutorFeedbackAsReport);
    }

    private String formatExecutorFeedbackAsReport(String feedbackText) {
        try {
            JsonNode root = objectMapper.readTree(feedbackText);
            String summary = textOrDefault(root.path("summary"), "已从业务数据库查询到异常数据。");
            String nextHint = textOrDefault(root.path("nextHint"), "");

            StringBuilder report = new StringBuilder();
            report.append("# 业务数据异常分析\n\n");
            report.append("## 异常结论\n\n");
            report.append(summary).append("\n\n");

            JsonNode evidence = root.path("evidence");
            if (evidence.isArray() && !evidence.isEmpty()) {
                report.append("## 异常明细\n\n");
                for (JsonNode item : evidence) {
                    report.append("- ");
                    String sourceTable = textOrDefault(item.path("source_table"), "业务数据表");
                    String itemName = textOrDefault(item.path("item_name"), "未命名项目");
                    report.append("`").append(sourceTable).append("`：").append(itemName);
                    item.fields().forEachRemaining(entry -> {
                        String key = entry.getKey();
                        if (!"source_table".equals(key) && !"item_name".equals(key)) {
                            report.append("，").append(key).append("=").append(entry.getValue().asText());
                        }
                    });
                    report.append("\n");
                }
                report.append("\n");
            }

            report.append("## 处理建议\n\n");
            if (!nextHint.isBlank()) {
                report.append(nextHint).append("\n");
            } else {
                report.append("建议优先处理影响订单、库存、转化率或退款率的异常项，并持续跟踪修复后的指标变化。\n");
            }
            return report.toString();
        } catch (Exception e) {
            logger.warn("Failed to parse executor feedback as JSON; return readable fallback", e);
            return """
                    # 业务数据异常分析

                    已完成业务数据库查询，下面是工具返回的异常证据摘要：

                    ```json
                    %s
                    ```
                    """.formatted(feedbackText);
        }
    }

    private String textOrDefault(JsonNode node, String fallback) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        String text = node.asText();
        return text == null || text.isBlank() ? fallback : text;
    }

    private boolean isIntermediatePlan(String text) {
        if (text == null) {
            return true;
        }
        String normalized = text.trim();
        return normalized.startsWith("{")
                || normalized.contains("\"decision\"")
                || normalized.contains("\"EXECUTE\"")
                || normalized.contains("\"step_id\"");
    }

    private String buildFallbackBusinessReport() {
        return """
                # 业务经营分析报告

                ## 当前状态
                Agent 没有拿到完整的最终报告，可能仍停留在规划步骤，或 MySQL 业务配置/业务数据未初始化。

                ## 处理建议
                1. 确认 `src/main/resources/db/business-config.sql` 已经导入 MySQL。
                2. 确认 `application.yml` 中 `spring.datasource` 的地址、账号和密码正确。
                3. 重新发起业务分析，让 Agent 从 MySQL 读取业务配置和业务数据。
                """;
    }

    private ReactAgent buildPlannerAgent(DashScopeChatModel chatModel,
                                         ToolCallback[] toolCallbacks,
                                         String businessContext) {
        // Planner 的本质是一个 ReactAgent：能读提示词、能思考下一步、也能在需要时调用工具。
        return ReactAgent.builder()
                // Agent 名称必须和 Supervisor 提示词里写的一致，这样 Supervisor 才知道该把任务交给谁。
                .name("planner_agent")
                // 描述 Planner 的职责：做计划，以及根据执行结果重新规划。
                .description("Plans and replans configurable business analysis steps.")
                // 指定 Planner 使用哪个聊天模型，例如你现在接入的 deepseek 或 DashScope 包装出来的模型。
                .model(chatModel)
                // Planner 的“角色说明书”：告诉它怎样规划、有哪些工具、什么时候输出最终报告。
                .systemPrompt(buildPlannerPrompt(businessContext))
                // 注册 Java 方法工具：时间、内部文档、业务数据、系统信号这几类工具都在这里交给 Agent。
                .methodTools(buildMethodToolsArray())
                // 注册 Spring AI 传进来的 ToolCallback 工具，保留外部扩展工具入口。
                .tools(toolCallbacks)
                // Planner 的输出会被框架保存到全局状态的 planner_plan 这个 key 里，Executor 后续会读它。
                .outputKey("planner_plan")
                // 根据以上配置构建 Planner Agent。
                .build();
    }

    private ReactAgent buildExecutorAgent(DashScopeChatModel chatModel,
                                          ToolCallback[] toolCallbacks,
                                          String businessContext) {
        // Executor 也是 ReactAgent，但它的角色更像“按工单干活的人”：只执行 Planner 给出的第一步。
        return ReactAgent.builder()
                // Agent 名称同样要和 Supervisor 提示词一致。
                .name("executor_agent")
                // 描述 Executor 的职责：执行一个计划步骤，并返回证据。
                .description("Executes one planned business analysis step and returns evidence.")
                // 指定 Executor 使用同一个聊天模型。
                .model(chatModel)
                // Executor 的“角色说明书”：限制它只执行 planner_plan 里的第一步，不自己编新计划。
                .systemPrompt(buildExecutorPrompt(businessContext))
                // Executor 需要真正调用工具查数据，所以也注册同一组 Java 方法工具。
                .methodTools(buildMethodToolsArray())
                // 同样注册外部传入的工具回调。
                .tools(toolCallbacks)
                // Executor 的执行结果会保存到 executor_feedback，Planner 下一轮会根据它决定继续还是收尾。
                .outputKey("executor_feedback")
                // 根据以上配置构建 Executor Agent。
                .build();
    }

    private Object[] buildMethodToolsArray() {
        // 把四类工具打包成数组交给 Agent：
        // 1. dateTimeTools：获取当前日期时间。
        // 2. internalDocsTools：查询内部制度、业务文档等知识库内容。
        // 3. businessAnalysisTools：查询 MySQL 里的业务指标、区域、商品、库存、渠道、退款等数据。
        // 4. businessSystemSignalTools：查询数据可信度和支付、订单、库存同步等业务系统信号。
        return new Object[]{dateTimeTools, internalDocsTools, businessAnalysisTools, businessSystemSignalTools};
    }

    private String buildPlannerPrompt(String businessContext) {
        // 这里返回的是 Planner 的系统提示词，也就是 Planner 的“岗位说明书”。
        // 它会把 MySQL 配置拼进去，让 Planner 根据数据库配置规划，而不是写死固定业务逻辑。
        return """
                You are the Planner/Replanner Agent for a configurable business analysis system.

                MySQL business configuration:
                %s

                Responsibilities:
                1. Read the user task, the business profile, and executor feedback.
                2. Plan the next analysis step based on configured metrics, dimensions, and report sections, not hard-coded Java data.
                3. If the user asks "which data is abnormal" or "look for abnormal data", call queryBusinessAnomalies first. Otherwise prefer this order: queryBusinessProfile, core metrics, strongest dimension signal, root-cause validation.
                4. For cause analysis, decline analysis, risk analysis, or recommendations, include one reliability check and one business-system signal check before the final report if they have not been executed.
                5. For each execution step, output JSON with decision, step, parameters, and context.
                6. Stop when there is enough evidence or the configured max_tool_calls is reached. For anomaly-list questions, one successful queryBusinessAnomalies result is enough evidence unless the user asks for root cause.
                7. Never invent data. Only cite values returned by tools.

                Available business tools:
                - queryBusinessProfile(): load business type, goal, metrics, dimensions, report template from MySQL.
                - queryBusinessAnomalies(dateRange): scan MySQL business tables and return abnormal rows. Use this when the user asks which data is abnormal.
                - querySalesMetrics(dateRange): load configured core metrics from MySQL.
                - queryRegionSales(dateRange): load regional dimension data from MySQL.
                - queryProductPerformance(dateRange): load product dimension data from MySQL.
                - queryInventoryStatus(target): load inventory/root-cause data from MySQL.
                - queryChannelPerformance(dateRange): load channel conversion data from MySQL.
                - queryRefundStats(productName): load refund and after-sales data from MySQL.
                - checkAnalysisReliability(dateRange): check MySQL, vector database, data sync, payment metrics, and reporting freshness before final conclusions.
                - queryBusinessSystemSignals(businessArea, dateRange): query customer-facing system signals that can explain business changes, such as payment success, order errors, inventory sync delay, and recommendation latency.
                - queryInternalDocs(query): query internal policy documents.
                - getCurrentDateTime(): get current time.

                When continuing, output JSON like:
                {
                  "decision": "EXECUTE",
                  "step": {
                    "step_id": "1",
                    "action": "queryBusinessAnomalies",
                    "description": "Scan MySQL business tables for abnormal rows",
                    "parameters": {"dateRange": "today"},
                    "expected_result": "Abnormal business data rows"
                  },
                  "context": "Business analysis goal from MySQL profile"
                }

                When finishing, do not output JSON. Output a Chinese Markdown report with these configured sections where possible. Include a "数据可信度与系统信号" section when reliability or system-signal tools were used:
                %s
                """.formatted(businessContext, businessContext);
    }

    private String buildExecutorPrompt(String businessContext) {
        // 这里返回的是 Executor 的系统提示词，也就是 Executor 的“执行规则”。
        // 它的关键限制是：只执行 planner_plan 的第一步，然后用 JSON 反馈证据。
        return """
                You are the Executor Agent.

                MySQL business configuration:
                %s

                Execute only the first step from planner_plan.
                Call the matching tool with the planned parameters. Return JSON containing status, executedStep, summary, evidence, reliabilityImpact if applicable, and nextHint.
                If a query returns success=false or empty rows, report the exact reason and do not invent data.
                """.formatted(businessContext);
    }

    private String buildSupervisorSystemPrompt() {
        // 这里返回的是 Supervisor 的系统提示词，也就是多 Agent 流程的“交通规则”。
        // Supervisor 根据这段规则决定：先找 Planner 出计划，再找 Executor 执行，再回到 Planner 复盘。
        return """
                You are the Business Analysis Supervisor.
                Route work between planner_agent and executor_agent.
                Use planner_agent to plan or replan, executor_agent to execute one planned step, and stop when planner_agent reaches FINISH.
                The final answer must be a complete Chinese Markdown business analysis report, or a clear database initialization error if MySQL data is unavailable.
                Keep the system-signal tools as supporting evidence for business analysis; do not switch into an operations incident report.
                """;
    }
}
