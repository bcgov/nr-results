package ca.bc.gov.nrs.results.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.security.OpeningAccessRules.EditFacts;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules.UpdateFacts;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Rule-by-rule tests for the legacy opening access rules. Numbers in the test
 * names refer to the steps in docs/legacy/plsql-catalog.md
 * (USER_CAN_UPDATE_OPENING) and docs/legacy/business-rules-java.md §2.3
 * (getOpeningSecurity).
 */
class OpeningAccessRulesTest {

  static final long DCK = 1817L;
  static final long OTHER_DISTRICT = 1818L;

  static UserContext ministry(Long org, String level) {
    return new UserContext("IDIR\\X", ResultsRoles.UPDATE, true, org, level, "", "");
  }

  static UserContext licensee(String client) {
    return new UserContext("BCEID\\X", ResultsRoles.UPDATE, false, null, "", client, "00");
  }

  static UserContext bctsAsClient(Long org, String client) {
    return new UserContext("IDIR\\X", ResultsRoles.UPDATE, true, org, "T", client, "00");
  }

  @Nested
  class CanUpdate {

    @Test
    void step3_viewableCategoryLetsAnyoneUpdate() {
      var f = new UpdateFacts(OTHER_DISTRICT, true, false, null, false);
      assertThat(OpeningAccessRules.canUpdate(licensee("00000001"), f)).isTrue();
    }

    @Test
    void step4_bctsUserOwningTheFileMayUpdate() {
      var f = new UpdateFacts(OTHER_DISTRICT, false, true, null, false);
      assertThat(OpeningAccessRules.canUpdate(bctsAsClient(DCK, "00000001"), f)).isTrue();
    }

    @Test
    void step4_bctsUserOtherwiseNeedsMatchingBctsOrgUnit() {
      assertThat(OpeningAccessRules.canUpdate(bctsAsClient(DCK, "00000001"),
          new UpdateFacts(OTHER_DISTRICT, false, false, DCK, false))).isTrue();
      assertThat(OpeningAccessRules.canUpdate(bctsAsClient(DCK, "00000001"),
          new UpdateFacts(OTHER_DISTRICT, false, false, null, false))).isFalse();
    }

    @Test
    void step5_ministryUserInTheOpeningsDistrict() {
      assertThat(OpeningAccessRules.canUpdate(ministry(DCK, "D"),
          new UpdateFacts(DCK, false, false, null, false))).isTrue();
      assertThat(OpeningAccessRules.canUpdate(ministry(DCK, "D"),
          new UpdateFacts(OTHER_DISTRICT, false, false, null, false))).isFalse();
    }

    @Test
    void step5_regionOrHqUser() {
      assertThat(OpeningAccessRules.canUpdate(ministry(1L, "R"),
          new UpdateFacts(OTHER_DISTRICT, false, false, null, true))).isTrue();
    }

    @Test
    void step6_licenseeMustOwnTheFile() {
      assertThat(OpeningAccessRules.canUpdate(licensee("00000001"),
          new UpdateFacts(DCK, false, true, null, false))).isTrue();
      assertThat(OpeningAccessRules.canUpdate(licensee("00000001"),
          new UpdateFacts(DCK, false, false, null, false))).isFalse();
    }
  }

  @Nested
  class EditEnabled {

    @Test
    void rule1_noClientOpeningEnabledForMinistry() {
      assertThat(OpeningAccessRules.editEnabled(ministry(DCK, "D"),
          new EditFacts("1", "", OTHER_DISTRICT, "A1", null, null, "FTML"))).isTrue();
    }

    @Test
    void rule2_matchingClientEnabled() {
      assertThat(OpeningAccessRules.editEnabled(licensee("00000001"),
          new EditFacts("1", "00000001", DCK, "A1", null, null, "FTML"))).isTrue();
    }

    @Test
    void rule3_otherDistrictDisabledButRegionRollupEnabled() {
      var f = new EditFacts("1", "00000009", OTHER_DISTRICT, "A1", 5L, null, "FTML");
      assertThat(OpeningAccessRules.editEnabled(ministry(DCK, "D"), f)).isFalse();
      assertThat(OpeningAccessRules.editEnabled(ministry(5L, "R"), f)).isTrue();
      assertThat(OpeningAccessRules.editEnabled(ministry(99L, "H"), f)).isTrue();
    }

    @Test
    void rule4_tsoMustMatchBctsOrgUnitEvenInOwnDistrict() {
      var f = new EditFacts("1", "00000009", DCK, "A1", null, 77L, "FTML");
      assertThat(OpeningAccessRules.editEnabled(ministry(DCK, "T"), f)).isFalse();
      assertThat(OpeningAccessRules.editEnabled(ministry(77L, "T"),
          new EditFacts("1", "00000009", DCK, "A1", null, 77L, "FTML"))).isTrue();
    }

    @Test
    void rule5_disabledButNoLicenceIsEnabled() {
      assertThat(OpeningAccessRules.editEnabled(ministry(DCK, "D"),
          new EditFacts("1", "00000009", OTHER_DISTRICT, "", null, null, "FTML"))).isTrue();
    }

    @Test
    void rule6_disabledButAllowableCategoryIsEnabled() {
      assertThat(OpeningAccessRules.editEnabled(ministry(DCK, "D"),
          new EditFacts("1", "00000009", OTHER_DISTRICT, "A1", null, null, "nrEq"))).isTrue();
    }

    @Test
    void rule7_licenseeWithOtherClientFallsThroughEnabled() {
      // Legacy quirk kept for UI parity; the write fence (canUpdate) blocks the actual write.
      assertThat(OpeningAccessRules.editEnabled(licensee("00000001"),
          new EditFacts("1", "00000009", DCK, "A1", null, null, "FTML"))).isTrue();
    }
  }
}
