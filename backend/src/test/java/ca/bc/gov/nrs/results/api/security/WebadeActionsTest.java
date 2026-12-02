package ca.bc.gov.nrs.results.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The ported ACTION_LNK matrix answers exactly as legacy WebADE did. */
class WebadeActionsTest {

  private final WebadeActions actions = new WebadeActions();

  @Test
  void loadsEveryLegacyGrant() {
    // Counts from RESULTS_action_lnk.sql (docs/legacy/screens.md §2.1).
    assertThat(actions.grantCounts())
        .containsEntry("RESULTS_SYSTEM_ADMIN", 740)
        .containsEntry("RESULTS_APPROVAL", 677)
        .containsEntry("RESULTS_DECLARATION", 659)
        .containsEntry("RESULTS_UPDATE", 641)
        .containsEntry("RESULTS_VIEW_ONLY", 444)
        .containsEntry("RESULTS_REPORTING", 441)
        .containsEntry("RESULTS_PROJECT_UPDATE", 46)
        .containsEntry("RESULTS_PROJECT_VIEW", 33)
        .containsEntry("RESULTS_PREVIEW", 11);
  }

  @Test
  void grantsAreExplicitNotHierarchical() {
    assertThat(actions.canPerform(List.of("RESULTS_APPROVAL"), "RESULTS301OPENINGINQUIRYACTION/Retire")).isTrue();
    assertThat(actions.canPerform(List.of("RESULTS_UPDATE"), "RESULTS301OPENINGINQUIRYACTION/Retire")).isFalse();
    // PREVIEW alone cannot open the inbox (legacy: previewers needed another role).
    assertThat(actions.canPerform(List.of("RESULTS_PREVIEW"), "RESULTS201INBOXSRCHACTION")).isFalse();
    assertThat(actions.canPerform(List.of("RESULTS_PREVIEW"), "RESULTS201INBOXSRCHACTION/Pre-Approve")).isTrue();
    // Project screens are not granted to the main data-entry roles.
    assertThat(actions.canPerform(List.of("RESULTS_UPDATE"), "RESULTS520PROJECTSSEARCHACTION")).isFalse();
  }

  @Test
  void grantsAreAUnionOverHeldRoles() {
    assertThat(actions.canPerform(List.of("RESULTS_PREVIEW", "RESULTS_VIEW_ONLY"), "RESULTS201INBOXSRCHACTION")).isTrue();
  }
}
