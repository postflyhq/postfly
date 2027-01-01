package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** How much of a body a tool shows, and in which form. */
class ShownBodyTests {

    @Test
    void bodyWithinTheLimitIsShownWhole() {
        ShownBody shown = ShownBody.of("{\"a\": 1}".getBytes(StandardCharsets.UTF_8), 8192);

        assertThat(shown).isEqualTo(new ShownBody("text", "{\"a\": 1}", 8, false));
    }

    @Test
    void bodyIsCutBeforeACharacterThatGoesAcrossTheLimit() {
        // A character of four bytes, which starts one byte before the limit.
        byte[] body = ("abc" + "😀" + "d").getBytes(StandardCharsets.UTF_8);

        assertThat(ShownBody.of(body, 4)).isEqualTo(new ShownBody("text", "abc", 3, true));
        assertThat(ShownBody.of(body, 6)).isEqualTo(new ShownBody("text", "abc", 3, true));
        assertThat(ShownBody.of(body, 7)).isEqualTo(new ShownBody("text", "abc😀", 7, true));
        assertThat(ShownBody.of(body, 8)).isEqualTo(new ShownBody("text", "abc😀d", 8, false));
    }

    @Test
    void bodyThatIsNoUtf8IsShownInBase64UpToTheLimit() {
        byte[] body = {(byte) 0xc3, 0x28, 1, 2, 3};

        ShownBody shown = ShownBody.of(body, 4);

        assertThat(shown.encoding()).isEqualTo("base64");
        assertThat(Base64.getDecoder().decode(shown.content()))
                .isEqualTo(new byte[] {(byte) 0xc3, 0x28, 1, 2});
        assertThat(shown.truncated()).isTrue();
    }

    @Test
    void limitOfNothingShowsNothing() {
        assertThat(ShownBody.of("abc".getBytes(StandardCharsets.UTF_8), 0))
                .isEqualTo(new ShownBody("text", "", 0, true));
        assertThat(ShownBody.of(new byte[0], 0)).isEqualTo(new ShownBody("text", "", 0, false));
    }

    @Test
    void settingBelowNothingStopsTheStart() {
        assertThatThrownBy(() -> new GetEventTool(null, null, null, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("POSTFLY_MCP_MAX_BODY_BYTES must be 0 or more, but it is -1");
    }
}
