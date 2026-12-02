package ca.bc.gov.nrs.results.api.opening.delete;

import static ca.bc.gov.nrs.results.api.opening.delete.DeleteMilestoneRecalc.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditDetail;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_MILESTONES.UPDATE_OPENING_MILESTONES / CALCULATE_DATA / UPDATE_CUTBLOCK_STATUS (V9.00869). */
class DeleteMilestoneRecalcTest {

  private static final long ID = 42L;
  private static final UserContext USER = new UserContext("IDIR\\A", "RESULTS_APPROVAL", true, 1L, "D", "", "");

  private RecordingJdbc db;
  private AuditService audit;
  private DeleteMilestoneRecalc recalc;

  @BeforeEach
  void setUp() {
    db = new RecordingJdbc();
    audit = mock(AuditService.class);
    recalc = new DeleteMilestoneRecalc(db.jdbc, audit);
  }

  private static Map<String, Object> row(Object... kv) {
    Map<String, Object> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }

  private void cutBlock(String status, long disturb, long completed, long ph, long phDeclared) {
    db.rows.put(CUT_BLOCKS, List.of(row("CB_SKEY", 77L, "BLOCK_STATUS_ST", status, "CUT_BLOCK_OPEN_ADMIN_ID", 5L)));
    db.rows.put(DISTURBANCES, List.of(row("COUNT_DISTURB", disturb, "COUNT_DISTURB_COMPLETED", completed)));
    db.rows.put(PH_MILESTONES, List.of(row("PH_COUNT", ph, "PH_DECLARED_COUNT", phDeclared)));
  }

  @Test
  void oracleAddMonths() {
    assertThat(addMonths(LocalDate.of(2019, 2, 28), 1)).isEqualTo(LocalDate.of(2020, 2, 29));
    assertThat(addMonths(LocalDate.of(2020, 2, 29), 1)).isEqualTo(LocalDate.of(2021, 2, 28));
    assertThat(addMonths(LocalDate.of(2019, 1, 31), 2)).isEqualTo(LocalDate.of(2021, 1, 31));
    assertThat(addMonths(LocalDate.of(2019, 4, 30), 1)).isEqualTo(LocalDate.of(2020, 4, 30));
    assertThat(addMonths(LocalDate.of(2019, 6, 15), 0)).isEqualTo(LocalDate.of(2019, 6, 15));
    assertThat(addMonths(LocalDate.of(2019, 6, 15), null)).isNull();
  }

  @Test
  void calculateDataByRule() {
    db.scalars.put(OPEN_CATEGORY, List.of("FTML"));
    db.scalars.put(DATE_RULE, List.of("APPROVE"));
    db.scalars.put(ANCHOR_APPROVE, List.of("2010-03-31"));
    assertThat(recalc.calculateData(ID, "FG", 12, 20))
        .containsExactly(LocalDate.of(2022, 3, 31), LocalDate.of(2030, 3, 31));
    assertThat(recalc.calculateData(ID, "RG", null, 4)).containsExactly(null, LocalDate.of(2014, 3, 31));
    assertThat(recalc.calculateData(ID, "PH", 1, 2)).containsExactly(null, null);
  }

  @Test
  void harvestRuleUsesResultActivitiesOnlySoAfterTheDeleteTheDatesAreNull() {
    db.scalars.put(OPEN_CATEGORY, List.of("FTML"));
    db.scalars.put(DATE_RULE, List.of("HARVEST"));
    assertThat(recalc.calculateData(ID, "FG", 12, 20)).containsExactly(null, null);
    assertThat(db.all()).contains(ANCHOR_HARVEST);
    recalc.calculateData(ID, "NR", 12, 20);
    assertThat(db.all()).contains(ANCHOR_HARVEST_NR);
  }

  @Test
  void noCategoryRuleGivesNullDates() {
    assertThat(recalc.calculateData(ID, "FG", 12, 20)).containsExactly(null, null);
  }

  @Test
  void reconcileRewritesEachMilestoneAndAuditsTheUpdate() {
    Map<String, Object> before = row("STOCKING_STANDARD_UNIT_ID", 11L, "SILV_MILESTONE_TYPE_CODE", "FG",
        "EARLY_OFFSET_YEARS", 12, "LATE_OFFSET_YEARS", 20);
    Map<String, Object> after = row("STOCKING_STANDARD_UNIT_ID", 11L, "SILV_MILESTONE_TYPE_CODE", "FG");
    db.rows.put(MILESTONES_FOR_UPDATE, List.of(before));
    db.rows.put(MILESTONE_ROW, List.of(after));
    recalc.reconcileSuMilestones(ID, 11L, USER);
    RecordingJdbc.Call u = db.lastCall(UPDATE_MILESTONE);
    assertThat(u.params()).containsEntry("early", 12).containsEntry("late", 20).containsEntry("type", "FG")
        .containsEntry("ssu", 11L).containsEntry("user", "IDIR\\A").containsEntry("dueEarly", null);
    verify(audit).record("STOCKING_MILESTONE", "U", before, after);
  }

  @Test
  void reconcileRowCountMismatchIsKeyedRecordModified() {
    db.rows.put(MILESTONES_FOR_UPDATE, List.of(row("SILV_MILESTONE_TYPE_CODE", "FG")));
    db.updates.put(UPDATE_MILESTONE, 0);
    assertThatThrownBy(() -> recalc.reconcileSuMilestones(ID, 11L, USER)).satisfies(e ->
        assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_MILESTONES", "UPDATE_SU_MILESTONE", "STOCKING_MILESTONE"));
  }

  @Test
  void cutBlockGoesToSWhenAllPhAreDeclaredAndTheChangeIsAudited() {
    cutBlock("DD", 0, 0, 2, 2);
    AuditContext ctx = new AuditContext(1L, ID, null, null, "APP", null, "IDIR\\A");
    when(audit.current()).thenReturn(ctx);
    recalc.updateCutblockStatus(ID, USER);
    assertThat(db.dml()).containsExactly(UPDATE_CUT_BLOCK);
    assertThat(db.lastCall(UPDATE_CUT_BLOCK).params()).containsEntry("status", "S").containsEntry("skey", 77L);
    verify(audit).insertDetail(ctx, new AuditDetail("CUT_BLOCK", "BLOCK_STATUS_ST", "Cut Block Status", "DD", "S"));
  }

  @Test
  void cutBlockHbAndLcRules() {
    cutBlock("P1", 1, 0, 0, 0);
    recalc.updateCutblockStatus(ID, USER);
    assertThat(db.lastCall(UPDATE_CUT_BLOCK).params()).containsEntry("status", "HB");

    setUp();
    cutBlock("HB", 1, 1, 0, 0);
    recalc.updateCutblockStatus(ID, USER);
    assertThat(db.lastCall(UPDATE_CUT_BLOCK).params()).containsEntry("status", "LC");
  }

  @Test
  void cutBlockUnchangedWhenNoRuleFiresOrTheStatusIsNull() {
    cutBlock("DD", 0, 0, 2, 1);
    recalc.updateCutblockStatus(ID, USER);
    cutBlock(null, 1, 1, 2, 2);
    recalc.updateCutblockStatus(ID, USER);
    cutBlock("S", 0, 0, 2, 2);
    recalc.updateCutblockStatus(ID, USER);
    assertThat(db.dml()).isEmpty();
    verify(audit, never()).insertDetail(any(), any());
  }

  @Test
  void perSuReconcileThenCutBlockStatus() {
    db.scalars.put(SSU_IDS, List.of(11L, 12L));
    recalc.updateOpeningMilestones(ID, USER);
    assertThat(db.all()).containsExactly(SSU_IDS, MILESTONES_FOR_UPDATE, CUT_BLOCKS, MILESTONES_FOR_UPDATE, CUT_BLOCKS);
  }
}
