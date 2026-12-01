package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Dao.Facts;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * RESULTS345 rules, one method each ({@code Results345OpenAmalgForm} validators and button enables, nr-results
 * {@code web/form/Results345OpenAmalgForm.java}; docs/legacy/screens.md "RESULTS345 ... Validation" and
 * docs/legacy/business-rules-java.md "345"). The "S" rules are the legacy button enables, enforced on the server.
 */
public final class Amg345Rules {

  private Amg345Rules() {}

  public static final String ACTION = "RESULTS345OPENAMALGACTION";

  /** {@code results.web.warning.amalgamate.approve.status.only} (legacy confirmation on Go). */
  public static final String APP_ONLY = "results.web.warning.amalgamate.approve.status.only";
  /** {@code openingDistrictValidator}. */
  public static final String DISTRICT_NOT_SAME = "results.web.error.usr.app.district.not.same";
  /** {@code dupOpeningsValidator}: "Openings must have unique entries.". */
  public static final String DUPLICATES = "sil.error.usr.field.duplicateEntries";
  public static final String DUPLICATES_LABEL = "Openings";
  public static final String SAVE_SUCCESS = "results.web.warning.save.success";
  public static final String SUBMISSION_SUCCESS = "results.web.warning.amalgamation.submission.success";
  /** New (S): {@code getSlcPrimeIsEnabled} requires no primary yet. */
  public static final String PRIMARY_SELECTED = "results.error.amalgamation.request.primary.selected";
  /** New (S): {@code getSubmitIsEnabled} requires a primary and at least one listed opening. */
  public static final String INCOMPLETE = "results.error.amalgamation.request.incomplete";
  /** New (S): an opening's status is no longer APP when the request is submitted. */
  public static final String NOT_APP = "results.error.amalgamation.request.not.app";

  /**
   * Select as Primary / Add to Amalgamation List, in order: (S) the opening's status is APP
   * ({@code getSlcPrimeIsEnabled} / {@code getSlcAmalgListIsEnabled}); (S) Select as Primary only while no primary is
   * chosen; then the legacy chain {@code openingDistrictValidator} → {@code dupOpeningsValidator}.
   *
   * @param primary   the current primary's facts, or null when none
   * @param firstItem the first list item's facts, or null when the list is empty
   */
  public static RuleViolation selection(Facts candidate, boolean asPrimary, Long primaryOpeningId, Facts primary,
      List<Long> openingIds, Facts firstItem) {
    if (!"APP".equals(candidate.statusCode())) return RuleViolation.error(APP_ONLY);
    if (asPrimary && primaryOpeningId != null) return RuleViolation.error(PRIMARY_SELECTED);
    RuleViolation district = district(candidate, primaryOpeningId == null ? null : primary, firstItem);
    if (district != null) return district;
    return duplicate(candidate.openingId(), primaryOpeningId, openingIds);
  }

  /**
   * {@code openingDistrictValidator}: the opening's district must equal the primary's or, without a primary, the first
   * list item's.
   */
  static RuleViolation district(Facts candidate, Facts primary, Facts firstItem) {
    Facts other = primary != null ? primary : firstItem;
    if (other == null) return null;
    return Objects.equals(other.adminDistrictNo(), candidate.adminDistrictNo()) ? null
        : RuleViolation.error(DISTRICT_NOT_SAME);
  }

  /** {@code dupOpeningsValidator}: the opening is neither in the list nor the primary. */
  static RuleViolation duplicate(long openingId, Long primaryOpeningId, List<Long> openingIds) {
    boolean dup = (openingIds != null && openingIds.contains(openingId))
        || (primaryOpeningId != null && primaryOpeningId == openingId);
    return dup ? RuleViolation.error(DUPLICATES, DUPLICATES_LABEL) : null;
  }

  /** (S) {@code getSubmitIsEnabled}: a primary and at least one listed opening. */
  public static RuleViolation complete(Long primaryOpeningId, List<Long> openingIds) {
    return primaryOpeningId == null || openingIds == null || openingIds.isEmpty()
        ? RuleViolation.error(INCOMPLETE) : null;
  }

  /**
   * The Submit re-check of what the selection rules established, against the locked rows (legacy trusted the session
   * list): no duplicates, every opening still exists and is APP, all in the primary's district.
   *
   * @param ids    primary first
   * @param locked the openings read {@code FOR UPDATE}
   */
  public static List<RuleViolation> submit(List<Long> ids, Map<Long, Facts> locked) {
    List<RuleViolation> out = new ArrayList<>();
    Set<Long> seen = new HashSet<>();
    for (Long id : ids) {
      if (!seen.add(id)) {
        out.add(RuleViolation.error(DUPLICATES, DUPLICATES_LABEL));
        return out;
      }
    }
    Facts primary = locked.get(ids.get(0));
    for (Long id : ids) {
      Facts f = locked.get(id);
      if (f == null || !"APP".equals(f.statusCode())) out.add(RuleViolation.error(NOT_APP, String.valueOf(id)));
    }
    if (primary != null) {
      for (Long id : ids) {
        Facts f = locked.get(id);
        if (f != null && !Objects.equals(primary.adminDistrictNo(), f.adminDistrictNo())) {
          out.add(RuleViolation.error(DISTRICT_NOT_SAME));
          break;
        }
      }
    }
    return out;
  }

  /** Legacy {@code createOpeningIdListString}: "primary,id1,id2," (trailing comma), the e-mail's list too. */
  public static String openingIdList(List<Long> ids) {
    StringBuilder sb = new StringBuilder();
    for (Long id : ids) sb.append(id).append(',');
    return sb.toString();
  }
}
