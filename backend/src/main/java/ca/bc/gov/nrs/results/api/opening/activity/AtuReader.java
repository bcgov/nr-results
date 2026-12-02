package ca.bc.gov.nrs.results.api.opening.activity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Reads of activities for the screens and the ESF: {@code RESULTS_ATU.init(id)} / {@code get}
 * ({@link #find}), the opening's activities, and the small indicator functions the 315 / 316 / 317 GETs used.
 * No security here: callers run {@code TombstoneService.requireViewable} first (each legacy GET ran the tombstone).
 */
@Component
public class AtuReader {

  private final AtuDao dao;
  private final AtuProjects projects;

  public AtuReader(AtuDao dao, AtuProjects projects) {
    this.dao = dao;
    this.projects = projects;
  }

  /** {@code RESULTS_ATU.get}: the row, or empty (legacy swallowed NO_DATA_FOUND and left everything NULL). */
  public Optional<AtuRecord> find(long atuId) {
    Map<String, Object> row = dao.row(atuId);
    return row == null ? Optional.empty() : Optional.of(AtuRecord.fromRow(row));
  }

  /**
   * Every activity of the opening, all bases, by {@code ACTIVITY_TU_SEQ_NO} then id. Legacy 315 ordered by a
   * constant (undefined order); the screen applies its own sort.
   */
  public List<AtuRecord> listForOpening(long openingId) {
    return dao.rowsForOpening(openingId).stream().map(AtuRecord::fromRow).toList();
  }

  /** {@code RESULTS_FOREST_COVER_EXIST_IND(opening, 'N') = 'Y'}. */
  public boolean forestCoverExists(long openingId) {
    return dao.forestCoverExists(openingId);
  }

  /** {@code RESULTS_DIST_RECORD_COUNT(opening)} (online): the opening's DN activities. */
  public long disturbanceCount(long openingId) {
    return dao.disturbanceCount(openingId);
  }

  /** {@code RESULTS_GET_COMMENT(atu, NULL) = 'Y'} (315 Cmt column, 316/317 comments indicator). */
  public boolean hasComments(long atuId) {
    return dao.hasComments(atuId);
  }

  /** Map indicator: 'Y' when the activity has geometry (legacy: the rendered image flag; live maps, Q12). */
  public String mapRenderInd(long atuId) {
    return dao.mapRenderInd(atuId);
  }

  /** {@code RESULTS_PLANTING_RSLT.get_actual_number_planted}. */
  public BigDecimal actualNumberPlanted(long atuId) {
    return dao.actualNumberPlanted(atuId);
  }

  /** {@code RESULTS_SILVICULTURE_PROJECT.get_project_id(silviculture_project_id)} (317 GET, 315 list). */
  public String projectIdOf(Long silvicultureProjectId) {
    return projects.projectIdOf(silvicultureProjectId);
  }

  /** {@code get_key(project_id)} then the project status (317 SAVE's before/after status warning). */
  public String projectStatusOf(String projectId) {
    return projects.statusOf(projects.keyOf(projectId));
  }
}
