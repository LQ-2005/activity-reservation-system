package com.academy.activity.integration.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers the integration interceptors without touching the shared
 * {@code config} package.
 */
@Configuration
public class IntegrationWebConfig implements WebMvcConfigurer {

    private final AgentReadOnlyInterceptor agentReadOnlyInterceptor;
    private final ConfirmExternalDataInterceptor confirmExternalDataInterceptor;

    public IntegrationWebConfig(
            AgentReadOnlyInterceptor agentReadOnlyInterceptor,
            ConfirmExternalDataInterceptor confirmExternalDataInterceptor
    ) {
        this.agentReadOnlyInterceptor = agentReadOnlyInterceptor;
        this.confirmExternalDataInterceptor = confirmExternalDataInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(agentReadOnlyInterceptor)
                .addPathPatterns("/api/**")
                .order(0);
        registry.addInterceptor(confirmExternalDataInterceptor)
                .addPathPatterns("/api/activities/*/confirm")
                .order(1);
    }
}
