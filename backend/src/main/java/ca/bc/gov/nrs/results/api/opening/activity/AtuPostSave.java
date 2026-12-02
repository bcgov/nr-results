package ca.bc.gov.nrs.results.api.opening.activity;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_ATU.post_save_processing} (nr-mof-db {@code PACKAGE_BODIES/V9.00850__RESULTS_ATU.sql} 2339-2437),
 * run by {@link AtuStore#add} and {@link AtuStore#change} right after the ATU row is written:
 * <ol>
 *   <li>Planned to actual ({@code r_previous.results_ind = 'N'} and now {@code 'Y'}):
 *     <ul>
 *       <li>PL / DS: actual plant stock already present is {@code record.DataErr:Actual Plant Stock data exists};
 *           otherwise the planned stock is copied as actual (seq numbers, audit columns and revisions copied
 *           as-is; each copied row is audited as an insert, {@code RESULTS_PR_AR_IUD_TRG}).</li>
 *       <li>Any base: {@code ACT_PLANTED_NO} := the actual stock total (NULL without rows), with its own
 *           update of the ATU (revision +1, no row-count check) and its own audit details.</li>
 *     </ul></li>
 *   <li>Silviculture project status: the new project's derived status, and the old one's when the project
 *       changed ({@link AtuProjects#updateDerivedProjectStatus}, which switches the current audit event to the
 *       project's).</li>
 * </ol>
 * Errors are returned, not thrown, so that the caller can finish the legacy sequence and throw them together.
 */
@Component
public class AtuPostSave {

  public static final String DATA_ERR = "results.web.usr.database.record.DataErr";
  static final String ACTUAL_STOCK_EXISTS = "Actual Plant Stock data exists";
  /** The {@code NVL(g_silviculture_project_id, -999999999999)} sentinel. */
  static final long NO_PROJECT = -999999999999L;

  private final AtuDao dao;
  private final AtuProjects projects;
  private final AuditService audit;

  public AtuPostSave(AtuDao dao, AtuProjects projects, AuditService audit) {
    this.dao = dao;
    this.projects = projects;
    this.audit = audit;
  }

  /** {@code post_save_processing}; {@code d} holds the saved values, its id and current revision. */
  public List<RuleViolation> run(AtuDraft d, UserContext user) {
    List<RuleViolation> errors = new ArrayList<>();
    AtuRecord prev = d.previous();
    long id = d.activityTreatmentUnitId();

    if (prev != null && "N".equals(prev.resultsInd()) && "Y".equals(d.resultsInd())) {
      if (d.isPlanting()) {
        if (dao.actualPlantingCount(id) > 0) {
          errors.add(RuleViolation.error(DATA_ERR, ACTUAL_STOCK_EXISTS));
        } else {
          for (Map<String, Object> row : dao.copyPlannedPlantingToActual(id)) {
            audit.record("PLANTING_RSLT", "I", null, row);
          }
        }
      }
      BigDecimal planted = dao.actualNumberPlanted(id);
      d.setColumn(AtuColumn.ACT_PLANTED_NO, planted);
      Map<String, Object> before = dao.row(id);
      // WHERE revision_count = g_revision_count: the revision change just returned; the draft keeps it (stale
      // by one afterwards, as legacy's package variable).
      dao.updateActPlantedNo(id, planted, d.revisionCount(), user);
      Map<String, Object> after = dao.row(id);
      if (before != null && after != null) audit.record("ACTIVITY_TREATMENT_UNIT", "U", before, after);
    }

    Long oldProject = prev == null ? null : prev.silvicultureProjectId();
    Long newProject = (Long) d.value(AtuColumn.SILVICULTURE_PROJECT_ID);
    if (oldProject != null || newProject != null) {
      if (newProject != null) projects.updateDerivedProjectStatus(newProject, user);
      if (oldProject != null && !Objects.equals(oldProject, newProject == null ? NO_PROJECT : newProject)) {
        projects.updateDerivedProjectStatus(oldProject, user);
      }
    }
    return errors;
  }
}
