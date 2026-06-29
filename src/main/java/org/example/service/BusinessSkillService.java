package org.example.service;

import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Defines reusable business skills on top of the existing tools and agents.
 * Skills are scenario presets, not new data sources.
 */
@Service
public class BusinessSkillService {

    private final List<SkillDefinition> skillDefinitions = List.of(
            new SkillDefinition(
                    "sales_decline_attribution",
                    "销售下滑归因",
                    "定位销售额、GMV、订单量或转化率下滑原因。",
                    SkillMode.BUSINESS_ANALYSIS,
                    List.of("今天销售额为什么下滑？", "GMV 下降的主要原因是什么？"),
                    List.of("销售下滑", "gmv", "销售额", "订单量", "转化率", "归因", "下滑", "下降"),
                    """
                    Apply the sales_decline_attribution skill.

                    Expected workflow:
                    1. Start from core metrics and quantify the decline.
                    2. Compare the strongest suspicious dimensions such as region, product, channel, or inventory.
                    3. Before the final conclusion, run reliability and business-system signal checks when helpful.
                    4. Distinguish business causes from system-impact evidence.

                    Preferred report sections:
                    - 核心结论
                    - 指标变化
                    - 归因分析
                    - 数据可信度与系统信号
                    - 建议动作
                    """
            ),
            new SkillDefinition(
                    "anomaly_data_inspection",
                    "异常数据巡检",
                    "快速扫描业务异常、可疑指标和待排查项。",
                    SkillMode.BUSINESS_ANALYSIS,
                    List.of("帮我巡检今天的异常数据", "哪些业务数据异常？"),
                    List.of("异常", "巡检", "可疑", "异常数据", "不正常", "排查"),
                    """
                    Apply the anomaly_data_inspection skill.

                    Expected workflow:
                    1. Query abnormal rows first with queryBusinessAnomalies.
                    2. Summarize the anomaly overview concisely.
                    3. Only continue into root-cause validation if the user explicitly asks for causes or recommendations.

                    Preferred report sections:
                    - 异常概览
                    - 重点异常明细
                    - 风险提示
                    - 后续排查建议
                    """
            ),
            new SkillDefinition(
                    "internal_policy_qa",
                    "内部制度问答",
                    "优先查询公司制度、流程、规范和知识库文档。",
                    SkillMode.CHAT_ASSISTANT,
                    List.of("公司的报销流程是什么？", "新员工入职要完成哪些事项？"),
                    List.of("制度", "流程", "规范", "报销", "入职", "审批", "知识库", "内部文档"),
                    """
                    Apply the internal_policy_qa skill.

                    Answer strategy:
                    1. Prefer queryInternalDocs for factual answers about policy, process, onboarding, or internal rules.
                    2. Answer with concise steps and conditions when documents are found.
                    3. If the knowledge base is unavailable or lacks evidence, say so clearly instead of guessing.
                    """
            )
    );

    public List<SkillSummary> listSkills() {
        return skillDefinitions.stream()
                .map(definition -> new SkillSummary(
                        definition.code(),
                        definition.name(),
                        definition.description(),
                        definition.mode().name(),
                        definition.sampleQuestions()
                ))
                .toList();
    }

    public Optional<SkillDefinition> resolve(String explicitSkillCode, String question) {
        Optional<SkillDefinition> explicitMatch = findByCode(explicitSkillCode);
        if (explicitMatch.isPresent()) {
            return explicitMatch;
        }
        if (question == null || question.isBlank()) {
            return Optional.empty();
        }

        String normalized = normalize(question);
        return skillDefinitions.stream()
                .map(skill -> Map.entry(skill, score(skill, normalized)))
                .filter(entry -> entry.getValue() > 0)
                .sorted((left, right) -> Integer.compare(right.getValue(), left.getValue()))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    public Optional<SkillDefinition> findByCode(String skillCode) {
        if (skillCode == null || skillCode.isBlank()) {
            return Optional.empty();
        }
        return skillDefinitions.stream()
                .filter(skill -> skill.code().equalsIgnoreCase(skillCode.trim()))
                .findFirst();
    }

    public boolean shouldUseBusinessAnalysisSkill(String explicitSkillCode, String question) {
        return resolve(explicitSkillCode, question)
                .map(skill -> skill.mode() == SkillMode.BUSINESS_ANALYSIS)
                .orElse(false);
    }

    public String buildAnalysisTask(String question, String explicitSkillCode) {
        String userQuestion = (question == null || question.isBlank())
                ? "Analyze the configured business goal and generate a business analysis report."
                : question.trim();

        return resolve(explicitSkillCode, question)
                .filter(skill -> skill.mode() == SkillMode.BUSINESS_ANALYSIS)
                .map(skill -> """
                        User question:
                        %s

                        Selected business skill:
                        %s (%s)

                        Skill instructions:
                        %s
                        """.formatted(userQuestion, skill.name(), skill.code(), skill.instructions()))
                .orElse(userQuestion);
    }

    public String buildChatSkillInstructions(String explicitSkillCode, String question) {
        return resolve(explicitSkillCode, question)
                .filter(skill -> skill.mode() == SkillMode.CHAT_ASSISTANT)
                .map(SkillDefinition::instructions)
                .orElse("");
    }

    private int score(SkillDefinition skill, String normalizedQuestion) {
        return (int) skill.keywords().stream()
                .filter(Objects::nonNull)
                .map(this::normalize)
                .filter(keyword -> !keyword.isBlank())
                .filter(normalizedQuestion::contains)
                .count();
    }

    private String normalize(String value) {
        return Arrays.stream(value.toLowerCase(Locale.ROOT).trim().split("\\s+"))
                .filter(part -> !part.isBlank())
                .reduce((left, right) -> left + " " + right)
                .orElse("");
    }

    public enum SkillMode {
        BUSINESS_ANALYSIS,
        CHAT_ASSISTANT
    }

    public record SkillSummary(
            String code,
            String name,
            String description,
            String mode,
            List<String> sampleQuestions
    ) {
    }

    public record SkillDefinition(
            String code,
            String name,
            String description,
            SkillMode mode,
            List<String> sampleQuestions,
            List<String> keywords,
            String instructions
    ) {
    }
}
