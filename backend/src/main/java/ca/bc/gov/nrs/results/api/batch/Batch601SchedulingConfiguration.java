package ca.bc.gov.nrs.results.api.batch;

import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on Spring scheduling (the app's {@code ThreadPoolTaskScheduler} bean runs the jobs) and ShedLock's
 * {@code @SchedulerLock} method proxy, which uses the shared JDBC {@code LockProvider} declared in
 * {@code xml.XmlShedLockConfiguration} (table {@code results.shedlock.table}, default {@code THE.RESULTS_SHEDLOCK};
 * migration plan Q14: the DBAs must create it). Until the table exists every lock attempt fails and the
 * scheduled job does not run (logged). See docs/batch.md.
 */
@Configuration
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT1H")
public class Batch601SchedulingConfiguration {
}
