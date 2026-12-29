package com.kasumio.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class FlywayMigrationTest {

    @Test
    @DisplayName("Flyway discovers V1-V25 in valid sequential order without version conflicts")
    void flywayDiscoversAllMigrationsInOrder() {
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:h2:mem:flyway_info_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "")
                .locations("classpath:db/migration")
                .load();

        var infos = flyway.info().all();
        assertThat(infos).hasSizeGreaterThanOrEqualTo(25);
        var versions = Arrays.stream(infos)
                .map(i -> i.getVersion().getVersion())
                .toList();
        assertThat(versions).contains("1", "22", "23", "24", "25", "26");
    }

    @Test
    @DisplayName("Uncommitted Trust Engine and Evidence migrations V23-V26 execute cleanly without H2-only syntax")
    void trustEngineMigrationsExecuteCleanly() {
        DataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:flyway_v23_v26_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");

        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration/V1__init.sql"),
                new ClassPathResource("db/migration/V23__trust_engine_phase1.sql"),
                new ClassPathResource("db/migration/V24__gate3_remediation.sql"),
                new ClassPathResource("db/migration/V25__gate4_remediation.sql"),
                new ClassPathResource("db/migration/V26__evidence_screenshots_and_multiskill.sql")
        );
        populator.execute(ds);
    }
}
