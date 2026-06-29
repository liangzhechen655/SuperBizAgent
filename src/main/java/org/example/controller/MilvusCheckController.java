package org.example.controller;

import io.milvus.grpc.ShowCollectionsResponse;
import io.milvus.param.R;
import io.milvus.param.collection.ShowCollectionsParam;
import org.example.service.MilvusRuntimeService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/milvus")
public class MilvusCheckController {

    private final MilvusRuntimeService milvusRuntimeService;

    public MilvusCheckController(MilvusRuntimeService milvusRuntimeService) {
        this.milvusRuntimeService = milvusRuntimeService;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> simpleHealth() {
        Map<String, Object> result = new HashMap<>();

        try {
            var milvusClient = milvusRuntimeService.getClient().orElse(null);
            if (milvusClient == null) {
                result.put("message", "unavailable");
                result.put("error", milvusRuntimeService.getLastError());
                return ResponseEntity.status(503).body(result);
            }

            R<ShowCollectionsResponse> response = milvusClient.showCollections(
                    ShowCollectionsParam.newBuilder().build()
            );

            if (response.getStatus() == 0) {
                result.put("message", "ok");
                result.put("collections", response.getData().getCollectionNamesList());
                return ResponseEntity.ok(result);
            }

            result.put("message", response.getMessage());
            return ResponseEntity.status(503).body(result);
        } catch (Exception e) {
            result.put("error", e.getMessage());
            return ResponseEntity.status(503).body(result);
        }
    }
}
