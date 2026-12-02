package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlStandardsArea;
import org.springframework.stereotype.Service;

/**
 * The opening area of the XML submission pipeline (docs/xml-submission-opening.md): opening resolution and
 * accumulation ({@code RESULTS_XML_SUBMISSION} part 1, docs/legacy/esf-submissions.md §5), the opening / tenure /
 * amalgamation validation ({@code RESULTS_OPENING_VALIDATION}, §7 D.1-D.6, then the standards area for D.7/D.8), and
 * the opening half of {@code RESULTS_PROCESS_XML} (§9 C.2-C.4b, C.8, C.9). Each step adds legacy messages to the
 * work and never throws for a business failure; a step that finds an earlier message of its own stage stops, as
 * the legacy procedures did.
 */
@Service
public class XmlOpeningAreaService implements XmlOpeningArea {

  private final XmlOpeningResolver resolver;
  private final XmlOpeningAccumulator accumulator;
  private final XmlOpeningMapsheet mapsheet;
  private final XmlOpeningValidator validator;
  private final XmlOpeningWriter writer;
  private final XmlGeometryReader geometry;
  private final XmlStandardsArea standards;

  XmlOpeningAreaService(XmlOpeningResolver resolver, XmlOpeningAccumulator accumulator, XmlOpeningMapsheet mapsheet,
      XmlOpeningValidator validator, XmlOpeningWriter writer, XmlGeometryReader geometry, XmlStandardsArea standards) {
    this.resolver = resolver;
    this.accumulator = accumulator;
    this.mapsheet = mapsheet;
    this.validator = validator;
    this.writer = writer;
    this.geometry = geometry;
    this.standards = standards;
  }

  /** VALID_OPENING (§5): the opening id (existing, or new from O_SEQ for an insert / amalgamation). */
  @Override
  public void resolve(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    s.input = XmlOpeningInput.parse(w.opening());
    resolver.resolve(w, s);
  }

  /**
   * {@code OpeningCOP.accumulateOpeningDef} up to the standards (COP 150-163): only with an OpeningDefinition,
   * ACCUMULATE_OPENING then ACCUMULATE_TENURE for each tenure; the first failing call stops the opening.
   */
  @Override
  public void accumulateOpeningAndTenure(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    XmlOpeningInput.Definition d = s.input == null ? null : s.input.definition();
    if (d == null) return;
    // The OpeningDefinition extentOf, as accumulate_opening received it (validated and fixed, §2.5). Earlier GML
    // messages do not stop this step (validation-only kept going); a new message from the read does.
    int mark = w.messages().size();
    s.geometry = geometry.read(d.element(), "Opening", w).orElse(null);
    if (w.messages().size() > mark) return;
    if (!accumulator.accumulateOpening(w, s)) return;
    for (XmlOpeningInput.TenureIn t : d.tenures()) {
      if (!accumulator.accumulateTenure(w, s, t)) return;
    }
  }

  /**
   * ACCUMULATE_AMALG for each candidate (COP 170), then {@code handleMapsheetInfo} for an insert or amalgamation
   * (OpeningProcessor; it ran after the whole accumulation, which nothing in between reads); then the
   * {@code opening_spatial_only} flag for the other areas.
   */
  @Override
  public void accumulateAmalgamationAndMapsheet(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    XmlOpeningInput.Definition d = s.input == null ? null : s.input.definition();
    if (d != null) {
      boolean ok = true;
      for (XmlOpeningInput.CandidateIn c : d.candidates()) {
        if (!accumulator.accumulateAmalg(w, s, c)) {
          ok = false;
          break;
        }
      }
      if (ok) mapsheet.handle(w, s);
    }
    w.openingSpatialOnly = s.input != null && XmlOpeningValidator.openingSpatialOnly(w, s);
  }

  /**
   * {@code OPENING_VALIDATION} (ROV 1996-2015): VALIDATE_OPENING, VALIDATE_AMALG, VALIDATE_TENURE, then
   * VALIDATE_STANDARDS and VALIDATE_MILESTONES (the standards area). An exception in VALIDATE_AMALG ends it early.
   */
  @Override
  public void validate(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    if (s.input == null) return;
    w.openingSpatialOnly = XmlOpeningValidator.openingSpatialOnly(w, s);
    if (validator.validate(w, s)) standards.validate(w);
  }

  /**
   * {@code process_xml_submission} up to the first step-6 call: {@code get_opening_id}, the SUB status of a
   * prescription amendment, C.3 {@code process_user_data}, then C.4 {@code process_opening}, which ends with C.5
   * {@code process_standards} (the standards area) for the opening row.
   */
  @Override
  public void processOpening(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    if (s.input == null) return;
    if (!writer.preamble(w, s)) return;
    writer.processOpening(w, s, () -> standards.processStandards(w));
  }

  /** C.8 (step 6, after forest cover). */
  @Override
  public void deriveOpeningGeometry(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    if (!stepSix(s)) return;
    writer.deriveOpeningGeometry(w, s);
  }

  /** C.2 step 6, after the milestones: the CBOA mainline loop and update_opening_milestones. */
  @Override
  public void processCutBlocksAndMilestoneDates(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    if (!stepSix(s)) return;
    writer.cutBlocksAndMilestoneDates(w, s);
  }

  /**
   * C.2 step 7. Legacy ran it only when no processing step left a message ({@code IF p_results IS NULL}); the
   * orchestrator makes that check (earlier GML messages of a validation-only run do not count).
   */
  @Override
  public void processAmalgamation(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    if (!stepSix(s)) return;
    writer.processAmalgamation(w, s);
  }

  /**
   * C.2 steps 3-4: the opening touch, then the empty-submission check (316). Register T1: legacy's validation-only
   * call ({@code p_post='N'}) skipped every posting step, so 316 was always reported; here a validation-only run
   * posts and is rolled back like any failure, so 316 appears only when posting would also report it.
   */
  @Override
  public void finish(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    if (s.input == null) return;
    writer.finish(w, s);
  }

  /** Step 6 ran: an opening id, C.3 succeeded and no exception ended process_xml_submission. */
  private static boolean stepSix(XmlOpeningState s) {
    return s.input != null && s.processOpeningId != 0 && !s.userDataFailed && !s.aborted;
  }
}
