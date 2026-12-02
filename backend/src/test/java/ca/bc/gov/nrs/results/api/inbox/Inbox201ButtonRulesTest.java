package ca.bc.gov.nrs.results.api.inbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** Results201FieldManager / Results201ButtonManager rules. */
class Inbox201ButtonRulesTest {

  static Inbox201Row row(String type, String status, String district, String rip) {
    return new Inbox201Row(district, type, "", 1L, null, null, null, rip, "No", "", "", "", "", status, "", "", "N",
        "", "", 3L, null);
  }

  static Inbox201ButtonRules.Caller caller(Set<String> buttons, boolean sa, boolean preview, String org, boolean bulk) {
    return new Inbox201ButtonRules.Caller(a -> buttons.contains(a.substring(a.indexOf('/') + 1)), sa, preview, org,
        org.isEmpty() ? Set.of() : Set.of(org), bulk);
  }

  @Test
  void submitVisibleForAmdAmendmentAndDftStandards() {
    assertThat(Inbox201ButtonRules.submitVisible("Amendment", "AMD")).isTrue();
    assertThat(Inbox201ButtonRules.submitVisible("Standards", "DFT")).isTrue();
    assertThat(Inbox201ButtonRules.submitVisible("Amendment", "SUB")).isFalse();
    assertThat(Inbox201ButtonRules.submitVisible("Opening", "DFT")).isFalse();
  }

  @Test
  void acceptNeedsSystemAdminOrTheRowsDistrict() {
    var c = caller(Set.of("Accept"), false, false, "1817", false);
    assertThat(Inbox201ButtonRules.actions(row("Opening", "DFT", "1817", ""), c).acceptEnabled()).isTrue();
    assertThat(Inbox201ButtonRules.actions(row("Opening", "DFT", "99", ""), c).acceptEnabled()).isFalse();
    var sa = caller(Set.of("Accept"), true, false, "1", false);
    assertThat(Inbox201ButtonRules.actions(row("Opening", "DFT", "99", ""), sa).acceptEnabled()).isTrue();
    assertThat(Inbox201ButtonRules.actions(row("Opening", "DFT", "99", ""), sa).acceptVisible()).isTrue();
  }

  @Test
  void approveIsHiddenWithoutTheGrantAndOnlyForAmendmentAndStandards() {
    var approver = caller(Set.of("Approve"), false, false, "1", false);
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "1", ""), approver).approveVisible()).isTrue();
    assertThat(Inbox201ButtonRules.actions(row("Standards", "SUB", "1", ""), approver).approveVisible()).isTrue();
    assertThat(Inbox201ButtonRules.actions(row("Amalgamate", "AMG", "1", ""), approver).approveVisible()).isFalse();
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "AMD", "1", ""), approver).approveVisible()).isFalse();
    var viewer = caller(Set.of(), false, false, "1", false);
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "1", ""), viewer).approveVisible()).isFalse();
  }

  @Test
  void preApproveForPreviewersOfTheDistrictNotYetPreApproved() {
    var prev = caller(Set.of("Pre-Approve"), false, true, "5", false);
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "5", ""), prev).preApproveVisible()).isTrue();
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "6", ""), prev).preApproveVisible()).isFalse();
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "5", "77"), prev).preApproveVisible()).isFalse();
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "AMD", "5", ""), prev).preApproveVisible()).isFalse();
    var prevApprover = caller(Set.of("Pre-Approve", "Approve"), false, true, "5", false);
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "5", ""), prevApprover).preApproveVisible())
        .isFalse();
    var notPrev = caller(Set.of("Pre-Approve"), false, false, "5", false);
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "5", ""), notPrev).preApproveVisible()).isFalse();
  }

  @Test
  void notApproveDeleteAndCheckbox() {
    var c = caller(Set.of("Not Approve", "Delete", "Approve Selected"), false, false, "1", true);
    var amg = Inbox201ButtonRules.actions(row("Amalgamate", "AMG", "1", ""), c);
    assertThat(amg.notApproveVisible()).isTrue();
    assertThat(amg.notApproveEnabled()).isTrue();
    assertThat(amg.approveCheckboxVisible()).isTrue();
    assertThat(amg.approveCheckboxEnabled()).isTrue();
    var dft = Inbox201ButtonRules.actions(row("Opening", "DFT", "1", ""), c);
    assertThat(dft.deleteVisible()).isTrue();
    assertThat(dft.notApproveVisible()).isFalse();
    assertThat(dft.approveCheckboxVisible()).isFalse();
    var notBulk = caller(Set.of(), false, false, "1", false);
    assertThat(Inbox201ButtonRules.actions(row("Amendment", "SUB", "1", ""), notBulk).approveCheckboxVisible())
        .isFalse();
  }
}
