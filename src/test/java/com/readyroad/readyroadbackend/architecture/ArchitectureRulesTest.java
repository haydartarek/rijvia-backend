package com.readyroad.readyroadbackend.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Enforces rules 1 to 4 of docs/architecture/rules.md. */
class ArchitectureRulesTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration-postgresql");
    private static final Path CHECKSUMS = Path.of("src/test/resources/architecture/migration-checksums.txt");

    @Test
    void appliedMigrationsNeverChange() throws Exception {
        Map<String, String> actual = new TreeMap<>();
        for (Path file : files(MIGRATIONS, ".sql")) {
            // Line endings differ between Windows and CI checkouts.
            byte[] content = Files.readString(file).replace("\r", "").getBytes(StandardCharsets.UTF_8);
            actual.put(file.getFileName().toString(),
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)));
        }
        Map<String, String> recorded = new TreeMap<>();
        for (String line : Files.readAllLines(CHECKSUMS)) {
            String[] parts = line.split("  ", 2);
            recorded.put(parts[1], parts[0]);
        }
        assertThat(actual)
                .as("Never edit an applied migration. For a NEW one, add '<sha256>  <file>' to %s", CHECKSUMS)
                .containsExactlyInAnyOrderEntriesOf(recorded);
    }

    @Test
    void hibernateNeverWritesTheSchema() throws IOException {
        Pattern setting = Pattern.compile("ddl-auto\\s*[:=]\\s*(\\S+)");
        for (Path file : files(Path.of("src/main/resources"), ".yml", ".properties")) {
            setting.matcher(Files.readString(file)).results()
                    .forEach(match -> assertThat(match.group(1)).as(file.toString()).isIn("validate", "none"));
        }
    }

    @Test
    void postgresqlIsTheOnlyDatabase() throws IOException {
        assertThat(Files.readString(Path.of("pom.xml"))).doesNotContain(
                "<artifactId>h2</artifactId>", "<artifactId>mysql-connector", "<artifactId>flyway-mysql</artifactId>",
                "<artifactId>mariadb");
    }

    @Test
    void testsUseThePinnedPostgresImage() throws IOException {
        Pattern image = Pattern.compile("\"(postgres:[^\"]+)\"");
        for (Path file : files(Path.of("src/test/java"), ".java")) {
            image.matcher(Files.readString(file)).results()
                    .forEach(match -> assertThat(match.group(1)).as(file.toString()).isEqualTo("postgres:17.6-alpine"));
        }
    }

    private static List<Path> files(Path root, String... suffixes) throws IOException {
        try (var paths = Files.walk(root)) {
            List<Path> found = paths.filter(Files::isRegularFile)
                    .filter(path -> List.of(suffixes).stream().anyMatch(path.toString()::endsWith))
                    .toList();
            assertThat(found).as("No %s files under %s", List.of(suffixes), root).isNotEmpty();
            return found;
        }
    }
}
