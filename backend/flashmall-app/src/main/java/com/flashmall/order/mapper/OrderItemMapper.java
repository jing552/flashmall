package com.flashmall.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.order.entity.OrderItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderItemMapper extends BaseMapper<OrderItem> {

    @Select("SELECT * FROM order_items WHERE id = #{id} FOR UPDATE")
    OrderItem selectByIdForUpdate(@Param("id") Long id);

    @Update("UPDATE order_items SET refunded_quantity = refunded_quantity + #{quantity} WHERE id = #{id}")
    int addRefundedQuantity(@Param("id") Long id, @Param("quantity") int quantity);
}
