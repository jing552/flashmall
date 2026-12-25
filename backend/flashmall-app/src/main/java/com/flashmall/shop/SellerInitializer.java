package com.flashmall.shop;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import com.flashmall.shop.service.ShopService;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Bootstraps one demo seller account and shop from configuration so the seller login entry is usable
 * immediately. Additional sellers are created by platform admins.
 */
@Component
public class SellerInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SellerInitializer.class);

    private final UserMapper userMapper;
    private final ShopMapper shopMapper;
    private final PasswordEncoder passwordEncoder;
    private final SellerProperties sellerProperties;

    public SellerInitializer(UserMapper userMapper, ShopMapper shopMapper, PasswordEncoder passwordEncoder,
                             SellerProperties sellerProperties) {
        this.userMapper = userMapper;
        this.shopMapper = shopMapper;
        this.passwordEncoder = passwordEncoder;
        this.sellerProperties = sellerProperties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (sellerProperties.username() == null || sellerProperties.username().isBlank()
                || sellerProperties.password() == null || sellerProperties.password().isBlank()) {
            return;
        }
        String username = sellerProperties.username().trim();
        User seller = userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
        if (seller == null) {
            seller = new User();
            seller.setUsername(username);
            seller.setPasswordHash(passwordEncoder.encode(sellerProperties.password()));
            String nickname = sellerProperties.nickname() == null || sellerProperties.nickname().isBlank()
                    ? username
                    : sellerProperties.nickname().trim();
            seller.setNickname(nickname);
            seller.setRole(ShopService.ROLE_SELLER);
            try {
                userMapper.insert(seller);
                log.info("Created initial seller user '{}'", username);
            } catch (DuplicateKeyException ex) {
                seller = userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
            }
        }
        if (seller == null || !ShopService.ROLE_SELLER.equals(seller.getRole())) {
            log.warn("Configured seller username '{}' is not a SELLER account; shop bootstrap skipped", username);
            return;
        }
        Shop existing = shopMapper.selectOne(Wrappers.<Shop>lambdaQuery()
                .eq(Shop::getSellerUserId, seller.getId()));
        if (existing == null) {
            String shopName = sellerProperties.shopName() == null || sellerProperties.shopName().isBlank()
                    ? seller.getNickname() + "的店铺"
                    : sellerProperties.shopName().trim();
            Shop shop = new Shop();
            shop.setSellerUserId(seller.getId());
            shop.setName(shopName);
            shop.setDescription("平台预置演示店铺");
            shop.setStatus(ShopService.STATUS_ACTIVE);
            try {
                shopMapper.insert(shop);
                log.info("Created initial shop '{}' for seller '{}'", shopName, username);
            } catch (DuplicateKeyException ex) {
                log.warn("Initial shop '{}' could not be created (name already exists)", shopName);
            }
        }
    }
}
