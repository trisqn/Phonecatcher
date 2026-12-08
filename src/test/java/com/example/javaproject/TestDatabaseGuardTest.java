package com.example.javaproject;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the test-only safety net in {@code src/test/resources/config/application.properties}:
 * a test that does not extend {@link PostgresIntegrationTestBase} must not resolve the database
 * address from the environment, where it could point at a real (for example production) database.
 *
 * <p>Loads the application's configuration files exactly as Spring Boot does, without starting the
 * application or a database, so it runs without Docker.
 */
@SpringJUnitConfig
@ContextConfiguration(
        classes = TestDatabaseGuardTest.NoBeans.class,
        initializers = ConfigDataApplicationContextInitializer.class
)
class TestDatabaseGuardTest {

    @Autowired
    private Environment environment;

    @Test
    void testsWithoutTestcontainersResolveAnUnreachableDatabaseAddress() {
        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://no-test-database.invalid:5432/extend-PostgresIntegrationTestBase");
    }

    @Test
    void testsWithoutTestcontainersDoNotPickUpDatabaseCredentialsFromEnvironment() {
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("no-test-database-user");
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("no-test-database-password");
    }

    @Test
    void guardOnlyReplacesDatabaseSettingsAndKeepsTheRestOfTheMainConfiguration() {
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(environment.getProperty("app.cors.allowed-origins")).isNotBlank();
    }

    @Configuration(proxyBeanMethods = false)
    static class NoBeans {
    }
}
