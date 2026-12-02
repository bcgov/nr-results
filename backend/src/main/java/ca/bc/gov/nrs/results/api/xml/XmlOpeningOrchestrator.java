package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlActivityArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlStandardsArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionStatus;
import org.w3c.dom.Element;

/**
 * One {@code rst:Opening}, in legacy order (nr-resultsvc {@code OpeningProcessor.processObject/processOpening},
 * {@code OpeningCOP.accumulate/validateAccumulation/process}, {@code RESULTS_PROCESS_XML.process_xml_submission} C.2;
 * docs/legacy/esf-submissions.md §3.1-§3.3, §10), inside the file transaction:
 * <ol>
 *   <li>GML extraction of every geometry. Any GML error stops the opening unless the submission is validation-only
 *       (legacy kept going "so as to get the validation errors").</li>
 *   <li>Spatial validate-and-fix of every geometry; any error stops the opening (before the savepoint).</li>
 *   <li>Savepoint ({@code RESULTS_TRANSACTION.SAVEPOINT_CREATE}).</li>
 *   <li>{@code opening.resolve} (VALID_OPENING), then the per-opening security check (§12.5).</li>
 *   <li>Accumulation, stopping at the first step that adds a message (legacy threw on the first error string):
 *       opening + tenure, standards, disturbances, milestones, activities + polygons, then amalgamation + mapsheet
 *       (legacy {@code handleMapsheetInfo} ran after all accumulation).</li>
 *   <li>Validation: opening (with standards), forest cover when there are polygons, activities when there are
 *       activities or disturbances; all three run, then any message stops the opening.</li>
 *   <li>Processing ({@code PROCESS_XML_SUBMISSION}): every step runs regardless of messages from earlier steps (C.2
 *       step 6) until an area sets {@link XmlOpeningWork#processAborted} (legacy left step 6 early), then
 *       amalgamation only when no step added a message (C.2 step 7), then {@code finish}.</li>
 *   <li>Roll back to the savepoint when any step added a message, or always when validation-only; otherwise release
 *       it and record the render/SEA work legacy would have queued (§11.1).</li>
 * </ol>
 * Areas add messages and never throw for business errors; any exception propagates and the whole file is rolled
 * back and retried (legacy: recoverable).
 */
@Component
public class XmlOpeningOrchestrator {

  private final ObjectProvider<XmlOpeningArea> openingArea;
  private final ObjectProvider<XmlStandardsArea> standardsArea;
  private final ObjectProvider<XmlActivityArea> activityArea;
  private final XmlGmlGeometryReader geometry;
  private final XmlSecurity security;

  public XmlOpeningOrchestrator(ObjectProvider<XmlOpeningArea> openingArea,
      ObjectProvider<XmlStandardsArea> standardsArea, ObjectProvider<XmlActivityArea> activityArea,
      XmlGmlGeometryReader geometry, XmlSecurity security) {
    this.openingArea = openingArea;
    this.standardsArea = standardsArea;
    this.activityArea = activityArea;
    this.geometry = geometry;
    this.security = security;
  }

  /** Where the opening stopped (for tests and logs). */
  public enum Stage { GML, SPATIAL, RESOLVE, SECURITY, ACCUMULATE, VALIDATE, PROCESS, POSTED, VALIDATED }

  /**
   * The opening's result.
   *
   * @param work        the work with all messages
   * @param stage       where it stopped
   * @param posted      changes kept (savepoint released)
   * @param wouldRender §11.1 targets (posted only)
   */
  public record Result(XmlOpeningWork work, Stage stage, boolean posted,
      List<XmlSubmissionOutcome.RenderTarget> wouldRender) {}

  public Result run(XmlSubmissionContext ctx, XmlSubmissionRecord submitter, Element opening, TransactionStatus tx) {
    XmlOpeningArea op = required(openingArea, "XmlOpeningArea");
    XmlStandardsArea st = required(standardsArea, "XmlStandardsArea");
    XmlActivityArea ac = required(activityArea, "XmlActivityArea");

    XmlOpeningWork w = new XmlOpeningWork(ctx, opening);
    w.hasMilestoneDeclaration = !XmlGmlGeometryReader.openingItems(opening, "MilestoneDeclaration").isEmpty();

    // 1. Extraction (GML parse, reprojection, precision).
    geometry.parseAll(w);
    if (w.hasErrors() && !ctx.validationOnly()) return new Result(w, Stage.GML, false, List.of());

    // 2. validateAndFixGeometry: only validation errors stop here.
    int mark = w.messages().size();
    geometry.validateAll(w);
    if (w.messages().size() > mark) return new Result(w, Stage.SPATIAL, false, List.of());

    // 3. Savepoint.
    Object savepoint = tx.createSavepoint();

    // 4. VALID_OPENING, then security.
    if (!step(w, () -> op.resolve(w))) return rollback(tx, savepoint, w, Stage.RESOLVE);
    Element def = XmlNs.path(opening, "definedBy", "OpeningDefinition");
    XmlMessage denied = security.checkOpening(new XmlSecurity.OpeningCheck(submitter, w.openingId,
        w.hasMilestoneDeclaration, XmlNs.text(def, "openingCategoryCode"), XmlNs.text(def, "actionCode")));
    if (denied != null) {
      w.add(denied);
      return rollback(tx, savepoint, w, Stage.SECURITY);
    }

    // 5. OpeningCOP.accumulate (+ mapsheet): stop at the first failing step.
    List<Runnable> accumulate = List.of(
        () -> op.accumulateOpeningAndTenure(w),
        () -> st.accumulateStandards(w),
        () -> ac.accumulateDisturbances(w),
        () -> st.accumulateMilestones(w),
        () -> ac.accumulateActivitiesAndPolygons(w),
        // Legacy handleMapsheetInfo ran after all of OpeningCOP.accumulate; the amalgamation candidates share the
        // contract method, so they are now staged here too (staging only: it changes nothing but which first
        // accumulation message a doubly-broken opening shows).
        () -> op.accumulateAmalgamationAndMapsheet(w));
    for (Runnable r : accumulate) {
      if (!step(w, r)) return rollback(tx, savepoint, w, Stage.ACCUMULATE);
    }

    // 6. OpeningCOP.validateAccumulation: all three, then decide.
    mark = w.messages().size();
    op.validate(w);
    if (!XmlGmlGeometryReader.openingItems(opening, "ForestCoverPolygon").isEmpty()) ac.validateForestCover(w);
    if (!XmlGmlGeometryReader.openingItems(opening, "SilviculturalActivity").isEmpty()
        || !XmlGmlGeometryReader.openingItems(opening, "Disturbance").isEmpty()) {
      ac.validateActivities(w);
    }
    if (w.messages().size() > mark) return rollback(tx, savepoint, w, Stage.VALIDATE);

    // 7. PROCESS_XML_SUBMISSION: C.2 step 6 runs every step, step 7 only without errors, then steps 3-4.
    mark = w.messages().size();
    // ... except that legacy left step 6 early when C.3 process_user_data failed or C.8 met an invalid forest cover
    // geometry (the opening area sets processAborted); amalgamation is then skipped too (errors present).
    List<Runnable> process = List.of(
        () -> op.processOpening(w),
        () -> ac.processDisturbances(w),
        () -> ac.processSilviculture(w),
        () -> ac.processForestCover(w),
        () -> op.deriveOpeningGeometry(w),
        () -> st.processMilestones(w),
        () -> op.processCutBlocksAndMilestoneDates(w));
    for (Runnable r : process) {
      if (w.processAborted) break;
      r.run();
    }
    if (w.messages().size() == mark && !w.processAborted) op.processAmalgamation(w);
    op.finish(w);
    if (w.messages().size() > mark) return rollback(tx, savepoint, w, Stage.PROCESS);

    // 8. Keep or discard.
    if (ctx.validationOnly() || w.hasErrors()) {
      tx.rollbackToSavepoint(savepoint);
      return new Result(w, Stage.VALIDATED, false, List.of());
    }
    tx.releaseSavepoint(savepoint);
    return new Result(w, Stage.POSTED, true, renderTargets(w));
  }

  /** Runs one legacy procedure; false when it added a message. */
  private static boolean step(XmlOpeningWork w, Runnable r) {
    int before = w.messages().size();
    r.run();
    return w.messages().size() == before;
  }

  private static Result rollback(TransactionStatus tx, Object savepoint, XmlOpeningWork w, Stage stage) {
    tx.rollbackToSavepoint(savepoint);
    return new Result(w, stage, false, List.of());
  }

  /**
   * §11.1 {@code ModelConverter.convert}: the opening definition when it has geometry; each activity, then each
   * disturbance, with geometry; one forest cover message when any polygon has geometry.
   */
  List<XmlSubmissionOutcome.RenderTarget> renderTargets(XmlOpeningWork w) {
    List<XmlSubmissionOutcome.RenderTarget> out = new ArrayList<>();
    Element opening = w.opening();
    Element def = XmlNs.path(opening, "definedBy", "OpeningDefinition");
    if (def != null && geometry.hasGeometry(def, w)) {
      out.add(new XmlSubmissionOutcome.RenderTarget("OPENING", "OpeningDefinition", 0,
          XmlFeatureKeys.opening(opening, w.openingId), XmlNs.text(def, "actionCode")));
    }
    int i = 0;
    for (Element a : XmlGmlGeometryReader.openingItems(opening, "SilviculturalActivity")) {
      i++;
      if (geometry.hasGeometry(a, w)) {
        out.add(new XmlSubmissionOutcome.RenderTarget("ACTIVITY", "SilviculturalActivity", i,
            XmlFeatureKeys.activity(a), XmlNs.text(a, "actionCode")));
      }
    }
    i = 0;
    for (Element d : XmlGmlGeometryReader.openingItems(opening, "Disturbance")) {
      i++;
      if (geometry.hasGeometry(d, w)) {
        out.add(new XmlSubmissionOutcome.RenderTarget("ACTIVITY", "Disturbance", i,
            XmlFeatureKeys.disturbance(d), XmlNs.text(d, "actionCode")));
      }
    }
    boolean fc = XmlGmlGeometryReader.openingItems(opening, "ForestCoverPolygon").stream()
        .anyMatch(p -> geometry.hasGeometry(p, w));
    if (fc) out.add(new XmlSubmissionOutcome.RenderTarget("FORESTCOVER", "ForestCoverPolygon", 0, "", "I"));
    return out;
  }

  private static <T> T required(ObjectProvider<T> p, String name) {
    T t = p.getIfAvailable();
    if (t == null) throw new IllegalStateException(name + " is not available; XML submissions cannot be processed.");
    return t;
  }
}
