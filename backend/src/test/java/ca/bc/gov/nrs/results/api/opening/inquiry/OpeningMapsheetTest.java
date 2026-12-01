package ca.bc.gov.nrs.results.api.opening.inquiry;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** RESULTS_OPENING.PARSE_OPENING_MAPSHEET / IS_GROSS_AREA_IN_TOLERANCE / OPENING_CAN_BE_UPDATED, and CALCULATE_DATA dates. */
class OpeningMapsheetTest {

  @Test
  void parsesAFullOpeningNumber() {
    OpeningMapsheet.Parsed p = OpeningMapsheet.parse(" 92A", "007", "1.2", "  12");
    assertThat(p).isEqualTo(new OpeningMapsheet.Parsed(" 92", "A", "007", "1", "2", "  12"));
    assertThat(p.complete()).isTrue();
  }

  @Test
  void gridLeadingZerosAreRemovedAndNumberZerosStripped() {
    OpeningMapsheet.Parsed p = OpeningMapsheet.parse("092A", "7", "", "0012");
    assertThat(p.grid()).isEqualTo(" 92");
    assertThat(p.square()).isEqualTo("007");
    assertThat(p.number()).isEqualTo("  12");
    // No quad entered but a number: quad/sub-quad default to '0'.
    assertThat(p.quad()).isEqualTo("0");
    assertThat(p.subQuad()).isEqualTo("0");
  }

  @Test
  void blankPartsStayNullAndAllZeroNumberIsNull() {
    OpeningMapsheet.Parsed p = OpeningMapsheet.parse(" 92A", "007", "1.2", "0000");
    assertThat(p.number()).isNull();
    assertThat(p.complete()).isFalse();
    assertThat(OpeningMapsheet.parse("", "", "", "").complete()).isFalse();
    assertThat(OpeningMapsheet.parse("1", "", "1", "").subQuad()).isNull();
  }

  @Test
  void lpadTruncatesAndQuotesAreDoubledAsLegacy() {
    assertThat(OpeningMapsheet.lpad("ABCDE", 4, ' ')).isEqualTo("ABCD");
    assertThat(OpeningMapsheet.parse("", "", "", "1'2").number()).isEqualTo(" 1''2");
  }

  @Test
  void grossAreaToleranceIsThreeValued() {
    assertThat(OpeningMapsheet.grossAreaInTolerance(new BigDecimal("1250"), new BigDecimal("1000"))).isFalse();
    assertThat(OpeningMapsheet.grossAreaInTolerance(new BigDecimal("1249.99"), new BigDecimal("1000"))).isTrue();
    assertThat(OpeningMapsheet.grossAreaInTolerance(new BigDecimal("1000"), new BigDecimal("1"))).isTrue();
    assertThat(OpeningMapsheet.grossAreaInTolerance(new BigDecimal("5000"), null)).isTrue();
  }

  @Test
  void openingCanBeUpdated() {
    assertThat(OpeningMapsheet.openingCanBeUpdated("FG")).isTrue();
    assertThat(OpeningMapsheet.openingCanBeUpdated("RET")).isFalse();
    assertThat(OpeningMapsheet.openingCanBeUpdated(null)).isFalse();
  }
}
