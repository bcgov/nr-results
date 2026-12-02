package ca.bc.gov.nrs.results.api.xml.standards;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDeclaration;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.MilestoneRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_PROCESS_XML.process_milestone} (docs/legacy/esf-submissions.md §9 C.8b; PROD PX 3940-4181), with
 * the PROD declaration UPDATE (extent-feasible indicator as submitted, no NVL), the shared
 * {@link MilestoneDeclaration#declareSuFg} and {@link MilestoneDeclaration#insertComment}.
 *
 * <p>Per row: the one MIL event "Milestone was modified" (before the first row); the SSU from the submitted SUs
 * (last match) else the stored SUs (last match); with a declared date, the future-date check, the UPDATE (no
 * revision check), the SELECT of the declare indicator (a missing milestone is NO_DATA_FOUND), and for FG
 * {@code DECLARE_SU_FG} followed by the early-due-date check (the status change has already happened, kept);
 * then the comment. The undeclare branch (existing 'Y', new not 'Y') is unreachable from ESF (a row with a
 * declared date always declares) and is not ported.
 */
@Component
public class XmlMilestoneProcessor {

  private final XmlStandardsDao dao;
  private final MilestoneDeclaration declarations;
  private final AuditService audit;

  public XmlMilestoneProcessor(XmlStandardsDao dao, MilestoneDeclaration declarations, AuditService audit) {
    this.dao = dao;
    this.declarations = declarations;
    this.audit = audit;
  }

  void process(XmlOpeningWork w, XmlStandardsState s) {
    String table = "RESULTS_ACCUMU_MILESTONE_TEMP";
    try {
      AuditContext saved = null;
      boolean audited = false;
      for (MilestoneRow m : s.milestones) {
        w.processedMilestone = true;
        table = "RESULTS_ACCUMU_MILESTONE_TEMP";
        UserContext user = XmlStandardsProcessor.submitter(w);
        if (!audited) {
          saved = audit.preserve();
          audit.startEvent(AuditEventRequest.forOpening(m.openingId(), "MIL", "Milestone was modified",
              m.submittedBy()).withXmlSubmission(m.submissionId(), "Y"));
          audited = true;
        }
        Long ssu = ssuId(s, m);
        if (m.declaredDate() != null) {
          table = "STOCKING_MILESTONE";
          if (dao.isFuture(m.declaredDate())) {
            w.add(XmlStandardsMessages.proLiteral("Declared Date must be less than or equal to Today's Date"));
            return;
          }
          dao.declareMilestone(ssu, m.milestoneType(), m.declaredDate(), m.extentFeasibleDeclaredInd(),
              m.submissionId(), m.submittedBy());
          Optional<String> declareInd = dao.milestoneDeclareInd(ssu, m.milestoneType());
          if (declareInd.isEmpty()) {
            w.add(XmlStandardsMessages.proLiteral("No Records Found on table STOCKING_MILESTONE in"
                + " RESULTS_PROCESS_XML.PROCESS_MILESTONE package/procedure"));
            return;
          }
          if ("FG".equals(m.milestoneType())) {
            declarations.declareSuFg(m.openingId(), null, user);
            LocalDate due = dao.fgDueEarly(ssu);
            if (due != null && m.declaredDate().isBefore(due)) {
              w.add(XmlStandardsMessages.proLiteral(
                  "Free Growing Milestone declaration date cannot be earlier than due date"));
              return;
            }
          }
        }
        if (m.commentText() != null) {
          table = "SILVICULTURE_COMMENT";
          if (ssu == null) {
            // The link insert of INSERT_COMMENT fails on its NOT NULL SU column (no handler there).
            throw new XmlStandardsAccumulator.XmlStandardsColumnException("ORA-01400: cannot insert NULL into"
                + " (\"THE\".\"STOCKING_MILESTONE_CMT_LINK\".\"STOCKING_STANDARD_UNIT_ID\")", 1400);
          }
          declarations.insertComment(ssu, m.milestoneType(), m.commentText(), user);
        }
      }
      if (audited) {
        audit.stop();
        audit.recover(saved);
      }
    } catch (RuntimeException ex) {
      if (!XmlStandardsMessages.handled(ex)) throw ex;
      if (XmlStandardsMessages.modified(ex)) {
        w.add(XmlStandardsMessages.proLiteral("The record in table " + table
            + " has been previously modified by another user."));
      } else {
        w.add(XmlStandardsMessages.proLiteral("An " + XmlStandardsMessages.sqlCode(ex) + ", "
            + XmlStandardsMessages.sqlErrm(ex) + " error has occurred in RESULTS_PROCESS_XML.PROCESS_MILESTONE"
            + " package/procedure"));
      }
    }
  }

  /** {@code standards_sub_cur} (the submitted SU, last row wins) else {@code standards_cur} (stored, last row). */
  static Long ssuId(XmlStandardsState s, MilestoneRow m, XmlStandardsDao dao) {
    Long id = null;
    for (SuRow su : s.sus) {
      if (su.openingId() == m.openingId() && Objects.equals(su.standardsUnitId(), m.standardsUnitId())) {
        id = su.ssuId();
      }
    }
    if (id != null) return id;
    List<Long> stored = dao.ssuIdsForLabel(m.openingId(), m.standardsUnitId());
    return stored.isEmpty() ? null : stored.get(stored.size() - 1);
  }

  private Long ssuId(XmlStandardsState s, MilestoneRow m) {
    return ssuId(s, m, dao);
  }
}
