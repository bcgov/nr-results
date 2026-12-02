package ca.bc.gov.nrs.results.api.opening.landstatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * {@code RESULTS_LAND_STATUS.CALCULATE_LAND_STATUS}, the land-status formulas
 * (nr-mof-db {@code PACKAGE_BODIES/V9.00866__RESULTS_LAND_STATUS.sql:15-294}),
 * applied to per-(status, type) sums of the opening's forest cover polygons
 * ({@code silv_polygon_net_area}) and non-mapped areas ({@code non_mapped_area},
 * classified by the non-mapped row's own codes).
 *
 * <p>Each legacy cursor is a sum of independent sub-selects; within one column
 * the sub-select conditions never overlap, so a pair belongs to a column when
 * any of its conditions holds. Legacy quirks reproduced on purpose
 * (docs/legacy/plsql-catalog.md "RESULTS_LAND_STATUS"):
 * <ul>
 *   <li>{@code NSR} with a NULL type counts in both {@code nsr_npl_area} and
 *       {@code nsr_nat_area} (both {@code NVL} defaults match).</li>
 *   <li>{@code NP} with a NULL type goes to {@code np_nat_area} only.</li>
 *   <li>Non-mapped {@code IMM} and {@code MAT} areas are not counted anywhere.</li>
 *   <li>{@code RES} counts (as mature) only with a non-null type.</li>
 * </ul>
 * Codes compare exactly (case-sensitive), as SQL did; a NULL status matches nothing.
 */
public final class LandStatusFormulas {

  private LandStatusFormulas() {}

  private static final Set<String> NP_UNN_TYPES = Set.of("UNN", "RD", "RHR");
  private static final Set<String> NP_UNN_STATUSES = Set.of("C", "U");
  private static final Set<String> NP_NAT_STATUSES = Set.of("A", "G", "L", "M", "NF", "OR", "R", "S");

  /** {@code NVL(code, dflt)}. */
  private static String nvl(String code, String dflt) {
    return code == null ? dflt : code;
  }

  /** c_np_unn (lines 31-53): (NP / UNN,RD,RHR) + (C,U / any). Same for FC and non-mapped. */
  static boolean npUnn(String status, String type) {
    return ("NP".equals(status) && type != null && NP_UNN_TYPES.contains(type))
        || (status != null && NP_UNN_STATUSES.contains(status));
  }

  /** c_np_nat (55-79): (NP / NVL(type,'NAT')='NAT') + (A,G,L,M,NF,OR,R,S / any). Same for FC and non-mapped. */
  static boolean npNat(String status, String type) {
    return ("NP".equals(status) && "NAT".equals(nvl(type, "NAT")))
        || (status != null && NP_NAT_STATUSES.contains(status));
  }

  /** c_np_for (81-115): (NC / NVL(type,'~~') != 'BR') + (NP / FOR) + (AF / any). Same for FC and non-mapped. */
  static boolean npFor(String status, String type) {
    return ("NC".equals(status) && !"BR".equals(nvl(type, "~~")))
        || ("NP".equals(status) && "FOR".equals(type))
        || "AF".equals(status);
  }

  /** c_nc_br (117-129): NC / BR. Same for FC and non-mapped. */
  static boolean ncBr(String status, String type) {
    return "NC".equals(status) && "BR".equals(type);
  }

  /** c_nsr_npl (131-143): NSR / NVL(type,'NPL')='NPL'. Same for FC and non-mapped. */
  static boolean nsrNpl(String status, String type) {
    return "NSR".equals(status) && "NPL".equals(nvl(type, "NPL"));
  }

  /** c_nsr_pl (145-157): NSR / PL. Same for FC and non-mapped. */
  static boolean nsrPl(String status, String type) {
    return "NSR".equals(status) && "PL".equals(type);
  }

  /** c_nsr_nat (159-171): NSR / NVL(type,'NAT')='NAT'. Same for FC and non-mapped. */
  static boolean nsrNat(String status, String type) {
    return "NSR".equals(status) && "NAT".equals(nvl(type, "NAT"));
  }

  /** c_sr_art (173-178): IMM / ART. Forest cover only. */
  static boolean srArt(String status, String type) {
    return "IMM".equals(status) && "ART".equals(type);
  }

  /** c_sr_nat (180-187): IMM / (NAT or NULL). Forest cover only. */
  static boolean srNat(String status, String type) {
    return "IMM".equals(status) && (type == null || "NAT".equals(type));
  }

  /** c_mat (189-206), forest cover: (MAT / any) + (RES / type not null). */
  static boolean matForestCover(String status, String type) {
    return "MAT".equals(status) || ("RES".equals(status) && type != null);
  }

  /** c_mat (189-206), non-mapped: only (RES / type not null). */
  static boolean matNonMapped(String status, String type) {
    return "RES".equals(status) && type != null;
  }

  private static final BiPredicate<String, String> NONE = (s, t) -> false;

  /**
   * The eleven columns.
   *
   * @param forestCover per-pair sums of {@code forest_cover.silv_polygon_net_area} of the opening
   * @param nonMapped   per-pair sums of {@code forest_cover_non_mapped_area.non_mapped_area} of the
   *                    opening's forest cover polygons
   * @param fgNormArea  {@code c_fg_norm} (208-213): {@code SUM(ssu.net_area)} over the opening's SSUs
   *                    joined to each declared FG milestone (null = none)
   */
  public static LandStatusAreas calculate(List<StockingAreaSum> forestCover, List<StockingAreaSum> nonMapped,
      BigDecimal fgNormArea) {
    return new LandStatusAreas(
        column(forestCover, nonMapped, LandStatusFormulas::npUnn, LandStatusFormulas::npUnn),
        column(forestCover, nonMapped, LandStatusFormulas::npNat, LandStatusFormulas::npNat),
        column(forestCover, nonMapped, LandStatusFormulas::npFor, LandStatusFormulas::npFor),
        column(forestCover, nonMapped, LandStatusFormulas::ncBr, LandStatusFormulas::ncBr),
        column(forestCover, nonMapped, LandStatusFormulas::nsrNpl, LandStatusFormulas::nsrNpl),
        column(forestCover, nonMapped, LandStatusFormulas::nsrPl, LandStatusFormulas::nsrPl),
        column(forestCover, nonMapped, LandStatusFormulas::nsrNat, LandStatusFormulas::nsrNat),
        column(forestCover, nonMapped, LandStatusFormulas::srArt, NONE),
        column(forestCover, nonMapped, LandStatusFormulas::srNat, NONE),
        column(forestCover, nonMapped, LandStatusFormulas::matForestCover, LandStatusFormulas::matNonMapped),
        stored(fgNormArea == null ? BigDecimal.ZERO : fgNormArea));
  }

  private static BigDecimal column(List<StockingAreaSum> fc, List<StockingAreaSum> nm,
      BiPredicate<String, String> fcRule, BiPredicate<String, String> nmRule) {
    return stored(sum(fc, fcRule).add(sum(nm, nmRule)));
  }

  /** {@code NVL(SUM(...), 0)} over the matching pairs. */
  private static BigDecimal sum(List<StockingAreaSum> sums, BiPredicate<String, String> rule) {
    return sums.stream()
        .filter(s -> rule.test(s.statusCode(), s.typeCode()))
        .map(StockingAreaSum::area)
        .filter(Objects::nonNull)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /** Assignment to a {@code NUMBER(7,1)} variable: rounded half away from zero to one decimal. */
  static BigDecimal stored(BigDecimal v) {
    return v.setScale(1, RoundingMode.HALF_UP);
  }
}
