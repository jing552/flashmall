package com.flashmall.coupon.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.coupon.entity.Coupon;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CouponMapper extends BaseMapper<Coupon> {

    @Update("UPDATE coupons SET claimed_count = claimed_count + 1, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE id = #{id} AND status = 'ENABLED' AND claimed_count < total_quantity")
    int incrementClaimed(@Param("id") Long id);
}
