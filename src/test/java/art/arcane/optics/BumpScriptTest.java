package art.arcane.optics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisabledOnOs(OS.WINDOWS)
final class BumpScriptTest {
    private static final String RUNTIME = "src/main/java/art/arcane/optics/shared/SharedRuntime.java";
    private static final String README = "Release 1.2.3.9 added shapes.\n";
    private static final String CONSUMER = "org.gradle.parallel=true\nopticsVersion=%s\nvolmLibVersion=1.2.3.9\n";

    @TempDir
    Path workspace;

    @ParameterizedTest
    @ValueSource(strings = {"", "1.2.4", "1.2.3.10.1", "v1.2.3.10", "1.2.3.10-beta", "1.2.3.010", "01.2.3.10", "1.2.3.10\n", "1.2.3.9", "1.2.3.8", "1.1.9.99", "0.9.9.9"})
    void refusesAVersionThatIsNotFourNumbersOrNotHigher(String version) throws IOException, InterruptedException {
        Path optics = optics("Optics");
        Path adapt = consumer("Adapt", "1.2.3.9");

        assertNotEquals(0, bump(optics, version).exitCode());
        assertVersion("1.2.3.9", optics);
        assertConsumer("1.2.3.9", adapt);
    }

    @Test
    void standaloneCheckoutUpdatesTheRepositoriesBesideIt() throws IOException, InterruptedException {
        Path optics = optics("Optics");
        Path adapt = consumer("Adapt", "1.2.3.9");
        Path behind = consumer("Wormholes", "1.0.0.0");
        Path worktree = consumer(".worktrees", "1.2.3.9");
        Path build = consumer("build", "1.2.3.9");
        Path other = optics("OpticsCopy");
        Path unrelated = Files.createDirectories(workspace.resolve("Rift"));
        Files.writeString(unrelated.resolve("gradle.properties"), "volmLibVersion=1.2.3.9\n");

        Result result = bump(optics, "1.2.3.10");

        assertEquals(0, result.exitCode(), result.output());
        assertVersion("1.2.3.10", optics);
        assertConsumer("1.2.3.10", adapt);
        assertConsumer("1.2.3.10", behind);
        assertConsumer("1.2.3.9", worktree);
        assertConsumer("1.2.3.9", build);
        assertVersion("1.2.3.9", other);
        assertEquals("volmLibVersion=1.2.3.9\n", Files.readString(unrelated.resolve("gradle.properties")));
        assertTrue(result.output().contains("git tag 1.2.3.10\n"), result.output());
        assertTrue(result.output().contains("git push origin 1.2.3.10\n"), result.output());
    }

    @Test
    void submoduleUpdatesWormholesAndTheRepositoriesBesideIt() throws IOException, InterruptedException {
        Path wormholes = submoduleHost("Wormholes", "1.2.3.9");
        Path optics = optics("Wormholes/optics");
        Path adapt = consumer("Adapt", "1.2.3.9");
        Path nested = consumer("Wormholes/core", "1.2.3.9");

        Result result = bump(optics, "2.0.0.0");

        assertEquals(0, result.exitCode(), result.output());
        assertVersion("2.0.0.0", optics);
        assertConsumer("2.0.0.0", wormholes);
        assertConsumer("2.0.0.0", adapt);
        assertConsumer("1.2.3.9", nested);
    }

    @Test
    void worktreeOfWormholesLeavesTheOtherWorktreesAlone() throws IOException, InterruptedException {
        Path wormholes = submoduleHost(".worktrees/one", "1.2.3.9");
        Path optics = optics(".worktrees/one/optics");
        Path other = consumer(".worktrees/two", "1.2.3.9");

        Result result = bump(optics, "1.2.4.0");

        assertEquals(0, result.exitCode(), result.output());
        assertVersion("1.2.4.0", optics);
        assertConsumer("1.2.4.0", wormholes);
        assertConsumer("1.2.3.9", other);
    }

    @Test
    void worktreeOfOpticsWritesOnlyItsOwnVersion() throws IOException, InterruptedException {
        Path optics = optics("Optics/.worktrees/a");
        Path other = optics("Optics/.worktrees/b");
        Path adapt = consumer("Optics/.worktrees/Adapt", "1.2.3.9");

        Result result = bump(optics, "1.2.4.0");

        assertEquals(0, result.exitCode(), result.output());
        assertVersion("1.2.4.0", optics);
        assertVersion("1.2.3.9", other);
        assertConsumer("1.2.3.9", adapt);
        assertEquals(1, result.output().lines().filter((String line) -> line.startsWith("note: ")).count(), result.output());
    }

    @Test
    void leavesLinkedAndGeneratedFoldersAlone() throws IOException, InterruptedException {
        Path optics = optics("Optics");
        Path modules = consumer("node_modules", "1.2.3.9");
        Path target = consumer("elsewhere/Adapt", "1.2.3.9");
        Files.createSymbolicLink(workspace.resolve("Linked"), target);

        Result result = bump(optics, "1.2.4.0");

        assertEquals(0, result.exitCode(), result.output());
        assertConsumer("1.2.3.9", modules);
        assertConsumer("1.2.3.9", target);
    }

    @ParameterizedTest
    @ValueSource(strings = {"master-SNAPSHOT", "", "1.2.3", "1.2.3.09", "1.2.3.9-beta"})
    void warnsAboutAValueThatIsNotFourNumbersAndLeavesItAlone(String value) throws IOException, InterruptedException {
        Path wormholes = submoduleHost("Wormholes", value);
        Path optics = optics("Wormholes/optics");
        Path adapt = consumer("Adapt", value);

        Result result = bump(optics, "1.2.4.0");

        assertEquals(0, result.exitCode(), result.output());
        assertVersion("1.2.4.0", optics);
        assertConsumer(value, wormholes);
        assertConsumer(value, adapt);
        assertWarnings(result, "'" + value + "'", "/Wormholes/gradle.properties", "/Adapt/gradle.properties");
    }

    @Test
    void warnsAboutAHigherVersionAndLeavesItAlone() throws IOException, InterruptedException {
        Path wormholes = submoduleHost("Wormholes", "1.2.4.10");
        Path optics = optics("Wormholes/optics");
        Path adapt = consumer("Adapt", "1.2.4.10");
        Path same = consumer("Same", "1.2.4.9");

        Result result = bump(optics, "1.2.4.9");

        assertEquals(0, result.exitCode(), result.output());
        assertVersion("1.2.4.9", optics);
        assertConsumer("1.2.4.10", wormholes);
        assertConsumer("1.2.4.10", adapt);
        assertConsumer("1.2.4.9", same);
        assertWarnings(result, "1.2.4.10", "/Wormholes/gradle.properties", "/Adapt/gradle.properties");
    }

    @Test
    void keepsBytesThatAreNotUtf8() throws IOException, InterruptedException {
        String content = "author=Andr\u00e9\nopticsVersion=%s\nlast=\u00fc";
        Path optics = optics("Optics");
        Path properties = consumer("Adapt", "1.2.3.9").resolve("gradle.properties");
        Files.writeString(properties, content.formatted("1.2.3.9"), StandardCharsets.ISO_8859_1);

        Result result = bump(optics, "1.2.4.0", Map.of("LC_ALL", "en_US.UTF-8"));

        assertEquals(0, result.exitCode(), result.output());
        assertEquals(content.formatted("1.2.4.0"), Files.readString(properties, StandardCharsets.ISO_8859_1));
    }

    @Test
    void keepsCrlfLineEndings() throws IOException, InterruptedException {
        Path optics = optics("Optics");
        Path adapt = consumer("Adapt", "1.2.3.9");
        List<Path> files = List.of(optics.resolve("gradle.properties"), optics.resolve(RUNTIME), adapt.resolve("gradle.properties"));
        for (Path file : files) {
            Files.writeString(file, Files.readString(file).replace("\n", "\r\n"));
        }

        Result result = bump(optics, "1.2.4.0");

        assertEquals(0, result.exitCode(), result.output());
        for (Path file : files) {
            String content = Files.readString(file);
            assertEquals(content.replace("\r\n", "\n").replace("\n", "\r\n"), content);
            Files.writeString(file, content.replace("\r\n", "\n"));
        }
        assertVersion("1.2.4.0", optics);
        assertConsumer("1.2.4.0", adapt);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void stopsWhenARewriteFailsAndCanBeRepeated(int exitCode) throws IOException, InterruptedException {
        Path optics = optics("Optics");
        Path adapt = consumer("Adapt", "1.2.3.9");
        Path wormholes = consumer("Wormholes", "1.2.3.9");

        Result failed = bump(optics, "1.2.4.0", brokenSed("/Wormholes/gradle.properties", exitCode));

        assertStopped(failed, "/Wormholes/gradle.properties");
        assertVersion("1.2.3.9", optics);
        assertConsumer("1.2.4.0", adapt);
        assertConsumer("1.2.3.9", wormholes);

        Result ownFileFailed = bump(optics, "1.2.4.0", brokenSed("/Optics/gradle.properties", exitCode));

        assertStopped(ownFileFailed, "/Optics/gradle.properties");
        assertEquals("opticsVersion=1.2.3.9\n", Files.readString(optics.resolve("gradle.properties")));
        assertConsumer("1.2.4.0", wormholes);

        Result repeated = bump(optics, "1.2.4.0");

        assertEquals(0, repeated.exitCode(), repeated.output());
        assertVersion("1.2.4.0", optics);
    }

    private Path optics(String path) throws IOException {
        Path directory = Files.createDirectories(workspace.resolve(path));
        Files.copy(Path.of("bump.sh"), directory.resolve("bump.sh"), StandardCopyOption.COPY_ATTRIBUTES);
        Files.writeString(directory.resolve("gradle.properties"), "opticsVersion=1.2.3.9\n");
        Files.writeString(directory.resolve("README.md"), README);
        Path runtime = directory.resolve(RUNTIME);
        Files.createDirectories(runtime.getParent());
        Files.writeString(runtime, "    public static final String VERSION = \"1.2.3.9\";\n    public static final String PROPERTY = \"v1\";\n");
        return directory;
    }

    private Path consumer(String path, String version) throws IOException {
        Path directory = Files.createDirectories(workspace.resolve(path));
        Files.writeString(directory.resolve("gradle.properties"), CONSUMER.formatted(version));
        return directory;
    }

    private Path submoduleHost(String path, String version) throws IOException {
        Path directory = consumer(path, version);
        Files.writeString(directory.resolve(".gitmodules"), "[submodule \"optics\"]\n\tpath = optics\n");
        return directory;
    }

    private Map<String, String> brokenSed(String file, int exitCode) throws IOException {
        Path sed = Files.createDirectories(workspace.resolve("bin")).resolve("sed");
        Files.writeString(sed, """
            #!/bin/bash
            [[ $1 != -n && $* == *%s ]] && exit %d
            exec /usr/bin/sed "$@"
            """.formatted(file, exitCode));
        assertTrue(sed.toFile().setExecutable(true));
        return Map.of("PATH", sed.getParent() + ":" + System.getenv("PATH"));
    }

    private static void assertStopped(Result result, String file) {
        assertEquals(1, result.exitCode(), result.output());
        assertTrue(result.output().contains(file + " could not be rewritten"), result.output());
        assertFalse(result.output().contains("git tag"), result.output());
    }

    private static void assertWarnings(Result result, String value, String... files) {
        List<String> warnings = result.output().lines().filter((String line) -> line.startsWith("warning: ")).toList();
        assertEquals(files.length, warnings.size(), result.output());
        for (int index = 0; index < files.length; index++) {
            assertTrue(warnings.get(index).contains(files[index]), result.output());
            assertTrue(warnings.get(index).contains(value), result.output());
        }
    }

    private static void assertConsumer(String version, Path directory) throws IOException {
        assertEquals(CONSUMER.formatted(version), Files.readString(directory.resolve("gradle.properties")));
    }

    private static void assertVersion(String version, Path directory) throws IOException {
        assertEquals("opticsVersion=" + version + "\n", Files.readString(directory.resolve("gradle.properties")));
        assertEquals(README, Files.readString(directory.resolve("README.md")));
        assertEquals("    public static final String VERSION = \"" + version + "\";\n    public static final String PROPERTY = \"v1\";\n",
            Files.readString(directory.resolve(RUNTIME)));
    }

    private static Result bump(Path optics, String version) throws IOException, InterruptedException {
        return bump(optics, version, Map.of());
    }

    private static Result bump(Path optics, String version, Map<String, String> environment) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(optics.resolve("bump.sh").toString(), version).redirectErrorStream(true);
        builder.environment().putAll(environment);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(process.waitFor(), output);
    }

    private record Result(int exitCode, String output) {
    }
}
