package ca.bc.gov.nrs.results.api.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AuditServiceTest {

  private NamedParameterJdbcTemplate jdbc;
  private AuditService audit;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    JdbcTemplate plain = mock(JdbcTemplate.class);
    when(jdbc.getJdbcTemplate()).thenReturn(plain);
    when(plain.queryForObject(contains("rae_seq"), eq(Long.class))).thenReturn(101L);
    audit = new AuditService(jdbc, "dd-MMM-yy");
  }

  @AfterEach
  void tearDown() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
    audit.stop();
  }

  @Test
  void eventsRequireATransaction() {
    assertThatThrownBy(() -> audit.startEvent(AuditEventRequest.forOpening(1, "UPD", "x", "IDIR\\X")))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void recordIsANoOpWithoutAnActiveEventLikeTriggersWithAuditingOff() {
    audit.record("OPENING", "U", Map.of("OPENING_STATUS_CODE", "APP"), Map.of("OPENING_STATUS_CODE", "FG"));
    verify(jdbc, never()).update(anyString(), any(SqlParameterSource.class));
  }

  @Test
  void forcedEventSkipsReuseCreatesRowAndBindsToTheTransaction() {
    TransactionSynchronizationManager.initSynchronization();
    AuditContext ctx = audit.startEvent(
        AuditEventRequest.forOpening(7, "UPD", "Opening/related details were modified.", "IDIR\\X")
            .withOpeningStatus("APP").forced());
    assertThat(ctx.eventId()).isEqualTo(101L);
    assertThat(audit.current()).isEqualTo(ctx);
    verify(jdbc, never()).queryForList(contains("MAX(results_audit_event_id)"), any(SqlParameterSource.class), eq(Long.class));
    verify(jdbc).update(contains("INSERT INTO the.results_audit_event"), any(SqlParameterSource.class));

    // Transaction ends: the context is gone (legacy globals leaked across requests).
    for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
      s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
    }
    assertThat(audit.current()).isNull();
  }

  @Test
  void sameSecondEventIsReused() {
    TransactionSynchronizationManager.initSynchronization();
    when(jdbc.queryForList(contains("results_audit_action_code = :action"), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of(55L));
    AuditContext ctx = audit.startEvent(AuditEventRequest.forOpening(7, "UPD", "x", "IDIR\\X").withOpeningStatus("APP"));
    assertThat(ctx.eventId()).isEqualTo(55L);
    verify(jdbc, never()).update(contains("INSERT INTO the.results_audit_event"), any(SqlParameterSource.class));
  }

  @Test
  void closedGateWritesNothingAndOpenGateWritesOneDetailPerChange() {
    TransactionSynchronizationManager.initSynchronization();
    audit.startEvent(AuditEventRequest.forOpening(7, "UPD", "x", "IDIR\\X").withOpeningStatus("DFT").forced());
    audit.record("OPENING", "U", Map.of("OPENING_ID", BigDecimal.ONE, "OPENING_STATUS_CODE", "DFT"),
        Map.of("OPENING_ID", BigDecimal.ONE, "OPENING_STATUS_CODE", "APP"));
    verify(jdbc, never()).update(contains("results_audit_detail"), any(SqlParameterSource.class));

    audit.startEvent(AuditEventRequest.forOpening(7, "UPD", "x", "IDIR\\X").withOpeningStatus("APP").forced());
    audit.record("OPENING", "U",
        Map.of("OPENING_ID", BigDecimal.ONE, "OPENING_STATUS_CODE", "APP", "OPENING_LOCN_NAME", "A"),
        Map.of("OPENING_ID", BigDecimal.ONE, "OPENING_STATUS_CODE", "FG", "OPENING_LOCN_NAME", "B"));
    verify(jdbc, times(2)).update(contains("INSERT INTO the.results_audit_detail"), any(SqlParameterSource.class));
  }

  @Test
  void missingOpeningFailsExceptForElectronicSubmissions() {
    TransactionSynchronizationManager.initSynchronization();
    when(jdbc.queryForList(contains("opening_status_code"), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of());
    assertThatThrownBy(() -> audit.startEvent(AuditEventRequest.forOpening(9, "UPD", "x", "IDIR\\X").forced()))
        .isInstanceOf(IllegalStateException.class);
    assertThat(audit.startEvent(AuditEventRequest.forOpening(9, "ES", "x", "IDIR\\X")).openingStatus()).isNull();
  }
}
