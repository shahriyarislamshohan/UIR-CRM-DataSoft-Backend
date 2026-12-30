package com.datasoft.uir.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Background jobs. Tests switch them off and run a job by hand. */
@Configuration
@EnableScheduling
@ConditionalOnProperty("uir.jobs-enabled")
public class JobsConfig {
}
