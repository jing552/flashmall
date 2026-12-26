package com.flashmall.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.product.entity.Inventory;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface InventoryMapper extends BaseMapper<Inventory> {

    @Update("UPDATE inventory SET stock = stock - #{quantity}, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE product_id = #{productId} AND stock >= #{quantity}")
    int deductStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    @Update("UPDATE inventory SET stock = stock + #{quantity}, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE product_id = #{productId}")
    int restoreStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    @Update("UPDATE inventory SET stock = (SELECT COALESCE(SUM(s.stock), 0) FROM product_skus s "
            + "WHERE s.product_id = #{productId} AND s.enabled = 1), "
            + "updated_at = CURRENT_TIMESTAMP(3) WHERE product_id = #{productId}")
    int syncStockFromSkus(@Param("productId") Long productId);
}
