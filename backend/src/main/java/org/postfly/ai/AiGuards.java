package org.postfly.ai;

/**
 * What every question of a feature to the model goes through: its limits before, and its note in
 * the metrics and the audit log after, whatever came of it.
 */
interface AiGuards {

    /** No limits and no notes, for the tests of what the providers answer. */
    AiGuards NONE =
            new AiGuards() {
                @Override
                public void admit(AiFeature feature) {}

                @Override
                public void reserve() {}

                @Override
                public void over(AiFeature feature, AiPrompt prompt, AiOutcome outcome) {}
            };

    /**
     * Before a feature asks the model.
     *
     * @throws AiException if the feature asked too often in the last minute
     */
    void admit(AiFeature feature);

    /**
     * Before each request to the model, the one that is tried again too.
     *
     * @throws AiException if the daily limit is reached
     */
    void reserve();

    /** When a question of a feature is over, also when a limit held it back. */
    void over(AiFeature feature, AiPrompt prompt, AiOutcome outcome);
}
