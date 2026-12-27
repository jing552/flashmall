package com.flashmall.points.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.points.entity.PointsAccount;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PointsAccountMapper extends BaseMapper<PointsAccount> {

    @Insert("""
            INSERT INTO points_accounts
                (user_id, balance, total_earned, total_spent, created_at, updated_at)
            VALUES
                (#{userId}, 0, 0, 0, NOW(3), NOW(3))
            ON DUPLICATE KEY UPDATE user_id = user_id
            """)
    int ensureExists(@Param("userId") Long userId);

    @Select("SELECT * FROM points_accounts WHERE user_id = #{userId} FOR UPDATE")
    PointsAccount lockByUserId(@Param("userId") Long userId);
}
