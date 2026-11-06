package dev.openbrain.platform;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled} jobs (daily housekeeping such as the 90-day PAT rule). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig {}
