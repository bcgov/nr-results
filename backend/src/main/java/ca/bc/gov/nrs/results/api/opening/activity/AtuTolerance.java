package ca.bc.gov.nrs.results.api.opening.activity;

import java.math.BigDecimal;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The tolerance helpers of {@code RESULTS_ACTIVITY} (nr-mof-db {@code PACKAGE_BODIES/V9.00847__RESULTS_ACTIVITY.sql}
 * 150-232), shared by {@link AtuValidator} (validate_area_tolerance), the 316 disturbance edit
 * ({@code edit_disturbance} rule 14b, which passes the opening's real category) and the plant stock tolerance.
 */
@Component
public class AtuTolerance {

  /** {@code C_FACTOR}. */
  static final BigDecimal FACTOR = new BigDecimal("1.25");
  /** Bases never checked when the category is set and not NREQ. */
  static final Set<String> EXEMPT = Set.of("PC", "SU", "FE");
  /** Bases never checked when the category is NULL or NREQ. */
  static final Set<String> EXEMPT_NO_CATEGORY =
      Set.of("FE", "PC", "SU", "DN", "JS", "PR", "RC", "RD", "SP", "EP", "CC", "DS", "CM", "SX", "AU", "BR", "PL");

  private final AtuDao dao;

  public AtuTolerance(AtuDao dao) {
    this.dao = dao;
  }

  /**
   * {@code is_treated_area_in_tolerance(base, tech, method, area, gross, category)}: false when the base is not
   * exempt, its unit is HA (or it is DN), and {@code area > gross * 1.25}. With the category NULL or NREQ the
   * second exempt list applies (the {@code base = 'DN'} arm is then unreachable). NULL base, area or gross area
   * gives true (three-valued logic); the unit lookup runs only when the base test passes (PL/SQL short-circuit).
   */
  public boolean isTreatedAreaInTolerance(String base, String technique, String method, BigDecimal area,
      BigDecimal grossArea, String openCategoryCode) {
    boolean categorised = openCategoryCode != null && !"NREQ".equals(openCategoryCode);
    Set<String> exempt = categorised ? EXEMPT : EXEMPT_NO_CATEGORY;
    if (base == null || exempt.contains(base)) return true;
    if (!("DN".equals(base) || "HA".equals(dao.unitOfMeasure(base, technique, method)))) return true;
    if (area == null || grossArea == null) return true;
    return area.compareTo(grossArea.multiply(FACTOR)) <= 0;
  }

  /** {@code is_trees_planted_in_tolerance(su_net_area, sum_planted)}: false when {@code sum > net * 3000}. */
  public static boolean isTreesPlantedInTolerance(BigDecimal suNetArea, BigDecimal sumOfNumberPlanted) {
    if (suNetArea == null || sumOfNumberPlanted == null) return true;
    return sumOfNumberPlanted.compareTo(suNetArea.multiply(BigDecimal.valueOf(3000))) <= 0;
  }
}
