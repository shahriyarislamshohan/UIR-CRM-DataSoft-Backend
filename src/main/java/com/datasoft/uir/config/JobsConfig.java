package com.datasoft.uir.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Background jobs. Tests switch them off and run a job by hand. */
@Configuration
@EnableScheduling
@ConditionalOnProperty("uir.jobs-enabled")
public class JobsConfig {

    /** Own threads, so a long job does not make the login codes wait. The live connection brings a scheduler too, and Spring would take that one. */
    @Bean
    ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler jobs = new ThreadPoolTaskScheduler();
        jobs.setPoolSize(3);
        jobs.setThreadNamePrefix("job-");
        return jobs;
    }
}
