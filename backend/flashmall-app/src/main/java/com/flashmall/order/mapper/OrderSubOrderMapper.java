package com.flashmall.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.order.entity.OrderSubOrder;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderSubOrderMapper extends BaseMapper<OrderSubOrder> {

    @Select("SELECT * FROM order_sub_orders WHERE id = #{id} FOR UPDATE")
    OrderSubOrder selectByIdForUpdate(@Param("id") Long id);

    @Update("UPDATE order_sub_orders SET refunded_amount = refunded_amount + #{amount}, "
            + "updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    int addRefundedAmount(@Param("id") Long id, @Param("amount") BigDecimal amount);

    @Select("SELECT * FROM order_sub_orders WHERE status = 'SHIPPED' "
            + "AND shipped_at IS NOT NULL AND shipped_at <= #{cutoff} "
            + "ORDER BY shipped_at ASC, id ASC LIMIT #{limit}")
    List<OrderSubOrder> selectShippedBefore(@Param("cutoff") LocalDateTime cutoff,
                                            @Param("limit") int limit);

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
            LIMIT #{limit}
            </script>
            """)
    List<OrderSubOrder> selectForShopExport(@Param("shopId") Long shopId,
                                            @Param("status") String status,
                                            @Param("keyword") String keyword,
                                            @Param("limit") int limit);
}
