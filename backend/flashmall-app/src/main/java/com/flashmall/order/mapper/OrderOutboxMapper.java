package com.flashmall.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.order.entity.OrderOutbox;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderOutboxMapper extends BaseMapper<OrderOutbox> {

    @Select("SELECT * FROM order_outbox WHERE order_no = #{orderNo} LIMIT 1")
    OrderOutbox selectByOrderNo(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM order_outbox WHERE status = 'PENDING' AND next_retry_at <= #{now} "
            + "ORDER BY id ASC LIMIT #{limit}")
    List<OrderOutbox> selectDue(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Update("UPDATE order_outbox SET status = 'SENDING', updated_at = #{now} "
            + "WHERE id = #{id} AND status = 'PENDING'")
    int claimById(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Update("UPDATE order_outbox SET status = 'PENDING', updated_at = #{now} "
            + "WHERE status = 'SENDING' AND updated_at < #{cutoff}")
    int resetStaleSending(@Param("cutoff") LocalDateTime cutoff, @Param("now") LocalDateTime now);

    @Update("UPDATE order_outbox SET status = 'SENT', sent_at = #{now}, last_error = '', "
            + "updated_at = #{now} WHERE id = #{id}")
    int markSent(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Update("UPDATE order_outbox SET status = 'PENDING', attempts = attempts + 1, "
            + "next_retry_at = #{nextRetryAt}, last_error = #{error}, updated_at = #{now} WHERE id = #{id}")
    int markRetry(@Param("id") Long id, @Param("nextRetryAt") LocalDateTime nextRetryAt,
                  @Param("error") String error, @Param("now") LocalDateTime now);

    @Update("UPDATE order_outbox SET status = 'DEAD', attempts = attempts + 1, "
            + "last_error = #{error}, updated_at = #{now} WHERE id = #{id}")
    int markDead(@Param("id") Long id, @Param("error") String error, @Param("now") LocalDateTime now);
}
