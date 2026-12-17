package com.readyroad.readyroadbackend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import org.springframework.test.context.ContextConfiguration;

@SpringBootTest
@ActiveProfiles("test")
@ContextConfiguration(initializers = PostgresTestDatabase.class)
class ReadyroadApplicationIntegrationTest {

    @Test
    void contextLoads() {
    }

}
