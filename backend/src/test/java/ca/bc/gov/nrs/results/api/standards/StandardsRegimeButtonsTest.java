package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Regime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** StandardsButtonManager rules for RESULTS205 (approve / not approve / pre-approve), with the real grants. */
class StandardsRegimeButtonsTest {

  static final WebadeActions WEBADE = new WebadeActions();
  static final String SCREEN = Std205Service.SCREEN;

  static final UserContext DISTRICT_10 = new UserContext("IDIR\\A", null, true, 10L, "D", "", "");
  static final UserContext DISTRICT_99 = new UserContext("IDIR\\B", null, true, 99L, "D", "", "");
  static final UserContext TSO = new UserContext("IDIR\\T", null, true, 99L, "T", "", "");
  static final UserContext LICENSEE = new UserContext("BCEID\\L", null, false, null, "", "00001234", "00");

  static Caller caller(UserContext u, String... roles) {
    Set<String> r = Set.of(roles);
    return new Caller(u, r, a -> WEBADE.canPerform(r, a));
  }

  static Regime regime(String status, boolean fsp, String ripId) {
    return new Regime(5L, status, fsp, List.of(10L), List.of("00001234"), ripId);
  }

  static StandardsRegimeButtons b(Caller c, Regime r) {
    return new StandardsRegimeButtons(SCREEN, c, r);
  }

  @Test
  void approverOfTheOrgUnitMayApproveASubmittedRegime() {
    var b = b(caller(DISTRICT_10, ResultsRoles.APPROVAL), regime("SUB", false, ""));
    assertThat(b.approveEnabled()).isTrue();
    assertThat(b.approveVisible()).isTrue();
    assertThat(b.rejectEnabled()).isTrue();
    assertThat(b.previewVisible()).isFalse();
  }

  @Test
  void approverOfAnotherOrgUnitMayNotApproveOrReject() {
    var b = b(caller(DISTRICT_99, ResultsRoles.APPROVAL), regime("SUB", false, ""));
    assertThat(b.approveEnabled()).isFalse();
    assertThat(b.rejectEnabled()).isFalse();
    // Approve shows (disabled) whenever Pre-Approve does not.
    assertThat(b.approveVisible()).isTrue();
  }

  @Test
  void onlySubmittedRegimesCanBeDecided() {
    for (String status : List.of("DFT", "APP")) {
      var b = b(caller(DISTRICT_10, ResultsRoles.APPROVAL), regime(status, false, ""));
      assertThat(b.approveEnabled()).as(status).isFalse();
      assertThat(b.rejectEnabled()).as(status).isFalse();
    }
  }

  @Test
  void fspLinkedRegimeNeedsSystemAdminToApproveButNotToReject() {
    var approver = b(caller(DISTRICT_10, ResultsRoles.APPROVAL), regime("SUB", true, ""));
    assertThat(approver.approveEnabled()).isFalse(); // getEnableSave: FSP disabling for non-sys admins
    assertThat(approver.rejectEnabled()).isTrue(); // get205SaveEnabled does not check FSP
    var admin = b(caller(DISTRICT_99, ResultsRoles.SYSTEM_ADMIN), regime("SUB", true, ""));
    assertThat(admin.approveEnabled()).isTrue();
    assertThat(admin.rejectEnabled()).isTrue();
  }

  @Test
  void timberSaleOfficeApproverMayApproveAnyRegime() {
    var b = b(caller(TSO, ResultsRoles.APPROVAL), regime("SUB", true, ""));
    assertThat(b.enableSave()).isTrue();
    assertThat(b.approveEnabled()).isTrue();
    // ...but Not Approve keeps the org unit / client match (get205SaveEnabled).
    assertThat(b.rejectEnabled()).isFalse();
  }

  @Test
  void clientMatchCounts() {
    var b = b(caller(LICENSEE, ResultsRoles.APPROVAL), regime("SUB", false, ""));
    assertThat(b.matchesClient()).isTrue();
    assertThat(b.approveEnabled()).isTrue();
  }

  @Test
  void previewerSeesPreApproveAndMayRejectButNotApprove() {
    var b = b(caller(DISTRICT_10, ResultsRoles.PREVIEW, ResultsRoles.DECLARATION), regime("SUB", false, ""));
    assertThat(b.previewVisible()).isTrue();
    assertThat(b.approveVisible()).isFalse();
    assertThat(b.approveEnabled()).isFalse();
    assertThat(b.rejectEnabled()).isTrue();
  }

  @Test
  void preApproveHiddenOncePreApprovedOrOutsideTheDistrict() {
    assertThat(b(caller(DISTRICT_10, ResultsRoles.PREVIEW), regime("SUB", false, "77")).previewVisible()).isFalse();
    assertThat(b(caller(DISTRICT_99, ResultsRoles.PREVIEW), regime("SUB", false, "")).previewVisible()).isFalse();
    assertThat(b(caller(DISTRICT_10, ResultsRoles.PREVIEW), regime("DFT", false, "")).previewVisible()).isFalse();
    // get205SaveEnabled accepts APP too
    assertThat(b(caller(DISTRICT_10, ResultsRoles.PREVIEW), regime("APP", false, "")).previewVisible()).isTrue();
  }

  @Test
  void approverWhoIsAlsoPreviewerGetsApproveNotPreApprove() {
    var b = b(caller(DISTRICT_10, ResultsRoles.PREVIEW, ResultsRoles.APPROVAL), regime("SUB", false, ""));
    assertThat(b.approveEnabled()).isTrue();
    assertThat(b.previewVisible()).isFalse();
  }

  @Test
  void viewOnlyHasNoButtons() {
    var b = b(caller(DISTRICT_10, ResultsRoles.VIEW_ONLY), regime("SUB", false, ""));
    assertThat(b.approveEnabled()).isFalse();
    assertThat(b.rejectEnabled()).isFalse();
    assertThat(b.previewVisible()).isFalse();
    assertThat(b.approveVisible()).isTrue();
  }

  @Test
  void newRegimeIsSaveEnabledForAnyoneWithTheSaveGrant() {
    var r = new Regime(null, "", false, List.of(), List.of(), "");
    assertThat(b(caller(DISTRICT_99, ResultsRoles.APPROVAL), r).enableSave()).isTrue();
    assertThat(b(caller(DISTRICT_99, ResultsRoles.UPDATE), r).enableSave()).isFalse(); // no 205/Save grant
  }

  @Test
  void defaultLayerIsSingleThenFourToOne() {
    assertThat(new StandardsRegimeView.Layers(1L, null, null, null, null).defaultLayer()).isEqualTo("I");
    assertThat(new StandardsRegimeView.Layers(null, 1L, 2L, null, 4L).defaultLayer()).isEqualTo("4");
    assertThat(new StandardsRegimeView.Layers(null, 1L, 2L, null, null).defaultLayer()).isEqualTo("2");
    assertThat(new StandardsRegimeView.Layers(null, null, null, null, null).defaultLayer()).isEqualTo("I");
    assertThat(new StandardsRegimeView.Layers(null, 1L, null, null, null).multi()).isTrue();
    assertThat(new StandardsRegimeView.Layers(null, 1L, null, null, null).idFor("1")).isEqualTo(1L);
    assertThat(new StandardsRegimeView.Layers(null, 1L, null, null, null).idFor("X")).isNull();
  }
}
