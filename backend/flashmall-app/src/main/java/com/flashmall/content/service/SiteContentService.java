package com.flashmall.content.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.content.dto.SiteContentSaveRequest;
import com.flashmall.content.dto.SiteContentStatusRequest;
import com.flashmall.content.entity.SiteContent;
import com.flashmall.content.enums.SiteContentType;
import com.flashmall.content.mapper.SiteContentMapper;
import com.flashmall.content.vo.SiteContentView;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SiteContentService {

    private final SiteContentMapper contentMapper;

    public SiteContentService(SiteContentMapper contentMapper) {
        this.contentMapper = contentMapper;
    }

    @Transactional(readOnly = true)
    public List<SiteContentView> publicList(String type) {
        SiteContentType typeFilter = type == null || type.isBlank() ? null : SiteContentType.parse(type);
        LocalDateTime now = LocalDateTime.now();
        LambdaQueryWrapper<SiteContent> query = Wrappers.<SiteContent>lambdaQuery()
                .eq(SiteContent::getEnabled, true)
                .eq(typeFilter != null, SiteContent::getType, typeFilter == null ? null : typeFilter.name())
                .and(wrapper -> wrapper.isNull(SiteContent::getStartAt)
                        .or()
                        .le(SiteContent::getStartAt, now))
                .and(wrapper -> wrapper.isNull(SiteContent::getEndAt)
                        .or()
                        .ge(SiteContent::getEndAt, now))
                .orderByAsc(SiteContent::getSortOrder)
                .orderByDesc(SiteContent::getId);
        return contentMapper.selectList(query).stream().map(SiteContentView::from).toList();
    }

    @Transactional(readOnly = true)
    public PageResult<SiteContentView> adminPage(long page, long size, String type, String keyword, Boolean enabled) {
        SiteContentType typeFilter = type == null || type.isBlank() ? null : SiteContentType.parse(type);
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        LambdaQueryWrapper<SiteContent> query = Wrappers.<SiteContent>lambdaQuery()
                .eq(typeFilter != null, SiteContent::getType, typeFilter == null ? null : typeFilter.name())
                .eq(enabled != null, SiteContent::getEnabled, enabled)
                .and(!normalizedKeyword.isEmpty(), wrapper -> wrapper
                        .like(SiteContent::getTitle, normalizedKeyword)
                        .or()
                        .like(SiteContent::getSubtitle, normalizedKeyword)
                        .or()
                        .like(SiteContent::getContent, normalizedKeyword))
                .orderByAsc(SiteContent::getSortOrder)
                .orderByDesc(SiteContent::getId);
        Page<SiteContent> result = contentMapper.selectPage(new Page<>(page, size), query);
        List<SiteContentView> views = result.getRecords().stream().map(SiteContentView::from).toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional(readOnly = true)
    public SiteContentView get(Long id) {
        return SiteContentView.from(requireContent(id));
    }

    @Transactional
    public SiteContentView create(SiteContentSaveRequest request) {
        SiteContent content = new SiteContent();
        apply(content, request, true);
        LocalDateTime now = LocalDateTime.now();
        content.setCreatedAt(now);
        content.setUpdatedAt(now);
        contentMapper.insert(content);
        return SiteContentView.from(content);
    }

    @Transactional
    public SiteContentView update(Long id, SiteContentSaveRequest request) {
        SiteContent content = requireContent(id);
        apply(content, request, false);
        content.setUpdatedAt(LocalDateTime.now());
        contentMapper.updateById(content);
        return SiteContentView.from(content);
    }

    @Transactional
    public SiteContentView changeStatus(Long id, SiteContentStatusRequest request) {
        SiteContent content = requireContent(id);
        content.setEnabled(request.enabled());
        content.setUpdatedAt(LocalDateTime.now());
        contentMapper.updateById(content);
        return SiteContentView.from(content);
    }

    @Transactional
    public void delete(Long id) {
        requireContent(id);
        contentMapper.deleteById(id);
    }

    private SiteContent requireContent(Long id) {
        SiteContent content = contentMapper.selectById(id);
        if (content == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "内容不存在");
        }
        return content;
    }

    private void apply(SiteContent entity, SiteContentSaveRequest request, boolean creating) {
        SiteContentType type = SiteContentType.parse(request.type());
        String title = normalize(request.title());
        String subtitle = normalize(request.subtitle());
        String content = normalize(request.content());
        String imageUrl = normalize(request.imageUrl());
        String linkUrl = normalize(request.linkUrl());
        String linkText = normalize(request.linkText());
        if (type != SiteContentType.BANNER && content.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "公告/弹窗内容不能为空");
        }
        if (!linkUrl.isEmpty()
                && !linkUrl.startsWith("/")
                && !linkUrl.startsWith("http://")
                && !linkUrl.startsWith("https://")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "链接地址格式不正确，需以 /、http:// 或 https:// 开头");
        }
        if (request.startAt() != null && request.endAt() != null && request.startAt().isAfter(request.endAt())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "开始时间不能晚于结束时间");
        }
        entity.setType(type.name());
        entity.setTitle(title);
        entity.setSubtitle(subtitle);
        entity.setContent(content);
        entity.setImageUrl(imageUrl);
        entity.setLinkUrl(linkUrl);
        entity.setLinkText(linkText);
        entity.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        if (request.enabled() != null) {
            entity.setEnabled(request.enabled());
        } else if (creating) {
            entity.setEnabled(true);
        }
        entity.setStartAt(request.startAt());
        entity.setEndAt(request.endAt());
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
