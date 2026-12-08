package com.example.javaproject.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares the application's PostgreSQL connection pool explicitly instead of relying on Spring Boot's
 * DataSource auto-configuration.
 *
 * <p>Connection values still come from {@code spring.datasource.*} in {@code application.properties},
 * which reads them from environment variables or {@code .env}. Pool tuning is bound from
 * {@code spring.datasource.hikari.*}. Spring Boot's JPA, Flyway and transaction-manager
 * auto-configuration remain active and use this bean.
 */
@Configuration(proxyBeanMethods = false)
public class DatabaseConfiguration {

    /**
     * Creates the configuration.
     */
    public DatabaseConfiguration() {
    }

    /**
     * Builds the HikariCP connection pool used by JPA, Flyway and JDBC access.
     *
     * <p>When Spring Boot supplies {@link JdbcConnectionDetails} (for example, through the
     * Docker Compose integration during {@code bootRun}), those connection values take precedence over
     * the {@code spring.datasource.*} properties, as they do in the default auto-configuration.
     *
     * @param properties connection settings bound from {@code spring.datasource.*}
     * @param connectionDetails connection details supplied by a service-connection integration, if any
     * @return the pooled data source
     */
    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource dataSource(
            DataSourceProperties properties,
            ObjectProvider<JdbcConnectionDetails> connectionDetails
    ) {
        JdbcConnectionDetails details = connectionDetails.getIfAvailable();
        String url = details != null ? details.getJdbcUrl() : properties.determineUrl();
        String username = details != null ? details.getUsername() : properties.determineUsername();
        String password = details != null ? details.getPassword() : properties.determinePassword();

        return DataSourceBuilder.create(properties.getClassLoader())
                .type(HikariDataSource.class)
                .url(url)
                .username(username)
                .password(password)
                .build();
    }
}
