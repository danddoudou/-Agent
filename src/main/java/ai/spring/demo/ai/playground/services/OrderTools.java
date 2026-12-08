/*
 * Copyright 2024-2025 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package ai.spring.demo.ai.playground.services;

import java.time.LocalDate;
import java.util.Locale;

import ai.spring.demo.ai.playground.data.Order;
import ai.spring.demo.ai.playground.data.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 只读查单工具。用户身份来自服务端上下文，不能由模型或聊天文本指定。 */
@Component
public class OrderTools {

    public static final String CUSTOMER_ID_CONTEXT_KEY = "customerId";
    private static final Logger log = LoggerFactory.getLogger(OrderTools.class);
    private final OrderService orderService;

    public OrderTools(OrderService orderService) {
        this.orderService = orderService;
    }

    @Tool(description = "根据用户提供的订单号查询当前用户的商品订单。只读，返回商品、类型、购买和签收日期及订单状态。"
            + "查询具体订单或判断该订单的售后条件前使用；没有订单号时先询问，不能猜测。"
            + "未找到可访问订单时不得编造信息或推测是否属于他人。本工具不能退款、修改订单或创建工单。")
    public OrderQueryResult getOrder(
            @ToolParam(description = "用户提供的商品订单号，例如 O1001；字母 O 后跟数字") String orderId,
            ToolContext toolContext) {
        Object customer = toolContext == null ? null : toolContext.getContext().get(CUSTOMER_ID_CONTEXT_KEY);
        if (!(customer instanceof String customerId) || customerId.isBlank()) {
            return new OrderQueryResult("UNAUTHENTICATED", "缺少当前用户身份，无法查询订单。", null);
        }
        String normalizedId = orderId == null ? "" : orderId.trim().toUpperCase(Locale.ROOT);
        if (!normalizedId.matches("O[0-9]{4,12}")) {
            return new OrderQueryResult("INVALID_ORDER_ID", "订单号格式不正确，请提供字母 O 开头的订单号，例如 O1001。", null);
        }
        OrderQueryResult result = orderService.findOrderForCustomer(normalizedId, customerId)
                .map(order -> new OrderQueryResult("SUCCESS", "已查询到当前用户的模拟订单。", OrderDetails.from(order)))
                .orElseGet(() -> new OrderQueryResult("NOT_FOUND", "未找到可访问的订单，请核对订单号。", null));
        // 只记录固定结果码，不记录订单号、密钥、聊天内容或订单详情。
        log.debug("Order tool getOrder result={}", result.code());
        return result;
    }

    public record OrderQueryResult(String code, String message, OrderDetails order) {
    }

    /** 向模型提供最少必要业务字段，不返回订单所有人的身份。 */
    public record OrderDetails(String orderId, String productName, boolean customized,
            LocalDate purchaseDate, LocalDate receivedDate, OrderStatus status) {
        private static OrderDetails from(Order order) {
            return new OrderDetails(order.orderId(), order.productName(), order.customized(),
                    order.purchaseDate(), order.receivedDate(), order.status());
        }
    }
}
