package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.List;

/**
 * The map packages' header SELECT ... INTO errors (nr-mof-db {@code V202610091457.24/.25/.27/.28}):
 * TOO_MANY_ROWS gives {@code record.toomany:<pkg>,GET,<tables>,-1422}; NO_DATA_FOUND gives
 * {@code record.noRecord} (335, 336, 342) or {@code record.invalid:<pkg>,GET,<tables>} (337).
 */
final class MapGeoErrors {

  static final String NO_RECORD = "results.web.usr.database.record.noRecord";
  static final String INVALID = "results.web.usr.database.record.invalid";
  static final String TOO_MANY = "results.web.usr.database.record.toomany";
  /** Oracle's SQLCODE for TOO_MANY_ROWS, appended by the packages. */
  static final String TOO_MANY_ROWS = "-1422";

  private MapGeoErrors() {}

  /** The single header row, or the package's error. */
  static MapGeoHeaderDao.Row one(List<MapGeoHeaderDao.Row> rows, String pkg, String tables, boolean invalidWhenNone) {
    if (rows.isEmpty()) {
      throw new BusinessRuleException(invalidWhenNone
          ? RuleViolation.error(INVALID, pkg, "GET", tables)
          : RuleViolation.error(NO_RECORD));
    }
    if (rows.size() > 1) {
      throw new BusinessRuleException(RuleViolation.error(TOO_MANY, pkg, "GET", tables, TOO_MANY_ROWS));
    }
    return rows.get(0);
  }
}
