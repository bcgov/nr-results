package ca.bc.gov.nrs.results.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuditTablesTest {

  private static AuditContext ctx(String openingStatus, String regimeStatus) {
    return new AuditContext(1L, 10L, null, null, openingStatus, regimeStatus, "IDIR\\X");
  }

  @Test
  void openingGateMatchesOpeningCanBeUpdated() {
    for (String s : new String[] {"APP", "AMD", "SUB", "AMG", "FG"}) {
      assertThat(AuditTables.Gate.OPN.open(ctx(s, null))).as(s).isTrue();
    }
    assertThat(AuditTables.Gate.OPN.open(ctx("DFT", null))).isFalse();
    assertThat(AuditTables.Gate.OPN.open(ctx(null, null))).isFalse();
  }

  @Test
  void amendmentTablesAuditOnlyInAmd() {
    assertThat(AuditTables.Gate.AMD.open(ctx("AMD", null))).isTrue();
    assertThat(AuditTables.Gate.AMD.open(ctx("APP", null))).isFalse();
  }

  @Test
  void regimeGateIsNotDraftAndNullFails() {
    assertThat(AuditTables.Gate.REG.open(ctx(null, "APP"))).isTrue();
    assertThat(AuditTables.Gate.REG.open(ctx(null, "DFT"))).isFalse();
    assertThat(AuditTables.Gate.REG.open(ctx(null, null))).isFalse();
  }

  @Test
  void identifiersMatchLegacyText() {
    var c = ctx("APP", null);
    assertThat(AuditTables.DEFS.get("OPENING").identifier()
        .of("D", Map.of("OPENING_ID", new BigDecimal(5)), null, c, null)).isEqualTo("Opening Id: 5");
    assertThat(AuditTables.DEFS.get("STANDARDS_REGIME_CLIENT").identifier()
        .of("I", null, Map.of("STANDARDS_REGIME_ID", 42), c, null)).isEqualTo("Regime Id42");
    assertThat(AuditTables.DEFS.get("OPENING_MAP_IMAGE").identifier()
        .of("U", Map.of(), Map.of(), c, null)).isEqualTo("Opening Id 10");
    assertThat(AuditTables.DEFS.get("STANDARDS_REGIME_SITE_SERIES").identifier()
        .of("U", null, Map.of("STANDARDS_REGIME_ID", 1234567, "STANDARD_REGIME_SITE_SERIES_ID", 987654321), c, null))
        .isEqualTo("Regime 1234567 Site Series 987").hasSize(30);
  }
}
