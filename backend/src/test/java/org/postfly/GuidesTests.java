package org.postfly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Every guide in {@code docs/} starts with its title and a description, for the site that publishes
 * the guides, and then with its heading, for whoever reads it on GitHub. The heading is the title.
 */
class GuidesTests {

    private static final Path DOCS = Path.of("..", "docs");
    private static final Path README = Path.of("..", "README.md");
    private static final Path CHANGELOG = Path.of("..", "CHANGELOG.md");
    private static final Path POM = Path.of("pom.xml");

    /** The words of a note that marks what main has and no release has yet. */
    private static final String COMING = "Coming in the next release";

    /** About as much as a search engine shows of a page. */
    private static final int LONGEST_DESCRIPTION = 160;

    @Test
    void everyGuideStartsWithItsTitleAndADescription() throws IOException {
        List<String> titles = new ArrayList<>();
        for (Path guide : guides()) {
            String text = Files.readString(guide);
            String name = nameOf(guide);
            assertThat(text).as(name).startsWith("---\n");
            int end = text.indexOf("\n---\n", 3);
            assertThat(end).as("%s has an end of its front matter", name).isPositive();

            Map<String, Object> front = yaml(text.substring(4, end));

            assertThat(front).as(name).containsOnlyKeys("title", "description");
            assertThat(front.values()).as(name).allMatch(String.class::isInstance);
            String title = (String) front.get("title");
            String description = (String) front.get("description");
            assertThat(text.substring(end + 5)).as(name).startsWith("\n# " + title + "\n");
            assertThat(description)
                    .as("the description of %s", name)
                    .endsWith(".")
                    .hasSizeLessThanOrEqualTo(LONGEST_DESCRIPTION);
            titles.add(title);
        }

        assertThat(titles).as("a title for each guide").doesNotHaveDuplicates();
        assertThat(titles)
                .contains(
                        "Quickstart",
                        "Configuration",
                        "Providers",
                        "Security",
                        "Backup and upgrade");
    }

    /** The README lists every guide in its table, by its title, with what it is about. */
    @Test
    void readmeListsEveryGuideByItsTitle() throws IOException {
        String readme = Files.readString(README);
        List<String> listed = new ArrayList<>();
        for (Path guide : guides()) {
            String text = Files.readString(guide);
            String title =
                    (String) yaml(text.substring(4, text.indexOf("\n---\n", 3))).get("title");
            String name = nameOf(guide);

            assertThat(readme)
                    .as("the README lists %s", name)
                    .containsPattern(
                            "\n\\| \\["
                                    + Pattern.quote(title)
                                    + "\\]\\(docs/"
                                    + Pattern.quote(name)
                                    + "\\) +\\| [^|\n]+\\. +\\|\n");
            listed.add(name);
        }

        assertThat(readme.split("\\]\\(docs/[\\w/-]+\\.md\\) +\\|", -1))
                .as("a row for each guide, and no other")
                .hasSize(listed.size() + 1);
    }

    /**
     * The site publishes the guides from main, also what no release has yet. A guide marks that
     * with a note of GitHub's Markdown, which the site shows as a callout: {@code > [!NOTE]}, then
     * {@code > Coming in the next release: ...}. The pull request of the release, which writes its
     * notes under the version that the pom has next, takes the notes away, because what they mark
     * is in that release.
     */
    @Test
    void marksWhatIsNotReleasedUntilTheRelease() throws IOException {
        Matcher next =
                Pattern.compile("<revision>(.+)-SNAPSHOT</revision>")
                        .matcher(Files.readString(POM));
        Matcher newest =
                Pattern.compile("\n## \\[([^\\]]+)\\]").matcher(Files.readString(CHANGELOG));
        assertThat(next.find()).as("the next version, in the pom").isTrue();
        assertThat(newest.find()).as("the newest release, in the changelog").isTrue();
        boolean released = newest.group(1).equals(next.group(1));

        for (Path guide : guides()) {
            assertThat(unreleasedProblems(Files.readString(guide), released))
                    .as(nameOf(guide))
                    .isEmpty();
        }
    }

    @Test
    void takesANoteOfWhatIsNotReleased() {
        String guide = "# Filters\n\n> [!NOTE]\n> " + COMING + ": rules on the query.\n\nText.\n";

        assertThat(unreleasedProblems(guide, false)).isEmpty();
        assertThat(unreleasedProblems(guide, true))
                .containsExactly(
                        "A note says \"" + COMING + "\", and the release has what it marks.");
    }

    @Test
    void takesTheMarkInANoteAlone() {
        assertThat(unreleasedProblems("# Filters\n\n" + COMING + ": rules.\n", false))
                .containsExactly(
                        "\"" + COMING + "\" starts a line of a note, after \"> [!NOTE]\".");
        assertThat(unreleasedProblems("> [!WARNING]\n> " + COMING + ": rules.\n", false))
                .hasSize(1);
        assertThat(unreleasedProblems("> [!NOTE]\n> Rules, " + COMING.toLowerCase() + ".\n", false))
                .hasSize(1);
    }

    /**
     * What is wrong with the notes of a guide that mark what is not released: a mark outside a
     * note, and every mark once the release that has what it marks is under way.
     */
    private static List<String> unreleasedProblems(String guide, boolean released) {
        List<String> problems = new ArrayList<>();
        List<String> lines = guide.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).toLowerCase().contains(COMING.toLowerCase())) {
                continue;
            }
            boolean inNote =
                    lines.get(i).startsWith("> " + COMING)
                            && i > 0
                            && lines.get(i - 1).equals("> [!NOTE]");
            if (!inNote) {
                problems.add("\"" + COMING + "\" starts a line of a note, after \"> [!NOTE]\".");
            } else if (released) {
                problems.add("A note says \"" + COMING + "\", and the release has what it marks.");
            }
        }
        return problems;
    }

    private static List<Path> guides() throws IOException {
        assumeTrue(Files.exists(DOCS), "the docs are not next to the backend");
        try (Stream<Path> docs = Files.walk(DOCS)) {
            return docs.filter(page -> page.toString().endsWith(".md")).sorted().toList();
        }
    }

    /** The name of a guide, in a folder of docs/ if it is in one: {@code agents/mcp.md}. */
    private static String nameOf(Path guide) {
        return DOCS.relativize(guide).toString().replace(File.separatorChar, '/');
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> yaml(String text) {
        Object read = new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
        assertThat(read).as("front matter with fields").isInstanceOf(Map.class);
        return (Map<String, Object>) read;
    }
}
