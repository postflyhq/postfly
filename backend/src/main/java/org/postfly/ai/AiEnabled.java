package org.postfly.ai;

import java.util.Locale;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Whether the AI features are on, as {@link AiSettings} reads {@code POSTFLY_AI_ENABLED}: what is
 * there only then is not even made while they are off. A value that is neither {@code true} nor
 * {@code false} stops the start in {@link AiSettings}.
 */
public class AiEnabled implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String enabled =
                context.getEnvironment()
                        .getProperty(AiSettingsConfig.PROPERTIES.get(AiSettings.ENABLED), "");
        return enabled.strip().toLowerCase(Locale.ROOT).equals("true");
    }
}
