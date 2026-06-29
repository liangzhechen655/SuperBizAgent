# Planner / Executor Agent 核心代码注释版

这份文档是给不想直接啃 Java 代码的人看的。真正运行的核心文件是：

```text
src/main/java/org/example/service/AiOpsService.java
```

你的业务分析 Agent 不是一个单独的大模型在随便回答，而是三个角色配合：

```text
用户问题
  -> Supervisor Agent：总调度，决定下一步交给谁
  -> Planner Agent：规划下一步要查什么、什么时候结束并写报告
  -> Executor Agent：只执行 Planner 给出的第一步，调用工具查数据
  -> Planner Agent：根据 Executor 返回的数据继续规划或输出最终报告
```

## 1. 总入口 executeAiOpsAnalysis

这段代码负责把一次业务分析任务真正跑起来。

```java
public Optional<OverAllState> executeAiOpsAnalysis(DashScopeChatModel chatModel,
                                                   ToolCallback[] toolCallbacks,
                                                   String userTask) throws GraphRunnerException {
    // 打一条日志，表示业务分析多 Agent 流程开始运行。
    logger.info("Start configurable business analysis multi-agent flow");

    // 从 MySQL 读取业务配置，并拼成一段给大模型看的文本。
    // 这段文本通常包括：业务类型、分析目标、核心指标、分析维度、报告结构、最多能查几次工具等。
    String businessContext = businessConfigService.buildPromptContext();

    // 创建 Planner Agent，也就是“规划员”。
    // Planner 会看用户问题和 businessContext，然后决定下一步应该查什么。
    ReactAgent plannerAgent = buildPlannerAgent(chatModel, toolCallbacks, businessContext);

    // 创建 Executor Agent，也就是“执行员”。
    // Executor 不负责整体规划，只负责按 Planner 给出的第一步调用工具查数据。
    ReactAgent executorAgent = buildExecutorAgent(chatModel, toolCallbacks, businessContext);

    // 创建 Supervisor Agent，也就是“主管”或“调度器”。
    // 它负责在 Planner 和 Executor 之间来回切换。
    SupervisorAgent supervisorAgent = SupervisorAgent.builder()
            // 给 Supervisor 起一个内部名字。
            .name("business_analysis_supervisor")
            // 描述 Supervisor 的职责，帮助框架理解它是做调度的。
            .description("Routes the configurable business analysis task between planner and executor.")
            // 指定 Supervisor 使用哪个大模型。
            .model(chatModel)
            // 给 Supervisor 一段系统提示词，规定它应该如何调度。
            .systemPrompt(buildSupervisorSystemPrompt())
            // 把 Planner 和 Executor 注册成 Supervisor 可以调用的两个子 Agent。
            .subAgents(List.of(plannerAgent, executorAgent))
            // 根据上面的配置创建 Supervisor 对象。
            .build();

    // 构造本次任务的总提示词。
    // 这段内容会告诉 Supervisor：用户问了什么、MySQL 配置是什么、整体流程规则是什么。
    String taskPrompt = """
            You are running a configurable business analysis task.
            ...
            """.formatted(normalizeUserTask(userTask), businessContext);

    // 再打一条日志，表示准备把任务交给 Supervisor 运行。
    logger.info("Invoke Supervisor Agent for configurable business analysis orchestration...");

    // 真正启动多 Agent 流程。
    // 返回值 OverAllState 是一个全局状态包，里面会保存 planner_plan、executor_feedback 等结果。
    return supervisorAgent.invoke(taskPrompt);
}
```

可以把它理解成：

```text
executeAiOpsAnalysis = 开会入口
businessContext = 会前资料
plannerAgent = 负责想方案的人
executorAgent = 负责查资料的人
supervisorAgent = 负责主持会议的人
taskPrompt = 本次会议议题
OverAllState = 会议纪要和中间产物
```

## 2. Planner Agent 长什么样

这段代码创建的是 `planner_agent`。

```java
private ReactAgent buildPlannerAgent(DashScopeChatModel chatModel,
                                     ToolCallback[] toolCallbacks,
                                     String businessContext) {
    // 用 ReactAgent.builder() 开始组装一个能思考、能调用工具的 Agent。
    return ReactAgent.builder()
            // Agent 的名字是 planner_agent。
            // Supervisor 后面就是通过这个名字把任务交给 Planner。
            .name("planner_agent")

            // 这句是角色描述：Planner 负责计划和重新计划业务分析步骤。
            .description("Plans and replans configurable business analysis steps.")

            // 指定 Planner 使用哪个模型。
            // 你接 DeepSeek、DashScope 或别的兼容模型，本质上都从这个 chatModel 进来。
            .model(chatModel)

            // 给 Planner 放入系统提示词。
            // 这是 Planner 最核心的“脑内规则”：什么时候查指标、什么时候查异常、什么时候输出报告。
            .systemPrompt(buildPlannerPrompt(businessContext))

            // 把 Java 里的工具方法注册给 Planner。
            // Planner 主要用这些工具名来规划，也可以在需要时调用。
            .methodTools(buildMethodToolsArray())

            // 注册 Spring AI 额外传入的工具回调。
            // 这是扩展入口，方便以后新增别的工具。
            .tools(toolCallbacks)

            // 规定 Planner 的输出保存到全局状态的 planner_plan 里。
            // Executor 后面会读取这个 key，知道自己要执行哪一步。
            .outputKey("planner_plan")

            // 创建 Planner Agent。
            .build();
}
```

Planner 的核心不是 Java 逻辑，而是它的系统提示词 `buildPlannerPrompt(...)`。这段提示词告诉它：

```text
1. 先读用户问题、业务配置、Executor 上一步返回的结果。
2. 根据 MySQL 配置里的指标、维度、报告结构来规划，不要靠代码里写死的数据。
3. 如果用户问“哪些数据异常”，优先调用 queryBusinessAnomalies。
4. 如果用户问原因、下滑、风险、建议，最终报告前要做数据可信度检查和业务系统信号检查。
5. 每次需要 Executor 执行时，输出 JSON，不要直接写自然语言。
6. 证据足够或达到 max_tool_calls 后停止。
7. 不允许编造数据，只能引用工具返回的值。
```

Planner 继续执行时，会输出类似这样的 JSON：

```json
{
  "decision": "EXECUTE",
  "step": {
    "step_id": "1",
    "action": "queryBusinessAnomalies",
    "description": "Scan MySQL business tables for abnormal rows",
    "parameters": {
      "dateRange": "today"
    },
    "expected_result": "Abnormal business data rows"
  },
  "context": "Business analysis goal from MySQL profile"
}
```

这段 JSON 的意思是：

```text
decision = EXECUTE
表示 Planner 认为还不能结束，要让 Executor 执行一步。

step.action = queryBusinessAnomalies
表示下一步要调用哪个业务工具。

step.parameters = {"dateRange": "today"}
表示工具调用参数。

context
表示 Planner 为什么要做这一步。
```

Planner 结束时，不再输出 JSON，而是直接输出中文 Markdown 报告。

## 3. Executor Agent 长什么样

这段代码创建的是 `executor_agent`。

```java
private ReactAgent buildExecutorAgent(DashScopeChatModel chatModel,
                                      ToolCallback[] toolCallbacks,
                                      String businessContext) {
    // Executor 也是一个 ReactAgent，但角色比 Planner 窄很多。
    return ReactAgent.builder()
            // Agent 的名字是 executor_agent。
            // Supervisor 会通过这个名字把执行任务交给它。
            .name("executor_agent")

            // 这句是角色描述：Executor 只负责执行一个计划步骤并返回证据。
            .description("Executes one planned business analysis step and returns evidence.")

            // 指定 Executor 使用哪个模型。
            .model(chatModel)

            // 给 Executor 放入系统提示词。
            // 这段提示词会强制它只执行 planner_plan 里的第一步。
            .systemPrompt(buildExecutorPrompt(businessContext))

            // 注册 Java 工具，让 Executor 能真的去查业务数据、内部文档、系统信号。
            .methodTools(buildMethodToolsArray())

            // 注册外部传入的工具回调。
            .tools(toolCallbacks)

            // 规定 Executor 的输出保存到 executor_feedback。
            // Planner 下一轮会读取这个结果，判断是否继续查或写最终报告。
            .outputKey("executor_feedback")

            // 创建 Executor Agent。
            .build();
}
```

Executor 的提示词很短，但很关键：

```text
You are the Executor Agent.
你是执行员。

MySQL business configuration:
把业务配置也给 Executor 看，避免它不知道当前分析的业务背景。

Execute only the first step from planner_plan.
只能执行 planner_plan 里的第一步，不允许自己扩展成一堆步骤。

Call the matching tool with the planned parameters.
根据 Planner 给的 action 和 parameters 调用匹配工具。

Return JSON containing status, executedStep, summary, evidence, reliabilityImpact if applicable, and nextHint.
执行完后必须返回结构化 JSON，里面要有状态、执行了哪一步、摘要、证据、可信度影响和下一步提示。

If a query returns success=false or empty rows, report the exact reason and do not invent data.
如果工具返回失败或空数据，只能如实说明原因，不能编数据。
```

所以 Executor 的定位很清楚：

```text
Planner 说：去查今天异常数据
Executor 做：调用 queryBusinessAnomalies(dateRange=today)
Executor 回：查到了什么、证据是什么、下一步建议是什么
Planner 再看：证据够不够，够就写报告，不够就规划下一步
```

## 4. 两个 Agent 共享哪些工具

工具数组在这里：

```java
private Object[] buildMethodToolsArray() {
    // 返回一个 Object 数组，把多个工具类交给 Agent 框架。
    return new Object[]{
            // 时间工具，例如获取当前日期时间。
            dateTimeTools,

            // 内部文档工具，例如查询制度、经营规则、FAQ、手册。
            internalDocsTools,

            // 业务数据工具，例如查销售指标、区域、商品、库存、渠道、退款、异常数据。
            businessAnalysisTools,

            // 业务系统信号工具，例如查支付成功率、订单错误率、库存同步延迟、数据可信度。
            businessSystemSignalTools
    };
}
```

这些工具就是 Agent 可以伸手调用的“外部能力”。大模型自己没有数据库访问能力，必须通过这些 Java 工具去拿真实数据。

## 5. planner_plan 和 executor_feedback 是什么

这两个 key 是多 Agent 之间传递信息的地方：

```text
planner_plan
Planner 的输出。
可能是下一步执行计划 JSON，也可能是最终 Markdown 报告。

executor_feedback
Executor 的输出。
通常是 JSON，里面包含本次工具调用结果、证据、摘要、下一步建议。
```

你的流程像这样循环：

```text
Planner 输出 planner_plan
  -> Supervisor 看到还要执行
  -> Executor 读取 planner_plan
  -> Executor 调用工具
  -> Executor 输出 executor_feedback
  -> Supervisor 再交给 Planner
  -> Planner 读取 executor_feedback
  -> Planner 决定继续查或结束
```

## 6. Supervisor Agent 长什么样

Supervisor 的代码是：

```java
private String buildSupervisorSystemPrompt() {
    // 返回 Supervisor 的系统提示词，也就是多 Agent 流程的调度规则。
    return """
            You are the Business Analysis Supervisor.
            Route work between planner_agent and executor_agent.
            Use planner_agent to plan or replan, executor_agent to execute one planned step, and stop when planner_agent reaches FINISH.
            The final answer must be a complete Chinese Markdown business analysis report, or a clear database initialization error if MySQL data is unavailable.
            Keep the system-signal tools as supporting evidence for business analysis; do not switch into an operations incident report.
            """;
}
```

逐句翻译：

```text
You are the Business Analysis Supervisor.
你是业务分析主管。

Route work between planner_agent and executor_agent.
你的职责是在 planner_agent 和 executor_agent 之间转发任务。

Use planner_agent to plan or replan.
需要规划或重新规划时，找 Planner。

executor_agent to execute one planned step.
需要执行某一步时，找 Executor。

stop when planner_agent reaches FINISH.
Planner 判断完成时，流程停止。

The final answer must be a complete Chinese Markdown business analysis report.
最终答案必须是完整中文 Markdown 业务分析报告。

or a clear database initialization error if MySQL data is unavailable.
如果 MySQL 没有数据或不能用，要明确报数据库初始化问题。

Keep the system-signal tools as supporting evidence.
系统信号只是业务分析证据，不要把报告写成运维事故报告。
```

## 7. 一句话看懂内部结构

```text
Supervisor 管流程，Planner 管脑子，Executor 管手脚，Tools 管真实数据。
```

其中：

```text
Supervisor = 主持人
Planner = 分析师
Executor = 助理
Tools = 数据库、知识库、系统信号接口
OverAllState = 他们之间传纸条的地方
```

