package ca.bc.gov.nrs.results.api.opening.landstatus;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * RESULTS_LAND_STATUS.CALCULATE_LAND_STATUS formulas with worked numbers
 * (nr-mof-db PACKAGE_BODIES/V9.00866__RESULTS_LAND_STATUS.sql:31-213).
 */
class LandStatusFormulasTest {

  private static StockingAreaSum s(String status, String type, String area) {
    return new StockingAreaSum(status, type, area == null ? null : new BigDecimal(area));
  }

  private static LandStatusAreas fc(StockingAreaSum... sums) {
    return LandStatusFormulas.calculate(List.of(sums), List.of(), null);
  }

  private static LandStatusAreas nm(StockingAreaSum... sums) {
    return LandStatusFormulas.calculate(List.of(), List.of(sums), null);
  }

  private static BigDecimal d(String v) {
    return new BigDecimal(v);
  }

  @Test
  void noForestCoverGivesZerosNeverNull() {
    LandStatusAreas a = LandStatusFormulas.calculate(List.of(), List.of(), null);
    assertThat(List.of(a.npUnnArea(), a.npNatArea(), a.npForArea(), a.ncBrArea(), a.nsrNplArea(), a.nsrPlArea(),
        a.nsrNatArea(), a.srArtArea(), a.srNatArea(), a.matArea(), a.fgNormArea()))
        .allSatisfy(v -> assertThat(v).isEqualTo(d("0.0")));
  }

  @Test
  void cNpUnn_npUnnRdRhrPlusStatusCAndU() {
    // FC NP/UNN 1.0 + NP/RD 2.0 + NP/RHR 3.0 + C/any 4.0 + U/null 5.0; NM NP/UNN 0.5 + C 0.25 = 15.75 -> 15.8
    LandStatusAreas a = LandStatusFormulas.calculate(
        List.of(s("NP", "UNN", "1.0"), s("NP", "RD", "2.0"), s("NP", "RHR", "3.0"), s("C", "NAT", "4.0"),
            s("U", null, "5.0"), s("NP", "XYZ", "100")),
        List.of(s("NP", "UNN", "0.5"), s("C", null, "0.25")), null);
    assertThat(a.npUnnArea()).isEqualTo(d("15.8"));
  }

  @Test
  void cNpNat_npWithNullOrNatTypeAndTheEightNaturalStatuses() {
    // NP/null 1 + NP/NAT 2 + A,G,L,M,NF,OR,R,S 1 each (8) = 11; NP/UNN not counted
    LandStatusAreas a = fc(s("NP", null, "1"), s("NP", "NAT", "2"), s("A", null, "1"), s("G", "X", "1"),
        s("L", null, "1"), s("M", null, "1"), s("NF", null, "1"), s("OR", null, "1"), s("R", null, "1"),
        s("S", null, "1"), s("NP", "UNN", "50"));
    assertThat(a.npNatArea()).isEqualTo(d("11.0"));
    // NP with a NULL type is natural only (not unnatural, not forested)
    LandStatusAreas npNull = fc(s("NP", null, "3.3"));
    assertThat(npNull.npNatArea()).isEqualTo(d("3.3"));
    assertThat(npNull.npUnnArea()).isEqualTo(d("0.0"));
    assertThat(npNull.npForArea()).isEqualTo(d("0.0"));
  }

  @Test
  void cNpFor_ncNotBrPlusNpForPlusAf() {
    // NC/null 1.1 + NC/XX 2.2 + NP/FOR 3.3 + AF/any 4.4 = 11.0; NC/BR excluded (goes to nc_br)
    LandStatusAreas a = fc(s("NC", null, "1.1"), s("NC", "XX", "2.2"), s("NP", "FOR", "3.3"), s("AF", "Q", "4.4"),
        s("NC", "BR", "9.9"));
    assertThat(a.npForArea()).isEqualTo(d("11.0"));
    assertThat(a.ncBrArea()).isEqualTo(d("9.9"));
  }

  @Test
  void nonMappedUsesTheSameNpAndNcRules() {
    LandStatusAreas a = nm(s("NP", "RD", "1.0"), s("NP", null, "2.0"), s("AF", null, "3.0"), s("NC", "BR", "4.0"));
    assertThat(a.npUnnArea()).isEqualTo(d("1.0"));
    assertThat(a.npNatArea()).isEqualTo(d("2.0"));
    assertThat(a.npForArea()).isEqualTo(d("3.0"));
    assertThat(a.ncBrArea()).isEqualTo(d("4.0"));
  }

  @Test
  void nsrWithNullTypeIsDoubleCountedInNplAndNat() {
    // NSR/null 5.0 -> npl AND nat; NSR/NPL 1.0 -> npl; NSR/PL 2.0 -> pl; NSR/NAT 3.0 -> nat
    LandStatusAreas a = fc(s("NSR", null, "5.0"), s("NSR", "NPL", "1.0"), s("NSR", "PL", "2.0"),
        s("NSR", "NAT", "3.0"));
    assertThat(a.nsrNplArea()).isEqualTo(d("6.0"));
    assertThat(a.nsrPlArea()).isEqualTo(d("2.0"));
    assertThat(a.nsrNatArea()).isEqualTo(d("8.0"));
    LandStatusAreas n = nm(s("NSR", null, "0.4"));
    assertThat(n.nsrNplArea()).isEqualTo(d("0.4"));
    assertThat(n.nsrNatArea()).isEqualTo(d("0.4"));
  }

  @Test
  void immatureCountsForestCoverOnlyNeverNonMapped() {
    LandStatusAreas a = LandStatusFormulas.calculate(
        List.of(s("IMM", "ART", "10.0"), s("IMM", "NAT", "4.0"), s("IMM", null, "1.5"), s("IMM", "XX", "99")),
        List.of(s("IMM", "ART", "7.0"), s("IMM", "NAT", "7.0"), s("IMM", null, "7.0")), null);
    assertThat(a.srArtArea()).isEqualTo(d("10.0"));
    assertThat(a.srNatArea()).isEqualTo(d("5.5"));
  }

  @Test
  void matureIsMatAnyTypePlusResWithATypeAndNonMappedResOnly() {
    // FC MAT/null 20 + MAT/ART 5 + RES/NAT 3 (RES/null 100 excluded); NM RES/ART 2 (NM MAT 50 excluded) = 30
    LandStatusAreas a = LandStatusFormulas.calculate(
        List.of(s("MAT", null, "20"), s("MAT", "ART", "5"), s("RES", "NAT", "3"), s("RES", null, "100")),
        List.of(s("RES", "ART", "2"), s("MAT", null, "50"), s("RES", null, "60")), null);
    assertThat(a.matArea()).isEqualTo(d("30.0"));
  }

  @Test
  void nullStatusAndNullSumsCountNowhere() {
    LandStatusAreas a = fc(s(null, null, "5"), s(null, "UNN", "5"), s("NP", "UNN", null));
    assertThat(a.npUnnArea()).isEqualTo(d("0.0"));
    assertThat(a.npNatArea()).isEqualTo(d("0.0"));
  }

  @Test
  void codesAreCaseSensitiveAsSql() {
    assertThat(fc(s("np", "unn", "5")).npUnnArea()).isEqualTo(d("0.0"));
  }

  @Test
  void fgNormIsTheGivenSumRoundedAndZeroWhenNull() {
    assertThat(LandStatusFormulas.calculate(List.of(), List.of(), new BigDecimal("12.345")).fgNormArea())
        .isEqualTo(d("12.3"));
    assertThat(LandStatusFormulas.calculate(List.of(), List.of(), new BigDecimal("12.35")).fgNormArea())
        .isEqualTo(d("12.4"));
  }

  @Test
  void eachColumnIsRoundedToNumber7_1HalfAwayFromZero() {
    // 0.04 + 0.01 = 0.05 -> 0.1 ; a negative net area (area minus non-mapped) -0.05 -> -0.1
    assertThat(fc(s("MAT", null, "0.04"), s("MAT", "X", "0.01")).matArea()).isEqualTo(d("0.1"));
    assertThat(fc(s("MAT", null, "-0.05")).matArea()).isEqualTo(d("-0.1"));
  }

  @Test
  void workedOpening() {
    // A realistic opening: FC polygons and non-mapped areas.
    LandStatusAreas a = LandStatusFormulas.calculate(
        List.of(s("NP", "RD", "1.2"), s("NP", "NAT", "0.8"), s("NSR", "PL", "3.4"), s("IMM", "ART", "20.6"),
            s("MAT", null, "4.0")),
        List.of(s("NP", "RD", "0.3"), s("NC", "BR", "0.5")),
        new BigDecimal("24.0"));
    assertThat(a).isEqualTo(new LandStatusAreas(d("1.5"), d("0.8"), d("0.0"), d("0.5"), d("0.0"), d("3.4"),
        d("0.0"), d("20.6"), d("0.0"), d("4.0"), d("24.0")));
  }
}
