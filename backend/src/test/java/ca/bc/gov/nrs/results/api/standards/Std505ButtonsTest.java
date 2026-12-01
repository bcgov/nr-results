package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Regime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * StandardsButtonManager rules for RESULTS505 (business-rules-java.md 4.5; screens.md S505 {@code getEnableSave} and
 * section 6), with the real RESULTS505 / RESULTS205 grants.
 */
class Std505ButtonsTest {

  static final UserContext D10 = StandardsRegimeButtonsTest.DISTRICT_10;
  static final UserContext D99 = StandardsRegimeButtonsTest.DISTRICT_99;
  static final UserContext TSO = StandardsRegimeButtonsTest.TSO;
  static final UserContext LICENSEE = StandardsRegimeButtonsTest.LICENSEE;
  static final UserContext IDIR_CLIENT = new UserContext("IDIR\\C", null, true, 99L, "D", "00001234", "00");

  static Caller caller(UserContext u, String... roles) {
    return StandardsRegimeButtonsTest.caller(u, roles);
  }

  static Regime regime(String status, boolean fsp) {
    return new Regime(5L, status, fsp, List.of(10L), List.of("00001234"), "");
  }

  static final Regime NEW = new Regime(null, "", false, List.of(), List.of(), "");

  static StandardsRegimeButtons b(Caller c, Regime r) {
    return new StandardsRegimeButtons(Std505Service.SCREEN, c, r);
  }

  @Test
  void enableSaveFollowsTheLegacyOrder() {
    // 1. no Save grant
    assertThat(b(caller(D10, ResultsRoles.VIEW_ONLY), regime("DFT", false)).enableSave()).isFalse();
    // 2. TSO user, even on an FSP-linked regime of another org unit
    assertThat(b(caller(TSO, ResultsRoles.UPDATE), regime("APP", true)).enableSave()).isTrue();
    // 3. sysadmin
    assertThat(b(caller(D99, ResultsRoles.SYSTEM_ADMIN), regime("APP", true)).enableSave()).isTrue();
    // 4. FSP-linked
    assertThat(b(caller(D10, ResultsRoles.UPDATE), regime("DFT", true)).enableSave()).isFalse();
    // 5. new regime
    assertThat(b(caller(D99, ResultsRoles.UPDATE), NEW).enableSave()).isTrue();
    // 6. org unit match, status not checked (legacy)
    assertThat(b(caller(D10, ResultsRoles.UPDATE), regime("APP", false)).enableSave()).isTrue();
    // 7. client match
    assertThat(b(caller(LICENSEE, ResultsRoles.UPDATE), regime("DFT", false)).enableSave()).isTrue();
    // 8. no match
    assertThat(b(caller(D99, ResultsRoles.UPDATE), regime("DFT", false)).enableSave()).isFalse();
  }

  @Test
  void previewHoldsTheSaveButtonOn505() {
    assertThat(b(caller(D10, ResultsRoles.PREVIEW), regime("DFT", false)).enableSave()).isTrue();
  }

  @Test
  void submitNeedsDraftALayerAndSaveWithoutTheFspClause() {
    Caller c = caller(D10, ResultsRoles.UPDATE);
    assertThat(b(c, regime("DFT", false)).enableSubmit(true)).isTrue();
    assertThat(b(c, regime("DFT", false)).enableSubmit(false)).isFalse();
    assertThat(b(c, regime("SUB", false)).enableSubmit(true)).isFalse();
    // getEnableSaveNonFsp ignores the FSP link
    assertThat(b(c, regime("DFT", true)).enableSubmit(true)).isTrue();
    // ... and the TSO clause
    assertThat(b(caller(TSO, ResultsRoles.UPDATE), regime("DFT", false)).enableSubmit(true)).isFalse();
    assertThat(b(caller(D10, ResultsRoles.VIEW_ONLY), regime("DFT", false)).enableSubmit(true)).isFalse();
  }

  @Test
  void deleteNeedsDraftAndSave() {
    Caller c = caller(D10, ResultsRoles.UPDATE);
    assertThat(b(c, regime("DFT", false)).enableDelete()).isTrue();
    assertThat(b(c, regime("SUB", false)).enableDelete()).isFalse();
    assertThat(b(c, regime("DFT", true)).enableDelete()).isFalse();
    assertThat(b(caller(D99, ResultsRoles.UPDATE), regime("DFT", false)).enableDelete()).isFalse();
  }

  @Test
  void copyNeedsALayerAndNoFspUnlessSysadmin() {
    assertThat(b(caller(D99, ResultsRoles.UPDATE), regime("APP", false)).enableCopy(true)).isTrue();
    assertThat(b(caller(D99, ResultsRoles.UPDATE), regime("APP", false)).enableCopy(false)).isFalse();
    assertThat(b(caller(D10, ResultsRoles.UPDATE), regime("APP", true)).enableCopy(true)).isFalse();
    assertThat(b(caller(D10, ResultsRoles.SYSTEM_ADMIN), regime("APP", true)).enableCopy(true)).isTrue();
    assertThat(b(caller(D10, ResultsRoles.VIEW_ONLY), regime("APP", false)).enableCopy(true)).isFalse();
  }

  @Test
  void layerSpeciesAndDeleteLayerNeedSaveAndALayer() {
    Caller c = caller(D10, ResultsRoles.UPDATE);
    assertThat(b(c, regime("DFT", false)).enableLayerSpecies(true)).isTrue();
    assertThat(b(c, regime("DFT", false)).enableLayerSpecies(false)).isFalse();
    assertThat(b(c, regime("DFT", false)).enableDeleteLayer(true)).isTrue();
    assertThat(b(caller(D99, ResultsRoles.UPDATE), regime("DFT", false)).enableDeleteLayer(true)).isFalse();
    // PREVIEW holds Save but not Delete Layer
    assertThat(b(caller(D10, ResultsRoles.PREVIEW), regime("DFT", false)).enableDeleteLayer(true)).isFalse();
  }

  @Test
  void copyLayersNeedsASelectedLayerWithAValue() {
    Caller c = caller(D10, ResultsRoles.UPDATE);
    assertThat(b(c, regime("DFT", false)).copyLayerEnabled("4", true)).isTrue();
    assertThat(b(c, regime("DFT", false)).copyLayerEnabled("4", false)).isFalse();
    assertThat(b(c, regime("DFT", false)).copyLayerEnabled("", true)).isFalse();
    assertThat(b(caller(D99, ResultsRoles.UPDATE), regime("DFT", false)).copyLayerEnabled("4", true)).isFalse();
  }

  @Test
  void clientFieldsAreForSysadminOnly() {
    assertThat(b(caller(D10, ResultsRoles.SYSTEM_ADMIN), regime("DFT", false)).enableClient()).isTrue();
    assertThat(b(caller(D10, ResultsRoles.UPDATE), regime("DFT", false)).enableClient()).isFalse();
  }

  @Test
  void orgUnitSelectionByUserKind() {
    // TSO with the Save grant: always
    assertThat(b(caller(TSO, ResultsRoles.UPDATE), regime("DFT", false)).selectionEnabled()).isTrue();
    // IDIR without a client: never, even when Save is enabled
    assertThat(b(caller(D10, ResultsRoles.UPDATE), regime("DFT", false)).selectionEnabled()).isFalse();
    // IDIR with a client, BCeID, sysadmin: getEnableSave
    assertThat(b(caller(IDIR_CLIENT, ResultsRoles.UPDATE), regime("DFT", false)).selectionEnabled()).isTrue();
    assertThat(b(caller(LICENSEE, ResultsRoles.UPDATE), regime("DFT", false)).selectionEnabled()).isTrue();
    assertThat(b(caller(LICENSEE, ResultsRoles.UPDATE), regime("DFT", true)).selectionEnabled()).isFalse();
    assertThat(b(caller(D99, ResultsRoles.SYSTEM_ADMIN), regime("DFT", false)).selectionEnabled()).isTrue();
  }

  @Test
  void copy205ByIdentityAndRole() {
    assertThat(b(caller(D10, ResultsRoles.SYSTEM_ADMIN), regime("APP", true)).copy205Enabled()).isTrue();
    assertThat(b(caller(D10, ResultsRoles.APPROVAL), regime("APP", true)).copy205Enabled()).isTrue();
    assertThat(b(caller(D10, ResultsRoles.UPDATE), regime("APP", true)).copy205Enabled()).isTrue();
    assertThat(b(caller(LICENSEE, ResultsRoles.DECLARATION), regime("APP", true)).copy205Enabled()).isTrue();
    // A BCeID approver (not a legacy combination) is not allowed; nor a view-only user.
    assertThat(b(caller(LICENSEE, ResultsRoles.APPROVAL), regime("APP", true)).copy205Enabled()).isFalse();
    assertThat(b(caller(D10, ResultsRoles.VIEW_ONLY), regime("APP", true)).copy205Enabled()).isFalse();
  }

  @Test
  void editIsSysadminAndDefaultIndicatorNeedsApproveAuthority() {
    assertThat(b(caller(D10, ResultsRoles.SYSTEM_ADMIN), regime("APP", false)).editEnabled()).isTrue();
    assertThat(b(caller(D10, ResultsRoles.APPROVAL), regime("APP", false)).editEnabled()).isFalse();
    assertThat(b(caller(D10, ResultsRoles.APPROVAL), regime("APP", false)).defaultIndEditable()).isTrue();
    assertThat(b(caller(D10, ResultsRoles.UPDATE), regime("APP", false)).defaultIndEditable()).isFalse();
  }
}
