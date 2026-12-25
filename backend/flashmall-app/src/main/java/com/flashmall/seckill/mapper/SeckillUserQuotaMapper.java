package com.flashmall.seckill.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.seckill.entity.SeckillUserQuota;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SeckillUserQuotaMapper extends BaseMapper<SeckillUserQuota> {

    @Insert("INSERT IGNORE INTO seckill_user_quotas (activity_id, user_id, used_quantity, created_at, updated_at) "
            + "VALUES (#{activityId}, #{userId}, 0, NOW(3), NOW(3))")
    int ensureRow(@Param("activityId") Long activityId, @Param("userId") Long userId);

    @Update("UPDATE seckill_user_quotas SET used_quantity = used_quantity + #{quantity}, "
            + "updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE activity_id = #{activityId} AND user_id = #{userId} "
            + "AND used_quantity + #{quantity} <= #{limit}")
    int reserve(@Param("activityId") Long activityId, @Param("userId") Long userId,
                @Param("quantity") int quantity, @Param("limit") int limit);

    @Update("UPDATE seckill_user_quotas SET used_quantity = GREATEST(used_quantity - #{quantity}, 0), "
            + "updated_at = CURRENT_TIMESTAMP(3) "
            + "WHERE activity_id = #{activityId} AND user_id = #{userId}")
    int release(@Param("activityId") Long activityId, @Param("userId") Long userId,
                @Param("quantity") int quantity);
}
