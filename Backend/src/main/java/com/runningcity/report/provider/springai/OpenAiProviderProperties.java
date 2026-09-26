package com.runningcity.report.provider.springai;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "runningcity.coaching.provider.openai")
public class OpenAiProviderProperties {
    private boolean enabled;
    private String apiKey;
    private String model;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    void validateEnabled() {
        if (!enabled) {
            throw new IllegalStateException("OpenAI provider must be explicitly enabled");
        }
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("OpenAI API key is required");
        }
        if (model == null || model.isBlank()) {
            throw new IllegalStateException("OpenAI model is required");
        }
    }
}
