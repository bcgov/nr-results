package ca.bc.gov.nrs.results.api.projects;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** ProjectBeanKey, build_project_id and ProjectIdValidator (docs/legacy/screens.md P520 "Project Id"). */
class SilvProjectKeyTest {

  private static final String L = "Project Id - Search Field";

  @Test
  void parseSplitsAtFixedPositionsAndKeepsPartialPieces() {
    assertThat(SilvProjectKey.parse("PL2004DCR0001"))
        .isEqualTo(new SilvProjectKey("PL", "2004", "DCR", "0001"));
    assertThat(SilvProjectKey.parse("PL20")).isEqualTo(new SilvProjectKey("PL", "20", "", ""));
    assertThat(SilvProjectKey.parse(null)).isEqualTo(new SilvProjectKey("", "", "", ""));
    assertThat(SilvProjectKey.parse("PL2004DCR0001").complete()).isTrue();
    assertThat(SilvProjectKey.parse("PL2004DCR").complete()).isFalse();
  }

  @Test
  void buildIsNullUnlessAllFourPartsAreSet() {
    assertThat(SilvProjectKey.build("PL", new BigDecimal("2007"), "DCR", "001")).isEqualTo("PL2007DCR001");
    assertThat(SilvProjectKey.build("PL", null, "DCR", "001")).isNull();
  }

  private static String key(RuleViolation v) {
    return v == null ? null : v.key();
  }

  @Test
  void allFieldsRequiredOnGo() {
    assertThat(key(SilvProjectKey.validate("f", "PL2004DCR", L, true)))
        .isEqualTo("results.web.error.usr.field.invalidProjectId");
    assertThat(SilvProjectKey.validate("f", "PL2004DCR0001", L, true)).isNull();
    assertThat(SilvProjectKey.validate("f", "PL2004DCR", L, false)).isNull();
  }

  @Test
  void shortPiecesArePartial() {
    assertThat(key(SilvProjectKey.validate("f", "P", L, false)))
        .isEqualTo("results.web.error.usr.field.partialProjectId");
    assertThat(key(SilvProjectKey.validate("f", "PL20", L, false)))
        .isEqualTo("results.web.error.usr.field.partialProjectId");
    assertThat(key(SilvProjectKey.validate("f", "PL2004DC", L, false)))
        .isEqualTo("results.web.error.usr.field.partialProjectId");
  }

  @Test
  void characterClassesPerPiece() {
    RuleViolation base = SilvProjectKey.validate("f", "P12004", L, false);
    assertThat(base.key()).isEqualTo("results.web.error.usr.char.type");
    assertThat(base.args()).containsExactly(L + " (Base Code)");
    RuleViolation year = SilvProjectKey.validate("f", "PL20X4DCR", L, false);
    assertThat(year.key()).isEqualTo("sil.error.usr.numeric.type");
    assertThat(year.args()).containsExactly(L + " (Year)");
    assertThat(SilvProjectKey.validate("f", "PL2004D1R", L, false).args()).containsExactly(L + " (Org Unit)");
    RuleViolation seq = SilvProjectKey.validate("f", "PL2004DCR00-1", L, false);
    assertThat(seq.key()).isEqualTo("sil.error.usr.field.notAlphaNumeric");
    assertThat(seq.args()).containsExactly(L + " (Sequence)");
  }
}
