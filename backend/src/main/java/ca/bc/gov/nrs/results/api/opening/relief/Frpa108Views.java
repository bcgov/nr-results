package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.io.InputStream;
import java.util.List;

/**
 * Request and response shapes of RESULTS108 FRPA s.108 Application (docs/legacy/screens.md "RESULTS108 FRPA
 * Application"; {@code Results108FrpaAppBean}, {@code FrpaAttachmentBean}, {@code Results108FrpaAmendmentsBean}).
 * Texts are legacy's ({@code ""} for NULL); dates are {@code YYYY-MM-DD}.
 */
public final class Frpa108Views {

  private Frpa108Views() {}

  /**
   * The screen (legacy {@code GET_SILV_APP} + {@code RESULTS_108_FRPA_AMENDMENTS.GET} + the two opening code lists).
   *
   * @param tombstone        the opening header
   * @param application      the shown application, or null (none yet / Add New)
   * @param numberOfApps     {@code P_NUMBER_OF_APPS}: the opening's applications
   * @param selectedRecord   1-based position of the shown application in {@code silv_relief_application_no DESC}
   *                         order (legacy {@code p_selected_record}); null when none is shown
   * @param amendmentOpeningId / amendmentNumber the amendment the application is (or will be) saved with: its
   *                         own, else for an AMD/SUB opening the current {@code OPENING_AMENDMENT_HISTORY} one
   * @param disturbances     {@code results.lookup.frpaDisturbanceList}: the opening's completed DN activities
   * @param forestCoverDates {@code results.lookup.getForCvrObsDate}
   * @param amendedSus       {@code RESULTS_108_FRPA_AMENDMENTS.GET}, only for an AMD/SUB opening with an amendment
   * @param preApproval      the existing pre-approval (RESULTS_INBOX_PREVIEW) of the application, or null
   * @param buttons          legacy button enable rules, computed for the caller
   * @param messages         confirmations / e-mail warnings of the request that produced this view
   */
  public record View(
      Tombstone tombstone,
      Application application,
      int numberOfApps,
      Integer selectedRecord,
      Long amendmentOpeningId,
      Long amendmentNumber,
      List<Option> disturbances,
      List<Option> forestCoverDates,
      List<AmendedSu> amendedSus,
      PreApproval preApproval,
      Buttons buttons,
      List<UiMessage> messages) {

    public View withMessages(List<UiMessage> m) {
      return new View(tombstone, application, numberOfApps, selectedRecord, amendmentOpeningId, amendmentNumber,
          disturbances, forestCoverDates, amendedSus, preApproval, buttons, m);
    }
  }

  /** One dropdown entry. */
  public record Option(String code, String description) {}

  /** {@code SILV_RELIEF_APPLICATION} with its disturbance, regimes and attachments. */
  public record Application(
      long applicationId,
      long applicationNo,
      String statusCode,
      String statusDesc,
      Disturbance disturbance,
      String preEventForestCoverDate,
      String postEventForestCoverDate,
      Long amendmentOpeningId,
      Long openingAmendmentNumber,
      String obligationReliefInd,
      String obligationMetInd,
      String causeDamageInd,
      String officiallyInducedErrorInd,
      String dueDiligenceInd,
      String authorizationCheckedInd,
      String submittedDate,
      String submittedByUserid,
      String approvedDate,
      String approvedByUserid,
      String rejectComment,
      long revisionCount,
      List<Regime> regimes,
      List<Attachment> attachments) {}

  /**
   * The disturbance grid ({@code GET DISTURBANCE} / the GET detail columns).
   *
   * @param mapImageId latest ACTIVITY_TU_MAP_IMAGE id ("Activity Map" Y link), or null ("N")
   */
  public record Disturbance(
      long activityTreatmentUnitId,
      String baseCode,
      String techniqueCode,
      String disturbanceDesc,
      String systemCode,
      String variantCode,
      String phaseCode,
      String startDate,
      String completionDate,
      String area,
      Long mapImageId) {}

  /** A planned activity regime row ({@code SILV_RELIEF_ATU_REGIME}); labels "CODE - desc" as the cursor. */
  public record Regime(
      long regimeId,
      String baseCode,
      String techniqueCode,
      String methodCode,
      String fundSourceCode,
      String base,
      String technique,
      String method,
      String fundSource,
      String treatmentAmount,
      String plannedTreatmentCost,
      String activityLicenseeId,
      long revisionCount,
      String updateTimestamp) {}

  /** A {@code RESULTS_FRPA_ATTACHMENT} row; the size comes from object storage ("n.nn" KB). */
  public record Attachment(
      long attachmentId,
      String name,
      String description,
      String mimeTypeCode,
      String fileSizeKb,
      String updateUserid,
      long revisionCount) {}

  /** {@code RESULTS_108_FRPA_AMENDMENTS.GET}: amend_updated_ind 'Y' is the RESULTS312 link. */
  public record AmendedSu(String standardsUnitId, long stockingStandardUnitId, String amendUpdatedInd) {}

  /** {@code RESULTS_INBOX_PREVIEW} of the application. */
  public record PreApproval(long previewId, String previewerUserid, String datePreviewed, String comment) {}

  /**
   * Legacy {@code Results108FRPAAppForm} button rules for the caller (server enforces the same on each write).
   *
   * @param save         {@code getSaveIsEnabled}: status blank or DFT, SA/AP/DE role, 325 Save + opening security
   * @param submit       {@code getSubmitIsEnabled}: an application exists and {@code save}
   * @param saveActivity {@code getSaveActivityIsEnabled}: application exists, status DFT and the same role rules
   *                     (also the attachment Save/Cancel)
   * @param approve      {@code getApproveIsEnabled}
   * @param notApprove   {@code getRejectIsEnabled}
   * @param preApproveVisible {@code getIsPreviewVisible}: not Approve-enabled, a PREVIEW user, no pre-approval
   * @param maintain     the role and opening-security part alone (Save of a new application after Add New)
   */
  public record Buttons(boolean maintain, boolean save, boolean submit, boolean saveActivity, boolean approve,
      boolean notApprove,
      boolean preApproveVisible) {}

  // ---------------------------------------------------------------- requests

  /**
   * Save / Submit of the application (the posted form fields legacy passed to {@code MAINLINE('SAVE')}).
   * Submitted / approved / reject values, the amendment and the number are not taken from the client.
   *
   * @param applicationId null for a new application (Save only)
   * @param revisionCount the application's revision count (required with an id)
   */
  public record SaveRequest(
      Long applicationId,
      Long revisionCount,
      String disAtuId,
      String preEventForestCoverDate,
      String postEventForestCoverDate,
      String obligationReliefInd,
      String obligationMetInd,
      String causeDamageInd,
      String officiallyInducedErrorInd,
      String dueDiligenceInd,
      String authorizationCheckedInd,
      TombstoneKeyCheck keyCheck) {}

  /**
   * Save Activity ({@code SAVE ITEM}); {@code regimeId} null adds a regime. Values as typed (legacy strings).
   *
   * @param regimeRevisionCount the regime's revision count when updating (register R7: checked)
   */
  public record RegimeRequest(
      Long regimeId,
      Long regimeRevisionCount,
      String silvBaseCode,
      String silvTechniqueCode,
      String silvMethodCode,
      String silvFundSourceCode,
      String treatmentAmount,
      String fundingCost,
      String activityLicenseeId,
      TombstoneKeyCheck keyCheck) {}

  /** Delete of the application, a regime or an attachment: the row's revision and the key-changed check. */
  public record DeleteRequest(Long revisionCount, TombstoneKeyCheck keyCheck) {}

  /** Approve (screen): the application's revision and the key-changed check. */
  public record ApproveRequest(Long revisionCount, TombstoneKeyCheck keyCheck) {}

  /** Not Approve: the reject comment (required) and the application's revision. */
  public record RejectRequest(Long revisionCount, String rejectComment) {}

  /** Pre-Approve: the previewer's optional comment (confirmPreApprove.jsp). */
  public record PreApproveRequest(String comment) {}

  /**
   * Save Attachment (multipart part {@code request}); a new attachment has no id in the URL.
   *
   * @param revisionCount the attachment's revision when updating
   */
  public record AttachmentRequest(String description, Long revisionCount, TombstoneKeyCheck keyCheck) {}

  /** View of an attachment: the stream to send with its download name. Caller closes the stream. */
  public record AttachmentContent(String fileName, String contentType, InputStream stream) {}
}
