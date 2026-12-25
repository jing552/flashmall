package com.flashmall.user;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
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

@Component
public class AdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminInitializer.class);
    private static final String ROLE_ADMIN = "ADMIN";

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AdminProperties adminProperties;
    private final ShopService shopService;

    public AdminInitializer(UserMapper userMapper, PasswordEncoder passwordEncoder, AdminProperties adminProperties,
                            ShopService shopService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.adminProperties = adminProperties;
        this.shopService = shopService;
    }

    @Override
    public void run(ApplicationArguments args) {
        String username = adminProperties.username().trim();
        User admin = userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
        if (admin == null) {
            admin = new User();
            admin.setUsername(username);
            admin.setPasswordHash(passwordEncoder.encode(adminProperties.password()));
            String nickname = adminProperties.nickname() == null || adminProperties.nickname().isBlank()
                    ? username
                    : adminProperties.nickname().trim();
            admin.setNickname(nickname);
            admin.setRole(ROLE_ADMIN);
            try {
                userMapper.insert(admin);
                log.info("Created initial admin user '{}'", username);
            } catch (DuplicateKeyException ex) {
                admin = userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
                log.info("Initial admin user '{}' already created concurrently", username);
            }
        }
        if (admin != null && ROLE_ADMIN.equals(admin.getRole())) {
            shopService.ensureShop(admin.getId(), admin.getNickname() + "的店铺", "平台默认店铺");
        }
    }
}
