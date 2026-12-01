package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS521 Opening Projects (opening tab "Projects"): {@code RESULTS_521_OPENING_PROJ_LIST.GET}, i.e. the opening's
 * tombstone (view security) then {@code get_list}. Read-only; Details opens RESULTS525. docs/legacy/screens.md
 * "P521". The opening gross area the proc also returned is part of the tombstone the shell already shows.
 */
@Service
public class Proj521Service {

  private final TombstoneService tombstone;
  private final SilvProjectListDao dao;

  public Proj521Service(TombstoneService tombstone, SilvProjectListDao dao) {
    this.tombstone = tombstone;
    this.dao = dao;
  }

  @Transactional(readOnly = true)
  public List<SilvProjectRow> list(long openingId, UserContext user) {
    tombstone.requireViewable(openingId, user);
    return dao.forOpening(openingId);
  }
}
