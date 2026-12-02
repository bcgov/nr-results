package ca.bc.gov.nrs.results.api.opening.forestcover;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.security.access.AccessDeniedException;

/** RESULTS320 Delete Forest Cover: checks, cascade order, audit events, objects after commit. */
class ForestCoverDeleteServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\ADMIN", "RESULTS_SYSTEM_ADMIN", true, 1L, "D", "",
      "");
  private static final String GUID = "0123456789ABCDEF0123456789ABCDEF";

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final OpeningWriteSupport writes = mock(OpeningWriteSupport.class);
  private final AuditService audit = mock(AuditService.class);
  private final StoredObjects objects = mock(StoredObjects.class);
  private final ForestCoverDeleteService service = new ForestCoverDeleteService(jdbc, writes, audit, objects);
  private final List<String> sql = new ArrayList<>();

  @BeforeEach
  void setUp() {
    when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, "APP", 5L, USER));
    when(jdbc.queryForList(eq(ForestCoverDeleteService.FC_IDS), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of(11L, 12L));
    when(jdbc.queryForObject(eq(ForestCoverDeleteService.S108_COUNT), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(0L);
    when(jdbc.queryForList(eq(ForestCoverDeleteService.GEOMETRY_RC), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of(3L), List.of());
    when(jdbc.queryForList(eq(ForestCoverDeleteService.MAP_IMAGE_KEYS), any(SqlParameterSource.class),
        eq(String.class))).thenReturn(List.of(GUID));
    when(jdbc.queryForList(eq(ForestCoverDeleteService.LAND_STATUS_DAYS), any(SqlParameterSource.class),
        eq(Date.class))).thenReturn(List.of(Date.valueOf("2026-01-01"), Date.valueOf("2026-01-01")));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenAnswer(i -> {
      sql.add(i.getArgument(0));
      return 1;
    });
  }

  @Test
  void deletesInLegacyOrderWithEvents() {
    service.delete(42L, new ForestCoverDeleteRequest(null, 5L), USER, true);
    assertThat(sql).containsExactly(
        FcProcessor.DELETE_FORHEALTH_FC, FcProcessor.DELETE_SPECIES, FcProcessor.DELETE_LAYER,
        FcProcessor.DELETE_NONMAP, FcProcessor.DELETE_GEOMETRY, FcProcessor.DELETE_FC,
        FcProcessor.DELETE_FORHEALTH_FC, FcProcessor.DELETE_SPECIES, FcProcessor.DELETE_LAYER,
        FcProcessor.DELETE_NONMAP, FcProcessor.DELETE_FC,
        ForestCoverDeleteService.DELETE_MAP_IMAGES, ForestCoverDeleteService.DELETE_LAND_STATUS,
        ForestCoverDeleteService.DELETE_FORHEALTH_OPENING);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    InOrder order = inOrder(audit);
    order.verify(audit).stop();
    order.verify(audit, org.mockito.Mockito.times(2)).startEvent(ev.capture());
    assertThat(ev.getAllValues()).extracting(AuditEventRequest::description).containsExactly(
        "Delete forest cover geometry for opening id 42", "Delete forest cover for opening id 42");
    assertThat(ev.getAllValues()).allSatisfy(e -> assertThat(e.actionCode()).isEqualTo("DEL"));
    verify(objects).deleteAfterCommit(GUID);
  }

  @Test
  void onlySystemAdmin() {
    assertThatThrownBy(() -> service.delete(42L, null, USER, false)).isInstanceOf(AccessDeniedException.class);
    assertThat(sql).isEmpty();
  }

  @Test
  void statusLockStaleRevisionNoRowsAndS108() {
    for (String status : List.of("AMG", "AMD", "DFT", "SUB")) {
      when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, status, 5L, USER));
      assertThatThrownBy(() -> service.delete(42L, null, USER, true)).satisfies(e ->
          assertThat(((BusinessRuleException) e).getViolations().get(0).key()).isEqualTo("results.error.forbidden"));
    }
    when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, "RET", 5L, USER));
    assertThatThrownBy(() -> service.delete(42L, new ForestCoverDeleteRequest(null, 4L), USER, true))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.modified2"));
    when(jdbc.queryForObject(eq(ForestCoverDeleteService.S108_COUNT), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(1L);
    assertThatThrownBy(() -> service.delete(42L, null, USER, true))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.warning.delete.fc"));
    when(jdbc.queryForList(eq(ForestCoverDeleteService.FC_IDS), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of());
    assertThatThrownBy(() -> service.delete(42L, null, USER, true))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.modified2"));
    assertThat(sql).isEmpty();
    verify(objects, never()).deleteAfterCommit(anyString());
  }
}
