package io.github.sye1321.paylab;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "paylab.webhook.signing-secret=test-secret"
})
class PaylabApplicationTests {

    @MockBean
    private DataSource dataSource;

    @MockBean
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private PlatformTransactionManager transactionManager;

    @Test
    void contextLoads() {
    }
}

