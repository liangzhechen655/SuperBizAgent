package org.example.service;

import io.milvus.client.MilvusServiceClient;
import io.milvus.grpc.MutationResult;
import io.milvus.param.R;
import io.milvus.param.RpcStatus;
import io.milvus.param.collection.LoadCollectionParam;
import io.milvus.param.dml.DeleteParam;
import io.milvus.param.dml.InsertParam;
import lombok.Getter;
import lombok.Setter;
import org.example.constant.MilvusConstants;
import org.example.dto.DocumentChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class VectorIndexService {

    private static final Logger logger = LoggerFactory.getLogger(VectorIndexService.class);

    private final MilvusRuntimeService milvusRuntimeService;
    private final VectorEmbeddingService embeddingService;
    private final DocumentChunkService chunkService;

    @Value("${file.upload.path}")
    private String uploadPath;

    public VectorIndexService(MilvusRuntimeService milvusRuntimeService,
                              VectorEmbeddingService embeddingService,
                              DocumentChunkService chunkService) {
        this.milvusRuntimeService = milvusRuntimeService;
        this.embeddingService = embeddingService;
        this.chunkService = chunkService;
    }

    public IndexingResult indexDirectory(String directoryPath) {
        IndexingResult result = new IndexingResult();
        result.setStartTime(LocalDateTime.now());

        try {
            String targetPath = (directoryPath != null && !directoryPath.trim().isEmpty())
                    ? directoryPath : uploadPath;

            Path dirPath = Paths.get(targetPath).normalize();
            File directory = dirPath.toFile();

            if (!directory.exists() || !directory.isDirectory()) {
                throw new IllegalArgumentException("Directory does not exist or is invalid: " + targetPath);
            }

            result.setDirectoryPath(directory.getAbsolutePath());

            File[] files = directory.listFiles((dir, name) ->
                    name.endsWith(".txt") || name.endsWith(".md")
            );

            if (files == null || files.length == 0) {
                logger.warn("No supported files found in directory: {}", targetPath);
                result.setTotalFiles(0);
                result.setSuccess(true);
                result.setEndTime(LocalDateTime.now());
                return result;
            }

            result.setTotalFiles(files.length);
            logger.info("Start indexing directory {}, found {} files", targetPath, files.length);

            for (File file : files) {
                try {
                    indexSingleFile(file.getAbsolutePath());
                    result.incrementSuccessCount();
                    logger.info("Indexed file successfully: {}", file.getName());
                } catch (Exception e) {
                    result.incrementFailCount();
                    result.addFailedFile(file.getAbsolutePath(), e.getMessage());
                    logger.error("Failed to index file: {}", file.getName(), e);
                }
            }

            result.setSuccess(result.getFailCount() == 0);
            result.setEndTime(LocalDateTime.now());
            logger.info("Directory indexing completed: total={}, success={}, fail={}",
                    result.getTotalFiles(), result.getSuccessCount(), result.getFailCount());
            return result;
        } catch (Exception e) {
            logger.error("Failed to index directory", e);
            result.setSuccess(false);
            result.setErrorMessage(e.getMessage());
            result.setEndTime(LocalDateTime.now());
            return result;
        }
    }

    public void indexSingleFile(String filePath) throws Exception {
        MilvusServiceClient milvusClient = milvusRuntimeService.getClient()
                .orElseThrow(() -> new MilvusUnavailableException(buildUnavailableMessage()));

        Path path = Paths.get(filePath).normalize();
        File file = path.toFile();

        if (!file.exists() || !file.isFile()) {
            throw new IllegalArgumentException("File does not exist: " + filePath);
        }

        logger.info("Start indexing file {}", path);

        String content = Files.readString(path);
        logger.info("Read file: {}, content length: {}", path, content.length());

        deleteExistingData(milvusClient, path.toString());

        List<DocumentChunk> chunks = chunkService.chunkDocument(content, path.toString());
        logger.info("Document chunking completed: {} -> {} chunks", filePath, chunks.size());

        for (int i = 0; i < chunks.size(); i++) {
            DocumentChunk chunk = chunks.get(i);
            try {
                List<Float> vector = embeddingService.generateEmbedding(chunk.getContent());
                Map<String, Object> metadata = buildMetadata(path.toString(), chunk, chunks.size());
                insertToMilvus(milvusClient, chunk.getContent(), vector, metadata, chunk.getChunkIndex());
                logger.info("Indexed chunk {}/{} successfully", i + 1, chunks.size());
            } catch (Exception e) {
                logger.error("Failed to index chunk {}/{}", i + 1, chunks.size(), e);
                throw new RuntimeException("Failed to index chunk: " + e.getMessage(), e);
            }
        }

        logger.info("File indexing completed: {}, total chunks {}", filePath, chunks.size());
    }

    private void deleteExistingData(MilvusServiceClient milvusClient, String filePath) {
        try {
            Path path = Paths.get(filePath).normalize();
            String normalizedPath = path.toString().replace(File.separator, "/");
            String expr = String.format("metadata[\"_source\"] == \"%s\"", normalizedPath);

            logger.info("Deleting previous vectors for path: {}, expr: {}", normalizedPath, expr);

            R<RpcStatus> loadResponse = milvusClient.loadCollection(
                    LoadCollectionParam.newBuilder()
                            .withCollectionName(MilvusConstants.MILVUS_COLLECTION_NAME)
                            .build()
            );

            if (loadResponse.getStatus() != 0 && loadResponse.getStatus() != 65535) {
                logger.warn("Failed to load collection before delete: {}", loadResponse.getMessage());
                return;
            }

            DeleteParam deleteParam = DeleteParam.newBuilder()
                    .withCollectionName(MilvusConstants.MILVUS_COLLECTION_NAME)
                    .withExpr(expr)
                    .build();

            R<MutationResult> response = milvusClient.delete(deleteParam);

            if (response.getStatus() != 0) {
                logger.warn("Delete previous vectors returned warning: {}", response.getMessage());
            } else {
                logger.info("Deleted previous vectors for {}, count {}", normalizedPath, response.getData().getDeleteCnt());
            }
        } catch (Exception e) {
            logger.warn("Delete previous vectors failed, maybe first indexing: {}", e.getMessage());
        }
    }

    private Map<String, Object> buildMetadata(String filePath, DocumentChunk chunk, int totalChunks) {
        Map<String, Object> metadata = new HashMap<>();

        Path path = Paths.get(filePath).normalize();
        String normalizedPath = path.toString().replace(File.separator, "/");

        Path fileName = path.getFileName();
        String fileNameStr = fileName != null ? fileName.toString() : "";
        String extension = "";
        int dotIndex = fileNameStr.lastIndexOf('.');
        if (dotIndex > 0) {
            extension = fileNameStr.substring(dotIndex);
        }

        metadata.put("_source", normalizedPath);
        metadata.put("_extension", extension);
        metadata.put("_file_name", fileNameStr);
        metadata.put("chunkIndex", chunk.getChunkIndex());
        metadata.put("totalChunks", totalChunks);

        if (chunk.getTitle() != null && !chunk.getTitle().isEmpty()) {
            metadata.put("title", chunk.getTitle());
        }

        return metadata;
    }

    private void insertToMilvus(MilvusServiceClient milvusClient,
                                String content,
                                List<Float> vector,
                                Map<String, Object> metadata,
                                int chunkIndex) throws Exception {
        try {
            R<RpcStatus> loadResponse = milvusClient.loadCollection(
                    LoadCollectionParam.newBuilder()
                            .withCollectionName(MilvusConstants.MILVUS_COLLECTION_NAME)
                            .build()
            );

            if (loadResponse.getStatus() != 0 && loadResponse.getStatus() != 65535) {
                throw new RuntimeException("Failed to load collection: " + loadResponse.getMessage());
            }

            String source = (String) metadata.get("_source");
            String id = UUID.nameUUIDFromBytes((source + "_" + chunkIndex).getBytes()).toString();

            List<InsertParam.Field> fields = new ArrayList<>();
            fields.add(new InsertParam.Field("id", Collections.singletonList(id)));
            fields.add(new InsertParam.Field("content", Collections.singletonList(content)));
            fields.add(new InsertParam.Field("vector", Collections.singletonList(vector)));

            com.google.gson.Gson gson = new com.google.gson.Gson();
            com.google.gson.JsonObject metadataJson = gson.toJsonTree(metadata).getAsJsonObject();
            fields.add(new InsertParam.Field("metadata", Collections.singletonList(metadataJson)));

            InsertParam insertParam = InsertParam.newBuilder()
                    .withCollectionName(MilvusConstants.MILVUS_COLLECTION_NAME)
                    .withFields(fields)
                    .build();

            R<MutationResult> insertResponse = milvusClient.insert(insertParam);

            if (insertResponse.getStatus() != 0) {
                throw new RuntimeException("Failed to insert vector: " + insertResponse.getMessage());
            }

            logger.debug("Inserted vector successfully: id={}, source={}, chunk={}", id, source, chunkIndex);
        } catch (Exception e) {
            logger.error("Failed to insert vector into Milvus", e);
            throw e;
        }
    }

    private String buildUnavailableMessage() {
        String lastError = milvusRuntimeService.getLastError();
        if (lastError == null || lastError.isBlank()) {
            return "Milvus is unavailable";
        }
        return "Milvus is unavailable: " + lastError;
    }

    @Getter
    public static class IndexingResult {
        @Setter
        private boolean success;
        @Setter
        private String directoryPath;
        @Setter
        private int totalFiles;
        private int successCount;
        private int failCount;
        @Setter
        private LocalDateTime startTime;
        @Setter
        private LocalDateTime endTime;
        @Setter
        private String errorMessage;
        private final Map<String, String> failedFiles = new HashMap<>();

        public void incrementSuccessCount() {
            this.successCount++;
        }

        public void incrementFailCount() {
            this.failCount++;
        }

        public long getDurationMs() {
            if (startTime != null && endTime != null) {
                return java.time.Duration.between(startTime, endTime).toMillis();
            }
            return 0;
        }

        public void addFailedFile(String filePath, String error) {
            this.failedFiles.put(filePath, error);
        }
    }
}
