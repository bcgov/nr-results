package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS531 Treatment Regime Details, maintenance side (legacy {@code Results531TreatmentRegimeDetailsAction},
 * docs/legacy/screens.md AD531): the header and activity grid ({@code RESULTS_531_TRMT_REG_ACT.get}), Recalculate
 * Plan. Date, activity Save and Delete ({@code SAVE}, {@code REMOVE_ITEM}). The copy is {@link Trt531CopyService}.
 */
@Service
public class Trt531Service {

  static final String NO_RECORD = "results.web.error.usr.noRecord";

  private final Trt531Dao dao;
  private final AtuDao atuDao;
  private final CodeListService codes;
  private final Clock clock;

  @Autowired
  public Trt531Service(Trt531Dao dao, AtuDao atuDao, CodeListService codes) {
    this(dao, atuDao, codes, Clock.systemDefaultZone());
  }

  Trt531Service(Trt531Dao dao, AtuDao atuDao, CodeListService codes, Clock clock) {
    this.dao = dao;
    this.atuDao = atuDao;
    this.codes = codes;
    this.clock = clock;
  }

  /**
   * {@code RESULTS_531_TRMT_REG_ACT.get(regime, opening, override)}: with an opening, the disturbance dates and
   * the planned date of each activity (override, else disturbance end, else disturbance start, plus the offset in
   * years); without one, no dates (the override is ignored, as legacy computed it only for an opening).
   */
  @Transactional(readOnly = true)
  public Trt531Details details(long regimeId, Long openingId, String override, UserContext user,
      boolean systemAdmin) {
    Trt531Dao.Header h = dao.header(regimeId);
    if (h == null) throw new BusinessRuleException(RuleViolation.error(NO_RECORD));
    Trt531Dates.Disturbance dist = openingId == null ? Trt531Dates.Disturbance.NONE : dao.disturbance(openingId);
    String o = Trt531Rules.t(override);
    LocalDate base = openingId == null ? null : Trt531Dates.base(o.isEmpty() ? null : LegacyValidators.parse(o), dist);
    List<Trt531Activity> acts = dao.activities(regimeId).stream()
        .map(r -> new Trt531Activity(r.treatmentRegimeActivityId(), r.treatmentRegimeId(), r.offsetYears(), r.base(),
            r.technique(), r.method(), r.objective1(), r.objective2(), r.objective3(), r.revisionCount(),
            Trt531Dao.unitCost(r.estimatedUnitCost()), text(Trt531Dates.planned(base, r.offsetYears()))))
        .toList();
    return new Trt531Details(h.treatmentRegimeId(), h.treatmentRegimeName(), h.orgUnitNo(), h.orgUnitDesc(),
        h.bgcZoneCode(), h.bgcSubzoneCode(), h.bgcVariant(), h.bgcPhase(), h.becSiteSeriesCd(),
        h.becSiteSeriesPhaseCd(), h.becSeral(), h.revisionCount(), openingId, text(dist.start()), text(dist.end()),
        openingId == null ? "" : o, acts, Trt530Access.canMaintain(user, systemAdmin, h.orgUnitNo()));
  }

  /**
   * Recalculate Plan. Date (action {@code Date}): the TD6-TD8 chain against the dates now shown (calculated with
   * {@code lastRecalculatedDate}), then the GET with the new override ("Plan. Date(s) have been recalculated.").
   */
  @Transactional(readOnly = true)
  public Trt531Details recalculate(long regimeId, Trt531Requests.Recalculate req, UserContext user,
      boolean systemAdmin) {
    Trt531Details shown = details(regimeId, req.openingId(), req.lastRecalculatedDate(), user, systemAdmin);
    boolean blank = shown.activities().stream().anyMatch(a -> a.plannedDate().isEmpty());
    new Violations().add(Trt531Rules.recalculateChain(blank, req.overrideActivationDate(), today())).throwIfAny();
    return details(regimeId, req.openingId(), req.overrideActivationDate(), user, systemAdmin);
  }

  /**
   * Activity Save ({@code handleSaveActivity} + {@code RESULTS_531_TRMT_REG_ACT.SAVE}): the form rules (Struts
   * validate), then the package rules, then add or change. Returns the refreshed details ("Save successful.").
   */
  @Transactional
  public Trt531Details saveActivity(long regimeId, Trt531Requests.ActivitySave req, UserContext user,
      boolean systemAdmin) {
    Long org = requireRegimeOrg(regimeId);
    Trt530Access.requireMaintain(user, systemAdmin, org);
    Trt531Rules.ActivityForm f = Trt531Rules.ActivityForm.of(req);
    Map<String, Object> loaded = null;
    if (req.treatmentRegimeActivityId() != null) {
      loaded = dao.activityRow(regimeId, req.treatmentRegimeActivityId());
      if (loaded == null) throw new BusinessRuleException(RevisionCheck.modified2()); // deleted meanwhile
    }
    Violations form = new Violations();
    Trt531Rules.saveRules(form, f, new Trt531Rules.CodeLists(codes.list("results.lookup.baseCodes"),
        codes.list("results.lookup.techniqueCodes"), codes.list("results.lookup.methodCodes"),
        codes.list("results.lookup.silvObjectiveCodes")), loaded, today());
    form.throwIfAny();
    Violations pkg = new Violations();
    Trt531Rules.packageRules(pkg, regimeId, f, (base, tm) -> atuDao.actXrefId(base, tm[0], tm[1]) != null,
        o -> atuDao.baseObjectiveCount(f.base(), o) > 0);
    pkg.throwIfAny();
    int offset = Integer.parseInt(f.offset());
    String n1 = Trt531Rules.n(f.objective1());
    String n2 = Trt531Rules.n(f.objective2());
    String n3 = Trt531Rules.n(f.objective3());
    if (req.treatmentRegimeActivityId() == null) {
      dao.insert(regimeId, offset, f.base(), Trt531Rules.n(f.technique()), Trt531Rules.n(f.method()), n1, n2, n3,
          user);
    } else {
      if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
      dao.update(regimeId, req.treatmentRegimeActivityId(), req.revisionCount(), offset, f.base(),
          Trt531Rules.n(f.technique()), Trt531Rules.n(f.method()), n1, n2, n3, user);
    }
    return details(regimeId, null, null, user, systemAdmin);
  }

  /**
   * Activity row Delete ({@code REMOVE_ITEM}): DELETE with the revision check. Legacy's {@code init} never reset
   * the package error, so a stale error of an earlier call in the pooled session failed later deletes; not kept.
   */
  @Transactional
  public Trt531Details removeActivity(long regimeId, long activityId, Trt531Requests.ActivityRemove req,
      UserContext user, boolean systemAdmin) {
    Long org = requireRegimeOrg(regimeId);
    Trt530Access.requireMaintain(user, systemAdmin, org);
    if (req == null || req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    dao.delete(regimeId, activityId, req.revisionCount());
    return details(regimeId, null, null, user, systemAdmin);
  }

  private Long requireRegimeOrg(long regimeId) {
    Trt531Dao.Header h = dao.header(regimeId);
    if (h == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return h.orgUnitNo();
  }

  private LocalDate today() {
    return LocalDate.now(clock);
  }

  static String text(LocalDate d) {
    return d == null ? "" : d.toString();
  }
}
