package com.flashmall.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.review.entity.Review;
import java.math.BigDecimal;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReviewMapper extends BaseMapper<Review> {

    @Select("SELECT COALESCE(AVG(rating), 0) FROM reviews WHERE product_id = #{productId}")
    BigDecimal selectAverageRating(@Param("productId") Long productId);
}
