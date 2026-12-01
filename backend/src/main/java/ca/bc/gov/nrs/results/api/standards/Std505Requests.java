package ca.bc.gov.nrs.results.api.standards;

import java.util.List;

/**
 * RESULTS505 Standards Proposal request and response bodies (docs/legacy/screens.md "S505 Standards Proposal").
 * Values are the form's text, as legacy bound them; revision counts are what the screen showed.
 */
public final class Std505Requests {

  private Std505Requests() {}

  /**
   * Section 1 Save ({@code RESULTS_505_STDS_PROPOSAL.SAVE}).
   *
   * @param orgUnitNos    the selected Org Unit(s) list ({@code actualOrgUnitsSelected})
   * @param clientNumbers the Client(s) list
   * @param revisionCount STANDARDS_REGIME.REVISION_COUNT as shown; null for a new regime (ADD)
   */
  public record Header(String standardsRegimeName, String mofDefaultStandardInd, String standardsObjective,
      String regulationCode, String geographicDescription, String effectiveDate, String expiryDate,
      String regenObligationInd, String regenDelayOffsetYrs, String freeGrowingEarlyOffsetYrs,
      String freeGrowingLateOffsetYrs, String noRegenEarlyOffsetYrs, String noRegenLateOffsetYrs,
      String additionalStandards, List<Long> orgUnitNos, List<String> clientNumbers, Long revisionCount) {

    public Header {
      orgUnitNos = orgUnitNos == null ? List.of() : List.copyOf(orgUnitNos);
      clientNumbers = clientNumbers == null ? List.of() : List.copyOf(clientNumbers);
    }
  }

  /** A regime-level action (Copy, Submit, Delete, Convert): the regime revision as shown. */
  public record Revision(Long revisionCount) {
  }

  /**
   * A child-row delete: the row's revision and the regime's ({@code P_STANDARDS_REVISION_COUNT}, bumped by
   * {@code UPDATE_AUDIT_INFO}).
   */
  public record ChildRevision(Long revisionCount, Long standardsRevisionCount) {
  }

  /**
   * Section 4 Save Layer ({@code RESULTS_505_SUB_LAYERS.MAINLINE('SAVE')}).
   *
   * @param revisionCount the layer's revision; null adds the layer
   */
  public record Layer(String targetStocking, String minHorizontalDistance, String minPrefStockingStandard,
      String minStockingStandard, String residualBasalArea, String minPostSpacing, String maxPostSpacing,
      String maxConifer, String hghtRelativeToComp, String treeSizeUnitCode, Long revisionCount,
      Long standardsRevisionCount) {
  }

  /** Copy Layers ({@code RESULTS_COPY_STND_LAYER} COPY, RESULTS505): the checked target layers. */
  public record CopyLayers(List<String> copyToLayers) {

    public CopyLayers {
      copyToLayers = copyToLayers == null ? List.of() : List.copyOf(copyToLayers);
    }
  }

  /**
   * Section 5 Save Preferred / Save Acceptable ({@code RESULTS_505_SUB_SPECIES.MAINLINE('SAVE')}).
   *
   * @param silvTreeSpeciesCodeOld the row being updated ("" or null when adding)
   * @param revisionCount          the species row's revision; null adds
   */
  public record Species(String silvTreeSpeciesCodeNew, String silvTreeSpeciesCodeOld, String minHeight,
      Long revisionCount, Long standardsRevisionCount) {
  }

  /** Section 3 Save Bgc ({@code SAVE_BGC_ITEM}); {@code revisionCount} null adds. */
  public record Bgc(String bgcZoneCode, String bgcSubzoneCode, String bgcVariant, String bgcPhase,
      String becSiteSeriesCd, String becSiteSeriesPhaseCd, String becSeral, Long revisionCount,
      Long standardsRevisionCount) {
  }

  /** Section 2 Save Attachment (the multipart {@code request} part). */
  public record Attachment(String attachmentDescription, Long revisionCount, Long standardsRevisionCount) {
  }

  /** RESULTS205 Save from RESULTS501: the edited dates and the regime revision. */
  public record Dates(String effectiveDate, String expiryDate, Long revisionCount) {
  }

  /** The confirmation texts and the screen re-read after the write (legacy handleGet). */
  public record Result(List<String> messages, Std505Screen screen) {

    public Result {
      messages = messages == null ? List.of() : List.copyOf(messages);
    }
  }

  /** Copy (505 and 205): the new regime id, then the 505 screen of the copy. */
  public record CopyResult(long standardsRegimeId, List<String> messages, Std505Screen screen) {

    public CopyResult {
      messages = messages == null ? List.of() : List.copyOf(messages);
    }
  }
}
