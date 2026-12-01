package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import java.util.List;

/**
 * RESULTS505 Standards Proposal (docs/legacy/screens.md "S505 Standards Proposal"): the regime (null for a new one),
 * the legacy button and field state computed server-side ({@code StandardsButtonManager}), and the new-regime
 * defaults ({@code setDefaults}).
 *
 * @param regime          the regime with the selected layer; null when new
 * @param usedBySsu       {@code RESULTS_SREG_USED_BY_SSU}: SUs using the regime, as text ("0" when new)
 * @param buttons         the button / field state
 * @param orgUnitOptions  {@code getShownOrgUnitCodes}: the filtered org units when Save is enabled, else all
 * @param defaults        the new-regime defaults; null for an existing regime
 */
public record Std505Screen(StandardsRegimeView regime, String usedBySsu, Buttons buttons,
    List<CodeEntry> orgUnitOptions, Defaults defaults) {

  public Std505Screen {
    orgUnitOptions = orgUnitOptions == null ? List.of() : List.copyOf(orgUnitOptions);
  }

  /**
   * @param save             {@code getEnableSave} (Save, Save/Cancel/Update/Delete Attachment and Bgc, Save/Cancel
   *                         Layer, Convert)
   * @param selection        {@code getSelectionEnabled} (org unit {@code < > << >>})
   * @param client           {@code getEnableClient} (Client field, Select Client, remove clients)
   * @param layerSpecies     {@code getEnableLayerSpecies}
   * @param deleteLayer      {@code getEnableDeleteLayer}
   * @param copyLayers       {@code getCopyLayerEnabled}
   * @param copy             {@code getEnableCopy}
   * @param submit           {@code getEnableSubmit}
   * @param delete           {@code getEnableDelete}
   * @param defaultIndEditable Ministry Default Standard select ({@code hasApproveAuthority} or sysadmin)
   * @param effectiveDisabled  Effective date locked ({@code RESULTS_STANDARDS_LINKED_FSP = 'Y'})
   */
  public record Buttons(boolean save, boolean selection, boolean client, boolean layerSpecies, boolean deleteLayer,
      boolean copyLayers, boolean copy, boolean submit, boolean delete, boolean defaultIndEditable,
      boolean effectiveDisabled) {
  }

  /**
   * {@code setDefaults}: obligation "Y", the user's client (licensees, and ministry users acting for a client) and
   * the user's org unit.
   */
  public record Defaults(String regenObligationInd, List<StandardsRegimeView.Client> clients,
      List<Long> orgUnitNos) {

    public Defaults {
      clients = clients == null ? List.of() : List.copyOf(clients);
      orgUnitNos = orgUnitNos == null ? List.of() : List.copyOf(orgUnitNos);
    }
  }
}
