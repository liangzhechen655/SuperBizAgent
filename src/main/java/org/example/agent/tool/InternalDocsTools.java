package org.example.agent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.service.MilvusUnavailableException;
import org.example.service.VectorSearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class InternalDocsTools {

    private static final Logger logger = LoggerFactory.getLogger(InternalDocsTools.class);

    public static final String TOOL_QUERY_INTERNAL_DOCS = "queryInternalDocs";

    private final VectorSearchService vectorSearchService;

    @Value("${rag.top-k:3}")
    private int topK = 3;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public InternalDocsTools(VectorSearchService vectorSearchService) {
        this.vectorSearchService = vectorSearchService;
    }

    @Tool(description = "Use this tool to search internal documentation and knowledge base for relevant information. " +
            "It performs RAG (Retrieval-Augmented Generation) to find similar documents and extract processing steps. " +
            "This is useful when you need to understand internal procedures, best practices, or step-by-step guides " +
            "stored in the company's documentation.")
    public String queryInternalDocs(
            @ToolParam(description = "Search query describing what information you are looking for")
            String query) {
        try {
            List<VectorSearchService.SearchResult> searchResults =
                    vectorSearchService.searchSimilarDocuments(query, topK);

            if (searchResults.isEmpty()) {
                return "{\"status\": \"no_results\", \"message\": \"No relevant documents found in the knowledge base.\"}";
            }

            return objectMapper.writeValueAsString(searchResults);
        } catch (MilvusUnavailableException e) {
            logger.warn("[tool degraded] queryInternalDocs cannot reach Milvus: {}", e.getMessage());
            try {
                return objectMapper.writeValueAsString(Map.of(
                        "status", "unavailable",
                        "message", "The knowledge base is temporarily unavailable because Milvus is not connected.",
                        "detail", e.getMessage()
                ));
            } catch (Exception jsonException) {
                return "{\"status\": \"unavailable\", \"message\": \"The knowledge base is temporarily unavailable because Milvus is not connected.\"}";
            }
        } catch (Exception e) {
            logger.error("[tool error] queryInternalDocs failed", e);
            return String.format("{\"status\": \"error\", \"message\": \"Failed to query internal docs: %s\"}",
                    e.getMessage());
        }
    }
}
