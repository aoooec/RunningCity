package com.runningcity.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProductionSafeLoggingConfigurationTest {
    private final YamlPropertySourceLoader loader = new YamlPropertySourceLoader();

    @Test
    void baseConfigurationIsProductionSafeAndKeepsSecretBindingsExternal()
            throws IOException {
        List<PropertySource<?>> base = base();
        PropertySourcesPropertyResolver properties = resolver(base);

        assertEquals("false", properties.getProperty("spring.jpa.show-sql"));
        assertEquals("false", properties.getProperty(
                "spring.jpa.properties.hibernate.format_sql"
        ));
        assertEquals("INFO", properties.getProperty(
                "logging.level.org.springframework.web"
        ));
        assertEquals("INFO", properties.getProperty(
                "logging.level.org.springframework.data.redis"
        ));
        assertEquals("INFO", properties.getProperty(
                "logging.level.com.runningcity"
        ));
        assertEquals("${DB_URL}", raw(base, "spring.datasource.url"));
        assertEquals("${DB_USERNAME}", raw(
                base, "spring.datasource.username"
        ));
        assertEquals("${DB_PASSWORD}", raw(
                base, "spring.datasource.password"
        ));
        assertEquals("${JWT_SECRET_BASE64}", raw(
                base, "runningcity.auth.jwt.secret-base64"
        ));
        assertNull(properties.getProperty("spring.config.activate.on-profile"));
    }

    @Test
    void localDebugAndSqlOutputRequireExplicitLocalProfileDocument()
            throws IOException {
        List<PropertySource<?>> local = load("application-local.yml");
        PropertySourcesPropertyResolver localOnly = resolver(local);
        assertEquals("local", localOnly.getProperty(
                "spring.config.activate.on-profile"
        ));

        MutablePropertySources combined = new MutablePropertySources();
        base().forEach(combined::addLast);
        PropertySourcesPropertyResolver withoutLocal =
                new PropertySourcesPropertyResolver(combined);
        assertEquals("false", withoutLocal.getProperty("spring.jpa.show-sql"));
        assertEquals("INFO", withoutLocal.getProperty(
                "logging.level.com.runningcity"
        ));

        for (int index = local.size() - 1; index >= 0; index--) {
            combined.addFirst(local.get(index));
        }
        PropertySourcesPropertyResolver withLocal =
                new PropertySourcesPropertyResolver(combined);
        assertEquals("true", withLocal.getProperty("spring.jpa.show-sql"));
        assertEquals("true", withLocal.getProperty(
                "spring.jpa.properties.hibernate.format_sql"
        ));
        assertEquals("DEBUG", withLocal.getProperty(
                "logging.level.org.springframework.web"
        ));
        assertEquals("DEBUG", withLocal.getProperty(
                "logging.level.org.springframework.data.redis"
        ));
        assertEquals("DEBUG", withLocal.getProperty(
                "logging.level.com.runningcity"
        ));
        assertEquals("${DB_PASSWORD}", raw(
                base(), "spring.datasource.password"
        ));
    }

    @Test
    void springConfigDataActivatesLocalOverridesOnlyForTheLocalProfile() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer());

        runner.run(context -> {
            assertEquals("false", context.getEnvironment().getProperty(
                    "spring.jpa.show-sql"
            ));
            assertEquals("INFO", context.getEnvironment().getProperty(
                    "logging.level.com.runningcity"
            ));
        });

        runner.withPropertyValues("spring.profiles.active=local")
                .run(context -> {
                    assertEquals("true", context.getEnvironment().getProperty(
                            "spring.jpa.show-sql"
                    ));
                    assertEquals("DEBUG", context.getEnvironment().getProperty(
                            "logging.level.com.runningcity"
                    ));
                });
    }

    private List<PropertySource<?>> base() throws IOException {
        return load("application.yml");
    }

    private List<PropertySource<?>> load(String resource) throws IOException {
        return loader.load(resource, new ClassPathResource(resource));
    }

    private PropertySourcesPropertyResolver resolver(
            List<PropertySource<?>> sources
    ) {
        MutablePropertySources mutable = new MutablePropertySources();
        sources.forEach(mutable::addLast);
        return new PropertySourcesPropertyResolver(mutable);
    }

    private Object raw(List<PropertySource<?>> sources, String name) {
        return sources.stream()
                .map(source -> source.getProperty(name))
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(null);
    }
}
