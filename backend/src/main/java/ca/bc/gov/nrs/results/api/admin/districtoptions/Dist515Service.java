package ca.bc.gov.nrs.results.api.admin.districtoptions;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS515 District Options (legacy {@code Results515DistrictOptionsAction} / {@code OracleDistrictOptionsManager},
 * docs/legacy/screens.md AD515): read and save a district's RESULTS_DISTRICT_PROFILE (Autogenerate Opening Numbers,
 * District Inbox Email; the address {@code notification.MailRecipients} sends district inbox mail to).
 *
 * <p>Access (S9 fix): legacy only filled the District drop-down with the user's org units and disabled it unless
 * the user was a System Admin or had several org units; the server accepted any org unit. Here a user may read or
 * save their own org unit, and a System Admin any district of their drop-down; anything else is
 * {@code results.error.forbidden}.
 */
@Service
public class Dist515Service {

  static final String ORG_LIST = "results.lookup.orgUnitFiltered";
  static final String FORBIDDEN = "results.error.forbidden";

  private final Dist515Dao dao;
  private final CodeListService codes;

  public Dist515Service(Dist515Dao dao, CodeListService codes) {
    this.dao = dao;
    this.codes = codes;
  }

  /** Screen entry: the drop-down, whether it is enabled, and the default district. */
  @Transactional(readOnly = true)
  public Dist515Context context(UserContext user, boolean systemAdmin) {
    return new Dist515Context(user.orgUnitNo(), systemAdmin, orgUnits(user));
  }

  /**
   * Go (and screen entry with the default district): "District is mandatory.", then {@code get}. An org unit that
   * does not exist or has expired comes back blank without a message (legacy {@code queryDistrictOptions} swallowed
   * {@code sil.error.usr.required}). A district without a profile row comes back with blank options.
   */
  @Transactional(readOnly = true)
  public Dist515Options get(Long searchOrgUnitNo, UserContext user, boolean systemAdmin) {
    new Violations().add(Dist515Rules.searchRequired(searchOrgUnitNo)).throwIfAny();
    requireAccess(searchOrgUnitNo, user, systemAdmin);
    return read(searchOrgUnitNo);
  }

  /**
   * Save: the form rules (district loaded, key unchanged, e-mail format), then {@code save}: no revision adds the
   * profile row, else changes it with the revision check. Returns the options re-read ("Save successful.").
   */
  @Transactional
  public Dist515Options save(Dist515SaveRequest req, UserContext user, boolean systemAdmin) {
    String email = req.inboxNotifierEmail() == null ? "" : req.inboxNotifierEmail();
    Violations v = new Violations()
        .add(Dist515Rules.loadedRequired(req.orgUnitNo()))
        .add(Dist515Rules.keyChanged(req.orgUnitNo(), req.searchOrgUnitNo()))
        .add(Dist515Rules.emailFormat(email))
        .add(Dist515Rules.emailLength(email));
    v.throwIfAny();
    long org = req.orgUnitNo();
    requireAccess(org, user, systemAdmin);
    String gen = Dist515Rules.indicator(req.openingNoGenerate());
    if (req.revisionCount() == null) {
      try {
        dao.insert(org, gen, email, user);
      } catch (DuplicateKeyException e) {
        // RDP_PK: another user added the row since Go (legacy add's DUP_VAL_ON_INDEX message).
        throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.duplicate",
            Dist515Dao.PKG, "ADD", Dist515Dao.TABLE));
      }
    } else {
      dao.update(org, req.revisionCount(), gen, email, user);
    }
    return read(org);
  }

  private Dist515Options read(long orgUnitNo) {
    String[] org = dao.orgUnit(orgUnitNo);
    if (org == null) return Dist515Options.none();
    Object[] p = dao.profile(orgUnitNo);
    if (p == null) return new Dist515Options(orgUnitNo, org[0], org[1], "", "", null, true);
    return new Dist515Options(orgUnitNo, org[0], org[1], (String) p[0], (String) p[1], (Long) p[2], true);
  }

  /** The District drop-down: {@code GET_ORG_UNIT_FILTERED} with the user's org unit. */
  List<CodeEntry> orgUnits(UserContext user) {
    return codes.list(ORG_LIST, user.orgUnitNo() == null ? null : Long.toString(user.orgUnitNo()));
  }

  void requireAccess(long orgUnitNo, UserContext user, boolean systemAdmin) {
    if (Objects.equals(user.orgUnitNo(), orgUnitNo)) return;
    if (systemAdmin) {
      String code = Long.toString(orgUnitNo);
      if (orgUnits(user).stream().anyMatch(c -> code.equals(c.code()))) return;
    }
    throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
  }
}
