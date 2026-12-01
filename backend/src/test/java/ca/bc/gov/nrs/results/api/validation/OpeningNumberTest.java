package ca.bc.gov.nrs.results.api.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import org.junit.jupiter.api.Test;

/** Legacy sil/common/business/Opening + OpeningValidator(partialInd=true, requiredInd=false), as SIL56 uses it. */
class OpeningNumberTest {

  private static RuleViolation v(String a, String b, String c, String d) {
    return OpeningNumber.validate(a, b, c, d, "Opening", true, false);
  }

  @Test
  void formatsLikeLegacyForceFormats() {
    var p = OpeningNumber.format("82a", "7", "", "12");
    assertThat(p.p1()).isEqualTo(" 82A");
    assertThat(p.p2()).isEqualTo("007");
    assertThat(p.p3()).isEqualTo("0.0");          // blank part 3 with 1, 2, 4 filled
    assertThat(p.p4()).isEqualTo("  12");
    assertThat(OpeningNumber.format("", "", "", "0000").p4()).isEmpty();
    assertThat(OpeningNumber.format("", "", "", "0012").p4()).isEqualTo("  12");   // leading zeros become spaces
    assertThat(OpeningNumber.format("", "", "", "1020").p4()).isEqualTo("1020");
  }

  @Test
  void blankIsFine() {
    assertThat(v("", "", "", "")).isNull();
  }

  @Test
  void entryMustBeLeftToRight() {
    assertThat(v("", "1", "", "").key()).isEqualTo("sil.error.usr.opening.partial.entry");
    assertThat(v("82A", "", "1.1", "").key()).isEqualTo("sil.error.usr.opening.partial.entry");
  }

  @Test
  void validGridsLettersAndSquares() {
    assertThat(v("82A", "", "", "")).isNull();
    assertThat(v("114P", "101", "", "")).isNull();
    assertThat(v("92W", "0", "", "")).isNull();
    assertThat(v("81A", "", "", "").args()).containsExactly("Mapsheet Grid");
    assertThat(v("82Q", "", "", "").args()).containsExactly("Mapsheet Letter");
    assertThat(v("82A", "102", "", "").args()).containsExactly("BCGS Number");
    assertThat(v("82A", "1X", "", "").key()).isEqualTo("sil.error.usr.invalid.bcgs.format");
  }

  @Test
  void letterPrefixedSquaresAlwaysFailAsLegacyDid() {
    // Legacy compares a letter-prefixed square with "00".."16": it can never match.
    assertThat(v("82A", "A01", "", "").args()).containsExactly("NTG Code");
    // A short one is first padded to "0A1", which takes the numeric (BCGS) path.
    assertThat(v("82A", "A1", "", "").key()).isEqualTo("sil.error.usr.invalid.bcgs.format");
  }

  @Test
  void quadrantsAndOpeningNumber() {
    assertThat(v("82A", "1", "2.3", "12")).isNull();
    assertThat(v("82A", "1", "5.0", "12").args()).containsExactly("Mapsheet Quadrant");
    assertThat(v("82A", "1", "1.9", "12").args()).containsExactly("Mapsheet Subquadrant");
    assertThat(v("82A", "1", "12", "12").args()).containsExactly("Mapsheet Quadrant");
    // Raw input skipping part 3 is a partial entry; forceFormats (run first by the
    // form) fills it with 0.0, which then validates.
    assertThat(v("82A", "1", "", "12").key()).isEqualTo("sil.error.usr.opening.partial.entry");
    var f = OpeningNumber.format("82A", "1", "", "12");
    assertThat(v(f.p1(), f.p2(), f.p3(), f.p4())).isNull();
    assertThat(v("82A", "1", "1.1", "1-2").args()).containsExactly("Opening Number");
  }
}
