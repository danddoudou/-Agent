package ai.spring.demo.ai.playground.operations;

import ai.spring.demo.ai.playground.services.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class BusinessMetricsTest {
    @Test void toolBusinessRejectionAndInfrastructureFailureAreCountedSeparately() {
        var orders=mock(OrderService.class);var meters=new SimpleMeterRegistry();
        var factory=new AspectJProxyFactory(new OrderTools(orders));factory.addAspect(new BusinessMetrics(meters));
        OrderTools tools=factory.getProxy();var context=new ToolContext(Map.of("customerId","private-user"));
        when(orders.findOrderForCustomer("O1001","private-user")).thenReturn(Optional.empty());
        assertEquals("NOT_FOUND",tools.getOrder("O1001",context).code());
        when(orders.findOrderForCustomer("O1001","private-user")).thenThrow(new DataAccessResourceFailureException("secret SQL"));
        var failure=assertThrows(ApiErrors.ChatFailure.class,()->tools.getOrder("O1001",context));
        assertEquals("DATABASE_UNAVAILABLE",failure.failure.code());assertNull(failure.getCause());assertFalse(failure.toString().contains("secret SQL"));
        assertEquals(1,meters.get("after_sales.business.duration").tags("operation","OrderTools.getOrder","outcome","rejected").timer().count());
        assertEquals(1,meters.get("after_sales.business.duration").tags("operation","OrderTools.getOrder","outcome","error").timer().count());
    }
}
