package com.flashmall.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.product.entity.ProductSku;
import java.math.BigDecimal;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ProductSkuMapper extends BaseMapper<ProductSku> {

    @Select("SELECT COALESCE(SUM(stock), 0) FROM product_skus "
            + "WHERE product_id = #{productId} AND enabled = 1")
    int sumEnabledStock(@Param("productId") Long productId);

    @Select("SELECT MIN(price) FROM product_skus "
            + "WHERE product_id = #{productId} AND enabled = 1")
    BigDecimal minEnabledPrice(@Param("productId") Long productId);

    @Update("UPDATE product_skus SET stock = stock - #{quantity}, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE id = #{skuId} AND enabled = 1 AND stock >= #{quantity}")
    int deductStock(@Param("skuId") Long skuId, @Param("quantity") int quantity);

    @Update("UPDATE product_skus SET stock = stock + #{quantity}, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE id = #{skuId}")
    int restoreStock(@Param("skuId") Long skuId, @Param("quantity") int quantity);
}
