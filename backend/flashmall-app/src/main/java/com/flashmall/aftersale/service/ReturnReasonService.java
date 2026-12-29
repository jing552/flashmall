package com.flashmall.aftersale.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.aftersale.dto.ReturnReasonRequest;
import com.flashmall.aftersale.entity.ReturnReason;
import com.flashmall.aftersale.mapper.ReturnReasonMapper;
import com.flashmall.aftersale.vo.ReturnReasonView;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReturnReasonService {

    private final ReturnReasonMapper mapper;

    public ReturnReasonService(ReturnReasonMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<ReturnReasonView> listEnabled() {
        return mapper.selectList(Wrappers.<ReturnReason>lambdaQuery()
                        .eq(ReturnReason::getEnabled, true)
                        .orderByAsc(ReturnReason::getSortOrder)
                        .orderByAsc(ReturnReason::getId))
                .stream().map(ReturnReasonService::toView).toList();
    }

    @Transactional(readOnly = true)
    public List<ReturnReasonView> listAll() {
        return mapper.selectList(Wrappers.<ReturnReason>lambdaQuery()
                        .orderByAsc(ReturnReason::getSortOrder)
                        .orderByAsc(ReturnReason::getId))
                .stream().map(ReturnReasonService::toView).toList();
    }

    @Transactional(readOnly = true)
    public boolean isEnabledLabel(String label) {
        if (label == null || label.isBlank()) {
            return false;
        }
        return mapper.selectCount(Wrappers.<ReturnReason>lambdaQuery()
                .eq(ReturnReason::getLabel, label.trim())
                .eq(ReturnReason::getEnabled, true)) > 0;
    }

    @Transactional
    public ReturnReasonView create(ReturnReasonRequest request) {
        String label = request.label().trim();
        if (mapper.selectCount(Wrappers.<ReturnReason>lambdaQuery().eq(ReturnReason::getLabel, label)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "退货原因已存在");
        }
        LocalDateTime now = LocalDateTime.now();
        ReturnReason entity = new ReturnReason();
        entity.setLabel(label);
        entity.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        entity.setEnabled(request.enabled() == null || request.enabled());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        try {
            mapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "退货原因已存在");
        }
        return toView(entity);
    }

    @Transactional
    public ReturnReasonView update(Long id, ReturnReasonRequest request) {
        ReturnReason entity = mapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货原因不存在");
        }
        String label = request.label().trim();
        if (mapper.selectCount(Wrappers.<ReturnReason>lambdaQuery()
                .eq(ReturnReason::getLabel, label)
                .ne(ReturnReason::getId, id)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "退货原因已存在");
        }
        entity.setLabel(label);
        entity.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        entity.setEnabled(request.enabled() == null || request.enabled());
        entity.setUpdatedAt(LocalDateTime.now());
        try {
            mapper.updateById(entity);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "退货原因已存在");
        }
        return toView(entity);
    }

    private static ReturnReasonView toView(ReturnReason entity) {
        return new ReturnReasonView(entity.getId(), entity.getLabel(),
                entity.getSortOrder() == null ? 0 : entity.getSortOrder(),
                Boolean.TRUE.equals(entity.getEnabled()));
    }
}
