package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The opening area's private per-opening state ({@link XmlOpeningWork#attachment}): what legacy kept in
 * {@code RESULTS_ACCUMU_OPENING_TEMP}, {@code RESULTS_ACCUMU_TENURE_TEMP}, {@code RESULTS_ACCUMU_AMALG_TEMP},
 * {@code RESULTS_XML_GEOMETRY_TEMP} (opening row) and the {@code process_xml_submission} locals
 * (docs/legacy/esf-submissions.md §5, §9 C.2).
 */
final class XmlOpeningState {

  /** The parsed submission values (null until {@code resolve}). */
  XmlOpeningInput input;
  /** {@code RESULTS_ACCUMU_OPENING_TEMP} (null without an OpeningDefinition, or before accumulate_opening). */
  OpeningTemp opening;
  /** {@code RESULTS_ACCUMU_TENURE_TEMP}, in accumulation order. */
  final List<TenureTemp> tenures = new ArrayList<>();
  /** {@code RESULTS_ACCUMU_AMALG_TEMP}, in accumulation order. */
  final List<AmalgTemp> amalgs = new ArrayList<>();
  /** The OpeningDefinition geometry ({@code RESULTS_XML_GEOMETRY_TEMP}); null when none. */
  XmlGeometryValue geometry;
  /** {@code valid_opening} found an existing OPENING row (its status was read). */
  boolean openingExists;

  // process_xml_submission locals (C.2).
  /** {@code get_opening_id}: the opening id, or 0 when nothing was accumulated. */
  long processOpeningId;
  /** C.3 failed: legacy skipped the whole step 6 ({@code IF p_results IS NULL}). */
  boolean userDataFailed;
  /** An exception reached {@code process_xml_submission}'s own handler: the rest of the run (amalg, touch, 316) is skipped. */
  boolean aborted;
  /** {@code v_error_message} after step 6 (the last OUT of update_opening_milestones): blocks the opening touch. */
  String stepSixError;

  static XmlOpeningState of(XmlOpeningWork w) {
    return w.attachment(XmlOpeningState.class, XmlOpeningState::new);
  }

  /** The submitter as the write user (legacy {@code submitted_by} in every update_userid / entry_userid). */
  static UserContext writer(XmlSubmissionContext ctx) {
    UserContext u = ctx.user();
    if (u == null) return new UserContext(ctx.submittedBy(), null, ctx.userIsMinistry(), null, null, null, null);
    return new UserContext(ctx.submittedBy(), u.effectiveRole(), u.ministry(), u.orgUnitNo(), u.orgLevel(),
        u.clientNumber(), u.clientLocnCode());
  }

  /** One {@code RESULTS_ACCUMU_OPENING_TEMP} row (accumulate_opening, XS 1297-1361), mutable for set_mapsheet_info. */
  static final class OpeningTemp {
    long openingId;
    Long adminDistrictNo;
    String mapsheetGrid;
    String mapsheetLetter;
    String mapsheetSquare;
    String mapsheetQuad;
    String mapsheetSubQuad;
    String openingNumber;
    BigDecimal maxAllowPermAccessPct;
    String openCategoryCode;
    BigDecimal openingGrossArea;
    String openingLocnName;
    String prevAgeClassCode;
    String prevHeightClassCode;
    BigDecimal prevSiteIndex;
    String prevSiteIndexSourceCode;
    String prevTreeSpp1Code;
    String prevTreeSpp2Code;
    String prevStockingStatusCode;
    String prevStockingClassCode;
    String spExemptInd;
    String licenseeOpeningId;
    Long resultsSubmissionId;
    String actionCode;
    String submittedBy;
    long revisionCount;
    String spatialPresentInd;
    String captureMethodCode;
    String dataSourceCode;
    LocalDate observationDate;
    String dataQualityComment;
  }

  /** One {@code RESULTS_ACCUMU_TENURE_TEMP} row (accumulate_tenure, XS 1584-1600). */
  record TenureTemp(long openingId, String forestFileId, String cuttingPermitId, String timberMark, String cutBlockId,
      String primeLicenceInd, String submittedBy, long revisionCount) {}

  /** One {@code RESULTS_ACCUMU_AMALG_TEMP} row (accumulate_amalg, XS 1470-1484). */
  record AmalgTemp(Long openingId, String forestFileId, String cuttingPermitId, String cutBlockId,
      String primaryOpeningInd, String submittedBy, Long revisionCount) {}
}
