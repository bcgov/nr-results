package ca.bc.gov.nrs.results.api.opening.delete;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** PRESERVE_AUDIT_SETTINGS / RECOVER_PREV_AUDIT_SETTINGS around the MIL event, against the real AuditService. */
class AuditScopeTest {

  private AuditService audit;
  private AuditScope scope;

  @BeforeEach
  void setUp() {
    NamedParameterJdbcTemplate jdbc = org.mockito.Mockito.mock(NamedParameterJdbcTemplate.class);
    JdbcTemplate plain = org.mockito.Mockito.mock(JdbcTemplate.class);
    org.mockito.Mockito.when(jdbc.getJdbcTemplate()).thenReturn(plain);
    org.mockito.Mockito.when(plain.queryForObject("SELECT the.rae_seq.NEXTVAL FROM dual", Long.class))
        .thenReturn(900L, 901L);
    audit = new AuditService(jdbc, "dd-MMM-yy");
    scope = new AuditScope(audit);
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void tearDown() {
    for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
      s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
    }
    TransactionSynchronizationManager.clearSynchronization();
  }

  @Test
  void theDelEventIsActiveAgainAfterTheMilEvent() {
    audit.startEvent(AuditEventRequest.forOpening(42L, "DEL", "Opening is deleted", "U").withOpeningStatus("APP").forced());
    AuditContext del = scope.preserve();
    assertThat(del.eventId()).isEqualTo(900L);

    audit.startEvent(AuditEventRequest.forOpening(42L, "MIL", "Milestone was modified.", "U")
        .withOpeningStatus("APP").forced());
    assertThat(audit.current().eventId()).isEqualTo(901L);

    scope.recover(del);
    assertThat(audit.current()).isEqualTo(del);
  }

  @Test
  void recoveringNothingTurnsAuditingOff() {
    audit.startEvent(AuditEventRequest.forOpening(42L, "MIL", "m", "U").withOpeningStatus("APP").forced());
    scope.recover(null);
    assertThat(audit.current()).isNull();
  }

  @Test
  void theTransactionEndUnbindsTheRecoveredEvent() {
    audit.startEvent(AuditEventRequest.forOpening(42L, "DEL", "d", "U").withOpeningStatus("APP").forced());
    AuditContext del = scope.preserve();
    audit.startEvent(AuditEventRequest.forOpening(42L, "MIL", "m", "U").withOpeningStatus("APP").forced());
    scope.recover(del);
    for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
      s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
    }
    assertThat(audit.current()).isNull();
  }
}
