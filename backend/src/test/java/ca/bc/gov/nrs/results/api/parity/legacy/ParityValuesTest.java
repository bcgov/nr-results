package ca.bc.gov.nrs.results.api.parity.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.legacy.ParityValues.Outcome;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class ParityValuesTest {

  @Test
  void identicalOrBothBlankIsEqual() {
    assertThat(ParityValues.compare("APP", "APP")).isEqualTo(Outcome.EQUAL);
    assertThat(ParityValues.compare(null, "")).isEqualTo(Outcome.EQUAL);
    assertThat(ParityValues.compare("  ", null)).isEqualTo(Outcome.EQUAL);
  }

  @Test
  void numbersCompareByValue() {
    assertThat(ParityValues.compare("12.50", new BigDecimal("12.5"))).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("0.0", "0")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("1,234.0", "1234")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare(" 93", "93")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("12.5", "12.6")).isEqualTo(Outcome.DIFFERENT);
    assertThat(ParityValues.canonical("-0.000")).isEqualTo("0");
    assertThat(ParityValues.canonical("1E+3")).isEqualTo("1E+3");
  }

  @Test
  void datesCompareByValue() {
    assertThat(ParityValues.compare("2020-01-31 00:00:00.0", "2020-01-31")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("2020-01-31 01:02:03 PM", "2020-01-31T13:02:03")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("31-JAN-2020", "2020-01-31")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare(Timestamp.valueOf(LocalDateTime.of(2020, 1, 31, 0, 0)), "2020-01-31"))
        .isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("2020-01-31", "2020-02-01")).isEqualTo(Outcome.DIFFERENT);
    assertThat(ParityValues.canonical("2020-01-31 10:11:12.0")).isEqualTo("2020-01-31 10:11:12");
  }

  @Test
  void yesNoAndBooleansAreEquivalent() {
    assertThat(ParityValues.compare("Yes", "Y")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("N", false)).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("Y", "N")).isEqualTo(Outcome.DIFFERENT);
  }

  @Test
  void whitespaceAloneIsAFormatDifference() {
    assertThat(ParityValues.compare(" 93G", "93G")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("a  b", "a b")).isEqualTo(Outcome.FORMAT);
    assertThat(ParityValues.compare("abc", "ABC")).isEqualTo(Outcome.DIFFERENT);
  }

  @Test
  void namesMatchAcrossConventions() {
    assertThat(ParityNames.key("P_OPENING_STATUS_CODE")).isEqualTo(ParityNames.key("openingStatusCode"));
    assertThat(ParityNames.key("SILV_BASE_CODE")).isEqualTo("silvbasecode");
    assertThat(ParityNames.key("P_EXHIBIT_A_AREA")).isEqualTo(ParityNames.key("exhibitAArea"));
    assertThat(ParityNames.leaf("milestones.phDeclaredInd")).isEqualTo("phDeclaredInd");
    assertThat(ParityNames.leaf("x")).isEqualTo("x");
  }
}
