package com.runningcity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 스키마 파일이 두 벌 있다(백엔드 리소스, 배포용 exec). 한쪽만 고치면 새로 만든 DB와 코드가 어긋난다.
 */
class SchemaFilesTest {

    @Test
    @DisplayName("resources/runningcity.sql과 exec/runningcity.sql의 내용이 같다")
    void bothSchemaCopiesAreIdentical() throws IOException {
        Path inResources = Path.of("src/main/resources/runningcity.sql");
        Path inExec = Path.of("../exec/runningcity.sql");
        assumeTrue(Files.exists(inExec), "exec/runningcity.sql이 없는 체크아웃에서는 건너뛴다");

        assertThat(Files.readString(inExec)).isEqualTo(Files.readString(inResources));
    }
}
