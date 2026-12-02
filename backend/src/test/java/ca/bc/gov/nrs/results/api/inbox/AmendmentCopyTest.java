package ca.bc.gov.nrs.results.api.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311ArchiveDao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311MilestoneDao;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class AmendmentCopyTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final AuditService audit = mock(AuditService.class);
  private final Su311MilestoneDao milestones = mock(Su311MilestoneDao.class);
  private final Su311ArchiveDao archive = mock(Su311ArchiveDao.class);
  private final AmendmentCopy copy = new AmendmentCopy(jdbc, audit, milestones, archive);

  private static Map<String, Object> amd(long ssu, String newRec, String obl, String user) {
    Map<String, Object> m = new HashMap<>();
    m.put("NEW_REC", newRec);
    m.put("STOCKING_STANDARD_UNIT_ID", BigDecimal.valueOf(ssu));
    m.put("STANDARDS_REGIME_ID", BigDecimal.valueOf(77));
    m.put("REGEN_OBLIGATION_IND", obl);
    m.put("REGEN_DELAY_OFFSET_YRS", BigDecimal.valueOf(4));
    m.put("FREE_GROWING_EARLY_OFFSET_YRS", BigDecimal.valueOf(10));
    m.put("FREE_GROWING_LATE_OFFSET_YRS", BigDecimal.valueOf(15));
    m.put("EARLY_OFFSET_YRS", BigDecimal.valueOf(10));
    m.put("LATE_OFFSET_YRS", BigDecimal.valueOf(15));
    m.put("UPDATE_USERID", user);
    m.put("SU_REVISION_COUNT", BigDecimal.valueOf(3));
    return m;
  }

  private List<String> dml() {
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc, org.mockito.Mockito.atLeastOnce()).update(sql.capture(), any(MapSqlParameterSource.class));
    return new ArrayList<>(sql.getAllValues());
  }

  @Test
  void copyRemovesGoneSusThenAddsOrChangesInOrderAndArchives() {
    when(jdbc.queryForList(eq(AmendmentCopy.AMD_CUR), any(MapSqlParameterSource.class)))
        .thenReturn(List.of(amd(1, "N", "Y", "BCEID\\A"), amd(2, "Y", null, "BCEID\\B")));
    when(audit.startEvent(any())).thenReturn(new AuditContext(900L, 42L, null, null, "SUB", null, "BCEID\\A"));
    when(milestones.obligation(1L)).thenReturn("N");

    copy.copyAmendment(42L, 3);

    List<String> sql = dml();
    assertThat(sql.subList(0, 8)).containsExactly(AmendmentCopy.C1, AmendmentCopy.C2, AmendmentCopy.C3,
        AmendmentCopy.C4, AmendmentCopy.C5, AmendmentCopy.C6, AmendmentCopy.C7, AmendmentCopy.C8);
    assertThat(sql).containsSubsequence(AmendmentCopy.SU_CHANGE, AmendmentCopy.SU_ADD, AmendmentCopy.GEOMETRY,
        AmendmentCopy.ECOLOGY, AmendmentCopy.LAYER, AmendmentCopy.SPECIES);

    // existing SU: nested MIL event around UPDATE_SU_MILESTONES, emptied and the previous settings restored
    InOrder o = inOrder(audit, milestones, archive);
    o.verify(audit).preserve();
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(ev.capture());
    o.verify(milestones).updateSuMilestones(eq(42L), eq(1L), eq("Y"), eq("N"), eq(4), eq(10), eq(15), eq(null),
        eq(null), any(UserContext.class));
    o.verify(audit).deleteEmptyEvent(900L);
    o.verify(audit).recover(null);
    // new SU without an obligation: regime milestones
    o.verify(milestones).createMilestones(eq(42L), eq(2L), eq(77L), any(UserContext.class));
    o.verify(archive).archive(42L, "AMD", 3, "BCEID\\B");
    assertThat(ev.getValue().actionCode()).isEqualTo("MIL");
    assertThat(ev.getValue().updateUserId()).isEqualTo("BCEID\\A");
  }

  @Test
  void newSuWithAnObligationGetsTheAmendmentOffsets() {
    copy.createMilestones(42L, 5L, 77L, "N", 4, 10, 15, AmendmentCopy.userFor("U"));
    List<String> sql = dml();
    assertThat(sql).containsOnly(AmendmentCopy.MILESTONE_INSERT).hasSize(2);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc, org.mockito.Mockito.times(2)).update(eq(AmendmentCopy.MILESTONE_INSERT), p.capture());
    assertThat(p.getAllValues()).extracting(x -> x.getValue("type")).containsExactly("PH", "NR");
    verify(milestones, never()).createMilestones(any(Long.class), any(Long.class), any(), any());
  }

  @Test
  void recalcFromGeomOnlyLocks() {
    copy.recalcStandardsFromGeom(42L);
    verify(jdbc).queryForList(eq(AmendmentCopy.RECALC_LOCK), any(MapSqlParameterSource.class));
    verify(jdbc, never()).update(anyString(), any(MapSqlParameterSource.class));
  }

  @Test
  void deleteAndPrepareInLegacyOrder() {
    copy.prepareForCopy(1L);
    copy.deleteStockingAmendment(1L);
    assertThat(dml()).containsExactly(AmendmentCopy.P1, AmendmentCopy.P2, AmendmentCopy.P3, AmendmentCopy.D1,
        AmendmentCopy.D2, AmendmentCopy.D3, AmendmentCopy.D4, AmendmentCopy.D5);
  }
}
