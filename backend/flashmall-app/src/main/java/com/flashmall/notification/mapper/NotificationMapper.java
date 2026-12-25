package com.flashmall.notification.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.notification.entity.Notification;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface NotificationMapper extends BaseMapper<Notification> {

    @Select("SELECT COUNT(*) FROM notifications WHERE user_id = #{userId} AND read_at IS NULL")
    long countUnread(@Param("userId") Long userId);

    @Update("UPDATE notifications SET read_at = #{now}, updated_at = #{now} "
            + "WHERE user_id = #{userId} AND read_at IS NULL")
    int markAllRead(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Update("UPDATE notifications SET read_at = #{now}, updated_at = #{now} "
            + "WHERE user_id = #{userId} AND type = 'CHAT_MESSAGE' "
            + "AND biz_id = #{conversationId} AND read_at IS NULL")
    int markChatRead(@Param("userId") Long userId, @Param("conversationId") Long conversationId,
                     @Param("now") LocalDateTime now);
}
