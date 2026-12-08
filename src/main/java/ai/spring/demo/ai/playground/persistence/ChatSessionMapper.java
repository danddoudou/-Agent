package ai.spring.demo.ai.playground.persistence;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ChatSessionMapper {
    record ChatSession(String chatId, Instant createdAt) {}
    @Insert("INSERT INTO as_chat_sessions(chat_id,customer_id,created_at) VALUES(#{chatId},#{customerId},#{createdAt})")
    void insert(@Param("chatId") String chatId, @Param("customerId") String customerId, @Param("createdAt") Instant createdAt);
    @Select("SELECT chat_id,created_at FROM as_chat_sessions WHERE customer_id=#{customerId} ORDER BY created_at DESC,chat_id")
    List<ChatSession> listOwned(String customerId);
    @Select("SELECT COUNT(*) FROM as_chat_sessions WHERE chat_id=#{chatId} AND customer_id=#{customerId}")
    int countOwned(@Param("chatId") String chatId, @Param("customerId") String customerId);
}
