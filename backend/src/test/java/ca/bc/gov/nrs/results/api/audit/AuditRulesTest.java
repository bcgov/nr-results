package ca.bc.gov.nrs.results.api.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The generated rules reproduce the legacy audit triggers. Each case names the
 * trigger behaviour it pins (nr-mof-db scripts/THE/TRIGGERS/*_AR_IUD_TRG).
 */
class AuditRulesTest {

  private final AuditRules rules = new AuditRules("dd-MMM-yy");

  private static Map<String, Object> row(Object... kv) {
    Map<String, Object> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }

  private static List<String> columns(List<String[]> changes) {
    return changes.stream().map(c -> c[0]).toList();
  }

  @Test
  void everyLegacyAuditedTableIsLoaded() {
    for (String t : AuditTables.DEFS.keySet()) {
      assertThat(rules.isAudited(t)).as(t).isTrue();
    }
    assertThat(rules.rules("OPENING", "U")).hasSize(29);
    assertThat(rules.rules("OPENING", "D")).hasSize(28);
    assertThat(rules.rules("ACTIVITY_TREATMENT_UNIT", "U")).hasSize(53);
    assertThat(rules.rules("CUT_BLOCK_OPEN_ADMIN", "D")).hasSize(17);
  }

  @Test
  void cboaVarcharWithNumericSentinelTreatsNullAsTheString0() {
    // NVL(:NEW.CUTTING_PERMIT_ID,0) on a VARCHAR2: NULL -> '0' is not a change.
    var changes = rules.changes("CUT_BLOCK_OPEN_ADMIN", "U",
        row("CUTTING_PERMIT_ID", null), row("CUTTING_PERMIT_ID", "0"));
    assertThat(columns(changes)).doesNotContain("CUTTING_PERMIT_ID");
    changes = rules.changes("CUT_BLOCK_OPEN_ADMIN", "U",
        row("CUTTING_PERMIT_ID", "A"), row("CUTTING_PERMIT_ID", "B"));
    assertThat(changes).singleElement().satisfies(c -> {
      assertThat(c).containsExactly("CUTTING_PERMIT_ID", "A", "B");
    });
  }

  @Test
  void numericNvlZeroMissesNullToZeroButNumbersCompareByValue() {
    var changes = rules.changes("CUT_BLOCK_OPEN_ADMIN", "U",
        row("OPENING_GROSS_AREA", null), row("OPENING_GROSS_AREA", BigDecimal.ZERO));
    assertThat(changes).isEmpty();
    changes = rules.changes("CUT_BLOCK_OPEN_ADMIN", "U",
        row("OPENING_GROSS_AREA", new BigDecimal("12.50")), row("OPENING_GROSS_AREA", new BigDecimal("12.5")));
    assertThat(changes).isEmpty();
    changes = rules.changes("CUT_BLOCK_OPEN_ADMIN", "U",
        row("OPENING_GROSS_AREA", new BigDecimal("0.5")), row("OPENING_GROSS_AREA", 3));
    assertThat(changes).singleElement().satisfies(c -> assertThat(c).containsExactly("OPENING_GROSS_AREA", ".5", "3"));
  }

  @Test
  void dayGranularDatesIgnoreTimeOfDayAndPrintTruncTime() {
    // CBOA DISTURBANCE_START_DATE compares CONVERT_TO_CHAR(d) (YYYY-MM-DD).
    var sameDay = rules.changes("CUT_BLOCK_OPEN_ADMIN", "U",
        row("DISTURBANCE_START_DATE", LocalDateTime.of(2024, 5, 1, 0, 0)),
        row("DISTURBANCE_START_DATE", Timestamp.valueOf(LocalDateTime.of(2024, 5, 1, 13, 0))));
    assertThat(sameDay).isEmpty();
    var nextDay = rules.changes("CUT_BLOCK_OPEN_ADMIN", "U",
        row("DISTURBANCE_START_DATE", LocalDateTime.of(2024, 5, 1, 0, 0)),
        row("DISTURBANCE_START_DATE", LocalDateTime.of(2024, 5, 2, 13, 0)));
    assertThat(nextDay).singleElement().satisfies(c ->
        assertThat(c).containsExactly("DISTURBANCE_START_DATE", "2024-05-01", "2024-05-02 01:00:00 PM"));
  }

  @Test
  void rawCompareSkipsChangesToOrFromNull() {
    // ATMI: :NEW.SILV_IMAGE_TYPE_CODE != :OLD.SILV_IMAGE_TYPE_CODE is NULL when either is NULL.
    assertThat(rules.changes("ACTIVITY_TU_MAP_IMAGE", "U",
        row("SILV_IMAGE_TYPE_CODE", null), row("SILV_IMAGE_TYPE_CODE", "X"))).isEmpty();
    assertThat(columns(rules.changes("ACTIVITY_TU_MAP_IMAGE", "U",
        row("SILV_IMAGE_TYPE_CODE", "Y"), row("SILV_IMAGE_TYPE_CODE", "X")))).containsExactly("SILV_IMAGE_TYPE_CODE");
  }

  @Test
  void emptyStringIsNullAsInOracle() {
    assertThat(rules.changes("CUT_BLOCK_OPEN_ADMIN", "U", row("TIMBER_MARK", ""), row("TIMBER_MARK", null))).isEmpty();
  }

  @Test
  void insertWritesOnlyNonNullNewValues() {
    var changes = rules.changes("CUT_BLOCK_OPEN_ADMIN", "I", null,
        row("OPENING_ID", 7, "FOREST_FILE_ID", "A12345", "TIMBER_MARK", null));
    assertThat(columns(changes)).containsExactly("FOREST_FILE_ID", "OPENING_ID");
    assertThat(changes.get(0)).containsExactly("FOREST_FILE_ID", null, "A12345");
  }

  @Test
  void deleteWritesNonNullOldValuesIncludingStandardAuditColumns() {
    var changes = rules.changes("CUT_BLOCK_OPEN_ADMIN", "D",
        row("OPENING_ID", 7, "ENTRY_USERID", "IDIR\\X", "UPDATE_TIMESTAMP", LocalDateTime.of(2024, 1, 2, 0, 0)), null);
    assertThat(columns(changes)).contains("OPENING_ID", "ENTRY_USERID", "UPDATE_TIMESTAMP");
    assertThat(changes).allSatisfy(c -> assertThat(c[2]).isNull());
  }

  @Test
  void openingDeleteDoesNotAuditApproveDate() {
    assertThat(rules.rules("OPENING", "D").stream().map(AuditRule::column)).doesNotContain("APPROVE_DATE");
    assertThat(rules.rules("OPENING", "U").stream().map(AuditRule::column)).contains("APPROVE_DATE");
  }

  @Test
  void atuStartDateUsesTheSessionNlsFormat() {
    var changes = rules.changes("ACTIVITY_TREATMENT_UNIT", "I", null,
        row("ACTIVITY_TREATMENT_UNIT_ID", 1, "ATU_START_DATE", LocalDateTime.of(2024, 5, 1, 0, 0)));
    assertThat(changes).anySatisfy(c -> assertThat(c).containsExactly("ATU_START_DATE", null, "01-MAY-24"));
  }

  @Test
  void valuesOver250CharactersFailTheSaveAsLegacyDid() {
    assertThatThrownBy(() -> rules.changes("OPENING", "U",
        row("OPENING_LOCN_NAME", "a"), row("OPENING_LOCN_NAME", "b".repeat(251))))
        .isInstanceOf(AuditValueTooLongException.class);
  }

  @Test
  void standardsRegimeTrimsLongText() {
    var changes = rules.changes("STANDARDS_REGIME", "U",
        row("ADDITIONAL_STANDARDS", "a"), row("ADDITIONAL_STANDARDS", "b".repeat(400)));
    assertThat(changes).singleElement().satisfies(c -> assertThat(c[2]).hasSize(250).endsWith("[snip]"));
  }
}
