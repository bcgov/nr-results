package ca.bc.gov.nrs.results.api.opening.tombstone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** TO_CHAR(x,'fm9999990.0999') / TO_CHAR(x,'fm99999999990.0') after the temp-table column rounding. */
class AreaFormatTest {

  private static BigDecimal d(String s) {
    return new BigDecimal(s);
  }

  @Test
  void fourDecimalMaskKeepsOneToFourDecimals() {
    assertThat(AreaFormat.fourDecimals(d("12"))).isEqualTo("12.0");
    assertThat(AreaFormat.fourDecimals(d("12.5"))).isEqualTo("12.5");
    assertThat(AreaFormat.fourDecimals(d("12.3400"))).isEqualTo("12.34");
    assertThat(AreaFormat.fourDecimals(d("0.05"))).isEqualTo("0.05");
    assertThat(AreaFormat.fourDecimals(d("0"))).isEqualTo("0.0");
    assertThat(AreaFormat.fourDecimals(d("1234567.1234"))).isEqualTo("1234567.1234");
  }

  @Test
  void numberElevenFourRoundsHalfAwayFromZero() {
    assertThat(AreaFormat.fourDecimals(d("1.23455"))).isEqualTo("1.2346");
    assertThat(AreaFormat.fourDecimals(d("-1.23455"))).isEqualTo("-1.2346");
  }

  @Test
  void oneDecimalMaskAlwaysShowsOneDecimal() {
    assertThat(AreaFormat.oneDecimal(d("0"))).isEqualTo("0.0");
    assertThat(AreaFormat.oneDecimal(d("12"))).isEqualTo("12.0");
    assertThat(AreaFormat.oneDecimal(d("12.25"))).isEqualTo("12.3");
    assertThat(AreaFormat.oneDecimal(d("0.04"))).isEqualTo("0.0");
  }

  @Test
  void nullStaysNull() {
    // RESULTS_GET_EXHIBIT_A_AREA returns NULL when the opening has no CBOA rows.
    assertThat(AreaFormat.fourDecimals(null)).isEmpty();
  }

  @Test
  void tooLargeForTheTempColumnFailsLikeTheInsert() {
    assertThatThrownBy(() -> AreaFormat.fourDecimals(d("12345678"))).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void oracleSubstrAndTrimHelpers() {
    assertThat(TombstoneDao.substr(" 82A", 1, 3)).isEqualTo(" 82");
    assertThat(TombstoneDao.substr(" 82A", 4, 1)).isEqualTo("A");
    assertThat(TombstoneDao.substr("82A", 4, 1)).isNull();
    assertThat(TombstoneDao.substr("1", 3, 1)).isNull();
    assertThat(TombstoneDao.trim("  12 ")).isEqualTo("12");
    assertThat(TombstoneDao.trim("    ")).isNull();
  }
}
