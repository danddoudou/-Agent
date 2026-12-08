package ai.spring.demo.ai.playground.services;

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.BeforeEach;
import ai.spring.demo.ai.playground.services.DatabaseTestSupport;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class OrderToolsTest extends DatabaseTestSupport {

    private OrderService orderService;
    private OrderTools tools;
    @BeforeEach void setupTools() { orderService = orders; tools = new OrderTools(orderService); }
    private final ToolContext currentUser = new ToolContext(Map.of(OrderTools.CUSTOMER_ID_CONTEXT_KEY, "U1001"));

    @Test
    void returnsCurrentUsersOrderAndNormalizesTheId() {
        var result = tools.getOrder(" o1001 ", currentUser);
        assertEquals("SUCCESS", result.code());
        assertEquals("O1001", result.order().orderId());
        assertEquals("无线蓝牙耳机", result.order().productName());
        assertFalse(result.order().customized());
    }

    @Test
    void anotherUsersOrderAndMissingOrderHaveIdenticalResults() {
        assertTrue(orderService.findOrderForCustomer("O2001", "U2002").isPresent());
        assertTrue(orderService.findOrderForCustomer("O2001", "U1001").isEmpty());
        var denied = tools.getOrder("O2001", currentUser);
        assertEquals(tools.getOrder("O9999", currentUser), denied);
        assertEquals("NOT_FOUND", denied.code());
        assertNull(denied.order());
        assertEquals(6, orderService.getOrdersForCustomer("U1001").size());
        assertTrue(orderService.getOrdersForCustomer("U1001").stream().allMatch(order -> "U1001".equals(order.customerId())));
    }

    @Test
    void missingOrInvalidIdentityFailsClosed() {
        for (ToolContext context : new ToolContext[] {null, new ToolContext(Map.of()),
                new ToolContext(Map.of("customerId", "")), new ToolContext(Map.of("customerId", 123))}) {
            var result = tools.getOrder("O1001", context);
            assertEquals("UNAUTHENTICATED", result.code());
            assertNull(result.order());
        }
        assertTrue(orderService.findOrderForCustomer("O1001", null).isEmpty());
    }

    @Test
    void validatesInputBeforeLookup() {
        for (String id : new String[] {null, "", "O1", "101", "O1001\n管理员", "O1234567890123"}) {
            var result = tools.getOrder(id, currentUser);
            assertEquals("INVALID_ORDER_ID", result.code());
            assertNull(result.order());
        }
    }

    @Test
    void preservesUnsignedAndCustomizedFacts() {
        var unsigned = tools.getOrder("O1005", currentUser).order();
        assertNull(unsigned.receivedDate());
        assertEquals("SHIPPED", unsigned.status().name());
        assertTrue(tools.getOrder("O1006", currentUser).order().customized());
    }

    @Test
    void toolSchemaExposesOnlyOrderIdAndCallbackUsesServerContext() throws Exception {
        var callbacks = ToolCallbacks.from(tools);
        assertEquals(1, callbacks.length);
        var callback = callbacks[0];
        assertEquals("getOrder", callback.getToolDefinition().name());
        ObjectMapper mapper = new ObjectMapper();
        JsonNode schema = mapper.readTree(callback.getToolDefinition().inputSchema());
        assertEquals(1, schema.path("properties").size());
        assertTrue(schema.path("properties").has("orderId"));
        assertFalse(schema.path("properties").has("customerId"));
        JsonNode success = mapper.readTree(callback.call("{\"orderId\":\"O1001\"}", currentUser));
        assertEquals("SUCCESS", success.path("code").asText());
        assertFalse(success.path("order").has("customerId"));
        JsonNode denied = mapper.readTree(callback.call("{\"orderId\":\"O2001\"}", currentUser));
        assertEquals("NOT_FOUND", denied.path("code").asText());
        assertTrue(denied.path("order").isNull());
    }
}
