package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.activity.AtuTolerance;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Dao;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316Dao;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.AtuInfo;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.Timber;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.TenureRow;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_ACTIVITY_VALIDATION.ACTIVITY_VALIDATION} (PROD {@code pkg/RESULTS_ACTIVITY_VALIDATION.PKS} 1680:
 * {@code validate_activity}, {@code validate_disturbance}, {@code validate_planting_stock}) with
 * {@code RESULTS_ACTIVITY.edit_disturbance} and {@code is_dup_activity} in submission mode
 * ({@code p_submission_ind = 'Y'}: the rules the online 316 never reaches: 29, 31, 66, the tenure temp fallback of
 * 27, the submitted-row half of 183 and 277), docs/legacy/esf-submissions.md §8 E.0-E.5. Every error is a numbered
 * {@code RESULTS_VAL_XML_SUBS_TEMP} row: {@code get_formatted_esf_message(n) || suffix}, in legacy order.
 *
 * <p>Kept from legacy (see docs/xml-submission-activities.md):
 * <ul>
 *   <li>257: {@code v_open_category_code} is never assigned, so the tolerance gets a NULL category (register R2) and
 *       is off for 17 bases;</li>
 *   <li>317 re-raised by the funding source check unless the last error was 317 ({@code v_error} is not reset);</li>
 *   <li>88's suffix prints the method in the Base slot; 185 of the disturbances shows only the existing count;</li>
 *   <li>{@code validate_disturbance}'s {@code sub_cur} is opened before {@code v_opening_id} is set, so without an
 *       {@code OpeningDefinition} it finds no row: category, submission date and submission org unit are NULL (31 / 66
 *       and 256 cannot fire); with one, the opening temp row wins (category as accumulated, NULL in PROD);</li>
 *   <li>planting stock is validated even for spatial-only activities, and rows are DISTINCT (duplicates collapse).</li>
 * </ul>
 */
@Component
public class XmlActivityValidator {

  static final Set<String> PLANTING_BASES = Set.of("PL", "DS");

  private final XmlActivityDao dao;
  private final AtuDao atuDao;
  private final Dist316Dao distDao;
  private final Act317Dao plantDao;
  private final AtuTolerance tolerance;
  private final CboaMaintenance cboa;

  public XmlActivityValidator(XmlActivityDao dao, AtuDao atuDao, Dist316Dao distDao, Act317Dao plantDao,
      AtuTolerance tolerance, CboaMaintenance cboa) {
    this.dao = dao;
    this.atuDao = atuDao;
    this.distDao = distDao;
    this.plantDao = plantDao;
    this.tolerance = tolerance;
    this.cboa = cboa;
  }

  /**
   * The opening-level inputs (other areas' temp rows, re-derived).
   *
   * @param definitionPresent    {@code RESULTS_ACCUMU_OPENING_TEMP} has a row
   * @param submittedCategory    its {@code open_category_code} (as accumulated)
   * @param submittedGrossArea   its {@code opening_gross_area}
   * @param submissionOrgUnitNo  {@code RESULTS_XML_SUBMISSION_TEMP.admin_district_no}
   * @param submissionDate       {@code TRUNC(NVL(submission_timestamp, SYSDATE))}
   * @param submittedNetArea     {@code SUM(RESULTS_ACCUMU_STANDARDS_TEMP.net_area)}
   * @param tenures              {@code RESULTS_ACCUMU_TENURE_TEMP}
   * @param today                {@code TRUNC(SYSDATE)}
   */
  public record Context(boolean definitionPresent, String submittedCategory, BigDecimal submittedGrossArea,
      Long submissionOrgUnitNo, LocalDate submissionDate, BigDecimal submittedNetArea, List<TenureRow> tenures,
      LocalDate today) {
  }

  /** {@code ACTIVITY_VALIDATION}: every error in legacy order. */
  public List<XmlMessage> validate(List<SilvicRow> silvic, List<PlantRow> plants, Context ctx) {
    Run run = new Run(silvic, plants, ctx);
    run.validateActivity();
    run.validateDisturbance();
    run.validatePlantingStock();
    return run.errors;
  }

  /** {@code silv_activity_spatial_only}: exactly one temp row with no objectives / funding / project, spatial, ATU exists. */
  boolean silvActivitySpatialOnly(List<SilvicRow> silvic, Long atuId) {
    if (atuId == null) return false;
    long rows = silvic.stream().filter(r -> atuId.equals(r.activityTreatmentUnitId()) && r.silviculture()
        && r.silvObjectiveCode1() == null && r.silvObjectiveCode2() == null && r.silvObjectiveCode3() == null
        && r.silvFundSrceCode() == null && r.fiaProjectId() == null && r.spatialPresent()).count();
    if (rows == 0) return false;
    return rows == 1 && dao.atu(atuId).isPresent();
  }

  /** {@code disturbance_spatial_only}: as above plus no tenure / codes / start date, and the ATU is a DN. */
  boolean disturbanceSpatialOnly(List<SilvicRow> silvic, Long atuId) {
    if (atuId == null) return false;
    long rows = silvic.stream().filter(r -> atuId.equals(r.activityTreatmentUnitId()) && !r.silviculture()
        && r.silvObjectiveCode1() == null && r.silvObjectiveCode2() == null && r.silvObjectiveCode3() == null
        && r.silvFundSrceCode() == null && r.fiaProjectId() == null && r.forestFileId() == null
        && r.cuttingPermitId() == null && r.cutBlockId() == null && r.disturbanceCode() == null
        && r.silvSystemVariantCode() == null && r.silvCutPhaseCode() == null && r.atuStartDate() == null
        && r.spatialPresent()).count();
    if (rows == 0) return false;
    return rows == 1 && dao.atu(atuId).map(a -> "DN".equals(a.silvBaseCode())).orElse(false);
  }

  /** {@code is_plant_stock_mandatory} (PT#39325: DS never). */
  static boolean isPlantStockMandatory(String base, String technique, String method) {
    String m = method == null ? "~" : method;
    String t = technique == null ? "~" : technique;
    return !"LAYOT".equals(m) && !"VEXAR".equals(m) && "PL".equals(base) && !"CG".equals(t) && !"SE".equals(t)
        && !"BAGS".equals(m);
  }

  /** {@code RESULTS_VALID_DATE}: year strictly between 1900 and 2050. */
  static boolean validDate(LocalDate d) {
    return d.getYear() > 1900 && d.getYear() < 2050;
  }

  /** Oracle concatenation of a value ({@code NULL} is nothing, numbers as {@code TO_CHAR}, dates as given). */
  static String s(Object o) {
    if (o == null) return "";
    if (o instanceof BigDecimal b) return OracleText.number(b);
    return o.toString();
  }

  /** {@code TO_CHAR(d, 'YYYY-MM-DD')}. */
  static String d(LocalDate d) {
    return d == null ? "" : d.toString();
  }

  /** Rows of the cursors' {@code ORDER BY activity_treatment_unit_id} (NULLs last; ties in accumulate order). */
  static List<SilvicRow> byAtuId(List<SilvicRow> rows) {
    List<SilvicRow> out = new ArrayList<>(rows);
    out.sort(Comparator.comparing(SilvicRow::activityTreatmentUnitId, Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparingInt(SilvicRow::seq));
    return out;
  }

  // ── one run (the procedures' local state) ──

  private final class Run {
    final List<SilvicRow> silvic;
    final List<PlantRow> plants;
    final Context ctx;
    final List<XmlMessage> errors = new ArrayList<>();
    BigDecimal openingGross;
    boolean openingGrossRead;

    Run(List<SilvicRow> silvic, List<PlantRow> plants, Context ctx) {
      this.silvic = silvic;
      this.plants = plants;
      this.ctx = ctx;
    }

    void add(int n, String suffix) {
      errors.add(XmlMessage.number(XmlMessage.Kind.VALIDATION, n, suffix));
    }

    /** {@code c_sub_area} (submitted gross area) else {@code results_opening.get_opening_gross_area}. */
    BigDecimal grossArea(long openingId) {
      if (!openingGrossRead) {
        openingGrossRead = true;
        openingGross = ctx.definitionPresent() ? ctx.submittedGrossArea() : null;
        if (openingGross == null) openingGross = cboa.openingGrossArea(openingId);
      }
      return openingGross;
    }

    // ── validate_activity ──

    void validateActivity() {
      for (SilvicRow r : silvic) {
        if (r.silviculture() && r.activityTreatmentUnitId() == null && "U".equals(r.actionCode())) {
          checkActivityExists(r, false);
        }
      }
      Integer lastError = 0; // v_error: not reset between records
      Long openingId = null;
      for (SilvicRow r : byAtuId(silvic)) {
        if (!r.silviculture() || r.activityTreatmentUnitId() == null) continue;
        String id = r.licenseeIdMsg();
        String action = r.actionCode();
        if (action != null && !"I".equals(action) && !"U".equals(action)) {
          lastError = 278;
          add(278, " Value: Activity ID " + s(id) + " Base " + s(r.silvBaseCode()) + " Action " + action);
        }
        long atuId = r.activityTreatmentUnitId();
        openingId = r.openingId();
        if (silvActivitySpatialOnly(silvic, atuId)) continue;

        Long dupId = "I".equals(action) ? null : atuId;
        if (isDup(dupId, r.openingId(), r.silvBaseCode(), r.silvTechniqueCode(), r.silvMethodCode(),
            r.treatmentAmount(), r.atuCompletionDate(), "Y")) {
          lastError = 183;
          add(183, " Value: Activity ID " + s(id) + " Opening ID " + r.openingId() + " Base: " + s(r.silvBaseCode())
              + " Tech: " + s(r.silvTechniqueCode()) + " Method: " + s(r.silvMethodCode()) + " Area: "
              + s(r.treatmentAmount()) + " Completion Date: " + d(r.atuCompletionDate()));
        }
        Optional<AtuInfo> existing = dao.atu(atuId); // results_atu.init
        String base = r.silvBaseCode();
        if (base == null) {
          lastError = 317;
          add(317, " Value: Activity ID " + s(id) + " Base ");
        }
        if (base != null && !dao.codeEffective("silv_base_code", base)) {
          lastError = 83;
          add(83, " Value: Activity ID " + s(id) + " Base " + base);
        }
        if ("DN".equals(base)) {
          lastError = 84;
          add(84, " Value: Activity ID " + s(id) + " Base " + base);
        }
        if ("U".equals(action)) {
          String existingBase = existing.map(AtuInfo::silvBaseCode).orElse(null);
          if (existingBase != null && base != null && !existingBase.equals(base)) {
            lastError = 85;
            add(85, " Value: Activity ID " + s(id) + " Base " + existingBase);
          }
        }
        String tech = r.silvTechniqueCode();
        if (tech != null && !dao.codeEffective("silv_technique_code", tech)) {
          lastError = 86;
          add(86, " Value: Activity ID " + s(id) + " Technique " + tech);
        }
        String method = r.silvMethodCode();
        if (method != null && !dao.codeEffective("silv_method_code", method)) {
          lastError = 87;
          add(87, " Value: Activity ID " + s(id) + "  Method " + method);
        }
        if (method != null && dao.xrefCount(base, tech, method) == 0) {
          lastError = 88;
          // Legacy prints the method in the Base slot.
          add(88, " Value: Activity ID " + s(id) + "  Base " + method + " Technique " + s(tech) + " Method " + method);
        }
        String o1 = r.silvObjectiveCode1();
        String o2 = r.silvObjectiveCode2();
        String o3 = r.silvObjectiveCode3();
        int[] objNumbers = {89, 90, 91};
        String[] objs = {o1, o2, o3};
        for (int i = 0; i < 3; i++) {
          if (objs[i] != null && !dao.codeEffective("silv_objective_code", objs[i])) {
            lastError = objNumbers[i];
            add(objNumbers[i], " Value: Activity ID " + s(id) + " Objective " + objs[i]);
          }
        }
        int[] xrefNumbers = {191, 190, 189};
        for (int i = 0; i < 3; i++) {
          if (objs[i] != null && baseObjectiveCount(base, objs[i]) == 0) {
            lastError = xrefNumbers[i];
            add(xrefNumbers[i], " Value: Activity ID " + s(id) + " Base/Objective " + s(base) + "/" + objs[i]);
          }
        }
        if (o1 != null && o1.equals(o2)) {
          lastError = 92;
          add(92, " Value: Activity ID " + s(id) + " Objective " + o1);
        } else if (o2 != null && o2.equals(o3)) {
          lastError = 93;
          add(93, " Value: Activity ID " + s(id) + " Objective " + o2);
        } else if (o1 != null && o1.equals(o3)) {
          lastError = 94;
          add(94, " Value: Activity ID " + s(id) + " Objective " + o1);
        }
        String fund = r.silvFundSrceCode();
        if (fund != null) {
          if (!dao.codeEffective("silv_fund_srce_code", fund)) {
            lastError = 95;
            add(95, " Value: Activity ID " + s(id) + " Funding Source " + fund);
          } else if (!validBaseFund(base, fund)) {
            Integer err;
            if (base == null) {
              err = Objects.equals(lastError, 317) ? null : 317;
            } else {
              err = 285;
            }
            lastError = err;
            if (err != null) {
              add(err, " Value: Activity ID " + s(id) + " Funding Source " + fund + " Base " + s(base));
            }
          }
        } else if ("Y".equals(r.resultsInd())) {
          lastError = 280;
          add(280, " Value: Activity ID " + s(id));
        }
        if ("Y".equals(existing.map(AtuInfo::resultsInd).orElse(null)) && "N".equals(r.resultsInd())) {
          lastError = 281;
          add(281, " Value: Activity ID " + s(id));
        }
        LocalDate completion = r.atuCompletionDate();
        if (completion == null) {
          lastError = "Y".equals(r.resultsInd()) ? 276 : 284;
          add(lastError, " Value: Activity ID " + s(id));
        } else {
          if (!validDate(completion)) {
            lastError = 96;
            add(96, " Value: Activity ID " + s(id) + " Completion Date " + d(completion));
          }
          if ("Y".equals(r.resultsInd()) && completion.isAfter(ctx.today())) {
            lastError = 194;
            add(194, " Value: Activity ID " + s(id) + " Completion Date " + d(completion));
          }
          if ("Y".equals(r.resultsInd()) && fund != null && Set.of("FRP", "FTL", "FTM", "GFS").contains(fund)
              && r.plannedTreatmentCost() == null) {
            lastError = 327;
            add(327, " Value: Activity ID " + s(id) + " Funding Source " + fund);
          }
        }
        if (r.atuStartDate() != null && completion != null && r.atuStartDate().isAfter(completion)) {
          lastError = 249;
          add(249, " Value: Activity ID " + s(id) + " Start Date " + d(r.atuStartDate()) + " Completion Date "
              + d(completion));
        }
        BigDecimal amount = r.treatmentAmount();
        if (amount == null || amount.signum() <= 0) {
          lastError = 97;
          add(97, " Value: Activity ID " + s(id) + " Area " + s(amount));
        } else if (!tolerance.isTreatedAreaInTolerance(base, tech, method, amount, grossArea(r.openingId()),
            null)) {
          // Register R2: v_open_category_code is never assigned in validate_activity (always NULL).
          lastError = 257;
          add(257, " Value: Activity ID " + s(id) + " Area " + s(amount));
        }
        long plantCount = plants.stream().filter(p -> p.activityTreatmentUnitId() == atuId).count();
        if (plantCount == 0 && "Y".equals(r.resultsInd()) && isPlantStockMandatory(base, tech, method)) {
          lastError = 111;
          add(111, " Value: Activity ID " + s(id) + " Base " + s(base));
        } else if (plantCount > 0 && base != null && !PLANTING_BASES.contains(base)) {
          lastError = 184;
          add(184, " Value: Activity ID " + s(id) + " Base " + base);
        }
      }
      activityCount(openingId, true);
    }

    /** {@code check_activity_exists} for an update the accumulator could not resolve (207/209, 208/210). */
    void checkActivityExists(SilvicRow r, boolean disturbance) {
      long n = disturbance
          ? dao.disturbanceMatches(r.openingId(), r.activityLicenseeId(), r.treatmentAmount(), r.atuCompletionDate())
          : dao.activityMatches(r.openingId(), r.activityLicenseeId(), r.silvBaseCode(), r.silvTechniqueCode(),
              r.silvMethodCode());
      if (n == 1) return;
      int error = disturbance ? (n == 0 ? 208 : 210) : (n == 0 ? 207 : 209);
      StringBuilder msg = new StringBuilder();
      if (r.activityLicenseeId() != null) msg.append(" Activity ID: ").append(r.activityLicenseeId());
      msg.append(" Opening ID: ").append(r.openingId());
      if (disturbance) {
        if (r.silvMethodCode() != null) msg.append(" Silv System: ").append(r.silvMethodCode());
      } else {
        msg.setLength(0);
        msg.append(" Value: Activity ID ").append(s(r.activityLicenseeId()));
        if (r.silvBaseCode() != null) msg.append(" Base: ").append(r.silvBaseCode());
        if (r.silvTechniqueCode() != null) msg.append(" Tech: ").append(r.silvTechniqueCode());
        if (r.silvMethodCode() != null) msg.append(" Method: ").append(r.silvMethodCode());
      }
      if (r.treatmentAmount() != null) msg.append(" Area: ").append(s(r.treatmentAmount()));
      if (r.atuCompletionDate() != null) msg.append(" Completion Date: ").append(d(r.atuCompletionDate()));
      add(error, msg.toString());
    }

    /** AV-32 / DI-28: temp rows of the opening plus its ATUs over 100 (the disturbance suffix shows the ATUs only). */
    void activityCount(Long openingId, boolean totalInSuffix) {
      if (openingId == null) return;
      long submitted = silvic.stream().filter(r -> r.openingId() == openingId).count();
      long current = dao.atuCount(openingId);
      long total = submitted + current;
      if (total > 100) add(185, " Value: " + (totalInSuffix ? total : current));
    }

    /**
     * {@code is_dup_activity(..., submission_ind = 'Y')}: duplicate when an insert matches a current ATU, an update
     * matches more than one, or more than one submitted row matches.
     */
    boolean isDup(Long atuId, long openingId, String base, String tech, String method, BigDecimal amount,
        LocalDate completion, String resultsInd) {
      long submitted = silvic.stream().filter(r -> r.openingId() == openingId && base != null
          && base.equals(r.silvBaseCode())
          && (tech == null ? r.silvTechniqueCode() == null : tech.equals(r.silvTechniqueCode()))
          && (method == null ? r.silvMethodCode() == null : method.equals(r.silvMethodCode()))
          && (amount == null ? r.treatmentAmount() == null
              : r.treatmentAmount() != null && amount.compareTo(r.treatmentAmount()) == 0)
          && (completion == null ? r.atuCompletionDate() == null
              : completion.equals(r.atuCompletionDate()) && resultsInd != null
                  && resultsInd.equals(r.resultsInd()))).count();
      long current = dao.currentDuplicates(openingId, base, tech, method, amount, completion, resultsInd);
      return (current > 0 && atuId == null) || (current > 1 && atuId != null) || submitted > 1;
    }

    long baseObjectiveCount(String base, String objective) {
      if (base == null) return 0;
      return atuDao.baseObjectiveCount(base, objective);
    }

    boolean validBaseFund(String base, String fund) {
      if (base == null) return false;
      return atuDao.validBaseFund(base, fund);
    }

    // ── validate_disturbance ──

    void validateDisturbance() {
      // sub_cur, opened before v_opening_id is set: only the opening temp row can be found.
      String category = null;
      Long submissionOrg = null;
      if (ctx.definitionPresent()) {
        category = ctx.submittedCategory();
        submissionOrg = ctx.submissionOrgUnitNo();
      }
      for (SilvicRow r : silvic) {
        if (!r.silviculture() && r.activityTreatmentUnitId() == null && "U".equals(r.actionCode())) {
          checkActivityExists(r, true);
        }
      }
      Long openingId = null;
      for (SilvicRow r : byAtuId(silvic)) {
        if (r.silviculture()) continue;
        openingId = r.openingId();
        String action = r.actionCode();
        if (action != null && !"I".equals(action) && !"U".equals(action)) add(278, " Value: " + action);
        if (disturbanceSpatialOnly(silvic, r.activityTreatmentUnitId())) continue;
        Long atuParam = "I".equals(action) ? null : r.activityTreatmentUnitId();
        BigDecimal amount = r.treatmentAmount();
        if ("HA".equals(dao.unitOfMeasure(r.silvBaseCode(), r.silvTechniqueCode(), r.silvMethodCode()))
            && amount == null) {
          amount = r.geometryArea();
        }
        editDisturbance(r, atuParam, amount, category, submissionOrg);
      }
      activityCount(openingId, false);
    }

    /** {@code RESULTS_ACTIVITY.edit_disturbance} with {@code p_submission_ind = 'Y'} (prod RA 361-839). */
    void editDisturbance(SilvicRow r, Long atuId, BigDecimal amount, String category, Long submissionOrg) {
      String id = r.activityLicenseeId() != null ? r.activityLicenseeId() : (atuId == null ? null : atuId.toString());
      String v = " Value: Activity ID " + s(id);
      long openingId = r.openingId();
      String file = r.forestFileId();
      String cp = r.cuttingPermitId();
      String block = r.cutBlockId();
      if (atuId != null && !dao.openingExists(openingId)) add(29, v + " Opening ID " + openingId);
      if (file != null && !distDao.licenceExists(file)) add(30, v + " File " + file);
      if (file != null || cp != null) {
        Optional<Timber> timber = dao.timber(file);
        String mark = timber.map(Timber::timberMark).orElse(null);
        Long timberOrg = timber.map(Timber::forestDistrict).orElse(null);
        String submittedMark = ctx.tenures().stream().filter(t -> t.openingId() == openingId).findFirst()
            .map(TenureRow::timberMark).orElse(null);
        if (mark == null && submittedMark != null) {
          add(31, v + " File " + s(file));
        } else if (submissionOrg != null && timberOrg != null && !submissionOrg.equals(timberOrg)) {
          add(66, v + " Org " + s(timber.map(Timber::orgUnitCode).orElse(null)));
        }
      }
      if (file != null || cp != null || block != null) {
        long n = distDao.tenureCount(openingId, file, cp, block);
        if (n == 0 && file != null && block != null) {
          String cpValue = cp == null ? " " : cp;
          n = ctx.tenures().stream().filter(t -> t.openingId() == openingId && file.equals(t.forestFileId())
              && block.equals(t.cutBlockId()) && cpValue.equals(t.cuttingPermitId())).count();
        }
        if (n == 0) add(27, v + " File " + s(file) + " Cut Block " + s(block) + " Cutting Permit " + s(cp));
      }
      if (isDup(atuId, openingId, r.silvBaseCode(), r.silvTechniqueCode(), null, amount, r.atuCompletionDate(),
          r.resultsInd())) {
        add(183, v + " Opening ID " + openingId + " Base: " + s(r.silvBaseCode()) + " Tech: "
            + s(r.silvTechniqueCode()) + " System: " + s(r.silvSystemCode()) + " Area: " + s(amount)
            + " Completion Date: " + d(r.atuCompletionDate()));
      }
      String dcode = r.disturbanceCode();
      if (dcode != null) {
        if (!distDao.codeEffective("disturbance_code", "disturbance_code", dcode)) {
          add(33, v + " Disturbance " + dcode);
        }
      } else {
        add(250, v + " Disturbance ");
      }
      String tech = r.silvTechniqueCode();
      if (tech != null && !distDao.techniqueInXref(r.silvBaseCode(), tech)) add(212, v + " Technique " + tech);
      String system = r.silvSystemCode();
      String variant = r.silvSystemVariantCode();
      String phase = r.silvCutPhaseCode();
      if (dcode != null && !"S".equals(dcode) && !"L".equals(dcode)
          && (system != null || variant != null || phase != null)) {
        add(37, v);
      } else {
        if (system != null) {
          if (!distDao.codeEffective("silv_system_code", "silv_system_code", system)) add(34, v + " Method " + system);
        } else if ("L".equals(dcode) || "S".equals(dcode)) {
          add(287, v + " Method ");
        }
        if (variant != null && !distDao.codeEffective("silv_system_variant_code", "silv_system_variant_code",
            variant)) {
          add(35, v + " Variant " + variant);
        }
        if (phase != null && !distDao.codeEffective("silv_cut_phase_code", "silv_cut_phase_code", phase)) {
          add(36, v + " Cut Phase " + phase);
        }
        if (system != null && !distDao.silvSystemXrefExists(system, variant, phase)) {
          add(37, v + " System " + system + " Variant " + s(variant) + " Phase " + s(phase));
        }
      }
      LocalDate start = r.atuStartDate();
      LocalDate completion = r.atuCompletionDate();
      if (start == null) {
        add(282, v + " Start Date ");
      } else if (!validDate(start)) {
        add(38, v + " Start Date " + d(start));
      }
      if (completion != null && !validDate(completion)) add(39, v + " Completion Date " + d(completion));
      if (start != null && completion != null && start.isAfter(completion)) {
        add(248, v + " Start Date " + d(start) + " Completion Date " + d(completion));
      }
      if (completion != null && completion.isAfter(ctx.today())) add(195, v + " Completion Date " + d(completion));
      if ("Y".equals(r.disturbanceCompletedInd()) && completion == null) add(288, v + " Completion Date : NULL");
      if (amount != null && amount.signum() <= 0) {
        add(40, v + " Gross Area " + s(amount));
      } else {
        BigDecimal gross = ctx.definitionPresent() ? ctx.submittedGrossArea() : null;
        if (gross == null) gross = cboa.openingGrossArea(openingId);
        if (!tolerance.isTreatedAreaInTolerance("DN", tech, system, amount, gross, category)) {
          add(256, v + " Gross Area " + s(amount));
        }
      }
      if (block == null && multiTenure(openingId) > 1) add(277, v);
    }

    /** {@code c_multi}: distinct (file, cp, block) of the submitted tenures UNION the opening's CBOA rows. */
    long multiTenure(long openingId) {
      Set<List<String>> keys = new HashSet<>();
      for (TenureRow t : ctx.tenures()) {
        keys.add(java.util.Arrays.asList(t.forestFileId(), t.cuttingPermitId(), t.cutBlockId()));
      }
      keys.addAll(dao.cboaTenures(openingId));
      return keys.size();
    }

    // ── validate_planting_stock ──

    void validatePlantingStock() {
      if (!plants.isEmpty() && silvic.isEmpty()) add(107, null);
      for (SilvicRow r : byAtuId(silvic)) {
        if (!r.silviculture() || r.silvBaseCode() == null || !PLANTING_BASES.contains(r.silvBaseCode())) continue;
        Long atu = r.activityTreatmentUnitId();
        String id = r.licenseeIdMsg();
        String v = " Value: Activity ID " + s(id);
        BigDecimal nar = ctx.submittedNetArea();
        if (nar == null) nar = plantDao.nar(r.openingId()); // RESULTS_STANDARDS.get_nar
        BigDecimal total = null;
        for (PlantRow p : plants) {
          if (atu != null && p.activityTreatmentUnitId() == atu && p.numberPlanted() != null) {
            total = total == null ? p.numberPlanted() : total.add(p.numberPlanted());
          }
        }
        if (total != null) {
          boolean bad = ("PL".equals(r.silvBaseCode()) && !AtuTolerance.isTreesPlantedInTolerance(nar, total))
              || ("DS".equals(r.silvBaseCode()) && total.compareTo(BigDecimal.valueOf(99999)) > 0);
          if (bad) add(258, v + " Number Planted " + s(total));
        }
        for (PlantRow p : distinctPlanting(atu)) {
          String lot = p.seedlotNumber();
          String species = p.silvTreeSpeciesCode();
          boolean mandatory = isPlantStockMandatory(r.silvBaseCode(), r.silvTechniqueCode(), r.silvMethodCode());
          if (lot == null && "Y".equals(r.resultsInd()) && mandatory) add(100, v + " Lot ");
          if (lot != null && !dao.lotExists(lot)) add(98, v + " Lot " + lot);
          if (species != null) {
            if (!dao.treeSpeciesExists(species)) add(102, v + " Species " + species);
          } else {
            add(103, v + " Species ");
          }
          if (species != null && lot != null && !dao.lotSpeciesMatch(species, lot)) add(112, v + " Species " + species);
          if (mandatory && (p.numberPlanted() == null || p.numberPlanted().signum() <= 0)) {
            add(105, v + " Number Planted " + s(p.numberPlanted()));
          }
        }
      }
    }

    /** {@code planting_cur}: SELECT DISTINCT over the plant rows of the activity (identical rows collapse). */
    List<PlantRow> distinctPlanting(Long atu) {
      if (atu == null) return List.of();
      Set<List<Object>> seen = new LinkedHashSet<>();
      List<PlantRow> out = new ArrayList<>();
      for (PlantRow p : plants) {
        if (p.activityTreatmentUnitId() != atu) continue;
        List<Object> key = java.util.Arrays.asList(p.seedlotNumber(), p.silvTreeSpeciesCode(),
            p.numberPlanted() == null ? null : p.numberPlanted().stripTrailingZeros(), p.submittedBy());
        if (seen.add(key)) out.add(p);
      }
      return out;
    }
  }
}
