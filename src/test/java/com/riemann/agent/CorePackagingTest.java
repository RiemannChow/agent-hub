package com.riemann.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class CorePackagingTest {
    private static final Set<String> EXAMPLE_DIRECTORIES =
            Set.of("example", "examples", "demo", "demos");
    private static final Pattern EXAMPLE_FILE =
            Pattern.compile(
                    ".*(Demo|Example)\\.(java|class)|(?i)(.*[-_])?(demo|example)\\.(py|js|sh|sql)");

    @Test
    void examplesStayOutsideTheApplication() throws Exception {
        var output =
                RiemannAgentApplication.class.getProtectionDomain().getCodeSource().getLocation();
        // Check the compiled package layout as well as scripts and resources in the source tree.
        for (Path root : new Path[] {Path.of("src/main"), Path.of(output.toURI())}) {
            try (var paths = Files.walk(root)) {
                assertThat(
                                paths.filter(Files::isRegularFile)
                                        .map(root::relativize)
                                        .filter(CorePackagingTest::isExample)
                                        .toList())
                        .as(
                                "Move standalone examples from %s to example/<name>/ at the repository root",
                                root)
                        .isEmpty();
            }
        }
    }

    private static boolean isExample(Path path) {
        for (Path part : path) {
            if (EXAMPLE_DIRECTORIES.contains(part.toString())) return true;
        }
        return EXAMPLE_FILE.matcher(path.getFileName().toString()).matches();
    }
}
