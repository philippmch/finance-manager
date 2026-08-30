package com.example.finance.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Registers the launcher shutdown surface only when an operator explicitly
 * configured a non-blank launcher token.  An empty property is deliberately
 * not enough: the route must be absent, rather than merely unauthorized, for
 * ordinary application runs.
 */
public final class LauncherShutdownTokenCondition implements Condition {

    private static final String TOKEN_PROPERTY = "finance.launcher.shutdown-token";
    private static final String TOKEN_ENVIRONMENT = "FINANCE_LAUNCHER_SHUTDOWN_TOKEN";

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String token = context.getEnvironment().getProperty(TOKEN_PROPERTY);
        if (token == null) {
            token = context.getEnvironment().getProperty(TOKEN_ENVIRONMENT);
        }
        return token != null && !token.isBlank();
    }
}
