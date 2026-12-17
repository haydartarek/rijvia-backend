package com.readyroad.readyroadbackend.repository;

import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("postgresql")
@ContextConfiguration(initializers = PostgresTestDatabase.class)
class PostgreSqlDatabasePortableRepositoryIntegrationTest
        extends AbstractDatabasePortableRepositoryIntegrationTest {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret-key",
                () -> "cG9ydGFiaWxpdHktdGVzdC1zZWNyZXQtcG9ydGFiaWxpdHktdGVzdC1zZWNyZXQ=");
        registry.add("readyroad.admin.default-password", () -> "Portability-Test-Only-2026!");
    }
}
