package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310FspLink;
import java.util.List;

/**
 * A standards regime as legacy {@code StandardsManager.getStandardsData} plus the layer and species stores read it
 * (RESULTS_505_STDS_PROPOSAL.GET, RESULTS_505_SUB_LAYERS GET, RESULTS_505_SUB_SPECIES GET; docs/legacy/plsql-catalog.md
 * §2.9). Read-only; shared by RESULTS205 (approval view) and RESULTS505 (edit, phase 10).
 *
 * <p>Text values are as the procs returned them ({@code VARCHAR2} / {@code TO_CHAR}), "" for NULL, so screens show
 * exactly what legacy showed.
 *
 * @param header        the P_STANDARDS_CURSOR row
 * @param fspLinks      "FSP ID" links ({@code FSPLinks.getFsp_Ids_As_Links}, docs/legacy/business-rules-java.md F14)
 * @param orgUnits      P_ORG_UNIT_CURSOR, by org unit code
 * @param clients       P_CLIENT_CURSOR
 * @param attachments   P_ATTACHMENT_CURSOR with the object-storage size
 * @param bgcZones      P_BGC_ZONE_CURSOR
 * @param layers        which layer tabs exist
 * @param layerSelected the layer shown: I, 1, 2, 3, 4 (Java {@code setDefaultLayerId}: I, then 4, 3, 2, 1)
 * @param layer         the selected layer (empty values when the regime has no such layer)
 * @param preferred     preferred species of the selected layer, by species order
 * @param acceptable    acceptable species of the selected layer, by species order
 */
public record StandardsRegimeView(
    Header header,
    List<Ssu310FspLink> fspLinks,
    List<OrgUnit> orgUnits,
    List<Client> clients,
    List<Attachment> attachments,
    List<Bgc> bgcZones,
    Layers layers,
    String layerSelected,
    Layer layer,
    List<Species> preferred,
    List<Species> acceptable) {

  public StandardsRegimeView {
    fspLinks = List.copyOf(fspLinks);
    orgUnits = List.copyOf(orgUnits);
    clients = List.copyOf(clients);
    attachments = List.copyOf(attachments);
    bgcZones = List.copyOf(bgcZones);
    preferred = List.copyOf(preferred);
    acceptable = List.copyOf(acceptable);
  }

  /** True when the regime has at least one FSP (legacy {@code fspIdList != ""}). */
  public boolean fspLinked() {
    return !header.fspIdList().isEmpty();
  }

  /**
   * P_STANDARDS_CURSOR (one row).
   *
   * @param fspIdList           {@code RESULTS_GET_FSP_ID_LIST}: up to four FSP ids, comma-separated
   * @param mofDefaultStandardInd Y/N, shown as "Yes"/"No" ({@code p_default_ind})
   * @param ripId               RESULTS_INBOX_PREVIEW_ID of the pre-approval, "" when none
   */
  public record Header(
      long standardsRegimeId,
      String fspIdList,
      String standardsRegimeName,
      String standardsObjective,
      String regulationCode,
      String regulationDescription,
      String geographicDescription,
      String standardsRegimeStatusCode,
      String statusDescription,
      String effectiveDate,
      String expiryDate,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowingEarlyOffsetYrs,
      String freeGrowingLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      String additionalStandards,
      String rejectNote,
      String submittedByUserId,
      String ripId,
      String mofDefaultStandardInd,
      String updateUserId,
      long revisionCount) {

    Header withFspIdList(String list) {
      return new Header(standardsRegimeId, list, standardsRegimeName, standardsObjective, regulationCode,
          regulationDescription, geographicDescription, standardsRegimeStatusCode, statusDescription, effectiveDate,
          expiryDate, regenObligationInd, regenDelayOffsetYrs, freeGrowingEarlyOffsetYrs, freeGrowingLateOffsetYrs,
          noRegenEarlyOffsetYrs, noRegenLateOffsetYrs, additionalStandards, rejectNote, submittedByUserId, ripId,
          mofDefaultStandardInd, updateUserId, revisionCount);
    }
  }

  /** One regime org unit. */
  public record OrgUnit(long orgUnitNo, String orgUnitCode, String orgUnitName) {
  }

  /** One regime client. */
  public record Client(String clientNumber, String clientName, String clientAcronym) {
  }

  /**
   * One attachment. {@code fileSize} is the "n KB" value (legacy S3 era printed the byte count; the KB value of the
   * pre-S3 cursor is restored, as RESULTS401 does).
   */
  public record Attachment(long standardsRegimeAttachId, String attachmentName, String attachmentDescription,
      String mimeTypeCode, String fileSize, long revisionCount) {
  }

  /** One BGC site series row (with its REVISION_COUNT for the RESULTS505 Update / Delete). */
  public record Bgc(long standardRegimeSiteSeriesId, String bgcZoneCode, String bgcSubzoneCode, String bgcVariant,
      String bgcPhase, String becSiteSeriesCd, String becSiteSeriesPhaseCd, String becSeral, long revisionCount) {
  }

  /** The layer flags of the GET cursor (single only when no layer 1-4 exists) and their layer ids. */
  public record Layers(Long singleId, Long layer1Id, Long layer2Id, Long layer3Id, Long layer4Id) {

    public boolean multi() {
      return layer1Id != null || layer2Id != null || layer3Id != null || layer4Id != null;
    }

    /** The layer id for a stocking layer code, or null. */
    public Long idFor(String code) {
      return switch (code == null ? "" : code) {
        case "I" -> singleId;
        case "1" -> layer1Id;
        case "2" -> layer2Id;
        case "3" -> layer3Id;
        case "4" -> layer4Id;
        default -> null;
      };
    }

    /** Results505StdsProposalAction.setDefaultLayerId: single, else 4, 3, 2, 1, else I. */
    public String defaultLayer() {
      if (singleId != null) return "I";
      if (layer4Id != null) return "4";
      if (layer3Id != null) return "3";
      if (layer2Id != null) return "2";
      if (layer1Id != null) return "1";
      return "I";
    }
  }

  /** RESULTS_505_SUB_LAYERS GET. */
  public record Layer(Long standardsRegimeLayerId, String stockingLayerCode, String targetStocking,
      String minHorizontalDistance, String minPrefStockingStandard, String minStockingStandard,
      String residualBasalArea, String minPostSpacing, String maxPostSpacing, String maxConifer,
      String hghtRelativeToComp, String treeSizeUnitCode, Long revisionCount) {

    public static Layer empty(String code) {
      return new Layer(null, code, "", "", "", "", "", "", "", "", "", "", null);
    }
  }

  /** RESULTS_505_SUB_SPECIES GET: {@code code || ' - ' || UPPER(description)}. */
  public record Species(String silvTreeSpeciesCode, String speciesDescription, String minHeight, long revisionCount) {
  }
}
