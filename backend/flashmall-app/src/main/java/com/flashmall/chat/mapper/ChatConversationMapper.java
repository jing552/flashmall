package com.flashmall.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.flashmall.chat.entity.ChatConversation;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ChatConversationMapper extends BaseMapper<ChatConversation> {

    @Update("UPDATE chat_conversations SET last_message = #{content}, last_message_at = #{now}, "
            + "seller_unread = seller_unread + 1, buyer_unread = 0, updated_at = #{now} "
            + "WHERE id = #{id}")
    int touchOnBuyerMessage(@Param("id") Long id, @Param("content") String content,
                            @Param("now") LocalDateTime now);

    @Update("UPDATE chat_conversations SET last_message = #{content}, last_message_at = #{now}, "
            + "buyer_unread = buyer_unread + 1, seller_unread = 0, updated_at = #{now} "
            + "WHERE id = #{id}")
    int touchOnSellerMessage(@Param("id") Long id, @Param("content") String content,
                             @Param("now") LocalDateTime now);

    @Update("UPDATE chat_conversations SET buyer_unread = 0, updated_at = #{now} WHERE id = #{id}")
    int markBuyerRead(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Update("UPDATE chat_conversations SET seller_unread = 0, updated_at = #{now} WHERE id = #{id}")
    int markSellerRead(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Select("SELECT COALESCE(SUM(buyer_unread), 0) FROM chat_conversations WHERE buyer_id = #{buyerId}")
    long sumBuyerUnread(@Param("buyerId") Long buyerId);

    @Select("SELECT COALESCE(SUM(seller_unread), 0) FROM chat_conversations WHERE shop_id = #{shopId}")
    long sumSellerUnread(@Param("shopId") Long shopId);
}
