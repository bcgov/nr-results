package ca.bc.gov.nrs.results.api.xml.standards;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlStandardsArea;
import org.springframework.stereotype.Service;

/**
 * The XML submission's stocking standards and milestones (docs/xml-submission-standards.md;
 * docs/legacy/esf-submissions.md §6 ACCUMULATE_STANDARDS / _LAYER / _LAYER_SPP / ACCUMULATE_MILESTONE, §7 D.7-D.10,
 * §9 C.5 process_standards and C.8b process_milestone). Per-opening state lives in the work's
 * {@link XmlStandardsState} attachment; business errors are added to the work, never thrown.
 */
@Service
public class XmlStandardsAreaImpl implements XmlStandardsArea {

  private final XmlStandardsAccumulator accumulator;
  private final XmlStandardsValidator standardsValidator;
  private final XmlMilestoneValidator milestoneValidator;
  private final XmlStandardsProcessor standardsProcessor;
  private final XmlMilestoneProcessor milestoneProcessor;

  public XmlStandardsAreaImpl(XmlStandardsAccumulator accumulator, XmlStandardsValidator standardsValidator,
      XmlMilestoneValidator milestoneValidator, XmlStandardsProcessor standardsProcessor,
      XmlMilestoneProcessor milestoneProcessor) {
    this.accumulator = accumulator;
    this.standardsValidator = standardsValidator;
    this.milestoneValidator = milestoneValidator;
    this.standardsProcessor = standardsProcessor;
    this.milestoneProcessor = milestoneProcessor;
  }

  static XmlStandardsState state(XmlOpeningWork w) {
    return w.attachment(XmlStandardsState.class, XmlStandardsState::new);
  }

  /**
   * {@code ACCUMULATE_STANDARDS} and its layers / species. Also sets {@link XmlOpeningWork#hasMilestoneDeclaration}
   * (§12.2: declarer roles needed), the earliest standards-area call.
   */
  @Override
  public void accumulateStandards(XmlOpeningWork w) {
    w.hasMilestoneDeclaration = !XmlStandardsDom.items(w.opening(), "MilestoneDeclaration").isEmpty();
    accumulator.accumulateStandards(w, state(w));
  }

  @Override
  public void accumulateMilestones(XmlOpeningWork w) {
    w.hasMilestoneDeclaration = !XmlStandardsDom.items(w.opening(), "MilestoneDeclaration").isEmpty();
    accumulator.accumulateMilestones(w, state(w));
  }

  /** {@code VALIDATE_STANDARDS} then {@code VALIDATE_MILESTONES} (OPENING_VALIDATION order). */
  @Override
  public void validate(XmlOpeningWork w) {
    XmlStandardsState s = state(w);
    standardsValidator.validate(w, s);
    milestoneValidator.validate(w, s);
  }

  @Override
  public void processStandards(XmlOpeningWork w) {
    if (w.processAborted) return;
    standardsProcessor.process(w, state(w));
  }

  @Override
  public void processMilestones(XmlOpeningWork w) {
    if (w.processAborted) return;
    milestoneProcessor.process(w, state(w));
  }
}
