package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

/**
 * {@code POSTFLY_MCP_ENABLED}: on unless it is false, and a start stops at a value that is neither.
 */
class McpEnabledTests {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(OnlyWithTheMcpServer.class);

    @Test
    void serverIsOnWithoutTheSetting() {
        runner.run(context -> assertThat(context).hasBean("probe"));
    }

    @Test
    void serverIsOnWithTrue() {
        runner.withPropertyValues("postfly.mcp.enabled=true")
                .run(context -> assertThat(context).hasBean("probe"));
    }

    @Test
    void serverIsOffWithFalse() {
        runner.withPropertyValues("postfly.mcp.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean("probe"));
    }

    @Test
    void valueThatIsNeitherStopsTheStart() {
        runner.withPropertyValues("postfly.mcp.enabled=maybe")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @Conditional(McpServers.Enabled.class)
    static class OnlyWithTheMcpServer {

        @Bean
        String probe() {
            return "the MCP server is on";
        }
    }
}
