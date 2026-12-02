package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.common.EditSsid;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_STANDARDS.edit_standard} (nr-mof-db {@code PACKAGE_BODIES/V9.00880__RESULTS_STANDARDS.sql}
 * :673-1732) and {@code edit_ssid} (:275-467) on the online path SAVE_SU takes ({@code p_submission_ind='N'}).
 * Every check appends and none stops (except edit_ssid's regime-not-found). Checks that cannot fire online are
 * left out, as their guards are NULL there: the ESF-only ones; spatial required for a new SU (online
 * {@code p_submit_date} is NULL, so {@code SYSDATE-less > date} is unknown); SUUpdateRegime(.Var); SPRegimeMand;
 * maxAllowSDP100; regimeSPExempt (whose ELSIF branch, edit_ssid, does run); the NULL net area branch.
 *
 * <p>It also writes the FRPA 197 / regime-change audit events where legacy did, in the middle of the checks;
 * a failure rolls them back with the rest.
 */
@Component
public class Su311EditStandard {

  private final Su311Dao dao;
  private final ValidateBgc bgc;
  private final AuditService audit;

  public Su311EditStandard(Su311Dao dao, ValidateBgc bgc, AuditService audit) {
    this.dao = dao;
    this.bgc = bgc;
    this.audit = audit;
  }

  /** The SU as SAVE_SU passes it. {@code ssuId} null = a new SU. */
  public record Input(long openingId, Long ssuId, String standardsUnitId, BigDecimal maxSoil, BecFields bec,
      BigDecimal regimeId, BigDecimal netArea, String clientNumber, Su311Mode mode) {}

  /** The violations in legacy order, and the BEC values as RESULTS_VALIDATE_BGC returned them (IN OUT). */
  public record Result(List<RuleViolation> violations, BecFields bec) {}

  public Result check(Input in, Su311Dao.OpeningInfo opening, UserContext user) {
    List<RuleViolation> out = new ArrayList<>();
    BigDecimal regime = in.regimeId();

    // 5.1.1.1: a Minor Amendment must use a FRPA 197 regime.
    if (regime != null && in.mode() == Su311Mode.MIN && !dao.isElection197(regime)) {
      out.add(RuleViolation.error("results.web.usr.database.record.regimeNotValidForFRPA197", text(regime)));
    }

    boolean newRec = in.ssuId() == null || !dao.exists(in.ssuId());
    Su311Dao.UnitRow stored = newRec ? null : dao.unit(in.openingId(), in.ssuId());
    BigDecimal old = stored == null || stored.standardsRegimeId() == null ? null
        : BigDecimal.valueOf(stored.standardsRegimeId());

    // 5.1.1.3 (ptweb 45223): the regime-change audit events.
    auditRegimeChange(in, regime, old, out, user);

    // FG declared: the regime may not change.
    if (!Objects.equals(key(old), key(regime)) && dao.freeGrowingDeclared(in.ssuId())) {
      out.add(RuleViolation.error("results.web.usr.database.record.cannot.amendSU.milestone.FG"));
    }

    // SU label unique within the opening.
    Long sameLabel = dao.ssuWithLabel(in.openingId(), in.standardsUnitId());
    if (sameLabel != null && (in.ssuId() == null ? 0L : in.ssuId()) != sameLabel) {
      out.add(RuleViolation.error("results.web.usr.database.record.SUExists"));
    }

    // A new SU may not reuse a label of the opening's amendment.
    if (newRec && dao.amendmentHasLabel(in.openingId(), in.standardsUnitId())) {
      out.add(RuleViolation.error("results.web.usr.database.record.SUAmdExists"));
    }

    BigDecimal net = in.netArea();
    BigDecimal gross = opening.grossArea();
    if (net != null && net.signum() < 0) {
      out.add(RuleViolation.error("results.web.usr.database.record.SUNetAreaZero"));
    }
    if (net != null && gross != null && net.compareTo(gross) > 0) {
      out.add(RuleViolation.error("results.web.usr.database.record.SUNetAreaOpening"));
    }
    BigDecimal total = dao.totalNetArea(in.openingId(), in.ssuId(), net);
    if (nvl0(total).compareTo(nvl0(gross)) > 0) {
      out.add(RuleViolation.error("results.web.usr.database.gross.area"));
    }

    // BEC validity (any piece given), then the zone/subzone rules.
    BecFields bec = in.bec();
    if (bec.anyEntered()) {
      BecFields canonical = bgc.validate(bec);
      if (canonical == null) {
        boolean series = !bec.becSiteSeriesCd().isEmpty() || !bec.becSiteSeriesPhaseCd().isEmpty()
            || !bec.becSeral().isEmpty();
        out.add(RuleViolation.error(series ? "results.web.usr.database.record.badBECSiteSeries"
            : "results.web.usr.database.record.badBEC"));
      } else {
        bec = canonical;
      }
    }
    if (!bec.bgcSubzoneCode().isEmpty() && bec.bgcZoneCode().isEmpty()) {
      out.add(RuleViolation.error("results.web.usr.database.record.badBECZone"));
    }
    if (newRec && (bec.bgcSubzoneCode().isEmpty() || bec.bgcZoneCode().isEmpty())
        && dao.sitePlanCategory(opening.openCategoryCode())) {
      out.add(RuleViolation.error("results.web.usr.database.record.badBECSPExempt"));
    }

    // regimeSPExempt cannot fire online (its NOT(update_only OR true_action=MIN) is NULL); its ELSIF runs.
    if (regime != null) {
      editSsid(regime, !newRec, old, opening.adminDistrictNo(), in.clientNumber(), newRec ? "I" : "U", out);
    }
    return new Result(List.copyOf(out), bec);
  }

  /**
   * The audit part of edit_standard. Not SPA: a change from no / non-197 regime to a FRPA 197 one is
   * {@code audit_frpa197_regime_change} ('197', "Standard was changed to FRPA 197"). SPA with a changed regime:
   * the old regime has FSPs, {@code audit_regime_change} (SPA, "Standard was changed" + the 'Regime changed.'
   * detail); else a 197 regime, the FRPA 197 event; else a regime without FSPs, {@code audit_regime_change};
   * else {@code regimeNotValidForFRPA197}.
   */
  void auditRegimeChange(Input in, BigDecimal regime, BigDecimal old, List<RuleViolation> out, UserContext user) {
    if (in.mode() != Su311Mode.SPA) {
      if ((old == null || !dao.isElection197(old)) && dao.isElection197(regime)) {
        audit.auditFrpa197RegimeChange(in.openingId(), key(regime), key(old), "197", null, "N", user.userId(), false);
      }
      return;
    }
    if (old == null || regime == null || old.compareTo(regime) == 0) return;
    if (!dao.fspIds(old).isEmpty()) {
      audit.auditRegimeChange(in.openingId(), key(regime), key(old), "SPA", null, "N", user.userId(), false);
    } else if (dao.isElection197(regime)) {
      audit.auditFrpa197RegimeChange(in.openingId(), key(regime), key(old), "197", null, "N", user.userId(), false);
    } else if (dao.fspIds(regime).isEmpty()) {
      audit.auditRegimeChange(in.openingId(), key(regime), key(old), "SPA", null, "N", user.userId(), false);
    } else {
      out.add(RuleViolation.error("results.web.usr.database.record.regimeNotValidForFRPA197", text(regime)));
    }
  }

  /**
   * {@code edit_ssid} (the shared {@link EditSsid}): not found (stop); not APP; expired or not yet effective, and client not listed, only when
   * the regime is "changed" (an existing SU whose regime differs or was blank, or an insert); the admin district
   * not covered by the regime's org units (always).
   */
  void editSsid(BigDecimal regime, boolean found, BigDecimal prev, Long district, String clientNumber,
      String action, List<RuleViolation> out) {
    Su311Dao.RegimeFacts f = dao.regimeFacts(regime);
    EditSsid.check(regime, f == null ? null : new EditSsid.RegimeFacts(f.statusCode(), f.notCurrent(), f.clients()),
        () -> new EditSsid.Prior(found, prev), action, clientNumber, () -> dao.regimeHasClient(regime, clientNumber),
        () -> dao.regimeCoversDistrict(regime, district), out);
  }

  /** The regime id as the audit API's Long (regime ids are integers; a fraction never matches a regime). */
  static Long key(BigDecimal id) {
    return id == null ? null : id.longValue();
  }

  private static BigDecimal nvl0(BigDecimal b) {
    return b == null ? BigDecimal.ZERO : b;
  }

  private static String text(BigDecimal b) {
    return Su311Dao.text(b);
  }
}
