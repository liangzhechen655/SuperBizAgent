package org.example.controller;

import org.example.service.BusinessAnalysisPptService;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;

@RestController
public class BusinessAnalysisPptController {

    private static final MediaType PPTX_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation");

    private final BusinessAnalysisPptService businessAnalysisPptService;

    public BusinessAnalysisPptController(BusinessAnalysisPptService businessAnalysisPptService) {
        this.businessAnalysisPptService = businessAnalysisPptService;
    }

    @GetMapping({"/business_analysis/ppt/{fileName:.+}", "/api/business_analysis/ppt/{fileName:.+}"})
    public ResponseEntity<Resource> download(@PathVariable String fileName) throws Exception {
        Path file = businessAnalysisPptService.resolvePpt(fileName).orElse(null);
        if (file == null) {
            return ResponseEntity.notFound().build();
        }
        Resource resource = new UrlResource(file.toUri());
        return ResponseEntity.ok()
                .contentType(PPTX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.getFileName() + "\"")
                .body(resource);
    }
}
