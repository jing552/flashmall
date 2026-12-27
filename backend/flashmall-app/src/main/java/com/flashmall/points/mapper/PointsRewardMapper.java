package com.flashmall.points.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.points.entity.PointsReward;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PointsRewardMapper extends BaseMapper<PointsReward> {

    @Update("""
            UPDATE points_rewards
            SET stock = stock - 1,
                exchanged_count = exchanged_count + 1,
                updated_at = NOW(3)
            WHERE id = #{id}
              AND status = 'ENABLED'
              AND stock >= 1
            """)
    int consumeStock(@Param("id") Long id);
}
