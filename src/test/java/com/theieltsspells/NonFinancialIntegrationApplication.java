package com.theieltsspells;

import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableAsync;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Set;

/** Test-only boot application: no billing components, entities, repositories or scheduling. */
@Configuration(proxyBeanMethods = false)
@TestComponent
@EnableAutoConfiguration
@EnableAsync
@ComponentScan(basePackages = "com.theieltsspells", excludeFilters = {
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
        @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = TestComponent.class),
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = IeltsCenterApplication.class),
        @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com\\.theieltsspells\\.billing\\..*")
})
@EntityScan(basePackages = {
        "com.theieltsspells.academic", "com.theieltsspells.admissions", "com.theieltsspells.assignment",
        "com.theieltsspells.attendance", "com.theieltsspells.audit", "com.theieltsspells.cms",
        "com.theieltsspells.curriculum", "com.theieltsspells.identity", "com.theieltsspells.learninglibrary",
        "com.theieltsspells.notification", "com.theieltsspells.progress", "com.theieltsspells.testing",
        "com.theieltsspells.writingevaluation", "org.springframework.modulith.events.jpa"
})
@EnableJpaRepositories(basePackages = "com.theieltsspells", excludeFilters =
        @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com\\.theieltsspells\\.billing\\..*"))
public class NonFinancialIntegrationApplication {
    private static final Set<Integer> EXCLUDED_MIGRATIONS = Set.of(35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 87);

    @Bean
    static org.springframework.beans.factory.config.BeanFactoryPostProcessor disableAutomaticSchedulingInIsolatedTests() {
        return factory -> {
            // Boot may discover @EnableScheduling even with spring.task.scheduling.enabled=false.
            // Keep real workers; tests drive their durable claims explicitly, without concurrent polling.
            String processor="org.springframework.context.annotation.internalScheduledAnnotationProcessor";
            if(factory instanceof org.springframework.beans.factory.support.BeanDefinitionRegistry registry
                    && registry.containsBeanDefinition(processor))registry.removeBeanDefinition(processor);
        };
    }

    @Bean
    FlywayMigrationStrategy nonFinancialMigrations() {
        return original -> {
            try {
                Path source = Path.of("src/main/resources/db/migration");
                Path target = Files.createTempDirectory("ielts-nonfinancial-migrations-");
                var included = new ArrayList<String>();
                var excluded = new ArrayList<String>();
                try (var files = Files.list(source)) {
                    for (Path file : files.sorted().toList()) {
                        String name = file.getFileName().toString();
                        if (!name.endsWith(".sql")) continue;
                        if (name.matches("V[0-9]+__.*")
                                && EXCLUDED_MIGRATIONS.contains(Integer.parseInt(name.substring(1, name.indexOf("__"))))) {
                            excluded.add(name);
                            continue;
                        }
                        Files.copy(file, target.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                        included.add(name);
                    }
                }
                if (excluded.size() != EXCLUDED_MIGRATIONS.size()) {
                    throw new IllegalStateException("Financial migration exclusion list must be reviewed");
                }
                System.out.println("NONFINANCIAL_SCOPE excluded=" + excluded + "; included=" + included.size());
                // Copy unchanged nonfinancial SQL; never edit an application migration.
                Flyway.configure().configuration(original.getConfiguration())
                        .locations("filesystem:" + target.toAbsolutePath().toString().replace('\\', '/'))
                        .load().migrate();
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Cannot prepare isolated integration schema", e);
            }
        };
    }

    @Bean
    ApplicationRunner verifyFinancialTablesAbsent(JdbcTemplate jdbc,org.springframework.context.ApplicationContext context) {
        return args -> {
            var tables = jdbc.queryForList("""
                    select tablename from pg_tables where schemaname='public'
                      and (tablename like 'billing_%' or tablename like '%invoice%'
                        or tablename in ('orders','payment_transactions','bank_accounts'))
                    """, String.class);
            if (!tables.isEmpty()) throw new IllegalStateException("Financial tables present in isolated test DB: " + tables);
            if(context.containsBean("org.springframework.context.annotation.internalScheduledAnnotationProcessor"))
                throw new IllegalStateException("Automatic scheduling must be disabled in the isolated integration harness");
            System.out.println("NONFINANCIAL_SCOPE financial_tables=0; billing_components_excluded=true; scheduling_enabled=false");
        };
    }
}
