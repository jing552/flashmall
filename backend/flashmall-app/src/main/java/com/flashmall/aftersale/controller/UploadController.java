package com.flashmall.aftersale.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.file.EvidenceStorageService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/uploads")
public class UploadController {

    private final EvidenceStorageService storageService;

    public UploadController(EvidenceStorageService storageService) {
        this.storageService = storageService;
    }

    @PostMapping("/returns")
    public ApiResponse<EvidenceUploadView> uploadReturnEvidence(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(new EvidenceUploadView(storageService.storeEvidence(file)));
    }

    @PostMapping("/images")
    public ApiResponse<EvidenceUploadView> uploadImage(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(new EvidenceUploadView(storageService.storeImage(file)));
    }

    public record EvidenceUploadView(String url) {
    }
}
