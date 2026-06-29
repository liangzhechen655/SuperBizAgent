package org.example.service;

import io.milvus.client.MilvusServiceClient;
import jakarta.annotation.PreDestroy;
import org.example.client.MilvusClientFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class MilvusRuntimeService {

    private static final Logger logger = LoggerFactory.getLogger(MilvusRuntimeService.class);

    private final MilvusClientFactory milvusClientFactory;

    private volatile MilvusServiceClient milvusClient;
    private volatile String lastError;

    public MilvusRuntimeService(MilvusClientFactory milvusClientFactory) {
        this.milvusClientFactory = milvusClientFactory;
    }

    public Optional<MilvusServiceClient> getClient() {
        MilvusServiceClient existingClient = milvusClient;
        if (existingClient != null) {
            return Optional.of(existingClient);
        }

        synchronized (this) {
            if (milvusClient != null) {
                return Optional.of(milvusClient);
            }

            try {
                milvusClient = milvusClientFactory.createClient();
                lastError = null;
                return Optional.of(milvusClient);
            } catch (Exception e) {
                lastError = e.getMessage();
                logger.warn("Milvus unavailable, continue in degraded mode: {}", e.getMessage());
                return Optional.empty();
            }
        }
    }

    public String getLastError() {
        return lastError;
    }

    @PreDestroy
    public synchronized void cleanup() {
        if (milvusClient != null) {
            logger.info("Closing Milvus client");
            milvusClient.close();
            milvusClient = null;
        }
    }
}
