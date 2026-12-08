package ai.spring.demo.ai.playground.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.BeforeEach;
import ai.spring.demo.ai.playground.services.DatabaseTestSupport;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class TicketToolsTest extends DatabaseTestSupport {
    @Test void modelHasNoConfirmationToolAndCannotSupplyIdentityOrChatScope() throws Exception {
        TicketTools tools = new TicketTools(service);
        var callbacks = ToolCallbacks.from(tools);
        assertEquals(Set.of("prepareTicketDraft", "getTicketWorkspace"), Arrays.stream(callbacks)
                .map(item -> item.getToolDefinition().name()).collect(Collectors.toSet()));
        ObjectMapper mapper = new ObjectMapper();
        for (var callback : callbacks) {
            var fields = mapper.readTree(callback.getToolDefinition().inputSchema()).path("properties");
            assertFalse(fields.has("customerId"));
            assertFalse(fields.has("chatId"));
            assertFalse(fields.has("confirmed"));
        }
        ToolContext context = new ToolContext(Map.of("customerId", "U1001", "chatId", "tool-chat"));
        assertEquals("UNAUTHENTICATED", tools.prepareTicketDraft("O1001", "RETURN", "商品不想要了", null).code());
        assertEquals("NOT_FOUND", tools.prepareTicketDraft("O2001", "REPAIR", "商品无法开机", context).code());
        assertEquals("DRAFT_READY", tools.prepareTicketDraft("O1001", "RETURN", "未使用，包装配件完整，不想要了", context).code());
        assertTrue(tools.getTicketWorkspace(context).workspace().tickets().isEmpty());
        var workspaceCallback = Arrays.stream(callbacks).filter(item -> item.getToolDefinition().name().equals("getTicketWorkspace")).findFirst().orElseThrow();
        assertEquals("SUCCESS", mapper.readTree(workspaceCallback.call("{}", context)).path("code").asText());
    }
}
