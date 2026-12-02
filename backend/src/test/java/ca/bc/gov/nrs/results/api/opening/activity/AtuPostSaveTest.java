package ca.bc.gov.nrs.results.api.opening.activity;

import static ca.bc.gov.nrs.results.api.opening.activity.AtuTestJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_ATU.post_save_processing (V9.00850 2339-2437). */
class AtuPostSaveTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");

  private AtuTestJdbc db;
  private AuditService audit;
  private AtuPostSave post;

  @BeforeEach
  void setUp() {
    db = new AtuTestJdbc();
    audit = mock(AuditService.class);
    AtuDao dao = new AtuDao(db.jdbc);
    post = new AtuPostSave(dao, new AtuProjects(db.jdbc, audit), audit);
  }

  private static AtuDraft saved(String prevInd, String base, Long prevProject, Long newProject) {
    AtuRecord prev = AtuRecord.fromRow(row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "SILV_BASE_CODE", base,
        "RESULTS_IND", prevInd, "SILVICULTURE_PROJECT_ID", prevProject, "REVISION_COUNT", 3L));
    AtuDraft d = AtuDraft.of(prev).set(AtuColumn.RESULTS_IND, "Y").set(AtuColumn.SILVICULTURE_PROJECT_ID, newProject)
        .revisionCount(4L);
    d.previous(prev);
    return d;
  }

  @Test
  void actualPlantStockAlreadyPresentIsDataErrAndNothingIsCopiedButActPlantedNoStillUpdates() {
    db.scalar(AtuDao.COUNT_ACTUAL_PLANTING, 1L);
    List<RuleViolation> errors = post.run(saved("N", "DS", null, null), USER);
    assertThat(errors).extracting(RuleViolation::key, RuleViolation::args).containsExactly(
        org.assertj.core.groups.Tuple.tuple(AtuPostSave.DATA_ERR, List.of("Actual Plant Stock data exists")));
    assertThat(db.dml()).containsExactly(AtuDao.UPDATE_ACT_PLANTED);
  }

  @Test
  void nonPlantingBaseGoingActualOnlyUpdatesActPlantedNo() {
    post.run(saved("N", "SU", null, null), USER);
    assertThat(db.dml()).containsExactly(AtuDao.UPDATE_ACT_PLANTED);
    assertThat(db.last(AtuDao.UPDATE_ACT_PLANTED).params()).containsEntry("planted", null).containsEntry("rc", 4L);
  }

  @Test
  void noTransitionWhenAlreadyActualOrNew() {
    post.run(saved("Y", "PL", null, null), USER);
    AtuDraft fresh = AtuDraft.create().activityTreatmentUnitId(9L).set(AtuColumn.RESULTS_IND, "Y");
    post.run(fresh, USER);
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void projectChangeUpdatesTheNewThenTheOldProjectStatus() {
    db.scalar(AtuProjects.DERIVED_STATUS, "ACT", "PLN");
    db.rows(AtuProjects.ROW, List.of(row("SILVICULTURE_PROJECT_ID", 1L)));
    post.run(saved("Y", "PL", 70L, 71L), USER);
    List<AtuTestJdbc.Call> updates =
        db.calls.stream().filter(c -> c.sql().equals(AtuProjects.UPDATE_STATUS)).toList();
    assertThat(updates).extracting(c -> c.params().get("id")).containsExactly(71L, 70L);
    assertThat(updates).extracting(c -> c.params().get("status")).containsExactly("ACT", "PLN");
    verify(audit).startEvent(AuditEventRequest.forProject(71L, "UPD", "Project details modified", "IDIR\\JSMITH"));
    verify(audit).startEvent(AuditEventRequest.forProject(70L, "UPD", "Project details modified", "IDIR\\JSMITH"));
  }

  @Test
  void projectClearedUpdatesTheOldProjectOnlyAndANullDerivedStatusWritesNothing() {
    db.scalarList(AtuProjects.DERIVED_STATUS, java.util.Arrays.asList((Object) null));
    post.run(saved("Y", "PL", 70L, null), USER);
    assertThat(db.last(AtuProjects.DERIVED_STATUS).params()).containsEntry("id", 70L);
    assertThat(db.dml()).isEmpty();
    verify(audit, never()).startEvent(any());
  }
}
