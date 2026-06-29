package org.example.service;

import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import org.example.agent.tool.BusinessAnalysisTools;
import org.example.agent.tool.BusinessSystemSignalTools;
import org.example.agent.tool.DateTimeTools;
import org.example.agent.tool.InternalDocsTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Chat service.
 * Encapsulates shared ReactAgent logic for model creation, prompt building, and tool registration.
 */
@Service
public class ChatService {

    private static final Logger logger = LoggerFactory.getLogger(ChatService.class);

    @Autowired
    private InternalDocsTools internalDocsTools;

    @Autowired
    private DateTimeTools dateTimeTools;

    @Autowired
    private BusinessAnalysisTools businessAnalysisTools;

    @Autowired
    private BusinessSystemSignalTools businessSystemSignalTools;

    // Spring AI 会把 MCP Server 暴露出来的远程工具包装成 ToolCallbackProvider。
    // required = false 表示：即使当前没有启用 MCP Client、没有连上 MCP Server，项目也能正常启动。
    // 你当前 application.yml 里 spring.ai.mcp.client.enabled=false，所以这里大概率是 null。
    @Autowired(required = false)
    private ToolCallbackProvider tools;

    @Value("${spring.ai.dashscope.api-key}")
    private String dashScopeApiKey;

    /**
     * Create DashScope API instance.
     */
    public DashScopeApi createDashScopeApi() {
        return DashScopeApi.builder()
                .apiKey(dashScopeApiKey)
                .build();
    }

    /**
     * Create ChatModel.
     */
    public DashScopeChatModel createChatModel(DashScopeApi dashScopeApi, double temperature, int maxToken, double topP) {
        return DashScopeChatModel.builder()
                .dashScopeApi(dashScopeApi)
                .defaultOptions(DashScopeChatOptions.builder()
                        .withModel(DashScopeChatModel.DEFAULT_MODEL_NAME)
                        .withTemperature(temperature)
                        .withMaxToken(maxToken)
                        .withTopP(topP)
                        .build())
                .build();
    }

    /**
     * Create standard chat model.
     */
    public DashScopeChatModel createStandardChatModel(DashScopeApi dashScopeApi) {
        return createChatModel(dashScopeApi, 0.7, 2000, 0.9);
    }

    /**
     * Build system prompt with conversation history.
     */
    public String buildSystemPrompt(List<Map<String, String>> history) {
        return buildSystemPrompt(history, "");
    }

    /**
     * Build system prompt with conversation history and optional skill instructions.
     */
    public String buildSystemPrompt(List<Map<String, String>> history, String skillInstructions) {
        StringBuilder systemPromptBuilder = new StringBuilder();

        systemPromptBuilder.append("你是 SuperBizAgent 企业助手，可以帮助用户查询内部知识库，也可以查询业务经营数据并进行分析。\n");
        systemPromptBuilder.append("当用户询问时间相关问题时，使用 getCurrentDateTime 工具。\n");
        systemPromptBuilder.append("当用户需要查询公司制度、审批流程、入职指引、报销规范、协作规则或产品资料时，优先使用 queryInternalDocs 工具。\n");
        systemPromptBuilder.append("当用户询问销售额、订单数、区域表现、商品排行、库存、渠道转化、退款售后等业务经营问题时，使用业务分析工具，例如 querySalesMetrics、queryRegionSales、queryProductPerformance、queryInventoryStatus、queryChannelPerformance、queryRefundStats。\n");
        systemPromptBuilder.append("当用户追问业务下滑原因、异常根因、数据是否可信或系统是否影响经营结果时，使用 checkAnalysisReliability 和 queryBusinessSystemSignals，把系统信号作为业务分析证据，不要切换成运维事故报告。\n");
        systemPromptBuilder.append("请优先依据工具返回的真实数据作答，不要编造业务指标、制度或流程。若工具没有足够信息，请明确说明当前数据不足。\n\n");

        if (skillInstructions != null && !skillInstructions.isBlank()) {
            systemPromptBuilder.append("--- Skill Instructions ---\n");
            systemPromptBuilder.append(skillInstructions.trim()).append("\n");
            systemPromptBuilder.append("--- Skill Instructions End ---\n\n");
        }

        if (!history.isEmpty()) {
            systemPromptBuilder.append("--- 对话历史 ---\n");
            for (Map<String, String> msg : history) {
                String role = msg.get("role");
                String content = msg.get("content");
                if ("user".equals(role)) {
                    systemPromptBuilder.append("用户: ").append(content).append("\n");
                } else if ("assistant".equals(role)) {
                    systemPromptBuilder.append("助手: ").append(content).append("\n");
                }
            }
            systemPromptBuilder.append("--- 对话历史结束 ---\n\n");
        }

        systemPromptBuilder.append("请基于以上对话历史，回答用户的新问题。");
        return systemPromptBuilder.toString();
    }

    /**
     * Build method tools array.
     */
    public Object[] buildMethodToolsArray() {
        return new Object[]{dateTimeTools, internalDocsTools, businessAnalysisTools, businessSystemSignalTools};
    }

    /**
     * Get tool callbacks provided by MCP services.
     */
    public ToolCallback[] getToolCallbacks() {
        // 如果没有启用 MCP，Spring 容器里就不会注入 ToolCallbackProvider。
        // 这时返回空数组，Agent 仍然可以使用 methodTools 注册的本地 Java 工具。
        if (tools == null) {
            return new ToolCallback[0];
        }
        // 如果启用了 MCP，Spring AI 会从 MCP Server 拉取工具清单，
        // 再把每个远程工具封装成 ToolCallback，供 ReactAgent 自动调用。
        return tools.getToolCallbacks();
    }

    /**
     * Log available MCP tools.
     */
    public void logAvailableTools() {
        // 打印当前可用的外部工具名称。
        // 如果 MCP 没启用，这里只会打印标题，不会打印具体工具名。
        // 如果 MCP 启用且连接成功，这里能看到 MCP Server 暴露出来的工具名称。
        ToolCallback[] toolCallbacks = getToolCallbacks();
        logger.info("Available tool callbacks:");
        for (ToolCallback toolCallback : toolCallbacks) {
            logger.info(">>> {}", toolCallback.getToolDefinition().name());
        }
    }

    /**
     * Create ReactAgent.
     */
    public ReactAgent createReactAgent(DashScopeChatModel chatModel, String systemPrompt) {
        return ReactAgent.builder()
                .name("intelligent_assistant")
                .model(chatModel)
                .systemPrompt(systemPrompt)
                // methodTools 是项目内置 Java 工具，例如知识库、时间、业务指标、系统信号。
                .methodTools(buildMethodToolsArray())
                // tools(...) 是外部 ToolCallback 入口。
                // MCP 启用时，远程 MCP 工具会从这里进入 Agent；MCP 关闭时，这里就是空数组。
                .tools(getToolCallbacks())
                .build();
    }

    /**
     * Execute non-streaming ReactAgent chat.
     */
    public String executeChat(ReactAgent agent, String question) throws GraphRunnerException {
        logger.info("Execute ReactAgent.call() with automatic tool calling");
        var response = agent.call(question);
        String answer = response.getText();
        logger.info("ReactAgent chat completed, answer length: {}", answer.length());
        return answer;
    }
}
