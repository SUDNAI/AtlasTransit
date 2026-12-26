package com.sunday.ais.job;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Component
public class JobRecoveryRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(JobRecoveryRunner.class);
    private final JobService jobs;
    private final ScheduledExecutorService maintenance;

    public JobRecoveryRunner(JobService jobs,
                             @Qualifier("jobMaintenanceExecutor") ScheduledExecutorService maintenance) {
        this.jobs = jobs;
        this.maintenance = maintenance;
    }

    @Override
    public void run(ApplicationArguments args) {
        // A crashed process may leave a short Redis lease behind. Retry until it expires.
        maintenance.scheduleWithFixedDelay(() -> {
            try { jobs.recoverUnfinished(); }
            catch (RuntimeException ex) { log.error("Async job recovery pass failed", ex); }
        }, 0, 30, TimeUnit.SECONDS);
    }
}
