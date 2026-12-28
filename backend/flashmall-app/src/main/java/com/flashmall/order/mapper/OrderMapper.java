package com.flashmall.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.order.entity.Order;
import java.math.BigDecimal;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    @Select("SELECT * FROM orders WHERE id = #{id} FOR UPDATE")
    Order selectByIdForUpdate(@Param("id") Long id);

    @Update("UPDATE orders SET refunded_amount = refunded_amount + #{amount}, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE id = #{id}")
    int addRefundedAmount(@Param("id") Long id, @Param("amount") BigDecimal amount);
}
