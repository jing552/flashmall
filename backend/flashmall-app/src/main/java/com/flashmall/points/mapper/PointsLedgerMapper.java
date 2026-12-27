package com.flashmall.points.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.points.entity.PointsLedger;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PointsLedgerMapper extends BaseMapper<PointsLedger> {

    @Select("""
            SELECT id FROM points_ledger
            WHERE user_id = #{userId}
              AND biz_type = #{bizType}
              AND biz_id LIKE CONCAT(#{bizIdPrefix}, '%')
            FOR UPDATE
            """)
    List<Long> lockIdsByBizPrefix(@Param("userId") Long userId,
                                  @Param("bizType") String bizType,
                                  @Param("bizIdPrefix") String bizIdPrefix);
}
