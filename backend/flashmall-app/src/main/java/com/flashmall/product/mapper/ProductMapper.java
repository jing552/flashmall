package com.flashmall.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.product.entity.Product;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ProductMapper extends BaseMapper<Product> {

    @Update("UPDATE products SET sales_count = sales_count + #{quantity}, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE id = #{productId}")
    int increaseSales(@Param("productId") Long productId, @Param("quantity") int quantity);

    @Update("UPDATE products SET sales_count = GREATEST(sales_count - #{quantity}, 0), "
            + "updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{productId}")
    int decreaseSales(@Param("productId") Long productId, @Param("quantity") int quantity);
}
