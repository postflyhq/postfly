package org.postfly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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
 * The skills for coding agents in {@code skills/}, in the format of Agent Skills
 * (agentskills.io/specification): a folder for each, with a {@code SKILL.md} that starts with its
 * name and what it is for. A skill is installed by itself, away from the repository, so it links
 * its own files, and the guides and the files of the repository by their addresses on the web.
 */
class SkillsTests {

    private static final Path SKILLS = Path.of("..", "skills");

    private static final Path DOCS = Path.of("..", "docs");

    /** The fields of the front matter that the format knows. */
    private static final List<String> FIELDS =
            List.of("name", "description", "license", "compatibility", "metadata", "allowed-tools");

    private static final Pattern NAME = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    private static final Pattern LINK = Pattern.compile("\\]\\(([^)\\s]+)\\)");

    /** A guide on the website, with a heading of it or none. */
    private static final Pattern GUIDE =
            Pattern.compile("^https://postfly\\.org/docs/([a-z0-9/-]+)(?:#([a-z0-9-]+))?$");

    private static final Pattern ADDRESS = Pattern.compile("https?://\\S+");

    @Test
    void everySkillHasTheNameOfItsFolderAndSaysWhatItIsFor() throws IOException {
        List<Path> skills = skills();
        assertThat(skills).extracting(SkillsTests::nameOf).contains("postfly");
        for (Path skill : skills) {
            String name = nameOf(skill);
            String text = Files.readString(skill.resolve("SKILL.md"));
            assertThat(text).as("%s starts with its front matter", name).startsWith("---\n");
            int end = text.indexOf("\n---\n", 3);
            assertThat(end).as("%s has an end of its front matter", name).isPositive();
            Map<String, Object> front = yaml(text.substring(4, end));

            assertThat(FIELDS).as("the fields of %s", name).containsAll(front.keySet());
            assertThat(front.get("name")).as("the name of %s", name).isEqualTo(name);
            assertThat(name).hasSizeLessThanOrEqualTo(64).matches(NAME);
            assertThat(front.get("description"))
                    .as("the description of %s", name)
                    .isInstanceOfSatisfying(
                            String.class,
                            description ->
                                    assertThat(description)
                                            .hasSizeBetween(1, 1024)
                                            .contains("Use when"));
            assertThat(text.substring(end + 5))
                    .as("%s has a heading after its front matter", name)
                    .startsWith("\n# ");
            // The format asks for instructions that an agent reads at once.
            assertThat(text.lines().count()).as("the lines of %s", name).isLessThan(500);
        }
    }

    @Test
    void linksOfASkillLeadToItsFilesAndToGuidesAndHeadingsThatAreThere() throws IOException {
        List<String> broken = new ArrayList<>();
        int guides = 0;
        for (Path skill : skills()) {
            for (Path page : pagesOf(skill)) {
                for (String target : linksOf(page)) {
                    Matcher guide = GUIDE.matcher(target);
                    if (guide.matches()) {
                        guides++;
                        Path file = DOCS.resolve(guide.group(1) + ".md");
                        if (!Files.exists(file)) {
                            broken.add("%s: %s is no guide".formatted(page, target));
                        } else if (guide.group(2) != null
                                && DocsLinksTests.problemOf(file, "#" + guide.group(2))
                                        .isPresent()) {
                            broken.add("%s: %s names no heading".formatted(page, target));
                        }
                    } else if (target.startsWith("https://postfly.org/")) {
                        broken.add("%s: %s is no guide on the website".formatted(page, target));
                    } else if (DocsLinksTests.leadsIntoTheRepository(target)
                            && !target.startsWith("https://")) {
                        Path to = page.resolveSibling(target.replaceAll("#.*", "")).normalize();
                        if (!to.startsWith(skill.normalize())) {
                            broken.add(
                                    "%s: %s leads out of the skill, which is installed alone"
                                            .formatted(page, target));
                        } else {
                            DocsLinksTests.problemOf(page, target).ifPresent(broken::add);
                        }
                    } else if (DocsLinksTests.leadsIntoTheRepository(target)) {
                        DocsLinksTests.problemOf(page, target).ifPresent(broken::add);
                    }
                }
            }
        }
        assertThat(broken).isEmpty();
        assertThat(guides).as("the links to guides").isGreaterThan(3);
    }

    @Test
    void skillOfPostflyLinksEachOfItsExamples() throws IOException {
        Path skill = SKILLS.resolve("postfly");
        assumeTrue(Files.exists(skill), "the skills are not next to the backend");
        List<String> links = linksOf(skill.resolve("SKILL.md"));
        try (Stream<Path> examples = Files.list(skill.resolve("examples"))) {
            assertThat(examples.map(file -> "examples/" + file.getFileName()))
                    .isNotEmpty()
                    .allSatisfy(example -> assertThat(links).contains(example));
        }
    }

    /** The guide to the skills names each one and how it is installed. */
    @Test
    void guideNamesEverySkillAndHowToInstallIt() throws IOException {
        Path guide = DOCS.resolve("agents/skills.md");
        assertThat(guide).exists();
        String text = Files.readString(guide);
        for (Path skill : skills()) {
            String name = nameOf(skill);
            assertThat(text)
                    .as("the guide to the skills names %s", name)
                    .contains("\n| `" + name + "` | ")
                    .contains("--skill " + name);
        }
        assertThat(text).contains("npx skills add postflyhq/postfly --skill postfly\n");
    }

    @Test
    void linesOfASkillFitInOneHundredCharacters() throws IOException {
        List<String> tooLong = new ArrayList<>();
        for (Path skill : skills()) {
            try (Stream<Path> files = Files.walk(skill)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    List<String> lines = Files.readAllLines(file);
                    for (int i = 0; i < lines.size(); i++) {
                        String line = lines.get(i);
                        // A table row and an address cannot be broken.
                        if (line.length() > 100
                                && !line.startsWith("|")
                                && !ADDRESS.matcher(line).find()) {
                            tooLong.add(file + ":" + (i + 1));
                        }
                    }
                }
            }
        }
        assertThat(tooLong).isEmpty();
    }

    private static List<Path> skills() throws IOException {
        assumeTrue(Files.exists(SKILLS), "the skills are not next to the backend");
        try (Stream<Path> folders = Files.list(SKILLS)) {
            List<Path> skills = folders.filter(Files::isDirectory).sorted().toList();
            for (Path skill : skills) {
                assertThat(skill.resolve("SKILL.md")).as("the skill of %s", skill).exists();
            }
            return skills;
        }
    }

    private static List<Path> pagesOf(Path skill) throws IOException {
        try (Stream<Path> files = Files.walk(skill)) {
            return files.filter(file -> file.toString().endsWith(".md")).sorted().toList();
        }
    }

    private static List<String> linksOf(Path page) throws IOException {
        List<String> links = new ArrayList<>();
        boolean inACodeBlock = false;
        for (String line : Files.readAllLines(page)) {
            if (line.stripLeading().startsWith("```")) {
                inACodeBlock = !inACodeBlock;
                continue;
            }
            Matcher link = LINK.matcher(line);
            while (!inACodeBlock && link.find()) {
                links.add(link.group(1));
            }
        }
        return links;
    }

    private static String nameOf(Path skill) {
        return skill.getFileName().toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> yaml(String text) {
        Object read = new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
        assertThat(read).as("front matter with fields").isInstanceOf(Map.class);
        return (Map<String, Object>) read;
    }
}
