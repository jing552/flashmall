package com.flashmall.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.user.dto.AddressSaveRequest;
import com.flashmall.user.entity.UserAddress;
import com.flashmall.user.mapper.UserAddressMapper;
import com.flashmall.user.vo.AddressView;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AddressService {

    private static final int MAX_ADDRESSES = 20;

    private final UserAddressMapper addressMapper;

    public AddressService(UserAddressMapper addressMapper) {
        this.addressMapper = addressMapper;
    }

    public List<AddressView> list(Long userId) {
        return addressMapper.selectList(Wrappers.<UserAddress>lambdaQuery()
                        .eq(UserAddress::getUserId, userId)
                        .orderByDesc(UserAddress::getIsDefault)
                        .orderByDesc(UserAddress::getUpdatedAt)
                        .orderByDesc(UserAddress::getId))
                .stream()
                .map(AddressView::from)
                .toList();
    }

    @Transactional
    public AddressView create(Long userId, AddressSaveRequest request) {
        long count = addressMapper.selectCount(Wrappers.<UserAddress>lambdaQuery()
                .eq(UserAddress::getUserId, userId));
        if (count >= MAX_ADDRESSES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "收货地址最多保存 20 个");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean makeDefault = count == 0 || Boolean.TRUE.equals(request.isDefault());
        if (makeDefault) {
            clearDefault(userId, now);
        }
        UserAddress address = new UserAddress();
        address.setUserId(userId);
        address.setReceiverName(request.receiverName().trim());
        address.setReceiverPhone(request.receiverPhone().trim());
        address.setReceiverAddress(request.receiverAddress().trim());
        address.setTag(normalizeTag(request.tag()));
        address.setIsDefault(makeDefault ? 1 : 0);
        address.setCreatedAt(now);
        address.setUpdatedAt(now);
        addressMapper.insert(address);
        return AddressView.from(address);
    }

    @Transactional
    public AddressView update(Long userId, Long id, AddressSaveRequest request) {
        UserAddress address = requireOwned(userId, id);
        LocalDateTime now = LocalDateTime.now();
        int currentDefault = address.getIsDefault() == null ? 0 : address.getIsDefault();
        int newDefault = request.isDefault() == null
                ? currentDefault
                : (Boolean.TRUE.equals(request.isDefault()) ? 1 : 0);
        if (newDefault == 1) {
            clearDefault(userId, now);
        }
        address.setReceiverName(request.receiverName().trim());
        address.setReceiverPhone(request.receiverPhone().trim());
        address.setReceiverAddress(request.receiverAddress().trim());
        address.setTag(normalizeTag(request.tag()));
        address.setIsDefault(newDefault);
        address.setUpdatedAt(now);
        addressMapper.updateById(address);
        return AddressView.from(addressMapper.selectById(id));
    }

    @Transactional
    public void delete(Long userId, Long id) {
        requireOwned(userId, id);
        addressMapper.deleteById(id);
    }

    @Transactional
    public AddressView setDefault(Long userId, Long id) {
        UserAddress address = requireOwned(userId, id);
        LocalDateTime now = LocalDateTime.now();
        clearDefault(userId, now);
        address.setIsDefault(1);
        address.setUpdatedAt(now);
        addressMapper.updateById(address);
        return AddressView.from(addressMapper.selectById(id));
    }

    private UserAddress requireOwned(Long userId, Long id) {
        UserAddress address = addressMapper.selectById(id);
        if (address == null || !userId.equals(address.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "收货地址不存在");
        }
        return address;
    }

    private void clearDefault(Long userId, LocalDateTime now) {
        addressMapper.update(null, Wrappers.<UserAddress>lambdaUpdate()
                .eq(UserAddress::getUserId, userId)
                .eq(UserAddress::getIsDefault, 1)
                .set(UserAddress::getIsDefault, 0)
                .set(UserAddress::getUpdatedAt, now));
    }

    private static String normalizeTag(String tag) {
        return tag == null ? "" : tag.trim();
    }
}
