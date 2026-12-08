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

package ai.spring.demo.ai.playground.persistence;

import ai.spring.demo.ai.playground.data.Order;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.*;

@Mapper
public interface OrderMapper {
    String COLUMNS = "order_id, customer_id, product_name, customized, purchase_date, received_date, status";
    @Select("SELECT " + COLUMNS + " FROM as_orders WHERE customer_id=#{customerId} ORDER BY order_id")
    List<Order> findByCustomer(String customerId);
    @Select("SELECT " + COLUMNS + " FROM as_orders WHERE order_id=#{orderId} AND customer_id=#{customerId}")
    Optional<Order> findOwned(@Param("orderId") String orderId, @Param("customerId") String customerId);
    @Select("SELECT " + COLUMNS + " FROM as_orders WHERE order_id=#{orderId} AND customer_id=#{customerId} FOR UPDATE")
    Optional<Order> lockOwned(@Param("orderId") String orderId, @Param("customerId") String customerId);
}
