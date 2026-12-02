package ca.bc.gov.nrs.results.api.opening.tenure;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_TENURE_VALIDATION} (standalone procedure, nr-mof-db
 * {@code PROCEDURES/V7.02430__RESULTS_TENURE_VALIDATION.sql}): validates a
 * licence / CP / block / mark against CUT_BLOCK_OPEN_ADMIN, PROV_FOREST_USE,
 * HAULING_AUTHORITY and the opening district, and resolves the values.
 * Messages are collected in the procedure's order; the resolved values are
 * returned only when there is none (otherwise the inputs come back).
 *
 * <p><b>Shared port</b> (RESULTS305 ADD and RESULTS302 EDIT_TENURE both call
 * it; keep this API stable):
 * <ul>
 *   <li>{@link #validate(Long, String, TenureValues)}: the whole procedure.
 *       Inputs are the opening's {@code ADMIN_DISTRICT_NO} and
 *       {@code OPEN_CATEGORY_CODE} and the entered tenure ({@code null} =
 *       blank; callers trim/upper-case first as their legacy form did).
 *       Returns {@link Result}: {@code errors} (legacy keys, in order:
 *       tenure.mandatory, LicenceNotFound | LicenceCPNotFound + CPNoMark,
 *       badMark, MarkDistrict) and {@code tenure} (the resolved IN OUT values
 *       when no error: CP may become {@code ' '}, the block may become NULL;
 *       the inputs otherwise). It never throws a BusinessRuleException; the
 *       caller decides. Unguarded legacy TOO_MANY_ROWS cases throw a
 *       {@code DataAccessException} (system error).</li>
 *   <li>{@link #tenureOnAnyOpening(TenureValues)}: the 302 EDIT_TENURE
 *       "tenure already associated with another Opening ID" count (plain
 *       equality on the four resolved values, {@code opening_id IS NOT NULL};
 *       any NULL value never matches). RESULTS305 uses its own variant
 *       ({@code opening_id != :id}, in {@code CboaDao}).</li>
 *   <li>Message keys: the public {@code *_KEY} constants below and
 *       {@link #TENURE_OPENING}.</li>
 * </ul>
 * The planned-block-status check ({@code PlanningStatus}) is RESULTS302's own
 * rule, not part of this procedure.
 */
@Component
public class TenureValidation {

  public static final String TENURE_MANDATORY = "results.web.usr.database.tenure.mandatory";
  public static final String LICENCE_NOT_FOUND = "results.web.usr.database.record.LicenceNotFound";
  public static final String LICENCE_CP_NOT_FOUND = "results.web.usr.database.record.LicenceCPNotFound";
  public static final String CP_NO_MARK = "results.web.usr.database.record.CPNoMark";
  public static final String BAD_MARK = "results.web.usr.database.record.badMark";
  public static final String MARK_DISTRICT = "results.web.usr.database.record.MarkDistrict";
  /** "Tenure is already associated with another Opening ID." */
  public static final String TENURE_OPENING = "results.web.usr.database.record.tenureOpening";

  private final TenureValidationDao dao;
  private final CboaDao cboa;

  public TenureValidation(TenureValidationDao dao, CboaDao cboa) {
    this.dao = dao;
    this.cboa = cboa;
  }

  /** The procedure's outcome: its messages in order, and the IN OUT tenure values. */
  public record Result(List<RuleViolation> errors, TenureValues tenure) {
    public boolean ok() {
      return errors.isEmpty();
    }
  }

  /**
   * RESULTS302 EDIT_TENURE (V9.00798): {@code COUNT(1) FROM cut_block_open_admin WHERE
   * ff = :ff AND cp = :cp AND cb = :cb AND timber_mark = :tm AND opening_id IS NOT NULL} &gt; 0.
   */
  public boolean tenureOnAnyOpening(TenureValues resolved) {
    return dao.tenureOnAnyOpeningCount(resolved) > 0;
  }

  /** The whole {@code RESULTS_TENURE_VALIDATION} procedure (see the class Javadoc). */
  public Result validate(Long adminDistrictNo, String openCategoryCode, TenureValues in) {
    List<RuleViolation> errors = new ArrayList<>();
    String ff = null;
    String cp = null;
    String cb = null;
    String tm = null;

    // Lines 75-90: tenure required for the category and licence or block missing.
    if (dao.tenureRequired(openCategoryCode) && (in.forestFileId() == null || in.cutBlockId() == null)) {
      errors.add(RuleViolation.error(TENURE_MANDATORY));
    }

    // Lines 92-107: optimistic lookup (first row of the cursor).
    if (in.cutBlockId() != null) {
      List<CboaDao.CboaKey> r = cboa.resolveByBlock(in);
      if (!r.isEmpty()) {
        CboaDao.CboaKey k = r.get(0);
        ff = k.forestFileId();
        cp = k.cuttingPermitId();
        cb = k.cutBlockId();
        tm = k.timberMark();
      }
    } else if (in.cuttingPermitId() != null) {
      List<String[]> r = dao.cboaByPermit(in);
      if (!r.isEmpty()) {
        ff = r.get(0)[0];
        cp = r.get(0)[1];
        tm = r.get(0)[2];
      }
    }

    // Lines 110-161: lookup failed.
    if (ff == null) {
      if (in.forestFileId() != null) {
        if (dao.licenceCount(in.forestFileId()) == 0) {
          errors.add(RuleViolation.error(LICENCE_NOT_FOUND));
        } else {
          ff = in.forestFileId();
          // Block entered without CP assumes CP ' '.
          if (in.cuttingPermitId() != null || in.cutBlockId() != null) {
            tm = dao.timberMarkOf(in.forestFileId(), in.cuttingPermitId());
            if (tm == null) {
              errors.add(RuleViolation.error(LICENCE_CP_NOT_FOUND));
              errors.add(RuleViolation.error(CP_NO_MARK));
            } else {
              cp = in.cuttingPermitId() == null ? " " : in.cuttingPermitId();
            }
          }
        }
      }
      // Lines 140-150: the entered mark must exist in HAULING_AUTHORITY.
      if (in.timberMark() != null) {
        List<String> marks = dao.haulingAuthorityMarks(in.timberMark());
        if (marks.isEmpty()) {
          errors.add(RuleViolation.error(BAD_MARK));
        } else {
          tm = marks.get(0);
        }
      }
      // The block is not resolved on this path: cb stays NULL (lines 152-159 commented out in legacy).
    }

    // Lines 164-171: the mark's district must be the opening's (NULL on either side passes).
    if (tm != null) {
      Long markDistrict = dao.markDistrict(tm);
      if (adminDistrictNo != null && markDistrict != null && !adminDistrictNo.equals(markDistrict)) {
        errors.add(RuleViolation.error(MARK_DISTRICT));
      }
    }

    // Lines 174-179: resolved values only when no message.
    return errors.isEmpty() ? new Result(List.of(), new TenureValues(ff, cp, cb, tm)) : new Result(errors, in);
  }
}
