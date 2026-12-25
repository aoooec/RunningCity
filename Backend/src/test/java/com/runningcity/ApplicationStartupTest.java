package com.runningcity;

import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 앱 전체가 기동하는지 확인한다. 다른 테스트는 필요한 빈만 올리기 때문에
 * 빈 이름 중복이나 주입 누락 같은 문제를 잡지 못한다.
 * Redis와 외부 AI 호출은 기동할 때 연결하지 않으므로 가짜 주소를 준다.
 */
@SpringBootTest(properties = {
        "spring.jpa.show-sql=false",
        "logging.level.com.runningcity=INFO",
        "logging.level.org.springframework.web=INFO",
        "logging.level.org.springframework.data.redis=INFO"
})
class ApplicationStartupTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", () -> PostgresIntegrationTest.postgres().getJdbcUrl());
        registry.add("DB_USERNAME", () -> PostgresIntegrationTest.postgres().getUsername());
        registry.add("DB_PASSWORD", () -> PostgresIntegrationTest.postgres().getPassword());
        registry.add("REDIS_HOST", () -> "127.0.0.1");
        registry.add("REDIS_PORT", () -> "1");
        registry.add("REDIS_PASSWORD", () -> "");
        registry.add("GMS_API_KEY", () -> "test-dummy-key");
        registry.add("GMS_BASE_URL", () -> "http://127.0.0.1:9");
        registry.add("GMS_PATH_OPENAI", () -> "v1/chat/completions");
    }

    @Autowired
    ApplicationContext context;

    @Test
    @DisplayName("앱 전체가 기동하고 시계 빈은 하나다")
    void contextLoads() {
        assertThat(context.getBeansOfType(Clock.class)).hasSize(1);
    }
}
