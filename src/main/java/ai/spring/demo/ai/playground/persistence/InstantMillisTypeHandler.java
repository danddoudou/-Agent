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

import java.sql.*;
import java.time.Instant;
import org.apache.ibatis.type.*;

/** 统一以 UTC 毫秒保存时间，避免 JVM、数据库会话时区不同造成草稿提前或延后过期。 */
@MappedTypes(Instant.class)
@MappedJdbcTypes(value = JdbcType.BIGINT, includeNullJdbcType = true)
public class InstantMillisTypeHandler extends BaseTypeHandler<Instant> {
    @Override public void setNonNullParameter(PreparedStatement statement, int index, Instant value, JdbcType type) throws SQLException {
        statement.setLong(index, value.toEpochMilli());
    }
    @Override public Instant getNullableResult(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column); return result.wasNull() ? null : Instant.ofEpochMilli(value);
    }
    @Override public Instant getNullableResult(ResultSet result, int column) throws SQLException {
        long value = result.getLong(column); return result.wasNull() ? null : Instant.ofEpochMilli(value);
    }
    @Override public Instant getNullableResult(CallableStatement statement, int column) throws SQLException {
        long value = statement.getLong(column); return statement.wasNull() ? null : Instant.ofEpochMilli(value);
    }
}
