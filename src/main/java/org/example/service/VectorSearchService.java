package org.example.service;

import io.milvus.grpc.SearchResults;
import io.milvus.param.R;
import io.milvus.param.dml.SearchParam;
import io.milvus.response.SearchResultsWrapper;
import lombok.Getter;
import lombok.Setter;
import org.example.constant.MilvusConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class VectorSearchService {

    private static final Logger logger = LoggerFactory.getLogger(VectorSearchService.class);

    private final MilvusRuntimeService milvusRuntimeService;
    private final VectorEmbeddingService embeddingService;

    public VectorSearchService(MilvusRuntimeService milvusRuntimeService,
                               VectorEmbeddingService embeddingService) {
        this.milvusRuntimeService = milvusRuntimeService;
        this.embeddingService = embeddingService;
    }

    public List<SearchResult> searchSimilarDocuments(String query, int topK) {
        try {
            logger.info("Start searching similar documents, query: {}, topK: {}", query, topK);

            var milvusClient = milvusRuntimeService.getClient()
                    .orElseThrow(() -> new MilvusUnavailableException(buildUnavailableMessage()));

            List<Float> queryVector = embeddingService.generateQueryVector(query);
            logger.debug("Query vector generated, dimension: {}", queryVector.size());

            SearchParam searchParam = SearchParam.newBuilder()
                    .withCollectionName(MilvusConstants.MILVUS_COLLECTION_NAME)
                    .withVectorFieldName("vector")
                    .withVectors(Collections.singletonList(queryVector))
                    .withTopK(topK)
                    .withMetricType(io.milvus.param.MetricType.L2)
                    .withOutFields(List.of("id", "content", "metadata"))
                    .withParams("{\"nprobe\":10}")
                    .build();

            R<SearchResults> searchResponse = milvusClient.search(searchParam);

            if (searchResponse.getStatus() != 0) {
                throw new RuntimeException("Vector search failed: " + searchResponse.getMessage());
            }

            SearchResultsWrapper wrapper = new SearchResultsWrapper(searchResponse.getData().getResults());
            List<SearchResult> results = new ArrayList<>();

            for (int i = 0; i < wrapper.getRowRecords(0).size(); i++) {
                SearchResult result = new SearchResult();
                result.setId((String) wrapper.getIDScore(0).get(i).get("id"));
                result.setContent((String) wrapper.getFieldData("content", 0).get(i));
                result.setScore(wrapper.getIDScore(0).get(i).getScore());

                Object metadataObj = wrapper.getFieldData("metadata", 0).get(i);
                if (metadataObj != null) {
                    result.setMetadata(metadataObj.toString());
                }

                results.add(result);
            }

            logger.info("Search completed, found {} similar documents", results.size());
            return results;
        } catch (MilvusUnavailableException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Failed to search similar documents", e);
            throw new RuntimeException("Search failed: " + e.getMessage(), e);
        }
    }

    private String buildUnavailableMessage() {
        String lastError = milvusRuntimeService.getLastError();
        if (lastError == null || lastError.isBlank()) {
            return "Milvus is unavailable";
        }
        return "Milvus is unavailable: " + lastError;
    }

    @Setter
    @Getter
    public static class SearchResult {
        private String id;
        private String content;
        private float score;
        private String metadata;
    }
}
