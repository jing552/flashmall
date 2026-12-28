package com.flashmall.aftersale.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.aftersale.entity.OrderReturn;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface OrderReturnMapper extends BaseMapper<OrderReturn> {

    @Select("SELECT * FROM order_returns WHERE id = #{id} FOR UPDATE")
    OrderReturn selectByIdForUpdate(@Param("id") Long id);

    @Select("SELECT * FROM order_returns WHERE order_item_id = #{orderItemId} FOR UPDATE")
    List<OrderReturn> selectByItemIdForUpdate(@Param("orderItemId") Long orderItemId);

    @Select("""
            SELECT * FROM order_returns
            WHERE order_id = #{orderId} AND status = 'COMPLETED'
            FOR UPDATE
            """)
    List<OrderReturn> selectCompletedByOrderIdForUpdate(@Param("orderId") Long orderId);
}
