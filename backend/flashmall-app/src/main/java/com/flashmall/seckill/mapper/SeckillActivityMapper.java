package com.flashmall.seckill.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.seckill.entity.SeckillActivity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SeckillActivityMapper extends BaseMapper<SeckillActivity> {

    @Update("UPDATE seckill_activities SET claimed_count = claimed_count + #{quantity}, updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE id = #{id} AND status = 'ENABLED' AND claimed_count + #{quantity} <= total_quantity")
    int incrementClaimed(@Param("id") Long id, @Param("quantity") int quantity);

    @Update("UPDATE seckill_activities SET claimed_count = GREATEST(claimed_count - #{quantity}, 0), "
            + "updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    int decrementClaimed(@Param("id") Long id, @Param("quantity") int quantity);
}
