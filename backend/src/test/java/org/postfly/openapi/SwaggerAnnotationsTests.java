package org.postfly.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.annotations.media.Schema;
import java.io.IOException;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The annotations that springdoc reads are one copy, of its own version. Spring AI and the SDK of
 * OpenAI bring others: a second copy has the same classes, and which of them is read then depends
 * on the order of the classpath. An older one lacks what springdoc asks of it.
 */
class SwaggerAnnotationsTests {

    @Test
    void annotationsAreOneCopyWithWhatSpringdocReads() throws IOException, NoSuchMethodException {
        List<URL> copies =
                Collections.list(
                        getClass()
                                .getClassLoader()
                                .getResources("io/swagger/v3/oas/annotations/media/Schema.class"));

        assertThat(copies).hasSize(1);
        assertThat(copies.getFirst().toString()).contains("/swagger-annotations-3.");
        assertThat(Schema.class.getMethod("$dynamicRef")).isNotNull();
    }
}
