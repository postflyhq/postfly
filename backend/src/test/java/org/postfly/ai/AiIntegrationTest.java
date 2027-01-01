package org.postfly.ai;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.postfly.IntegrationTest;
import org.postfly.TestData;
import org.postfly.TestcontainersConfiguration;
import org.postfly.openapi.DocumentCheckConfiguration;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * A test of the whole application with the AI features on, as {@link IntegrationTest} is one with
 * them off: its model is the fake of the API of OpenAI ({@link ModelFake}). Every test class with
 * this annotation shares one application and one database, of their own.
 *
 * <p>A feature may ask the model 20 times a minute, and the tests of this application share that: a
 * test asks only as often as it has to.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.web.resources.static-locations=classpath:/ui-fixture/",
            "postfly.worker.enabled=false",
            "postfly.ai.enabled=true",
            "postfly.ai.provider=openai",
            "postfly.ai.model=" + ModelFake.MODEL,
            "postfly.ai.timeout-ms=10000"
        })
@ContextConfiguration(initializers = ModelFake.Settings.class)
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import({TestcontainersConfiguration.class, TestData.class, DocumentCheckConfiguration.class})
public @interface AiIntegrationTest {}
