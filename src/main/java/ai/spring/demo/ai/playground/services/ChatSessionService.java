package ai.spring.demo.ai.playground.services;

import ai.spring.demo.ai.playground.persistence.ChatSessionMapper;
import ai.spring.demo.ai.playground.persistence.ChatSessionMapper.ChatSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ChatSessionService {
    private final ChatSessionMapper mapper;
    private final Clock clock;
    public ChatSessionService(ChatSessionMapper mapper, Clock clock) { this.mapper=mapper; this.clock=clock; }
    public ChatSession create(String customerId) {
        ChatSession session=new ChatSession(UUID.randomUUID().toString(), Instant.ofEpochMilli(clock.millis()));
        mapper.insert(session.chatId(),customerId,session.createdAt());
        return session;
    }
    public List<ChatSession> list(String customerId) { return mapper.listOwned(customerId); }
    public void requireOwned(String customerId, String chatId) {
        if (customerId==null || chatId==null || !chatId.matches("[A-Za-z0-9_-]{1,100}") || mapper.countOwned(chatId,customerId)!=1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"未找到可访问的聊天会话");
        }
    }
}
