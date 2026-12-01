package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.inbox.AmendmentCopy;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcCoreDao;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcError;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcProcessor;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcValidator;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlActivityArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * The activity part of the XML upload (docs/xml-submission-activities.md): disturbances, silviculture activities,
 * planting stock and forest cover, in the legacy order the orchestrator calls (docs/legacy/esf-submissions.md §6,
 * §8 E, §9 C.6 / C.7). State between the steps lives in {@link XmlActivityState} (the temp tables).
 */
@Component
public class XmlActivityAreaImpl implements XmlActivityArea {

  static final String PROCESS_FOREST_COVER_PKG = "Called Package RESULTS_PROCESS_XML.PROCESS_FOREST_COVER.";
  static final String PROC_FOREST_COVER = "RESULTS_PROCESS_XML.PROCESS_FOREST_COVER";

  private final XmlActivityAccumulator accumulator;
  private final XmlForestCoverAccumulator forestCoverAccumulator;
  private final XmlActivityValidator validator;
  private final XmlForestCoverMilestoneValidator milestoneValidator;
  private final XmlActivityProcessor processor;
  private final XmlActivityDao dao;
  private final FcCoreDao fcDao;
  private final FcProcessor fcProcessor;
  private final AmendmentCopy amendmentCopy;
  private final XmlGeometryReader geometryReader;

  public XmlActivityAreaImpl(XmlActivityAccumulator accumulator, XmlForestCoverAccumulator forestCoverAccumulator,
      XmlActivityValidator validator, XmlForestCoverMilestoneValidator milestoneValidator,
      XmlActivityProcessor processor, XmlActivityDao dao, FcCoreDao fcDao, FcProcessor fcProcessor,
      AmendmentCopy amendmentCopy, XmlGeometryReader geometryReader) {
    this.accumulator = accumulator;
    this.forestCoverAccumulator = forestCoverAccumulator;
    this.validator = validator;
    this.milestoneValidator = milestoneValidator;
    this.processor = processor;
    this.dao = dao;
    this.fcDao = fcDao;
    this.fcProcessor = fcProcessor;
    this.amendmentCopy = amendmentCopy;
    this.geometryReader = geometryReader;
  }

  /** This area's temp rows for the opening. */
  public static XmlActivityState state(XmlOpeningWork w) {
    return w.attachment(XmlActivityState.class, XmlActivityState::new);
  }

  @Override
  public void accumulateDisturbances(XmlOpeningWork w) {
    accumulator.disturbances(w, state(w));
  }

  @Override
  public void accumulateActivitiesAndPolygons(XmlOpeningWork w) {
    XmlActivityState s = state(w);
    accumulator.activities(w, s);
    forestCoverAccumulator.polygons(w, s);
  }

  /**
   * {@code FOREST_COVER_VALIDATION} (only when the opening has polygons, {@code OpeningCOP.validateAccumulation}):
   * the shared {@link FcValidator} over the submitted rows with the ESF context, then {@code VALIDATE_MILESTONE}.
   */
  @Override
  public void validateForestCover(XmlOpeningWork w) {
    if (XmlForestCoverAccumulator.submittedPolygons(w) == 0) return;
    XmlActivityState s = state(w);
    FcAccumulation acc = s.forestCover(forestCoverContext(w, true));
    List<FcError> errors = new ArrayList<>(forestCoverValidator(s).validate(acc));
    String action = XmlActivityOpening.definitionPresent(w) ? w.actionCode : null;
    errors.addAll(milestoneValidator.validate(XmlActivityOpening.milestones(w), w.ssuIdsByLabel,
        w.existingOpeningStatusCode, action));
    for (FcError e : errors) {
      w.add(e.number() == 0 ? XmlMessage.literal(XmlMessage.Kind.VALIDATION, e.literal())
          : XmlMessage.number(XmlMessage.Kind.VALIDATION, e.number(), e.suffix()));
    }
  }

  /** {@code ACTIVITY_VALIDATION} (only when the opening has activities or disturbances). */
  @Override
  public void validateActivities(XmlOpeningWork w) {
    if (XmlActivityDom.items(w.opening(), "SilviculturalActivity").isEmpty()
        && XmlActivityDom.items(w.opening(), "Disturbance").isEmpty()) {
      return;
    }
    XmlActivityState s = state(w);
    boolean definition = XmlActivityOpening.definitionPresent(w);
    XmlActivityValidator.Context ctx = new XmlActivityValidator.Context(definition,
        definition ? w.openCategoryCode : null, XmlActivityOpening.submittedGrossArea(w),
        w.submission().adminDistrictNo(), submissionDate(w.submission()), XmlActivityOpening.submittedNetArea(w),
        tenures(w, s), fcDao.today());
    for (XmlMessage m : validator.validate(s.silvic, s.plants, ctx)) w.add(m);
  }

  @Override
  public void processDisturbances(XmlOpeningWork w) {
    if (!XmlActivityOpening.anyAccumulated(w)) return;
    processor.processDisturbances(w, state(w).silvic, user(w));
    w.openingUpdateInd = true;
  }

  @Override
  public void processSilviculture(XmlOpeningWork w) {
    if (!XmlActivityOpening.anyAccumulated(w)) return;
    XmlActivityState s = state(w);
    processor.processSilviculture(w, s.silvic, s.plants, user(w));
    w.openingUpdateInd = true;
  }

  /**
   * C.7 {@code process_forest_cover} ({@link FcProcessor}: the {@code ES} audit branch, the submitted geometry), then
   * {@code RESULTS_STANDARDS.recalc_standards_from_geom} ({@link AmendmentCopy#recalcStandardsFromGeom}: a no-op
   * but for its row lock, {@code calculate_su} returns NULL). {@code v_process_fc} is set when the forest cover is
   * not spatial-only and has polygons. A land status error is the {@code insert_errors} message with the package
   * name; processing went on in legacy, and the opening is rolled back either way.
   */
  @Override
  public void processForestCover(XmlOpeningWork w) {
    if (!XmlActivityOpening.anyAccumulated(w)) return;
    XmlActivityState s = state(w);
    FcAccumulation acc = s.forestCover(forestCoverContext(w, false));
    if (!acc.polygons().isEmpty() && !forestCoverValidator(s).isSpatialOnly(acc)) w.processedForestCover = true;
    try {
      fcProcessor.process(acc);
    } catch (BusinessRuleException e) {
      w.add(XmlMessage.key(XmlMessage.Kind.PROCESSING, XmlActivityErrors.legacyText(e), PROCESS_FOREST_COVER_PKG));
    } catch (DuplicateKeyException e) {
      w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING,
          XmlActivityProcessor.duplicate("FOREST_COVER", PROC_FOREST_COVER)));
    }
    amendmentCopy.recalcStandardsFromGeom(w.openingId);
    w.openingUpdateInd = true;
  }

  // ── helpers ──

  FcValidator forestCoverValidator(XmlActivityState s) {
    return new FcValidator(new XmlForestCoverLookups(fcDao, dao, s.silvic));
  }

  /**
   * {@code RESULTS_XML_SUBMISSION_TEMP} + the opening / standards temp rows the forest cover rules read.
   * {@code c_sub_area} = {@code NVL(opening temp gross area, get_feature_area(opening geometry, 1))}.
   */
  FcContext forestCoverContext(XmlOpeningWork w, boolean withGrossArea) {
    XmlSubmissionContext sub = w.submission();
    boolean definition = XmlActivityOpening.definitionPresent(w);
    BigDecimal gross = null;
    if (definition && withGrossArea) {
      gross = XmlActivityOpening.submittedGrossArea(w);
      if (gross == null) gross = openingGeometryArea(w);
    }
    return new FcContext(sub.submittedBy(), sub.submissionId(), submissionDate(sub),
        definition ? w.actionCode : null, definition ? w.openCategoryCode : null, gross, w.ssuIdsByLabel,
        definition);
  }

  /**
   * The submitted opening geometry's area (1 decimal). The geometry belongs to the opening area, so it is read
   * again into a scratch work: its GML messages were already reported when the opening was accumulated.
   */
  BigDecimal openingGeometryArea(XmlOpeningWork w) {
    Element def = XmlActivityDom.definition(w.opening());
    if (def == null || XmlActivityDom.child(def, "extentOf") == null) return null;
    XmlOpeningWork scratch = new XmlOpeningWork(w.submission(), w.opening());
    XmlGeometryValue g = geometryReader.read(def, "Opening", scratch).orElse(null);
    return g == null ? null : dao.featureArea1(g);
  }

  private List<XmlActivityRows.TenureRow> tenures(XmlOpeningWork w, XmlActivityState s) {
    if (s.tenures == null) s.tenures = XmlActivityOpening.tenures(w, dao);
    return s.tenures;
  }

  /** {@code TRUNC(NVL(submission_timestamp, SYSDATE))}. */
  LocalDate submissionDate(XmlSubmissionContext sub) {
    return sub.submissionTimestamp() == null ? fcDao.today() : sub.submissionTimestamp().toLocalDate();
  }

  /** The submitter as the writes' user ({@code submitted_by} is the entry / update user id legacy stamped). */
  static UserContext user(XmlOpeningWork w) {
    XmlSubmissionContext sub = w.submission();
    UserContext u = sub.user();
    if (u == null) return new UserContext(sub.submittedBy(), null, sub.userIsMinistry(), sub.adminDistrictNo(), "",
        sub.clientNumber(), sub.clientLocnCode());
    return new UserContext(sub.submittedBy(), u.effectiveRole(), u.ministry(), u.orgUnitNo(), u.orgLevel(),
        u.clientNumber(), u.clientLocnCode());
  }
}
