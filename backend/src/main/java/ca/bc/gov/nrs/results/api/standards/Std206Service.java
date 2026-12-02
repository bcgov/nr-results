package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS206 Standards popup (Results206StandardsAction, RESULTS_206_STANDARDS.GET; docs/legacy/screens.md
 * "RESULTS206 Standards (popup)"): the SUs of an opening and their standards regime ids, for the inbox "(+)" link
 * on a multi-SU opening.
 *
 * <p>Legacy rendered only the first 50 rows (pager with no page links); every row is returned here (register: Fix).
 * Legacy made no opening-security check; the opening's view check is applied as on every opening read.
 */
@Service
public class Std206Service {

  /** One row: SU and Standards ID (legacy column {@code stocking_standard_unit_id} held the regime id). */
  public record Row(long standardsUnitId, Long standardsRegimeId) {
  }

  /** @param messages "No records found." when the opening has no SU */
  public record Std206List(long openingId, List<Row> rows, List<String> messages) {
  }

  static final String NO_RECORDS = "No records found.";

  private final StandardsRegimeDao dao;
  private final TombstoneService tombstone;

  public Std206Service(StandardsRegimeDao dao, TombstoneService tombstone) {
    this.dao = dao;
    this.tombstone = tombstone;
  }

  @Transactional(readOnly = true)
  public Std206List list(long openingId, UserContext user) {
    tombstone.requireViewable(openingId, user);
    List<Row> rows = dao.openingSus(openingId).stream()
        .map(s -> new Row(s.standardsUnitId(), s.standardsRegimeId())).toList();
    return new Std206List(openingId, rows, rows.isEmpty() ? List.of(NO_RECORDS) : List.of());
  }
}
