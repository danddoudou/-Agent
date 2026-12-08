package ai.spring.demo.ai.playground.services;

import ai.spring.demo.ai.playground.persistence.*;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.time.*;

/** 所有破坏性清理只允许在专用测试数据库执行，绝不复用应用库。 */
public abstract class DatabaseTestSupport {
    protected AnnotationConfigApplicationContext context;
    protected TicketService service;
    protected OrderService orders;
    protected JdbcTemplate jdbc;
    protected TestClock clock;

    @BeforeEach
    public void databaseBeforeEach() throws Exception {
        context = openContext();
        jdbc = context.getBean(JdbcTemplate.class);
        clock = context.getBean(TestClock.class);
        for (String table : new String[]{"as_ticket_actions", "as_chat_sessions", "as_ticket_events", "as_tickets", "as_ticket_drafts", "as_conversation_state", "as_orders"}) {
            jdbc.update("DELETE FROM " + table);
        }
        try (var connection = context.getBean(DataSource.class).getConnection()) {
            ScriptUtils.executeSqlScript(connection, new org.springframework.core.io.support.EncodedResource(new ClassPathResource("db/migration/V2__seed_demo_orders_once.sql"), java.nio.charset.StandardCharsets.UTF_8));
        }
        service = context.getBean(TicketService.class);
        orders = context.getBean(OrderService.class);
    }

    @AfterEach
    public void databaseAfterEach() { if (context != null) context.close(); }

    protected AnnotationConfigApplicationContext openContext() {
        return new AnnotationConfigApplicationContext(DatabaseConfig.class);
    }

    @org.springframework.boot.test.context.TestConfiguration
    @EnableTransactionManagement(proxyTargetClass = true)
    @MapperScan(basePackageClasses = OrderMapper.class)
    public static class DatabaseConfig {
        @Bean(destroyMethod = "close")
        HikariDataSource dataSource() {
            String url = System.getenv("MYSQL_TEST_URL");
            if (url == null || !url.matches("jdbc:mysql://[^/]+/after_sales_agent_test_[A-Za-z0-9_]+(?:\\?.*)?")) {
                throw new IllegalStateException("Tests require a dedicated MYSQL_TEST_URL with after_sales_agent_test_ prefix");
            }
            HikariDataSource ds = new HikariDataSource();
            ds.setJdbcUrl(url);
            ds.setUsername(System.getenv().getOrDefault("MYSQL_USERNAME", "root"));
            ds.setPassword(System.getenv("MYSQL_PASSWORD"));
            ds.setMaximumPoolSize(8);
            ds.setConnectionTimeout(5000);
            return ds;
        }
        @Bean Flyway flyway(DataSource ds) {
            Flyway flyway = Flyway.configure().dataSource(ds).cleanDisabled(true).load();
            flyway.migrate(); return flyway;
        }
        @Bean @DependsOn("flyway") SqlSessionFactory sqlSessionFactory(DataSource ds) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(ds);
            var configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            configuration.setArgNameBasedConstructorAutoMapping(true);
            factory.setConfiguration(configuration);
            factory.setTypeHandlers(new InstantMillisTypeHandler());
            return factory.getObject();
        }
        @Bean PlatformTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean TestClock clock() { return new TestClock(); }
        @Bean TicketWorkflowService workflow(TicketWorkflowMapper mapper,AccountMapper accounts,TestClock clock) {return new TicketWorkflowService(mapper,accounts,clock);}
        @Bean OrderService orderService(OrderMapper mapper) { return new OrderService(mapper); }
        @Bean TicketService ticketService(OrderService orders, TicketMapper mapper, TestClock clock) { return new TicketService(orders, mapper, clock); }
    }

    public static final class TestClock extends Clock {
        public Instant now = Instant.now();
        public ZoneId getZone() { return ZoneId.of("Asia/Shanghai"); }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
        public void advance(Duration duration) { now = now.plus(duration); }
    }
}
