package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.nz;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.val;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.ymd;

import ca.bc.gov.nrs.results.api.opening.milestone.DeclareEdit;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDeclaration;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.MilestoneRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_OPENING_VALIDATION.VALIDATE_MILESTONES} (docs/legacy/esf-submissions.md §7 D.8; PROD ROV
 * 1900-1985) with {@code RESULTS_MILESTONES.milestones_can_be_declared} and {@code declare_edits} (D.10), the latter
 * through the shared {@link MilestoneDeclaration#declareEdits} in its ESF form ({@link DeclareEdit#esfRef()} /
 * {@link DeclareEdit#esfValue()}).
 */
@Component
public class XmlMilestoneValidator {

  private final XmlStandardsDao dao;
  private final MilestoneDeclaration declarations;

  public XmlMilestoneValidator(XmlStandardsDao dao, MilestoneDeclaration declarations) {
    this.dao = dao;
    this.declarations = declarations;
  }

  void validate(XmlOpeningWork w, XmlStandardsState s) {
    try {
      validateMilestones(w, s);
    } catch (RuntimeException ex) {
      if (!XmlStandardsMessages.handled(ex)) throw ex;
      w.add(XmlStandardsMessages.valLiteral("An " + XmlStandardsMessages.sqlCode(ex) + ","
          + XmlStandardsMessages.sqlErrm(ex)
          + " error has occurred in RESULTS_OPENING_VALIDATION.VALIDATE_MILESTONES package/procedure."));
    }
  }

  private void validateMilestones(XmlOpeningWork w, XmlStandardsState s) {
    // The status variable is never reset; NO_DATA_FOUND keeps the previous value (NULL at first).
    String status = null;
    boolean submittedForestCover = !XmlStandardsDom.items(w.opening(), "ForestCoverPolygon").isEmpty();
    for (MilestoneRow m : s.milestones) {
      List<String> found = dao.openingStatusRows(m.openingId());
      if (!found.isEmpty()) status = found.get(0);
      // M1: NOT milestones_can_be_declared(status); a NULL status is unknown, so 238 is not raised.
      if (status != null && !"APP".equals(status) && !"FG".equals(status)) {
        w.add(val(238, null));
        continue;
      }
      // M2: the SSU from STOCKING_STANDARD_UNIT UNION the temp SUs, first row (the sorted UNION: lowest id).
      List<Long> ids = new ArrayList<>(dao.ssuIdsForLabel(m.openingId(), m.standardsUnitId()));
      for (SuRow su : s.sus) {
        if (su.openingId() == m.openingId() && Objects.equals(su.standardsUnitId(), m.standardsUnitId())) {
          ids.add(su.ssuId());
        }
      }
      if (ids.isEmpty()) {
        w.add(val(211, " Value: Standards Unit ID " + nz(m.standardsUnitId()) + " Milestone Type: "
            + nz(m.milestoneType()) + " Declared Date: " + ymd(m.declaredDate())));
        continue;
      }
      long ssu = Collections.min(ids);
      // M3: declare_edits only with a declared date.
      if (m.declaredDate() != null) {
        for (DeclareEdit e : declarations.declareEdits(m.openingId(), ssu, m.milestoneType(), m.declaredDate(),
            submittedForestCover)) {
          w.add(val(e.esfRef(), withSubmittedLabel(e, s, ssu).esfValue()));
        }
      }
    }
  }

  /**
   * DECLARE_EDITS' {@code cur_su} takes the submitted label (RESULTS_ACCUMU_STANDARDS_TEMP) first: the temp table
   * is this area's state, so a submitted SU's label replaces the stored one the shared port read.
   */
  private static DeclareEdit withSubmittedLabel(DeclareEdit e, XmlStandardsState s, long ssu) {
    SuRow su = s.su(ssu);
    if (su == null) return e;
    return new DeclareEdit(e.kind(), su.standardsUnitId(), e.type(), e.declaredDate(), e.dueEarlyDate());
  }
}
