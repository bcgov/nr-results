package ca.bc.gov.nrs.results.api.config;

import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The cluster-wide lock (ShedLock, JDBC) every pod shares, so the daily RESULTS601 notification batch runs on one pod
 * only (docs/batch.md).
 *
 * <p>Table: {@code results.shedlock.table} (default {@code THE.RESULTS_SHEDLOCK}), with ShedLock's standard columns
 * {@code NAME VARCHAR2(64) PK, LOCK_UNTIL TIMESTAMP(3), LOCKED_AT TIMESTAMP(3), LOCKED_BY VARCHAR2(255)} as in
 * nr-mof-db's {@code FSPTS_SHEDLOCK} / {@code LEXIS_SHEDLOCK} / {@code FTA_SHEDLOCK}. Until the table exists the batch
 * cannot take its lock and does not run. Database time is used, so pod clocks do not matter.
 */
@Configuration
public class ShedLockConfiguration {

  @Bean
  @ConditionalOnMissingBean(LockProvider.class)
  public LockProvider lockProvider(DataSource dataSource,
      @Value("${results.shedlock.table:THE.RESULTS_SHEDLOCK}") String table) {
    return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
        .withJdbcTemplate(new JdbcTemplate(dataSource))
        .withTableName(table)
        .usingDbTime()
        .build());
  }
}
