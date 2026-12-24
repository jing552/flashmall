package com.flashmall.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.payment.entity.Payment;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PaymentMapper extends BaseMapper<Payment> {
}
