package com.flashmall.content.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.content.service.SiteContentService;
import com.flashmall.content.vo.SiteContentView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/site-contents")
public class PublicSiteContentController {

    private final SiteContentService siteContentService;

    public PublicSiteContentController(SiteContentService siteContentService) {
        this.siteContentService = siteContentService;
    }

    @GetMapping
    public ApiResponse<List<SiteContentView>> list(@RequestParam(required = false) String type) {
        return ApiResponse.ok(siteContentService.publicList(type));
    }
}
