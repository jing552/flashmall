package com.flashmall.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.chat.entity.ChatMessage;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    @Update("UPDATE chat_messages SET read_at = #{now} "
            + "WHERE conversation_id = #{conversationId} AND sender_role <> #{readerRole} AND read_at IS NULL")
    int markReadByOtherSide(@Param("conversationId") Long conversationId,
                            @Param("readerRole") String readerRole,
                            @Param("now") LocalDateTime now);
}
