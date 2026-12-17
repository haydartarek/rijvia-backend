package com.readyroad.readyroadbackend.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables scheduled jobs in normal application modes.
 * Scheduling is disabled when localhost is connected to the
 * production database through the production-mirror profile.
 * Isolated rehearsals may also explicitly disable scheduling.
 */
@Configuration
@EnableScheduling
@Profile("!production-mirror & !local-cms")
@ConditionalOnProperty(prefix = "readyroad.scheduling", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class SchedulingConfiguration {
}
