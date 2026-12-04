package com.yubi.bondengine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Layering rule: the pricing core is a pure library. It may not depend on Spring, the web/API layer,
 * or the evaluation tooling, so it can be embedded anywhere (a Kafka consumer, a batch job, a gRPC service).
 */
class ArchitectureTest {

    @Test
    @DisplayName("core.* has no imports of Spring, api.*, eval.* or batch.*")
    void coreIsFrameworkFree() throws IOException {
        Path core = Path.of("src/main/java/com/yubi/bondengine/core");
        assertTrue(Files.isDirectory(core), "run tests from the repository root");
        List<String> forbidden = List.of("import org.springframework", "import com.yubi.bondengine.api",
                "import com.yubi.bondengine.eval", "import com.yubi.bondengine.batch", "import jakarta");
        try (Stream<Path> files = Files.walk(core)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String src = Files.readString(f);
                for (String bad : forbidden) {
                    assertTrue(!src.contains(bad), f + " contains '" + bad + "'");
                }
            }
        }
    }
}
