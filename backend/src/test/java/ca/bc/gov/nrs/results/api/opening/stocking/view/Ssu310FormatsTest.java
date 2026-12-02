package ca.bc.gov.nrs.results.api.opening.stocking.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS310 value rules (RESULTS_310_SUB_LAYER, RESULTS_IS_SPATIAL_REQUIRED, milestoneDatesAcceptable). */
class Ssu310FormatsTest {

  private static Ssu310Formats.SpeciesEntry sp(String code, String h) {
    return new Ssu310Formats.SpeciesEntry(code, h == null ? null : new BigDecimal(h));
  }

  @Test
  void subLayerPreferredSpeciesUseTwoSpacesAfterTheFirstEntry() {
    assertThat(Ssu310Formats.speciesList(List.of(sp("FD", "1.5"), sp("PL", "2"), sp("CW", "0.5")), true))
        .isEqualTo("FD/1.5,  PL/2, CW/.5");
  }

  @Test
  void subLayerAcceptableSpeciesUseOneSpace() {
    assertThat(Ssu310Formats.speciesList(List.of(sp("SX", "1"), sp("BL", "3")), false)).isEqualTo("SX/1, BL/3");
  }

  @Test
  void subLayerSingleSpeciesHasNoTrailingSeparator() {
    assertThat(Ssu310Formats.speciesList(List.of(sp("FD", "1")), true)).isEqualTo("FD/1");
  }

  @Test
  void subLayerNullMinHeightLeavesTheSlash() {
    assertThat(Ssu310Formats.speciesList(List.of(sp("FD", null)), false)).isEqualTo("FD/");
  }

  @Test
  void subLayerKeepsOnlyElevenEntries() {
    List<Ssu310Formats.SpeciesEntry> many = new ArrayList<>();
    for (int i = 0; i < 13; i++) many.add(sp("S" + i, "1"));
    String s = Ssu310Formats.speciesList(many, false);
    assertThat(s.split(", ")).hasSize(11);
    assertThat(s).endsWith("S10/1").doesNotContain("S11").doesNotContain("S12");
  }

  @Test
  void subLayerNoSpeciesIsBlank() {
    assertThat(Ssu310Formats.speciesList(List.of(), true)).isEmpty();
  }

  @Test
  void rtrimStripsCommasAndSpacesOnlyAtTheEnd() {
    assertThat(Ssu310Formats.rtrimCommaSpace("A, B, , , ")).isEqualTo("A, B");
  }

  @Test
  void htToCompConcatenatesHeightAndUnit() {
    assertThat(Ssu310Formats.htToComp(new BigDecimal("150"), "CM")).isEqualTo("150CM");
    assertThat(Ssu310Formats.htToComp(null, null)).isEmpty();
  }

  @Test
  void jdbcTextIsPlainWithoutTrailingZeros() {
    assertThat(Ssu310Formats.jdbcText(new BigDecimal("12.50"))).isEqualTo("12.5");
    assertThat(Ssu310Formats.jdbcText(new BigDecimal("1E+1"))).isEqualTo("10");
    assertThat(Ssu310Formats.jdbcText(BigDecimal.ZERO)).isEqualTo("0");
    assertThat(Ssu310Formats.jdbcText(null)).isEmpty();
  }

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);
  private static final LocalDateTime REQ = LocalDateTime.of(2007, 4, 1, 0, 0);

  @Test
  void spatialNotRequiredWithoutACategoryRule() {
    assertThat(Ssu310Formats.spatialRequired(NOW, null, LocalDateTime.of(2010, 1, 1, 0, 0), null)).isFalse();
  }

  @Test
  void spatialNotRequiredBeforeTheRequiredDate() {
    assertThat(Ssu310Formats.spatialRequired(REQ.minusDays(1), REQ, null, null)).isFalse();
  }

  @Test
  void spatialRequiredForARecentOpening() {
    assertThat(Ssu310Formats.spatialRequired(NOW, REQ, LocalDateTime.of(2010, 1, 1, 0, 0), null)).isTrue();
  }

  @Test
  void spatialNotRequiredForAPreProductionOpeningWithPreConversionSpatial() {
    assertThat(Ssu310Formats.spatialRequired(NOW, REQ, LocalDateTime.of(2003, 1, 1, 0, 0), null)).isFalse();
    assertThat(Ssu310Formats.spatialRequired(NOW, REQ, LocalDateTime.of(2003, 1, 1, 0, 0),
        LocalDateTime.of(2004, 6, 1, 0, 0))).isFalse();
  }

  @Test
  void spatialRequiredForAPreProductionOpeningWithPostConversionSpatial() {
    assertThat(Ssu310Formats.spatialRequired(NOW, REQ, LocalDateTime.of(2003, 1, 1, 0, 0),
        LocalDateTime.of(2006, 1, 1, 0, 0))).isTrue();
  }

  @Test
  void spatialWithNullApproveDateFollowsOracleThreeValuedLogic() {
    // NOT(NULL AND TRUE) is NULL: not required.
    assertThat(Ssu310Formats.spatialRequired(NOW, REQ, null, null)).isFalse();
    // NOT(NULL AND FALSE) is TRUE: required.
    assertThat(Ssu310Formats.spatialRequired(NOW, REQ, null, LocalDateTime.of(2006, 1, 1, 0, 0))).isTrue();
  }

  @Test
  void milestoneDatesAcceptableIsFalseOnceTheDueLateMonthHasStarted() {
    assertThat(Ssu310Formats.dueLatePassed(NOW, "2026-11")).isTrue();
    assertThat(Ssu310Formats.dueLatePassed(NOW, "2026-12")).isFalse();
    assertThat(Ssu310Formats.dueLatePassed(LocalDateTime.of(2026, 11, 1, 0, 0), "2026-11")).isFalse();
  }

  @Test
  void milestoneDatesAcceptableIgnoresBlankOrBadDates() {
    assertThat(Ssu310Formats.dueLatePassed(NOW, "")).isFalse();
    assertThat(Ssu310Formats.dueLatePassed(NOW, null)).isFalse();
    assertThat(Ssu310Formats.dueLatePassed(NOW, "bad")).isFalse();
  }

  @Test
  void amendmentNumberIsAlwaysBlankWhileAmendedOrSubmitted() {
    assertThat(Ssu310Formats.amendmentNumber("AMD", 3L)).isEmpty();
    assertThat(Ssu310Formats.amendmentNumber("SUB", 1L)).isEmpty();
    assertThat(Ssu310Formats.amendmentNumber("APP", 3L)).isEqualTo("3");
    assertThat(Ssu310Formats.amendmentNumber("APP", null)).isEmpty();
  }
}
