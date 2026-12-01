package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The RESULTS_MILESTONES routines and standalone functions RESULTS312 calls,
 * over a (live) SU's STOCKING_MILESTONE rows. Milestones exist only for live
 * SUs: an SU that is only in the amendment has none.
 */
final class Amd312Milestones {

  private Amd312Milestones() {}

  /** One STOCKING_MILESTONE row. */
  record Row(String type, BigDecimal earlyOffset, BigDecimal lateOffset, String declareInd, LocalDate declaredDate,
      String declaredUserid) {}

  /**
   * RESULTS_MILESTONES.DERIVE_STOCKING_STANDARD_INFO: RG late offset (regen
   * delay) and declaration, FG and NR offsets and declarations; a type
   * without a row leaves its values NULL. The loop had no ORDER BY, so with
   * repeated types the last row won; one row per type is the norm.
   */
  record Derived(String obligationInd, BigDecimal regenDelay, LocalDate regenDeclared, BigDecimal fgEarly,
      BigDecimal fgLate, LocalDate fgDeclared, BigDecimal nrEarly, BigDecimal nrLate, LocalDate nrDeclared) {}

  static Derived derive(List<Row> rows) {
    BigDecimal regenDelay = null;
    BigDecimal fgEarly = null;
    BigDecimal fgLate = null;
    BigDecimal nrEarly = null;
    BigDecimal nrLate = null;
    LocalDate rg = null;
    LocalDate fg = null;
    LocalDate nr = null;
    for (Row r : rows) {
      switch (r.type() == null ? "" : r.type()) {
        case "RG" -> {
          regenDelay = r.lateOffset();
          rg = r.declaredDate();
        }
        case "FG" -> {
          fgEarly = r.earlyOffset();
          fgLate = r.lateOffset();
          fg = r.declaredDate();
        }
        case "NR" -> {
          nrEarly = r.earlyOffset();
          nrLate = r.lateOffset();
          nr = r.declaredDate();
        }
        default -> { }
      }
    }
    return new Derived(obligationInd(rows), regenDelay, rg, fgEarly, fgLate, fg, nrEarly, nrLate, nr);
  }

  /** RESULTS_MILESTONES.CALCULATE_OBLIGATION_IND: 'N' when an NR milestone exists, else 'Y' (also with none). */
  static String obligationInd(List<Row> rows) {
    return rows.stream().anyMatch(r -> "NR".equals(r.type())) ? "N" : "Y";
  }

  /** RESULTS_ISFREEGROWINGDECLARED: an FG milestone with declare_ind 'Y' (the date is not checked). */
  static boolean freeGrowingDeclared(List<Row> rows) {
    return rows.stream().anyMatch(r -> "FG".equals(r.type()) && "Y".equals(r.declareInd()));
  }

  /** RESULTS_ISREGENERATIONDECLARED: an RG milestone with declare_ind 'Y'. */
  static boolean regenerationDeclared(List<Row> rows) {
    return rows.stream().anyMatch(r -> "RG".equals(r.type()) && "Y".equals(r.declareInd()));
  }

  /**
   * RESULTS_MILESTONES.REGEN_NO_REGEN_EDIT (online): "declared" is
   * declared_date, declared_userid and declare_ind all NOT NULL (an 'N'
   * indicator counts). Y to N with RG/FG declared is {@code MilestoneNR}; N to
   * Y with NR declared is {@code MilestoneRG} (legacy appended it without the
   * ';', which only mattered for keys appended after it: none).
   */
  static RuleViolation regenNoRegenEdit(List<Row> rows, String oldInd, String newInd) {
    if ("Y".equals(oldInd) && "N".equals(newInd) && declared(rows, "RG", "FG")) {
      return RuleViolation.error("results.web.usr.database.record.MilestoneNR");
    }
    if ("N".equals(oldInd) && "Y".equals(newInd) && declared(rows, "NR")) {
      return RuleViolation.error("results.web.usr.database.record.MilestoneRG");
    }
    return null;
  }

  private static boolean declared(List<Row> rows, String... types) {
    List<String> t = List.of(types);
    return rows.stream().anyMatch(r -> t.contains(r.type()) && r.declaredDate() != null
        && r.declaredUserid() != null && r.declareInd() != null);
  }
}
