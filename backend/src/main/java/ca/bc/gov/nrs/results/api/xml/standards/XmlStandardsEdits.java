package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.num;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.nz;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.val;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.ymd;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.common.EditSsid;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311Dao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311MilestoneDao;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.OpeningFacts;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.LayerRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SppRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The {@code RESULTS_STANDARDS} helper edits VALIDATE_STANDARDS calls with {@code p_submission_ind = 'Y'}
 * (docs/legacy/esf-submissions.md §7 D.9; PROD {@code RESULTS_STANDARDS.PKS} 502-2593): {@code edit_ssid},
 * {@code edit_standard_obligation}, {@code edit_standard}, {@code edit_standard_amd}, plus
 * {@code RESULTS_MILESTONES.regen_no_regen_edit} (D.10). Every rule appends an ESF error (number + the legacy
 * suffix) and none stops the others. The rules that cannot fire from ESF stay off (register R5): E4 / E16 test the
 * never-passed {@code p_audit_mode}; E30 / A17 (241) need {@code results_spatial_util.calculate_su}, which PROD
 * hard-wires to NULL. {@code edit_standard} also writes the FRPA 197 / regime-change audit events where legacy did.
 */
@Component
public class XmlStandardsEdits {

  /** {@code RESULTS_CONSTANTS.C_SSID_GRACE_PERIOD_DATE}. */
  static final LocalDateTime SSID_GRACE_PERIOD = LocalDate.of(2007, 12, 31).atStartOfDay();
  /** {@code RESULTS_CONSTANTS.C_RESULTS_PROD_RLS_DATE}. */
  static final LocalDateTime RESULTS_PROD_RLS = LocalDate.of(2003, 12, 1).atStartOfDay();
  /** {@code RESULTS_CONSTANTS.C_SPATIAL_CONVERSION_DATE}. */
  static final LocalDate SPATIAL_CONVERSION = LocalDate.of(2005, 5, 1);
  /** The regime-mandatory cut-off of rules 81. */
  static final LocalDateTime REGIME_MANDATORY = LocalDate.of(2002, 12, 17).atStartOfDay();

  private static final DateTimeFormatter YEAR_MONTH = DateTimeFormatter.ofPattern("uuuu-MM");

  /**
   * What VALIDATE_STANDARDS hands the edits for the opening: the temp opening row (district, category,
   * site-plan-exempt indicator, gross area = attribute or geometry area, the raw action) and the submission.
   */
  public record Context(Long openingId, String submittedAction, Long tempAdminDistrictNo, String tempOpenCategoryCode,
      String tempSpExemptInd, BigDecimal tempGrossArea, String clientNumber, LocalDateTime submitDate,
      long submissionId, String submittedBy, XmlStandardsState state) {}

  /** The merged opening values ({@code opening_cur} then {@code opening_sub_cur} NVLs). */
  record OpeningValues(Long district, String category, String spExempt, BigDecimal gross, LocalDateTime approve) {}

  private final XmlStandardsDao dao;
  private final XmlStandardsRules rules;
  private final Su311Dao su311;
  private final Su311MilestoneDao milestones;
  private final ValidateBgc bgc;
  private final AuditService audit;

  public XmlStandardsEdits(XmlStandardsDao dao, XmlStandardsRules rules, Su311Dao su311,
      Su311MilestoneDao milestones, ValidateBgc bgc, AuditService audit) {
    this.dao = dao;
    this.rules = rules;
    this.su311 = su311;
    this.milestones = milestones;
    this.bgc = bgc;
    this.audit = audit;
  }

  /** C1: the DB values of {@code p_opening_id} overridden by the non-null temp values; approve NVL'd. */
  OpeningValues openingValues(Long callOpeningId, Context c) {
    OpeningFacts db = dao.openingFacts(callOpeningId);
    boolean temp = callOpeningId != null && callOpeningId.equals(c.openingId());
    Long district = temp && c.tempAdminDistrictNo() != null ? c.tempAdminDistrictNo() : db.adminDistrictNo();
    String category = temp && c.tempOpenCategoryCode() != null ? c.tempOpenCategoryCode() : db.openCategoryCode();
    String sp = temp && c.tempSpExemptInd() != null ? c.tempSpExemptInd() : db.spExemptInd();
    BigDecimal gross = temp && c.tempGrossArea() != null ? c.tempGrossArea() : db.grossArea();
    LocalDateTime approve = db.approveDate() != null ? db.approveDate().atStartOfDay() : c.submitDate();
    return new OpeningValues(district, category, sp, gross, approve);
  }

  // ── edit_standard (D.9 E1-E30) ──────────────────────────────────────

  /**
   * {@code edit_standard} for one temp SU (non-amendment path).
   *
   * @param callSsuId the SSU id when the live SU exists, else null
   */
  List<XmlMessage> editStandard(Context c, SuRow su, Long callSsuId) {
    List<XmlMessage> out = new ArrayList<>();
    Long openingId = c.openingId();
    String label = su.standardsUnitId();
    OpeningValues o = openingValues(openingId, c);
    Long regime = su.regimeId();
    BigDecimal regimeBd = regime == null ? null : BigDecimal.valueOf(regime);

    // E1 304 (unreachable from ESF: accumulation already rejected >2000 with 303).
    if (su.rationale() != null && su.rationale().length() > 2000) out.add(val(304, " Value: " + nz(label)));
    // E2, E3.
    if (blank(su.bgcZone())) out.add(val(306, " Value: " + nz(su.bgcZone())));
    if (blank(su.bgcSubzone())) out.add(val(307, " Value: " + nz(su.bgcSubzone())));
    // E4 318 (p_audit_mode = 'MIN'): never fires from ESF (R5).

    boolean updateOnly = rules.intentionIsUpdateOnly(openingId, c.state());
    String trueAction = rules.trueActionCode(openingId, c.submittedAction(), c.state());
    Optional<Optional<Long>> stored = dao.suRegime(callSsuId, false);
    boolean newRec = stored.isEmpty();
    Long old = stored.flatMap(r -> r).orElse(null);

    // E5 / E6: the audit side effects (and 318 for a site plan amendment moving to a regime of another FSP).
    String mode = auditMode(openingId, c.submittedAction(), c.state());
    if (mode != null && !"SPA".equals(mode)) {
      if ((old == null || !e197(old)) && e197(regime)) {
        audit.auditFrpa197RegimeChange(openingId, regime, old, "197", c.submissionId(), "N", c.submittedBy(), false);
      }
    } else if (old != null && regime != null && !old.equals(regime)) {
      if (!su311.fspIds(BigDecimal.valueOf(old)).isEmpty()) {
        audit.auditRegimeChange(openingId, regime, old, mode, c.submissionId(), "N", c.submittedBy(), false);
      } else if (e197(regime)) {
        audit.auditFrpa197RegimeChange(openingId, regime, old, "197", c.submissionId(), "N", c.submittedBy(), false);
      } else if (su311.fspIds(regimeBd).isEmpty()) {
        audit.auditRegimeChange(openingId, regime, old, mode, c.submissionId(), "N", c.submittedBy(), false);
      } else {
        out.add(val(318, " Value: " + num(regime)));
      }
    }
    // E7 320: NVL(old,-1) <> NVL(new,-1) and FG declared (also when the regime is omitted).
    if (!Objects.equals(nvl(old, -1L), nvl(regime, -1L)) && su311.freeGrowingDeclared(callSsuId)) {
      out.add(val(320, " SU: " + nz(label)));
    }
    // E8 310, E9 271.
    if (newRec && su.maxSoil() == null) out.add(val(310, " Value: "));
    if (newRec && XmlStandardsRules.VARIATION.equals(trueAction)) {
      out.add(val(271, " SU: " + nz(label) + " Regime: " + num(regime)));
    }
    // E10 72: the label more than once in the temp table.
    long sameLabel = c.state().sus(openingId).stream().filter(s -> Objects.equals(s.standardsUnitId(), label)).count();
    if (sameLabel > 1) out.add(val(72, " Value: " + nz(label)));
    // E11 247: joins on the call id, so a new SU without a regime always fails.
    if (!updateOnly && (XmlStandardsRules.AMEND.equals(c.submittedAction())
        || XmlStandardsRules.VARIATION.equals(trueAction)) && regime == null && completeLayers(c, callSsuId) == 0) {
      out.add(val(247, " SU: " + nz(label)));
    }
    // E12 234.
    if (newRec && openingId != null && label != null && su311.amendmentHasLabel(openingId, label)) {
      out.add(val(234, " SU: " + nz(label)));
    }
    // E13 205.
    if (!su.spatial() && !updateOnly && XmlStandardsRules.ne(trueAction, XmlStandardsRules.MINOR)
        && spatialRequired(openingId, o.category(), o.approve(), c.submitDate())) {
      out.add(val(205, " Value: Category " + nz(o.category()) + " Spatial Required As Of "
          + ymd(dao.spatialRequiredDate(o.category()))));
    }
    // E14 262.
    if (XmlStandardsRules.VARIATION.equals(trueAction) && !newRec
        && !Objects.equals(nvl(regime, -99999L), nvl(old, -99999L))) {
      out.add(val(262, " SU: " + nz(label) + " Regime: " + num(regime)));
    }
    // E15 267.
    if (regime == null && rules.isSitePlanAmendment(openingId, c.submittedAction())) {
      out.add(val(267, " SU: " + nz(label) + " Regime: "));
    }
    // E16 75 ('p_audit_mode != SPA' is NULL): never fires from ESF (R5). E17 75: true action M.
    if (!newRec && regime != null && !updateOnly && XmlStandardsRules.MINOR.equals(trueAction)
        && su311.freeGrowingDeclared(callSsuId) && !regime.equals(nvl(old, -99999L))
        && after(c.submitDate(), SSID_GRACE_PERIOD)) {
      out.add(val(75, " SU: " + nz(label) + " Regime: " + num(regime)));
    }
    // E18 76, E19 77.
    BigDecimal net = su.netArea();
    if (net != null && net.signum() < 0
        || net == null && !(updateOnly || XmlStandardsRules.MINOR.equals(trueAction))) {
      out.add(val(76, " SU: " + nz(label) + " Net Area: " + (net == null ? "not submitted" : num(net))));
    }
    if (net != null && o.gross() != null && net.compareTo(o.gross()) > 0) {
      out.add(val(77, " SU: " + nz(label) + " Net Area: " + num(net)));
    }
    // E20 196.
    BigDecimal total = updateOnly || XmlStandardsRules.MINOR.equals(trueAction)
        ? totalNetAreaUpdateOnly(openingId, c.state()) : totalNetArea(openingId, c.state());
    if (nvl0(total).compareTo(nvl0(o.gross())) > 0) {
      out.add(val(196, " SU: " + nz(label) + " Total Net Area: " + num(total) + " Opening Gross Area: "
          + num(o.gross())));
    }
    // E21 134 / 78, E22 286.
    BecFields bec = bec(su);
    if (!su.noBec() && bgc.validate(bec) == null) {
      out.add(badBec(su, label));
    } else if (su.noBec() && XmlStandardsRules.VARIATION.equals(c.submittedAction())) {
      out.add(val(286, " SU: " + nz(label)));
    }
    // E23 79, E24 113.
    if (su.bgcSubzone() != null && su.bgcZone() == null) {
      out.add(val(79, " SU: " + nz(label) + " Subzone: " + su.bgcSubzone()));
    }
    if (newRec && (su.bgcSubzone() == null || su.bgcZone() == null) && su311.sitePlanCategory(o.category())) {
      out.add(val(113, " SU: " + nz(label) + " Category: " + nz(o.category())));
    }
    // E25 80, E26 199, E27 311.
    BigDecimal soil = su.maxSoil();
    if (soil != null && soil.compareTo(BigDecimal.valueOf(100)) > 0
        && XmlStandardsRules.ne(trueAction, XmlStandardsRules.MINOR)) {
      out.add(val(80, " SU: " + nz(label) + " Soil Dist %: " + num(soil)));
    }
    if (!newRec && soil != null && trueAction != null && !List.of("M", "A", "V").contains(trueAction)) {
      Optional<BigDecimal> existing = dao.existingMaxSoil(callSsuId);
      if (existing.isPresent() && soil.compareTo(existing.get()) != 0) {
        out.add(val(199, " SU: " + nz(label) + " Soil Dist %: " + num(soil)));
      }
    }
    if (!newRec && XmlStandardsRules.ne(trueAction, XmlStandardsRules.MINOR)) {
      Optional<BigDecimal> existing = dao.existingMaxSoil(callSsuId);
      if (existing.isPresent() && existing.get().signum() > 0 && nvl0(soil).signum() == 0) {
        out.add(val(311, " SU: " + nz(label) + " Max Soil Dist %: " + num(soil)));
      }
    }
    // E28 81, else E29 edit_ssid. E30 241: never fires (calculate_su is NULL in PROD).
    if (newRec && !updateOnly && regime == null && "N".equals(o.spExempt()) && o.approve() != null
        && !o.approve().isBefore(REGIME_MANDATORY)) {
      out.add(val(81, " SU: " + nz(label)));
    } else if (regime != null) {
      out.addAll(editSsid(regime, callSsuId, o.district(), c.clientNumber(), XmlStandardsRules.editSsidAction(
          c.submittedAction())));
    }
    return out;
  }

  /** The derived audit mode of edit_standard (submission branch). */
  String auditMode(Long openingId, String action, XmlStandardsState s) {
    if (rules.isPrescriptionAmendment(openingId, action)) return "AMD";
    if (rules.isSitePlanAmendment(openingId, action)) return "SPA";
    if (XmlStandardsRules.MINOR.equals(action)) return "MIN";
    if (XmlStandardsRules.VARIATION.equals(action)) return "VAR";
    if (XmlStandardsRules.UPDATE.equals(action)) {
      if (rules.isSitePlan(openingId)) return "VAR";
      return rules.intentionIsUpdateOnly(openingId, s) ? "MIN" : "COR";
    }
    return null;
  }

  // ── edit_standard_amd (D.9 A1-A17) ──────────────────────────────────

  /**
   * {@code edit_standard_amd} for one temp SU (prescription amendment).
   *
   * @param callOpeningId the opening id (NULL for I/O, never an amendment)
   * @param callSsuId     the SSU id when an SSU_AMD row exists, else null
   */
  List<XmlMessage> editStandardAmd(Context c, SuRow su, Long callOpeningId, Long callSsuId) {
    List<XmlMessage> out = new ArrayList<>();
    String label = su.standardsUnitId();
    OpeningValues o = openingValues(callOpeningId, c);
    Long regime = su.regimeId();
    Optional<Optional<Long>> stored = dao.suRegime(callSsuId, true);
    if (stored.isEmpty()) stored = dao.suRegime(callSsuId, false);
    boolean newRec = stored.isEmpty();
    Long old = stored.flatMap(r -> r).orElse(null);
    Long tempOpening = callOpeningId != null && callOpeningId.equals(c.openingId()) ? c.openingId() : null;

    // A1 72.
    long sameLabel = c.state().sus(tempOpening).stream().filter(s -> Objects.equals(s.standardsUnitId(), label)).count();
    if (sameLabel > 1) out.add(val(72, " Value: " + nz(label)));
    // A2 247.
    if (callSsuId != null && regime == null && completeLayers(c, callSsuId) == 0) {
      out.add(val(247, " SU: " + nz(label)));
    }
    // A3 205: no update-only or M exclusions; NVL(submit, SYSDATE).
    if (!su.spatial()) {
      LocalDate required = dao.spatialRequiredDate(o.category());
      LocalDateTime submit = c.submitDate() != null ? c.submitDate() : LocalDateTime.now();
      if (required != null && submit.isAfter(required.atStartOfDay())
          && !notRequiredForOldOpening(o.approve(), callOpeningId)) {
        out.add(val(205, " Value: Category " + nz(o.category()) + " Spatial Required As Of " + ymd(required)));
      }
    }
    // A4 75.
    if (!newRec && regime != null && su311.freeGrowingDeclared(callSsuId) && !regime.equals(nvl(old, -99999L))
        && after(c.submitDate(), SSID_GRACE_PERIOD)) {
      out.add(val(75, " SU: " + nz(label) + " Regime: " + num(regime)));
    }
    // A5 76 (net area mandatory), A6 77, A7 196 (every temp SU).
    BigDecimal net = su.netArea();
    if (net == null || net.signum() < 0) {
      out.add(val(76, " SU: " + nz(label) + " Net Area: " + (net == null ? "not submitted" : num(net))));
    }
    if (net != null && o.gross() != null && net.compareTo(o.gross()) > 0) {
      out.add(val(77, " SU: " + nz(label) + " Net Area: " + num(net)));
    }
    BigDecimal total = c.state().sus.isEmpty() ? null : c.state().sus.stream()
        .map(s -> nvl0(s.netArea())).reduce(BigDecimal.ZERO, BigDecimal::add);
    if (nvl0(total).compareTo(nvl0(o.gross())) > 0) {
      out.add(val(196, " SU: " + nz(label) + " Total Net Area: " + num(total) + " Opening Gross Area: "
          + num(o.gross())));
    }
    // A8 198: the RG due month before SYSDATE's month.
    if (regime != null && !newRec) {
      LocalDate regen = dao.rgDueLateDate(callSsuId);
      if (regen != null && regen.format(YEAR_MONTH).compareTo(LocalDate.now().format(YEAR_MONTH)) < 0
          && after(c.submitDate(), SSID_GRACE_PERIOD)) {
        out.add(val(198, " SU: " + nz(label) + " Regen Date: " + ymd(regen)));
      }
    }
    // A9 306, A10 307.
    if (blank(su.bgcZone())) out.add(val(306, " Value: " + nz(su.bgcZone())));
    if (blank(su.bgcSubzone())) out.add(val(307, " Value: " + nz(su.bgcSubzone())));
    // A11 134 / 78: only when the zone is given.
    if (su.bgcZone() != null && bgc.validate(bec(su)) == null) out.add(badBec(su, label));
    // A12 79, A13 113.
    if (su.bgcSubzone() != null && su.bgcZone() == null) {
      out.add(val(79, " SU: " + nz(label) + " Subzone: " + su.bgcSubzone()));
    }
    if (newRec && (su.bgcSubzone() == null || su.bgcZone() == null) && su311.sitePlanCategory(o.category())) {
      out.add(val(113, " SU: " + nz(label) + " Category: " + nz(o.category())));
    }
    // A14 80 (no M exclusion).
    if (su.maxSoil() != null && su.maxSoil().compareTo(BigDecimal.valueOf(100)) > 0) {
      out.add(val(80, " SU: " + nz(label) + " Soil Dist %: " + num(su.maxSoil())));
    }
    // A15 81 (no update-only exclusion).
    if (newRec && regime == null && "N".equals(o.spExempt()) && o.approve() != null
        && !o.approve().isBefore(REGIME_MANDATORY)) {
      out.add(val(81, " SU: " + nz(label)));
    }
    // A16 edit_ssid (nothing without a regime). A17 241: never fires.
    if (regime != null) {
      out.addAll(editSsid(regime, callSsuId, o.district(), c.clientNumber(), XmlStandardsRules.editSsidAction(
          c.submittedAction())));
    }
    return out;
  }

  // ── edit_ssid (D.9 S1-S6) ───────────────────────────────────────────

  /**
   * {@code edit_ssid} through the shared {@link EditSsid} rules, with the ESF numbers and the suffix
   * {@code ' SU: '||p_standards_unit_id||' Regime: '||regime}, where the SU argument is the numeric SSU id passed
   * (blank for a new SU, 28JUN2017 change).
   */
  List<XmlMessage> editSsid(long regime, Long ssuId, Long district, String clientNumber, String action) {
    BigDecimal r = BigDecimal.valueOf(regime);
    Su311Dao.RegimeFacts f = su311.regimeFacts(r);
    List<RuleViolation> v = new ArrayList<>();
    EditSsid.check(r, f == null ? null : new EditSsid.RegimeFacts(f.statusCode(), f.notCurrent(), f.clients()),
        () -> {
          Optional<Optional<Long>> prior = dao.suRegime(ssuId, false);
          Long prev = prior.flatMap(p -> p).orElse(null);
          return new EditSsid.Prior(prior.isPresent(), prev == null ? null : BigDecimal.valueOf(prev));
        }, action, clientNumber, () -> su311.regimeHasClient(r, clientNumber),
        () -> su311.regimeCoversDistrict(r, district), v);
    String suffix = " SU: " + num(ssuId) + " Regime: " + regime;
    List<XmlMessage> out = new ArrayList<>();
    for (RuleViolation x : v) out.add(val(SSID_NUMBERS.get(x.key()), suffix));
    return out;
  }

  static final Map<String, Integer> SSID_NUMBERS = Map.of(
      "results.web.usr.database.record.regimeNRF", 82,
      "results.web.usr.database.record.regimeAPP", 109,
      "results.web.usr.database.record.regimeExpired", 110,
      "results.web.usr.database.record.regimeClient", 172,
      "results.web.usr.database.record.regimeDistrict", 174);

  // ── edit_standard_obligation (D.9 O1-O7) ────────────────────────────

  /** {@code edit_standard_obligation} with the temp SSU id (never NULL). */
  List<XmlMessage> editStandardObligation(SuRow su) {
    List<XmlMessage> out = new ArrayList<>();
    String label = nz(su.standardsUnitId());
    String obl = su.regenObligationInd();
    Integer delay = su.regenDelay();
    Integer early = su.earlyOffset();
    Integer late = su.lateOffset();
    if ("Y".equals(obl)) {
      if (delay == null) out.add(val(314, " Value: "));
      if (late == null) out.add(val(315, " Value: "));
    }
    if (early != null && late != null && early > late) {
      out.add(val(224, " Value: SU " + label + " Early Offset Years " + early + " Late Offset Years " + late));
    }
    if ("N".equals(obl) && delay != null) {
      out.add(val(225, " Value: SU " + label + " Regen Obligation N Regen Offset Years " + delay));
    }
    Su311MilestoneDao.Derived d = milestones.derive(su.ssuId());
    if (present(d.nrDeclared()) && (ne(d.nrEarly(), early) || ne(d.nrLate(), late))) {
      out.add(val(268, " Value: SU " + label + " No Regen Offset Years " + num(early) + "/" + num(late)
          + " Current No Regen Offsets " + num(d.nrEarly()) + "/" + num(d.nrLate())));
    }
    if (present(d.regenDeclared()) && ne(d.regenDelay(), delay) && !e197(su.regimeId())) {
      out.add(val(269, " Value: SU " + label + " Regen Offset Years " + num(delay) + " Current Regen Offset "
          + num(d.regenDelay())));
    }
    if (present(d.fgDeclared()) && (ne(d.fgEarly(), early) || ne(d.fgLate(), late))) {
      out.add(val(270, " Value: SU " + label + " FG Offset Years " + num(early) + "/" + num(late)
          + " Current FG Offsets " + num(d.fgEarly()) + "/" + num(d.fgLate())));
    }
    return out;
  }

  /**
   * {@code RESULTS_MILESTONES.regen_no_regen_edit} as VALIDATE_STANDARDS calls it: "old" is the submitted
   * obligation, "new" is 'Y' when the live SU has an RG milestone (arguments reversed, §7 D.10; the Y to N branch
   * is therefore unreachable). Uses the shared 311 port, mapping its online keys to error 240.
   */
  List<XmlMessage> regenNoRegenEdit(SuRow su, String newObligation) {
    RuleViolation v = milestones.regenNoRegenEdit(su.ssuId(), su.regenObligationInd(), newObligation);
    if (v == null) return List.of();
    boolean toN = v.key().endsWith("MilestoneNR");
    return List.of(val(240, " Value: Regen Obligation=" + (toN ? "false" : "true")));
  }

  // ── helpers ─────────────────────────────────────────────────────────

  /** The E11 / A2 completeness join (on the call SSU id; NULL never joins). */
  static long completeLayers(Context c, Long ssuId) {
    if (ssuId == null) return 0;
    long n = 0;
    for (SuRow s : c.state().sus) {
      if (s.ssuId() != ssuId || s.lateOffset() == null) continue;
      for (LayerRow l : c.state().layersOfSu(s.ssuId())) {
        if (l.stockingLayerCode() == null || l.targetStocking() == null || l.maxConifer() == null) continue;
        for (SppRow sp : c.state().species) {
          if (sp.stockingLayerId() == l.stockingLayerId() && "Y".equals(sp.preferredInd()) && sp.minHeight() != null) {
            n++;
          }
        }
      }
    }
    return n;
  }

  /**
   * {@code results_is_spatial_required(opening, category, approve, submit)}: submit after the required date, and
   * not (approved before RESULTS went live and the last SP map image before the spatial conversion). A NULL
   * submit date or required date is false; a NULL approve date makes the exemption unknown, i.e. required only
   * when the image test is false.
   */
  boolean spatialRequired(Long openingId, String category, LocalDateTime approve, LocalDateTime submit) {
    LocalDate required = dao.spatialRequiredDate(category);
    if (submit == null || required == null || !submit.isAfter(required.atStartOfDay())) return false;
    return !notRequiredForOldOpening(approve, openingId);
  }

  /** {@code (approve < 2003-12-01 AND NVL(sp image date, 0001-01-01) < 2005-05-01)} with Oracle NULL logic. */
  private boolean notRequiredForOldOpening(LocalDateTime approve, Long openingId) {
    LocalDate image = dao.spSpatialDate(openingId);
    boolean imageOld = image == null || image.isBefore(SPATIAL_CONVERSION);
    if (!imageOld) return false;
    // TRUE AND unknown is unknown: NOT(unknown) is not true, so a NULL approve date never exempts.
    return approve != null && approve.isBefore(RESULTS_PROD_RLS);
  }

  /** {@code sub_net_area_update_only_cur}. */
  BigDecimal totalNetAreaUpdateOnly(Long openingId, XmlStandardsState s) {
    if (openingId == null) return null;
    List<XmlStandardsDao.ExistingSuRow> existing = dao.existingSus(openingId);
    List<Long> tempIds = s.sus.stream().map(SuRow::ssuId).toList();
    BigDecimal first = null;
    for (XmlStandardsDao.ExistingSuRow e : existing) {
      if (!tempIds.contains(e.ssuId()) && e.netArea() != null) first = first == null ? e.netArea() : first.add(e.netArea());
    }
    BigDecimal second = null;
    for (SuRow t : s.sus) {
      BigDecimal v = t.netArea();
      if (v == null) {
        for (XmlStandardsDao.ExistingSuRow e : existing) {
          if (e.ssuId() == t.ssuId()) v = e.netArea();
        }
      }
      second = (second == null ? BigDecimal.ZERO : second).add(v == null ? BigDecimal.ZERO : v);
    }
    if (first == null) return second;
    return second == null ? first : first.add(second);
  }

  /** {@code sub_net_area_cur}: SUM(NVL(net_area, 0)) of the opening's temp SUs. */
  static BigDecimal totalNetArea(Long openingId, XmlStandardsState s) {
    List<SuRow> rows = s.sus(openingId);
    if (rows.isEmpty()) return null;
    return rows.stream().map(r -> nvl0(r.netArea())).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private XmlMessage badBec(SuRow su, String label) {
    String base = " SU: " + nz(label) + " Zone: " + nz(su.bgcZone()) + " Subzone: " + nz(su.bgcSubzone())
        + " Variant: " + nz(su.bgcVariant()) + " Phase: " + nz(su.bgcPhase());
    if (!blank(su.becSiteSeries()) || !blank(su.becSiteType()) || !blank(su.becSeral())) {
      return val(134, base + " Site Series: " + nz(su.becSiteSeries()) + " Series Phase: " + nz(su.becSiteType())
          + " Seral:" + nz(su.becSeral()));
    }
    return val(78, base);
  }

  private static BecFields bec(SuRow su) {
    return new BecFields(su.bgcZone(), su.bgcSubzone(), su.bgcVariant(), su.bgcPhase(), su.becSiteSeries(),
        su.becSiteType(), su.becSeral());
  }

  private boolean e197(Long regime) {
    return regime != null && su311.isElection197(BigDecimal.valueOf(regime));
  }

  /** {@code NVL(d, SYSDATE) > limit}. */
  private static boolean after(LocalDateTime d, LocalDateTime limit) {
    return (d != null ? d : LocalDateTime.now()).isAfter(limit);
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }

  private static boolean present(String s) {
    return s != null && !s.isEmpty();
  }

  /** SQL {@code a != b}: NULL on either side is unknown (false). */
  private static boolean ne(Integer a, Integer b) {
    return a != null && b != null && !a.equals(b);
  }

  private static Long nvl(Long v, long d) {
    return v == null ? d : v;
  }

  private static BigDecimal nvl0(BigDecimal b) {
    return b == null ? BigDecimal.ZERO : b;
  }
}
