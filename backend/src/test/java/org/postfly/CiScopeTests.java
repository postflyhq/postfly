package org.postfly;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Which jobs of CI a pull request runs. A pull request that changes the website alone leaves out
 * the backend, the end-to-end tests and the image, and one that changes the backend alone leaves
 * out the tasks of the website ({@code .github/scripts/ci-scope.sh}).
 *
 * <p>A job that is left out counts as passed for the checks that main requires. So the script
 * answers "everything" for every file that more than one part reads, and a job runs whenever the
 * scope does not leave it out, also when the scope could not be told.
 */
class CiScopeTests {

    private static final Path ROOT = Path.of("..");
    private static final Path SCRIPT = ROOT.resolve(".github/scripts/ci-scope.sh");
    private static final Path CI = ROOT.resolve(".github/workflows/ci.yml");

    /**
     * A path into the folder of the website, as a test of the backend names it from the root
     * ({@code apps/www/README.md}) or a test of the web app from its own folder ({@code
     * ../www/README.md}). What comes after the folder is the first group.
     */
    private static final Pattern WEBSITE_PATH =
            Pattern.compile("(?:apps|\\.\\.)/www/([\\w./\\[\\]-]*[\\w/\\]])");

    @Test
    void tellsTheWebsiteAlone() throws Exception {
        assertThat(scopeOf("apps/www/app/page.tsx\napps/www/components/home/hero.tsx\n"))
                .isEqualTo("website");
    }

    @Test
    void tellsTheBackendAlone() throws Exception {
        assertThat(scopeOf("backend/pom.xml\nbackend/src/main/java/org/postfly/Postfly.java\n"))
                .isEqualTo("backend");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "apps/www/app/page.tsx\nbackend/pom.xml\n",
                "apps/www/README.md\n",
                "apps/www/package.json\napps/www/app/page.tsx\n",
                "apps/web/lib/api/openapi.json\n",
                "docs/quickstart.md\n",
                "README.md\n",
                "design/website-reference/index.html\n",
                "brand/postfly-mark.svg\n",
                "pnpm-lock.yaml\n",
                ".github/workflows/ci.yml\n",
                "",
            })
    void runsEverythingForAnyOtherChange(String files) throws Exception {
        assertThat(scopeOf(files)).isEqualTo("everything");
    }

    @Test
    void readsTheLastFileWithoutALineBreakAfterIt() throws Exception {
        assertThat(scopeOf("apps/www/app/page.tsx\nbackend/pom.xml")).isEqualTo("everything");
    }

    /**
     * What the tests of the backend and the web app read of the website changes everything, or a
     * change of the website alone would leave those tests out. The website reads nothing of the
     * backend, which {@code apps/www/app/deploy.test.ts} holds it to.
     */
    @Test
    void runsEverythingForTheFilesOfTheWebsiteThatOtherPartsRead() throws Exception {
        Path web = ROOT.resolve("apps/web");
        assumeTrue(Files.exists(web), "the web app is not next to the backend");
        List<Path> files = new ArrayList<>(filesIn(Path.of("src/test")));
        for (String folder : List.of("app", "components", "e2e", "lib")) {
            files.addAll(filesIn(web.resolve(folder)));
        }
        TreeSet<String> read = new TreeSet<>();
        for (Path file : files) {
            // This test names files of the website that only the website reads.
            if (file.endsWith("CiScopeTests.java")) {
                continue;
            }
            Matcher path = WEBSITE_PATH.matcher(Files.readString(file));
            while (path.find()) {
                read.add("apps/www/" + path.group(1));
            }
        }

        assertThat(read)
                .as("found what the tests read")
                .contains("apps/www/README.md", "apps/www/package.json");
        for (String path : read) {
            assertThat(scopeOf(path + "\n")).as(path).isEqualTo("everything");
        }
    }

    /**
     * A pull request runs every job that the checks of main require, so that none is pending
     * forever, and each job leaves itself out by the scope alone.
     */
    @Test
    void runsEveryJobUnlessTheScopeLeavesItOut() throws IOException {
        Map<String, Object> workflow = yaml(Files.readString(CI));
        Map<String, Object> jobs = map(workflow.get("jobs"));

        Object pullRequest = triggers(workflow).get("pull_request");
        assertThat(pullRequest == null ? Map.of() : map(pullRequest))
                .as("no filter of paths for the whole workflow")
                .doesNotContainKeys("paths", "paths-ignore");
        assertThat(run(map(jobs.get("changes")), "scope"))
                .contains("git diff --name-only HEAD^1 HEAD | .github/scripts/ci-scope.sh");
        for (Map.Entry<String, Object> entry : jobs.entrySet()) {
            if (entry.getKey().equals("changes")) {
                continue;
            }
            Map<String, Object> job = map(entry.getValue());
            assertThat(needs(job)).as(entry.getKey()).contains("changes");
            assertThat(String.valueOf(job.get("if")))
                    .as(entry.getKey() + " runs also when the scope is missing")
                    .startsWith("${{ !cancelled()")
                    .doesNotContain("success()")
                    .doesNotContain("scope == ");
            for (Object step : list(job.get("steps"))) {
                Object condition = map(step).get("if");
                if (condition != null && condition.toString().contains("SCOPE")) {
                    assertThat(condition.toString()).as(entry.getKey()).contains("SCOPE != ");
                }
            }
        }
        for (String job : List.of("backend", "e2e", "docker")) {
            assertThat(String.valueOf(map(jobs.get(job)).get("if")))
                    .as(job)
                    .contains("needs.changes.outputs.scope != 'website'");
        }
    }

    private static String scopeOf(String files) throws IOException, InterruptedException {
        Process process =
                new ProcessBuilder("bash", SCRIPT.toString()).redirectErrorStream(true).start();
        try (OutputStream in = process.getOutputStream()) {
            in.write(files.getBytes(UTF_8));
        }
        String output = new String(process.getInputStream().readAllBytes(), UTF_8).strip();
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("the script ends").isTrue();
        assertThat(process.exitValue()).as(output).isZero();
        assertThat(output).startsWith("scope=");
        return output.substring("scope=".length());
    }

    private static List<Path> filesIn(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> file.toString().matches(".*\\.(java|ts|tsx)$"))
                    .toList();
        }
    }

    private static List<String> needs(Map<String, Object> job) {
        Object needs = job.get("needs");
        List<String> names = new ArrayList<>();
        if (needs instanceof List<?> list) {
            list.forEach(name -> names.add(name.toString()));
        } else if (needs != null) {
            names.add(needs.toString());
        }
        return names;
    }

    /** What the step of the job with that id runs. */
    private static String run(Map<String, Object> job, String id) {
        for (Object step : list(job.get("steps"))) {
            if (id.equals(map(step).get("id"))) {
                return map(step).get("run").toString();
            }
        }
        throw new AssertionError("No step has the id " + id);
    }

    /** What starts a workflow. YAML 1.1 reads the key {@code on} as {@code true}. */
    private static Map<String, Object> triggers(Map<String, Object> workflow) {
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) workflow).entrySet()) {
            if (Boolean.TRUE.equals(entry.getKey()) || "on".equals(entry.getKey())) {
                return map(entry.getValue());
            }
        }
        throw new AssertionError("The workflow says nothing about what starts it");
    }

    private static Map<String, Object> yaml(String text) {
        return map(new Yaml(new SafeConstructor(new LoaderOptions())).load(text));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object node) {
        assertThat(node).as("a part of the file that has fields").isInstanceOf(Map.class);
        return (Map<String, Object>) node;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object node) {
        assertThat(node).as("a part of the file that is a list").isInstanceOf(List.class);
        return (List<Object>) node;
    }
}
