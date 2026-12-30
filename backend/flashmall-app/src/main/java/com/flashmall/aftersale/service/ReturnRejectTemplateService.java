package com.flashmall.aftersale.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.aftersale.entity.ReturnRejectTemplate;
import com.flashmall.aftersale.mapper.ReturnRejectTemplateMapper;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.service.ShopService;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReturnRejectTemplateService {

    private static final int MAX_TEMPLATES = 20;

    private final ReturnRejectTemplateMapper mapper;
    private final ShopService shopService;

    public ReturnRejectTemplateService(ReturnRejectTemplateMapper mapper, ShopService shopService) {
        this.mapper = mapper;
        this.shopService = shopService;
    }

    public List<RejectTemplateView> list(Long sellerUserId) {
        Shop shop = shopService.requireShopBySellerId(sellerUserId);
        return mapper.selectList(Wrappers.<ReturnRejectTemplate>lambdaQuery()
                        .eq(ReturnRejectTemplate::getShopId, shop.getId())
                        .orderByAsc(ReturnRejectTemplate::getId))
                .stream().map(item -> new RejectTemplateView(item.getId(), item.getContent())).toList();
    }

    @Transactional
    public RejectTemplateView create(Long sellerUserId, String rawContent) {
        Shop shop = shopService.requireShopBySellerId(sellerUserId);
        String content = normalize(rawContent);
        Long count = mapper.selectCount(Wrappers.<ReturnRejectTemplate>lambdaQuery()
                .eq(ReturnRejectTemplate::getShopId, shop.getId()));
        if (count != null && count >= MAX_TEMPLATES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "最多保存 " + MAX_TEMPLATES + " 条常用拒绝原因");
        }
        Long duplicate = mapper.selectCount(Wrappers.<ReturnRejectTemplate>lambdaQuery()
                .eq(ReturnRejectTemplate::getShopId, shop.getId())
                .eq(ReturnRejectTemplate::getContent, content));
        if (duplicate != null && duplicate > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该常用拒绝原因已存在");
        }
        LocalDateTime now = LocalDateTime.now();
        ReturnRejectTemplate template = new ReturnRejectTemplate();
        template.setShopId(shop.getId());
        template.setContent(content);
        template.setCreatedAt(now);
        template.setUpdatedAt(now);
        mapper.insert(template);
        return new RejectTemplateView(template.getId(), template.getContent());
    }

    @Transactional
    public RejectTemplateView update(Long sellerUserId, Long id, String rawContent) {
        Shop shop = shopService.requireShopBySellerId(sellerUserId);
        ReturnRejectTemplate template = requireOwned(shop.getId(), id);
        String content = normalize(rawContent);
        Long duplicate = mapper.selectCount(Wrappers.<ReturnRejectTemplate>lambdaQuery()
                .eq(ReturnRejectTemplate::getShopId, shop.getId())
                .eq(ReturnRejectTemplate::getContent, content)
                .ne(ReturnRejectTemplate::getId, id));
        if (duplicate != null && duplicate > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该常用拒绝原因已存在");
        }
        template.setContent(content);
        template.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(template);
        return new RejectTemplateView(template.getId(), template.getContent());
    }

    @Transactional
    public void delete(Long sellerUserId, Long id) {
        Shop shop = shopService.requireShopBySellerId(sellerUserId);
        ReturnRejectTemplate template = requireOwned(shop.getId(), id);
        mapper.deleteById(template.getId());
    }

    private ReturnRejectTemplate requireOwned(Long shopId, Long id) {
        ReturnRejectTemplate template = id == null ? null : mapper.selectById(id);
        if (template == null || !shopId.equals(template.getShopId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "常用拒绝原因不存在");
        }
        return template;
    }

    private static String normalize(String rawContent) {
        String content = rawContent == null ? "" : rawContent.trim();
        if (content.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写拒绝原因内容");
        }
        if (content.length() > 200) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "拒绝原因不能超过 200 个字符");
        }
        return content;
    }

    public record RejectTemplateView(Long id, String content) {
    }
}
