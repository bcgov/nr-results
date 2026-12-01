package ca.bc.gov.nrs.results.api.opening.delete;

import static ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteRules.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/**
 * RESULTS_301_OPENING_INQUIRY.VERIFY_DELETE (V9.00797__RESULTS_301_OPENING_INQUIRY.sql:92-148) and
 * Results301OpeningInquiryForm.getDeleteEnabled (Results301OpeningInquiryForm.java:683-713).
 */
class OpeningDeleteRulesTest {

  private static final long ID = 42L;
  private static final UserContext DISTRICT_1817 = new UserContext("IDIR\\A", "RESULTS_APPROVAL", true, 1817L, "D", "", "");

  private RecordingJdbc db;
  private OpeningDeleteRules rules;

  @BeforeEach
  void setUp() {
    db = new RecordingJdbc();
    rules = new OpeningDeleteRules(db.jdbc);
    db.scalars.put(ADMIN_DISTRICT, List.of(1817L));
  }

  private static List<String> messages(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream()
        .map(v -> v.key() + (v.args().isEmpty() ? "" : ":" + String.join(",", v.args()))).toList();
  }

  // ---- VERIFY_DELETE ----

  @Test
  void verifyDeletePassesWhenNothingBlocks() {
    assertThatCode(() -> rules.verifyDelete(ID)).doesNotThrowAnyException();
    assertThat(db.all()).containsExactly(CUT_BLOCK_STATUS, FOREST_COVERS, ACTIVITIES, DECLARED_MILESTONES);
  }

  @Test
  void verifyDeleteCutBlockStatusNotDdOrEe() {
    db.counts.put(CUT_BLOCK_STATUS, 1L);
    assertThatThrownBy(() -> rules.verifyDelete(ID))
        .satisfies(e -> assertThat(messages(e)).containsExactly("results.web.error.opening.delete.cut.block"));
    // COUNT(cb.block_status_st): a NULL status is not counted.
    assertThat(CUT_BLOCK_STATUS).contains("COUNT(cb.block_status_st)").contains("NOT IN ('DD', 'EE')");
  }

  @Test
  void verifyDeleteForestCovers() {
    db.counts.put(FOREST_COVERS, 2L);
    assertThatThrownBy(() -> rules.verifyDelete(ID))
        .satisfies(e -> assertThat(messages(e)).containsExactly("results.web.error.opening.delete:Forest Covers"));
  }

  @Test
  void verifyDeleteActivitiesWithResults() {
    db.counts.put(ACTIVITIES, 1L);
    assertThatThrownBy(() -> rules.verifyDelete(ID))
        .satisfies(e -> assertThat(messages(e)).containsExactly("results.web.error.opening.delete:Activities"));
    assertThat(ACTIVITIES).contains("results_ind = 'Y'");
  }

  @Test
  void verifyDeleteDeclaredMilestones() {
    db.counts.put(DECLARED_MILESTONES, 1L);
    assertThatThrownBy(() -> rules.verifyDelete(ID))
        .satisfies(e -> assertThat(messages(e)).containsExactly("results.web.error.opening.delete:Milestones"));
    assertThat(DECLARED_MILESTONES).contains("sm.declared_date IS NOT NULL");
  }

  @Test
  void verifyDeleteAccumulatesInLegacyOrder() {
    db.counts.put(CUT_BLOCK_STATUS, 1L);
    db.counts.put(FOREST_COVERS, 1L);
    db.counts.put(ACTIVITIES, 1L);
    db.counts.put(DECLARED_MILESTONES, 1L);
    assertThatThrownBy(() -> rules.verifyDelete(ID)).satisfies(e -> assertThat(messages(e)).containsExactly(
        "results.web.error.opening.delete.cut.block", "results.web.error.opening.delete:Forest Covers",
        "results.web.error.opening.delete:Activities", "results.web.error.opening.delete:Milestones"));
  }

  // ---- getDeleteEnabled ----

  @Test
  void approverInTheOpeningsDistrictMayDelete() {
    assertThatCode(() -> rules.assertDeleteEnabled(ID, "APP", new Caller(DISTRICT_1817, false, true)))
        .doesNotThrowAnyException();
  }

  @Test
  void approverOfAnotherDistrictMayNot() {
    UserContext other = new UserContext("IDIR\\A", "RESULTS_APPROVAL", true, 1900L, "D", "", "");
    assertThatThrownBy(() -> rules.assertDeleteEnabled(ID, "APP", new Caller(other, false, true)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void systemAdminMayDeleteAnyOpening() {
    UserContext hq = new UserContext("IDIR\\S", "RESULTS_SYSTEM_ADMIN", true, null, "", "", "");
    assertThatCode(() -> rules.assertDeleteEnabled(ID, "DFT", new Caller(hq, true, false)))
        .doesNotThrowAnyException();
    assertThat(db.all()).doesNotContain(ADMIN_DISTRICT);
  }

  @Test
  void aSystemAdminWhoAlsoHoldsApprovalIsHeldToTheDistrictAsLegacyDid() {
    UserContext other = new UserContext("IDIR\\S", "RESULTS_SYSTEM_ADMIN", true, 1900L, "D", "", "");
    assertThatThrownBy(() -> rules.assertDeleteEnabled(ID, "APP", new Caller(other, true, true)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void neitherAdminNorApproverMayNot() {
    assertThatThrownBy(() -> rules.assertDeleteEnabled(ID, "APP", new Caller(DISTRICT_1817, false, false)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void retiredOrAmalgamatingOpeningsCannotBeDeleted() {
    Caller admin = new Caller(DISTRICT_1817, true, false);
    for (String status : List.of("RET", "AMG", "ret ")) {
      assertThatThrownBy(() -> rules.assertDeleteEnabled(ID, status, admin)).satisfies(e -> assertThat(
          ((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
          .containsExactly("results.web.usr.database.opening.status.changed"));
    }
    for (String status : List.of("DFT", "APP", "AMD", "SUB", "FG")) {
      assertThatCode(() -> rules.assertDeleteEnabled(ID, status, admin)).doesNotThrowAnyException();
    }
  }
}
