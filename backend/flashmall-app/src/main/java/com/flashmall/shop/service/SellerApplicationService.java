package com.flashmall.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.shop.dto.SellerApplicationRejectRequest;
import com.flashmall.shop.dto.SellerApplicationRequest;
import com.flashmall.shop.entity.SellerApplication;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.SellerApplicationMapper;
import com.flashmall.shop.mapper.ShopMapper;
import com.flashmall.shop.vo.SellerApplicationView;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SellerApplicationService {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    private static final String ROLE_ADMIN = "ADMIN";
    private static final Set<String> STATUSES = Set.of(STATUS_PENDING, STATUS_APPROVED, STATUS_REJECTED);

    private final SellerApplicationMapper applicationMapper;
    private final ShopMapper shopMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;

    public SellerApplicationService(SellerApplicationMapper applicationMapper, ShopMapper shopMapper,
                                    UserMapper userMapper, NotificationService notificationService) {
        this.applicationMapper = applicationMapper;
        this.shopMapper = shopMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public SellerApplicationView latestForUser(Long userId) {
        SellerApplication latest = applicationMapper.selectOne(Wrappers.<SellerApplication>lambdaQuery()
                .eq(SellerApplication::getUserId, userId)
                .orderByDesc(SellerApplication::getId)
                .last("LIMIT 1"));
        if (latest == null) {
            return null;
        }
        return toView(latest, userMapper.selectById(latest.getUserId()));
    }

    @Transactional
    public SellerApplicationView submit(Long userId, SellerApplicationRequest request) {
        User user = requireUser(userId);
        if (ROLE_ADMIN.equals(user.getRole())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "管理员账号无需申请开店");
        }
        if (hasShop(userId) || ShopService.ROLE_SELLER.equals(user.getRole())) {
            throw new BusinessException(ErrorCode.CONFLICT, "你已开通卖家资格，无需重复申请");
        }
        Long pendingCount = applicationMapper.selectCount(Wrappers.<SellerApplication>lambdaQuery()
                .eq(SellerApplication::getUserId, userId)
                .eq(SellerApplication::getStatus, STATUS_PENDING));
        if (pendingCount > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "你已提交开店申请，请耐心等待审核");
        }
        String shopName = request.shopName().trim();
        String description = request.description() == null ? "" : request.description().trim();
        if (shopMapper.selectCount(Wrappers.<Shop>lambdaQuery().eq(Shop::getName, shopName)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "店铺名称已存在，请换一个");
        }
        if (applicationMapper.selectCount(Wrappers.<SellerApplication>lambdaQuery()
                .eq(SellerApplication::getShopName, shopName)
                .eq(SellerApplication::getStatus, STATUS_PENDING)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该店铺名称正在审核中，请换一个");
        }
        LocalDateTime now = LocalDateTime.now();
        SellerApplication application = new SellerApplication();
        application.setUserId(userId);
        application.setShopName(shopName);
        application.setDescription(description);
        application.setStatus(STATUS_PENDING);
        application.setReviewRemark("");
        application.setCreatedAt(now);
        application.setUpdatedAt(now);
        applicationMapper.insert(application);
        return toView(application, user);
    }

    @Transactional(readOnly = true)
    public PageResult<SellerApplicationView> page(long page, long size, String status, String keyword) {
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase();
        if (!normalizedStatus.isEmpty() && !STATUSES.contains(normalizedStatus)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的申请状态，请刷新后重试");
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        LambdaQueryWrapper<SellerApplication> wrapper = Wrappers.lambdaQuery();
        if (!normalizedKeyword.isEmpty()) {
            List<Long> matchingUserIds = userMapper.selectList(Wrappers.<User>lambdaQuery()
                            .select(User::getId)
                            .and(query -> query.like(User::getUsername, normalizedKeyword)
                                    .or()
                                    .like(User::getNickname, normalizedKeyword)))
                    .stream()
                    .map(User::getId)
                    .toList();
            wrapper.and(query -> {
                query.like(SellerApplication::getShopName, normalizedKeyword)
                        .or()
                        .like(SellerApplication::getDescription, normalizedKeyword);
                if (!matchingUserIds.isEmpty()) {
                    query.or().in(SellerApplication::getUserId, matchingUserIds);
                }
            });
        }
        if (!normalizedStatus.isEmpty()) {
            wrapper.eq(SellerApplication::getStatus, normalizedStatus);
        }
        wrapper.orderByDesc(SellerApplication::getCreatedAt).orderByDesc(SellerApplication::getId);
        Page<SellerApplication> result = applicationMapper.selectPage(new Page<>(page, size), wrapper);
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        List<Long> userIds = result.getRecords().stream()
                .map(SellerApplication::getUserId)
                .distinct()
                .toList();
        Map<Long, User> users = userMapper.selectByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<SellerApplicationView> views = result.getRecords().stream()
                .map(application -> toView(application, users.get(application.getUserId())))
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional
    public SellerApplicationView approve(Long adminId, Long applicationId) {
        SellerApplication application = requireApplication(applicationId);
        if (!STATUS_PENDING.equals(application.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该申请已处理，请刷新后重试");
        }
        User applicant = requireUser(application.getUserId());
        if (ROLE_ADMIN.equals(applicant.getRole())) {
            throw new BusinessException(ErrorCode.CONFLICT, "管理员账号无需开通卖家资格");
        }
        if (hasShop(applicant.getId()) || ShopService.ROLE_SELLER.equals(applicant.getRole())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该用户已开通卖家店铺，无需重复审核");
        }
        if (shopMapper.selectCount(Wrappers.<Shop>lambdaQuery()
                .eq(Shop::getName, application.getShopName())) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "店铺名称已被使用，请驳回该申请并提醒用户更换名称");
        }
        LocalDateTime now = LocalDateTime.now();
        Shop shop = new Shop();
        shop.setSellerUserId(applicant.getId());
        shop.setName(application.getShopName());
        shop.setDescription(application.getDescription() == null ? "" : application.getDescription());
        shop.setStatus(ShopService.STATUS_ACTIVE);
        shop.setCreatedAt(now);
        shop.setUpdatedAt(now);
        try {
            shopMapper.insert(shop);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "店铺名称已被使用或该用户已开通店铺，请刷新后重试");
        }
        applicant.setRole(ShopService.ROLE_SELLER);
        applicant.setUpdatedAt(now);
        userMapper.updateById(applicant);
        application.setStatus(STATUS_APPROVED);
        application.setReviewRemark("");
        application.setReviewedBy(adminId);
        application.setReviewedAt(now);
        application.setUpdatedAt(now);
        applicationMapper.updateById(application);
        notificationService.notifySellerApplicationApproved(applicant.getId(), shop.getName(), application.getId());
        return toView(application, applicant);
    }

    @Transactional
    public SellerApplicationView reject(Long adminId, Long applicationId, SellerApplicationRejectRequest request) {
        SellerApplication application = requireApplication(applicationId);
        if (!STATUS_PENDING.equals(application.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该申请已处理，请刷新后重试");
        }
        User applicant = requireUser(application.getUserId());
        LocalDateTime now = LocalDateTime.now();
        String remark = request.reviewRemark().trim();
        application.setStatus(STATUS_REJECTED);
        application.setReviewRemark(remark);
        application.setReviewedBy(adminId);
        application.setReviewedAt(now);
        application.setUpdatedAt(now);
        applicationMapper.updateById(application);
        notificationService.notifySellerApplicationRejected(applicant.getId(), application.getShopName(), remark,
                application.getId());
        return toView(application, applicant);
    }

    private boolean hasShop(Long userId) {
        return shopMapper.selectCount(Wrappers.<Shop>lambdaQuery().eq(Shop::getSellerUserId, userId)) > 0;
    }

    private SellerApplication requireApplication(Long applicationId) {
        SellerApplication application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "开店申请不存在，请刷新后重试");
        }
        return application;
    }

    private User requireUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "申请人不存在，请刷新后重试");
        }
        return user;
    }

    private static SellerApplicationView toView(SellerApplication application, User user) {
        return new SellerApplicationView(
                application.getId(),
                application.getUserId(),
                user == null ? "" : user.getUsername(),
                user == null ? "" : user.getNickname(),
                application.getShopName(),
                application.getDescription() == null ? "" : application.getDescription(),
                application.getStatus(),
                application.getReviewRemark() == null ? "" : application.getReviewRemark(),
                application.getReviewedBy(),
                application.getReviewedAt(),
                application.getCreatedAt());
    }
}
