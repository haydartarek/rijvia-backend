package com.readyroad.readyroadbackend.testsupport;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/**
 * One PostgreSQL container for the whole test JVM and a new database for each
 * Spring context, built by Flyway and checked by Hibernate.
 *
 * <p>Usage: {@code @ContextConfiguration(initializers = PostgresTestDatabase.class)}.
 * If the container cannot start, the context fails; there is no fallback to a
 * configured database.
 */
public class PostgresTestDatabase implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    public static final String DATABASE_PREFIX = "rijvia_test_";

    /** The shared container, for tests that run client tools inside it. */
    public static PostgreSQLContainer container() {
        return Container.INSTANCE;
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        PostgreSQLContainer postgres = container();
        String url = createDatabase();

        TestPropertyValues.of(
                "spring.datasource.url=" + url,
                "spring.datasource.username=" + postgres.getUsername(),
                "spring.datasource.password=" + postgres.getPassword(),
                "spring.datasource.driver-class-name=org.postgresql.Driver",
                "spring.datasource.hikari.maximum-pool-size=5",
                "spring.flyway.enabled=true",
                "spring.flyway.url=" + url,
                "spring.flyway.user=" + postgres.getUsername(),
                "spring.flyway.password=" + postgres.getPassword(),
                "spring.flyway.locations=classpath:db/migration-postgresql,classpath:db/testfixtures",
                "spring.jpa.hibernate.ddl-auto=validate",
                "spring.jpa.defer-datasource-initialization=false")
                .applyTo(context);
    }

    /** A new empty database in the shared container; returns its JDBC URL. */
    public static String createDatabase() {
        PostgreSQLContainer postgres = container();
        String name = DATABASE_PREFIX + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to create the test database " + name, exception);
        }
        return "jdbc:postgresql://%s:%d/%s".formatted(
                postgres.getHost(), postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), name);
    }

    /** Starts on first use; Testcontainers removes it when the JVM exits. */
    private static final class Container {
        private static final PostgreSQLContainer INSTANCE = start();

        private static PostgreSQLContainer start() {
            PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.6-alpine")
                    // Cached Spring contexts each keep a connection pool open.
                    .withCommand("postgres", "-c", "max_connections=300", "-c", "fsync=off");
            postgres.start();
            return postgres;
        }
    }
}
