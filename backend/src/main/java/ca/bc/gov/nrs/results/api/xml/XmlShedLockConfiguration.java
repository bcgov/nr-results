package ca.bc.gov.nrs.results.api.xml;

import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The cluster-wide lock (ShedLock, JDBC) every pod shares: XML submission id allocation, the submission index, one
 * worker per submission and the retry sweep (docs/xml-submission.md "Locks"); phase 11's scheduled batch can reuse
 * the {@link LockProvider}.
 *
 * <p>Table: {@code results.shedlock.table} (default {@code THE.RESULTS_SHEDLOCK}), with ShedLock's standard columns
 * {@code NAME VARCHAR2(64) PK, LOCK_UNTIL TIMESTAMP(3), LOCKED_AT TIMESTAMP(3), LOCKED_BY VARCHAR2(255)} as in
 * nr-mof-db's {@code FSPTS_SHEDLOCK} / {@code LEXIS_SHEDLOCK} / {@code FTA_SHEDLOCK}. <b>nr-mof-db has no RESULTS
 * ShedLock table yet</b> (migration plan Q4): until it exists, every lock attempt fails and uploads are refused.
 * Database time is used, so pod clocks do not matter. Lock statements run in their own transaction.
 */
@Configuration
public class XmlShedLockConfiguration {

  @Bean
  @ConditionalOnMissingBean(LockProvider.class)
  public LockProvider lockProvider(DataSource dataSource,
      @Value("${results.shedlock.table:THE.RESULTS_SHEDLOCK}") String table) {
    return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
        .withJdbcTemplate(new JdbcTemplate(dataSource))
        .withTableName(table)
        .usingDbTime()
        .withThrowUnexpectedException(true)
        .build());
  }

  @Bean
  public LockingTaskExecutor xmlLockingTaskExecutor(LockProvider lockProvider) {
    return new DefaultLockingTaskExecutor(lockProvider);
  }
}
