package ca.bc.gov.nrs.results.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class OracleTextTest {

  @Test
  void numbersPrintLikeOracleToChar() {
    assertThat(OracleText.number(new BigDecimal("12.300"))).isEqualTo("12.3");
    assertThat(OracleText.number(new BigDecimal("0.5"))).isEqualTo(".5");
    assertThat(OracleText.number(new BigDecimal("-0.25"))).isEqualTo("-.25");
    assertThat(OracleText.number(new BigDecimal("1E+3"))).isEqualTo("1000");
    assertThat(OracleText.number(new BigDecimal("0.000"))).isEqualTo("0");
  }

  @Test
  void convertToCharTruncTimeOmitsMidnightAndUses12HourClock() {
    assertThat(OracleText.dateTruncTime(LocalDateTime.of(2024, 5, 1, 0, 0))).isEqualTo("2024-05-01");
    assertThat(OracleText.dateTruncTime(LocalDateTime.of(2024, 5, 1, 15, 15, 22))).isEqualTo("2024-05-01 03:15:22 PM");
    assertThat(OracleText.dateTruncTime(LocalDateTime.of(2024, 5, 1, 0, 0, 1))).isEqualTo("2024-05-01 12:00:01 AM");
  }

  @Test
  void trimLongStringSnipsAt244() {
    String s = "x".repeat(300);
    assertThat(OracleText.trimLong(s)).hasSize(250).endsWith("[snip]");
    assertThat(OracleText.trimLong("x".repeat(250))).hasSize(250).doesNotContain("[snip]");
  }
}
