package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.nz;

import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS320 Forest Cover Summary ({@code Results320ForestCovSummAction.handleGet}, form
 * {@code Results320ForestCovSummForm}). Spec: docs/legacy/screens.md "F320", plsql-catalog
 * RESULTS_320_FOREST_COV_SUMM.GET. The Delete Forest Cover write is not here (core forest cover
 * package); this computes only whether its link is enabled.
 */
@Service
public class Fc320Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS320FORESTCOVSUMMACTION";

  /** {@code getSaveFCEnabled}: the WebADE action of the RESULTS328 Save. */
  public static final String FC_SAVE_ACTION = "RESULTS321OPENFORESTCOVEDITACTION/Save";

  private final Fc320Dao dao;
  private final TombstoneService tombstones;
  private final WebadeActions webade;

  public Fc320Service(Fc320Dao dao, TombstoneService tombstones, WebadeActions webade) {
    this.dao = dao;
    this.tombstones = tombstones;
    this.webade = webade;
  }

  /** {@code MAINLINE('GET')}: tombstone view rules first, then the local GET. */
  @Transactional(readOnly = true)
  public Fc320Summary get(long openingId, UserContext user) {
    Tombstone t = tombstones.requireViewable(openingId, user);
    List<Fc320Row> rows = dao.rows(openingId);
    boolean disturbance = dao.disturbanceExists(openingId);
    String category = nz(t.openCategoryCode());
    String status = t.openingStatusCode();
    boolean saveFc = webade.can(FC_SAVE_ACTION) && t.editEnabled();
    boolean sysAdmin = ResultsRoles.SYSTEM_ADMIN.equals(user.effectiveRole());
    return new Fc320Summary(nz(dao.lastActionDate(openingId)),
        dao.forestCoverCommentExists(openingId) ? "Yes" : "No", category, disturbance,
        deleteEnabled(rows.size(), sysAdmin, status),
        newEnabled(status, saveFc, category, disturbance),
        historyEnabled(rows.size()), rows);
  }

  /** {@code getFCDeleteEnabled}: rows exist, System Admin, and the status allows (RESULTS-128). */
  static boolean deleteEnabled(int rowCount, boolean systemAdmin, String status) {
    return rowCount > 0 && systemAdmin && statusAllowsChange(status);
  }

  /**
   * {@code getFCNewEnabled}: the opening is loaded (always, here), the status allows,
   * {@code getSaveFCEnabled} (RESULTS321OPENFORESTCOVEDITACTION/Save + opening security), and for
   * a category starting "FT" a disturbance must exist.
   */
  static boolean newEnabled(String status, boolean saveFcEnabled, String category, boolean disturbance) {
    boolean canCreateNew = !(nz(category).startsWith("FT") && !disturbance);
    return statusAllowsChange(status) && saveFcEnabled && canCreateNew;
  }

  /** {@code getFCHistoryEnabled}: the grid has rows. */
  static boolean historyEnabled(int rowCount) {
    return rowCount > 0;
  }

  /** {@code isOpeningStatusValidToDeleteFC}: not AMG, AMD, DFT or SUB (case-insensitive, trimmed). */
  static boolean statusAllowsChange(String status) {
    return !Fc321Formats.NO_FC_CHANGE_STATUSES.contains(nz(status).trim().toUpperCase(java.util.Locale.ROOT));
  }
}
