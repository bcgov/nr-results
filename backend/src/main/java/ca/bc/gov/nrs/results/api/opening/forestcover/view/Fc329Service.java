package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS329 Forest Cover History ({@code Results329ForestCoverHistAction.handleGet}). Read-only.
 * Spec: docs/legacy/screens.md "F329", plsql-catalog RESULTS_329_FOREST_COVER_HIST. Details of
 * row 0 opens the current forest cover, any other row the archived one for its date; the Map
 * link (RESULTS336) is not ported yet.
 */
@Service
public class Fc329Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS329FORESTCOVERHISTACTION";

  private final Fc329Dao dao;
  private final TombstoneService tombstones;

  public Fc329Service(Fc329Dao dao, TombstoneService tombstones) {
    this.dao = dao;
    this.tombstones = tombstones;
  }

  /** {@code MAINLINE('GET')}: tombstone view rules first, then the land status snapshots. */
  @Transactional(readOnly = true)
  public List<Fc329Row> history(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    return dao.history(openingId);
  }
}
