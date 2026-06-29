package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.sl.usermodel.TextParagraph;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class BusinessAnalysisPptService {

    private static final Color BG = new Color(246, 248, 250);
    private static final Color INK = new Color(32, 38, 46);
    private static final Color MUTED = new Color(104, 116, 128);
    private static final Color LINE = new Color(218, 224, 230);
    private static final Color BLUE = new Color(30, 99, 185);
    private static final Color TEAL = new Color(0, 137, 123);
    private static final Color RED = new Color(201, 55, 67);
    private static final Color ORANGE = new Color(225, 130, 40);
    private static final Color WHITE = Color.WHITE;
    private static final Pattern NUMBER_PATTERN = Pattern.compile("-?\\d+(?:\\.\\d+)?");
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final BusinessAnalysisSnapshotService snapshotService;
    private final Path outputDir;

    public BusinessAnalysisPptService(BusinessAnalysisSnapshotService snapshotService,
                                      @Value("${business.analysis.ppt.output-dir:output/business-analysis-ppt}") String outputDir) {
        this.snapshotService = snapshotService;
        this.outputDir = Paths.get(outputDir).toAbsolutePath().normalize();
    }

    public GeneratedPpt generatePpt(String reportText) throws IOException {
        BusinessAnalysisSnapshotService.Snapshot snapshot = snapshotService.createSnapshot(reportText);
        Files.createDirectories(outputDir);

        String shortId = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String fileName = "business-analysis-%s-%s.pptx".formatted(FILE_TIME.format(snapshot.generatedAt()), shortId);
        Path outputPath = outputDir.resolve(fileName).normalize();

        try (XMLSlideShow ppt = new XMLSlideShow(); OutputStream stream = Files.newOutputStream(outputPath)) {
            ppt.setPageSize(new Dimension(1600, 900));
            XSLFSlide slide = ppt.createSlide();
            slide.getBackground().setFillColor(BG);

            drawHeader(slide, snapshot);
            drawMetricCards(slide, snapshot.metrics());
            drawRegionChart(slide, snapshot.regions());
            drawProductAndInventory(slide, snapshot.products(), snapshot.inventory());
            drawChannelAndRefund(slide, snapshot.channels(), snapshot.refunds());
            drawSystemSignals(slide, snapshot);
            drawRecommendations(slide, snapshot);
            drawFooter(slide, snapshot);

            ppt.write(stream);
        }

        return new GeneratedPpt(fileName, "/business_analysis/ppt/" + fileName, outputPath);
    }

    public Optional<Path> resolvePpt(String fileName) {
        if (fileName == null || !fileName.matches("business-analysis-\\d{8}-\\d{6}-[a-f0-9]{8}\\.pptx")) {
            return Optional.empty();
        }
        Path file = outputDir.resolve(fileName).normalize();
        if (!file.startsWith(outputDir) || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(file);
    }

    private void drawHeader(XSLFSlide slide, BusinessAnalysisSnapshotService.Snapshot snapshot) {
        rect(slide, 0, 0, 1600, 142, INK, INK);
        text(slide, "BUSINESS ANALYSIS AGENT", 46, 28, 360, 28, 17, new Color(174, 190, 210), true);
        text(slide, headline(snapshot), 46, 60, 1130, 54, 30, WHITE, true);
        text(slide, "Plan-Execute-Replan evidence snapshot | " + snapshot.dateRange(), 46, 112, 530, 24, 15, new Color(190, 202, 216), false);
        rect(slide, 1278, 32, 254, 76, BLUE, BLUE);
        text(slide, "PPT AUTO-GENERATED", 1298, 48, 214, 22, 15, WHITE, true, TextParagraph.TextAlign.CENTER);
        text(slide, "editable report", 1298, 78, 214, 18, 10, new Color(223, 235, 255), false, TextParagraph.TextAlign.CENTER);
    }

    private void drawMetricCards(XSLFSlide slide, List<Map<String, Object>> metrics) {
        String[] keys = {"gmv", "order_count", "average_order_value", "conversion_rate"};
        Color[] accents = {RED, ORANGE, TEAL, BLUE};
        for (int i = 0; i < keys.length; i++) {
            Map<String, Object> metric = findMetric(metrics, keys[i]).orElse(Map.of());
            double x = 46 + i * 377;
            rect(slide, x, 166, 340, 112, WHITE, LINE);
            rect(slide, x, 166, 8, 112, accents[i], accents[i]);
            text(slide, value(metric, "metric_name", defaultMetricName(keys[i])), x + 26, 184, 170, 22, 15, MUTED, true);
            text(slide, value(metric, "current_value", "-"), x + 26, 211, 150, 34, 27, INK, true);
            text(slide, value(metric, "change_rate", "-"), x + 190, 216, 120, 25, 18, changeColor(value(metric, "change_rate", "")), true, TextParagraph.TextAlign.RIGHT);
            text(slide, "vs " + value(metric, "compare_value", "-") + " | " + value(metric, "judgement", "N/A"), x + 26, 252, 260, 18, 12, MUTED, false);
        }
    }

    private void drawRegionChart(XSLFSlide slide, List<Map<String, Object>> regions) {
        panel(slide, 46, 310, 695, 310, "区域表现：下滑来源定位");
        List<Map<String, Object>> rows = regions.stream().limit(4).toList();
        double max = rows.stream().mapToDouble(row -> number(row.get("gmv"))).max().orElse(1);
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            double y = 370 + i * 55;
            double width = 410 * number(row.get("gmv")) / max;
            text(slide, value(row, "region_name", "-"), 78, y + 8, 90, 20, 14, INK, true);
            rect(slide, 178, y + 8, 430, 22, new Color(232, 237, 243), new Color(232, 237, 243));
            rect(slide, 178, y + 8, Math.max(6, width), 22, i == 0 ? RED : BLUE, i == 0 ? RED : BLUE);
            text(slide, money(number(row.get("gmv"))), 622, y + 3, 80, 20, 13, INK, true, TextParagraph.TextAlign.RIGHT);
            text(slide, "orders " + value(row, "order_count", "-") + " | " + value(row, "order_change_rate", "-"), 178, y + 33, 260, 18, 11, MUTED, false);
        }
        String signal = rows.isEmpty() ? "暂无区域数据" : value(rows.get(0), "main_signal", "重点关注区域维度变化。");
        text(slide, trim(signal, 72), 78, 577, 610, 28, 13, MUTED, false);
    }

    private void drawProductAndInventory(XSLFSlide slide,
                                         List<Map<String, Object>> products,
                                         List<Map<String, Object>> inventory) {
        panel(slide, 776, 310, 378, 310, "商品与库存风险");
        Map<String, Object> product = products.stream()
                .min(Comparator.comparingDouble(row -> percent(row.get("gmv_change_rate"))))
                .orElse(Map.of());
        Map<String, Object> stock = inventory.stream()
                .filter(row -> !"NORMAL".equalsIgnoreCase(value(row, "status", "")))
                .findFirst()
                .orElse(inventory.stream().findFirst().orElse(Map.of()));

        text(slide, trim(value(product, "product_name", "暂无商品数据"), 28), 808, 370, 300, 25, 19, INK, true);
        text(slide, "GMV " + money(number(product.get("gmv"))) + " | " + value(product, "gmv_change_rate", "-"), 808, 404, 275, 24, 16, changeColor(value(product, "gmv_change_rate", "")), true);
        text(slide, trim(value(product, "signal_text", "暂无商品异常信号"), 55), 808, 438, 300, 42, 12, MUTED, false);

        rect(slide, 808, 500, 302, 76, new Color(255, 248, 238), new Color(242, 213, 168));
        text(slide, "库存状态", 828, 515, 80, 18, 12, ORANGE, true);
        text(slide, value(stock, "status", "N/A"), 910, 513, 180, 24, 17, ORANGE, true, TextParagraph.TextAlign.RIGHT);
        text(slide, "available " + value(stock, "available_stock", "-") + " / safety " + value(stock, "safety_stock", "-"), 828, 546, 240, 18, 12, INK, false);
        text(slide, "estimated lost orders " + value(stock, "estimated_lost_orders", "-"), 828, 565, 240, 18, 12, MUTED, false);
    }

    private void drawChannelAndRefund(XSLFSlide slide,
                                      List<Map<String, Object>> channels,
                                      List<Map<String, Object>> refunds) {
        panel(slide, 1190, 310, 364, 310, "渠道转化与退款");
        List<Map<String, Object>> rows = channels.stream().limit(4).toList();
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            double y = 369 + i * 42;
            text(slide, value(row, "channel", "-"), 1220, y, 86, 18, 13, INK, true);
            text(slide, value(row, "conversion_rate", "-") + " / " + value(row, "conversion_rate_compare", "-"),
                    1312, y, 110, 18, 13, changeColor(value(row, "conversion_rate", "")), true);
            text(slide, trim(value(row, "signal_text", ""), 22), 1426, y, 92, 18, 10, MUTED, false);
        }

        Map<String, Object> refund = refunds.stream().findFirst().orElse(Map.of());
        rect(slide, 1220, 546, 286, 46, new Color(255, 242, 244), new Color(245, 196, 202));
        text(slide, "退款率", 1238, 558, 60, 18, 12, RED, true);
        text(slide, value(refund, "refund_rate", "-"), 1300, 555, 86, 24, 18, RED, true, TextParagraph.TextAlign.CENTER);
        text(slide, "compare " + value(refund, "refund_rate_compare", "-"), 1394, 560, 94, 18, 10, MUTED, false);
    }

    private void drawSystemSignals(XSLFSlide slide, BusinessAnalysisSnapshotService.Snapshot snapshot) {
        panel(slide, 46, 650, 760, 178, "数据可信度与系统信号");
        JsonNode signals = snapshot.systemSignals().path("signals");
        for (int i = 0; i < Math.min(4, signals.size()); i++) {
            JsonNode signal = signals.get(i);
            double x = 78 + i * 176;
            Color color = "WARN".equalsIgnoreCase(signal.path("severity").asText()) ? ORANGE : TEAL;
            rect(slide, x, 704, 148, 72, WHITE, LINE);
            rect(slide, x, 704, 148, 6, color, color);
            text(slide, displaySignalName(signal.path("signal_key").asText("-")), x + 12, 719, 124, 18, 10, INK, true);
            text(slide, signal.path("current").asText("-"), x + 12, 744, 68, 22, 17, color, true);
            text(slide, signal.path("change").asText("-"), x + 78, 747, 56, 16, 9, MUTED, false, TextParagraph.TextAlign.RIGHT);
        }
        String conclusion = snapshot.systemSignals().path("business_conclusion").asText("系统信号可作为经营分析的辅助证据。");
        text(slide, trim(conclusion, 96), 78, 786, 665, 30, 12, MUTED, false);
    }

    private void drawRecommendations(XSLFSlide slide, BusinessAnalysisSnapshotService.Snapshot snapshot) {
        panel(slide, 840, 650, 714, 178, "处理建议");
        List<String> nextSteps = readNextSteps(snapshot.systemSignals().path("recommended_next_steps"));
        for (int i = 0; i < Math.min(3, nextSteps.size()); i++) {
            double y = 704 + i * 38;
            circle(slide, 872, y + 1, 22, i + 1);
            text(slide, trim(nextSteps.get(i), 70), 908, y, 560, 26, 13, INK, false);
        }
    }

    private void drawFooter(XSLFSlide slide, BusinessAnalysisSnapshotService.Snapshot snapshot) {
        String profileName = snapshot.profile() == null ? "business profile unavailable" : snapshot.profile().businessName();
        text(slide, "Data source: MySQL business tables + business-system signal tools | " + profileName
                        + " | generated " + DISPLAY_TIME.format(snapshot.generatedAt()),
                46, 852, 1180, 20, 10, MUTED, false);
        text(slide, "SuperBizAgent", 1388, 850, 150, 22, 14, BLUE, true, TextParagraph.TextAlign.RIGHT);
    }

    private void panel(XSLFSlide slide, double x, double y, double w, double h, String title) {
        rect(slide, x, y, w, h, WHITE, LINE);
        text(slide, title, x + 28, y + 22, w - 56, 24, 18, INK, true);
        rect(slide, x + 28, y + 55, w - 56, 2, LINE, LINE);
    }

    private void rect(XSLFSlide slide, double x, double y, double w, double h, Color fill, Color line) {
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setShapeType(ShapeType.RECT);
        shape.setAnchor(new Rectangle2D.Double(x, y, w, h));
        shape.setFillColor(fill);
        shape.setLineColor(line);
    }

    private void circle(XSLFSlide slide, double x, double y, double size, int number) {
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setShapeType(ShapeType.ELLIPSE);
        shape.setAnchor(new Rectangle2D.Double(x, y, size, size));
        shape.setFillColor(BLUE);
        shape.setLineColor(BLUE);
        text(slide, String.valueOf(number), x, y + 2, size, size - 2, 10, WHITE, true, TextParagraph.TextAlign.CENTER);
    }

    private void text(XSLFSlide slide, String content, double x, double y, double w, double h,
                      double size, Color color, boolean bold) {
        text(slide, content, x, y, w, h, size, color, bold, TextParagraph.TextAlign.LEFT);
    }

    private void text(XSLFSlide slide, String content, double x, double y, double w, double h,
                      double size, Color color, boolean bold, TextParagraph.TextAlign align) {
        XSLFTextBox box = slide.createTextBox();
        box.setAnchor(new Rectangle2D.Double(x, y, w, h));
        box.clearText();
        XSLFTextParagraph paragraph = box.addNewTextParagraph();
        paragraph.setTextAlign(align);
        XSLFTextRun run = paragraph.addNewTextRun();
        run.setText(content == null ? "" : content);
        run.setFontFamily("Microsoft YaHei");
        run.setFontSize(size);
        run.setBold(bold);
        run.setFontColor(color);
    }

    private String headline(BusinessAnalysisSnapshotService.Snapshot snapshot) {
        String reportHeadline = snapshot.reportText().lines()
                .map(String::trim)
                .filter(line -> line.startsWith("#"))
                .map(line -> line.replace("#", "").trim())
                .filter(line -> !line.isBlank())
                .findFirst()
                .orElse("");
        if (!reportHeadline.isBlank()) {
            return trim(reportHeadline, 45);
        }
        return snapshot.profile() == null ? "业务经营分析报告" : snapshot.profile().analysisGoal();
    }

    private Optional<Map<String, Object>> findMetric(List<Map<String, Object>> metrics, String key) {
        return metrics.stream().filter(row -> key.equalsIgnoreCase(value(row, "metric_key", ""))).findFirst();
    }

    private String defaultMetricName(String key) {
        return switch (key) {
            case "gmv" -> "GMV";
            case "order_count" -> "订单数";
            case "average_order_value" -> "客单价";
            case "conversion_rate" -> "转化率";
            default -> key;
        };
    }

    private String displaySignalName(String key) {
        return switch (key) {
            case "payment_success_rate" -> "payment success";
            case "order_create_error_rate" -> "order error";
            case "inventory_sync_lag" -> "inventory lag";
            case "recommendation_latency_p95" -> "recommend p95";
            case "campaign_attribution_delay" -> "campaign delay";
            default -> trim(key.replace("_", " "), 18);
        };
    }

    private List<String> readNextSteps(JsonNode steps) {
        if (steps != null && steps.isArray() && !steps.isEmpty()) {
            return java.util.stream.StreamSupport.stream(steps.spliterator(), false)
                    .map(JsonNode::asText)
                    .filter(value -> value != null && !value.isBlank())
                    .toList();
        }
        return List.of(
                "优先修复低库存商品与重点区域履约问题，减少订单损失。",
                "联动支付、订单与推荐链路排查，区分需求下降和技术转化损失。",
                "持续跟踪 GMV、订单数、转化率、库存可售率和退款率变化。"
        );
    }

    private Color changeColor(String value) {
        return value != null && value.trim().startsWith("-") ? RED : TEAL;
    }

    private String value(Map<String, Object> row, String key, String fallback) {
        Object value = row.get(key);
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private double number(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return 0;
        }
        Matcher matcher = NUMBER_PATTERN.matcher(value.toString().replace(",", ""));
        if (!matcher.find()) {
            return 0;
        }
        return new BigDecimal(matcher.group()).doubleValue();
    }

    private double percent(Object value) {
        return number(value);
    }

    private String money(double value) {
        if (value <= 0) {
            return "-";
        }
        return String.format(Locale.ROOT, "%,.0f", value);
    }

    private String trim(String value, int max) {
        if (value == null) {
            return "";
        }
        String normalized = value.replace("\n", " ").trim();
        return normalized.length() <= max ? normalized : normalized.substring(0, Math.max(0, max - 1)) + "...";
    }

    public record GeneratedPpt(String fileName, String downloadPath, Path path) {
    }
}
