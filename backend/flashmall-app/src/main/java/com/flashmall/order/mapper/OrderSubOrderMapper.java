package com.flashmall.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.order.entity.OrderSubOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface OrderSubOrderMapper extends BaseMapper<OrderSubOrder> {

    @Select("""
            <script>
            SELECT so.* FROM order_sub_orders so
            JOIN orders o ON o.id = so.order_id
            WHERE so.shop_id = #{shopId}
            <if test="status != null and status != ''">
              AND so.status = #{status}
            </if>
            <if test="keyword != null and keyword != ''">
              AND (so.sub_order_no LIKE CONCAT('%', #{keyword}, '%')
                   OR o.order_no LIKE CONCAT('%', #{keyword}, '%')
                   OR EXISTS (SELECT 1 FROM order_items oi
                              WHERE oi.sub_order_id = so.id
                                AND oi.product_name LIKE CONCAT('%', #{keyword}, '%')))
            </if>
            ORDER BY so.created_at DESC, so.id DESC
            </script>
            """)
    Page<OrderSubOrder> selectPageForShop(Page<OrderSubOrder> page,
                                          @Param("shopId") Long shopId,
                                          @Param("status") String status,
                                          @Param("keyword") String keyword);
}
