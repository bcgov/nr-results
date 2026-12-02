package ca.bc.gov.nrs.results.api.audit;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Per-table gate and business identifier of each legacy audit trigger
 * ({@code RESULTS_*_AR_IUD_TRG} in nr-mof-db, quoted on each entry). The
 * column rules are data (audit/trigger-columns.csv); these two parts are code
 * because they differ per trigger.
 */
final class AuditTables {

  private AuditTables() {}

  /** Legacy {@code RESULTS_OPENING.OPENING_CAN_BE_UPDATED}. */
  static final Set<String> OPENING_UPDATABLE_STATUSES = Set.of("APP", "AMD", "SUB", "AMG", "FG");

  /** Which global status the trigger checks before writing details. */
  enum Gate {
    /** {@code auditing = 'Y' AND opening status IN (APP, AMD, SUB, AMG, FG)}. */
    OPN,
    /** {@code opening status = 'AMD' AND auditing = 'Y'} (the *_AMD tables). */
    AMD,
    /** {@code regime status != 'DFT' AND auditing = 'Y'} (NULL status fails). */
    REG,
    /** {@code auditing = 'Y'} only. */
    EN;

    boolean open(AuditContext ctx) {
      if (ctx == null) return false;
      return switch (this) {
        case OPN -> ctx.openingStatus() != null && OPENING_UPDATABLE_STATUSES.contains(ctx.openingStatus());
        case AMD -> "AMD".equals(ctx.openingStatus());
        case REG -> ctx.regimeStatus() != null && !"DFT".equals(ctx.regimeStatus());
        case EN -> true;
      };
    }
  }

  /** Computes the business identifier for one row change. */
  @FunctionalInterface
  interface Identifier {
    String of(String op, Map<String, Object> oldRow, Map<String, Object> newRow, AuditContext ctx,
        NamedParameterJdbcTemplate jdbc);
  }

  record Def(Gate gate, Identifier identifier) {}

  static final Map<String, Def> DEFS = Map.ofEntries(
      // RESULTS_ATMI: SELECT 'ATU Id '||TO_CHAR(atu_id) FROM activity_treatment_unit WHERE atu_id = NVL(:NEW,:OLD).atu_id
      Map.entry("ACTIVITY_TU_MAP_IMAGE", new Def(Gate.OPN, (op, o, n, c, j) ->
          select(j, "SELECT 'ATU Id '||TO_CHAR(activity_treatment_unit_id) FROM the.activity_treatment_unit"
              + " WHERE activity_treatment_unit_id = :id", nvl(n, o, "ACTIVITY_TREATMENT_UNIT_ID")))),
      // RESULTS_ATU: 'ATU Id ' || TO_CHAR(NVL(:NEW,:OLD).atu_id)
      Map.entry("ACTIVITY_TREATMENT_UNIT", new Def(Gate.OPN, (op, o, n, c, j) ->
          "ATU Id " + num(nvl(n, o, "ACTIVITY_TREATMENT_UNIT_ID")))),
      // RESULTS_CBOA: 'Opening Id: '||TO_CHAR(:NEW.opening_id) (U, I); :OLD (D)
      Map.entry("CUT_BLOCK_OPEN_ADMIN", new Def(Gate.OPN, (op, o, n, c, j) ->
          "Opening Id: " + num(side(op, o, n, "OPENING_ID")))),
      // RESULTS_OMI: 'Opening Id '||TO_CHAR(v_opening_id), the GLOBAL opening id
      Map.entry("OPENING_MAP_IMAGE", new Def(Gate.OPN, (op, o, n, c, j) ->
          "Opening Id " + (c.openingId() == null ? "" : c.openingId()))),
      // RESULTS_O: 'Opening Id: '||TO_CHAR(:NEW.opening_id) (U, I); :OLD (D)
      Map.entry("OPENING", new Def(Gate.OPN, (op, o, n, c, j) ->
          "Opening Id: " + num(side(op, o, n, "OPENING_ID")))),
      // RESULTS_PR: SELECT 'ATU Id '||TO_CHAR(atu_id) FROM activity_treatment_unit WHERE atu_id = NVL(:NEW,:OLD).atu_id
      Map.entry("PLANTING_RSLT", new Def(Gate.OPN, (op, o, n, c, j) ->
          select(j, "SELECT 'ATU Id '||TO_CHAR(activity_treatment_unit_id) FROM the.activity_treatment_unit"
              + " WHERE activity_treatment_unit_id = :id", nvl(n, o, "ACTIVITY_TREATMENT_UNIT_ID")))),
      // RESULTS_SE / SEA: SELECT 'Standards Unit '||standards_unit_id FROM stocking_standard_unit[_amd] WHERE ssu_id = NVL(...)
      Map.entry("STOCKING_ECOLOGY", new Def(Gate.OPN, (op, o, n, c, j) -> standardsUnit(j, "stocking_standard_unit", o, n))),
      Map.entry("STOCKING_ECOLOGY_AMD", new Def(Gate.AMD, (op, o, n, c, j) -> standardsUnit(j, "stocking_standard_unit_amd", o, n))),
      // RESULTS_SL / SLA: ... ||' Layer '||NVL(:NEW,:OLD).stocking_layer_code
      Map.entry("STOCKING_LAYER", new Def(Gate.OPN, (op, o, n, c, j) ->
          standardsUnit(j, "stocking_standard_unit", o, n) + " Layer " + str(nvl(n, o, "STOCKING_LAYER_CODE")))),
      Map.entry("STOCKING_LAYER_AMD", new Def(Gate.AMD, (op, o, n, c, j) ->
          standardsUnit(j, "stocking_standard_unit_amd", o, n) + " Layer " + str(nvl(n, o, "STOCKING_LAYER_CODE")))),
      // RESULTS_SLS / SLSA: SUBSTR('SU '||s.su_id||' Layer '||l.layer_code||' Spp '||NVL(..spp),1,30)
      Map.entry("STOCKING_LAYER_SPECIES", new Def(Gate.OPN, (op, o, n, c, j) ->
          layerSpecies(j, "stocking_standard_unit", "stocking_layer", o, n))),
      Map.entry("STOCKING_LAYER_SPECIES_AMD", new Def(Gate.AMD, (op, o, n, c, j) ->
          layerSpecies(j, "stocking_standard_unit_amd", "stocking_layer_amd", o, n))),
      // RESULTS_SM: 'Standards Unit '||su_id||' - '||NVL(..milestone type), from *_amd when status is AMD,
      // else (or on NO_DATA_FOUND) from stocking_standard_unit
      Map.entry("STOCKING_MILESTONE", new Def(Gate.OPN, (op, o, n, c, j) -> {
        String suffix = " - " + str(nvl(n, o, "SILV_MILESTONE_TYPE_CODE"));
        Object ssu = nvl(n, o, "STOCKING_STANDARD_UNIT_ID");
        if ("AMD".equals(c.openingStatus())) {
          String v = selectOrNull(j, "SELECT 'Standards Unit '||standards_unit_id FROM the.stocking_standard_unit_amd"
              + " WHERE stocking_standard_unit_id = :id", ssu);
          if (v != null) return v + suffix;
        }
        return select(j, "SELECT 'Standards Unit '||standards_unit_id FROM the.stocking_standard_unit"
            + " WHERE stocking_standard_unit_id = :id", ssu) + suffix;
      })),
      // RESULTS_SSU: 'Standards Unit '|| NVL(:NEW,:OLD).standards_unit_id
      Map.entry("STOCKING_STANDARD_UNIT", new Def(Gate.OPN, (op, o, n, c, j) ->
          "Standards Unit " + str(nvl(n, o, "STANDARDS_UNIT_ID")))),
      Map.entry("STOCKING_STANDARD_UNIT_AMD", new Def(Gate.AMD, (op, o, n, c, j) ->
          "Standards Unit " + str(nvl(n, o, "STANDARDS_UNIT_ID")))),
      // RESULTS_SP: 'Silv Project Id: '||TO_CHAR(:NEW.id) (U, I); :OLD (D)
      Map.entry("SILVICULTURE_PROJECT", new Def(Gate.EN, (op, o, n, c, j) ->
          "Silv Project Id: " + num(side(op, o, n, "SILVICULTURE_PROJECT_ID")))),
      // RESULTS_SR: 'Regime ' || NVL(:NEW,:OLD).standards_regime_id
      Map.entry("STANDARDS_REGIME", new Def(Gate.REG, (op, o, n, c, j) ->
          "Regime " + num(nvl(n, o, "STANDARDS_REGIME_ID")))),
      // RESULTS_SRC / SROU: 'Regime Id' || NVL(...) (no space, as legacy)
      Map.entry("STANDARDS_REGIME_CLIENT", new Def(Gate.REG, (op, o, n, c, j) ->
          "Regime Id" + num(nvl(n, o, "STANDARDS_REGIME_ID")))),
      Map.entry("STANDARDS_REGIME_ORG_UNIT", new Def(Gate.REG, (op, o, n, c, j) ->
          "Regime Id" + num(nvl(n, o, "STANDARDS_REGIME_ID")))),
      // RESULTS_SRL: 'Regime '||regime_id||' Layer '||layer_code
      Map.entry("STANDARDS_REGIME_LAYER", new Def(Gate.REG, (op, o, n, c, j) ->
          "Regime " + num(nvl(n, o, "STANDARDS_REGIME_ID")) + " Layer " + str(nvl(n, o, "STOCKING_LAYER_CODE")))),
      // RESULTS_SRLS: SUBSTR('Regime '||srl.regime_id||' Layer '||srl.layer_code||' Spp '||spp,1,30) FROM standards_regime_layer
      Map.entry("STANDARDS_REGIME_LAYER_SPECIES", new Def(Gate.REG, (op, o, n, c, j) ->
          substr30(select(j, "SELECT 'Regime '||TO_CHAR(standards_regime_id)||' Layer '||stocking_layer_code"
              + " FROM the.standards_regime_layer WHERE standards_regime_layer_id = :id",
              nvl(n, o, "STANDARDS_REGIME_LAYER_ID")) + " Spp " + str(nvl(n, o, "SILV_TREE_SPECIES_CODE"))))),
      // RESULTS_SRSS: SUBSTR('Regime '||regime_id||' Site Series '||site_series_id,1,30)
      Map.entry("STANDARDS_REGIME_SITE_SERIES", new Def(Gate.REG, (op, o, n, c, j) ->
          substr30("Regime " + num(nvl(n, o, "STANDARDS_REGIME_ID")) + " Site Series "
              + num(nvl(n, o, "STANDARD_REGIME_SITE_SERIES_ID")))))
  );

  // ── helpers ──────────────────────────────────────────────────────────

  /** NVL(:NEW.col, :OLD.col). */
  static Object nvl(Map<String, Object> newRow, Map<String, Object> oldRow, String col) {
    Object v = newRow == null ? null : newRow.get(col);
    return v != null ? v : (oldRow == null ? null : oldRow.get(col));
  }

  /** :NEW.col on update/insert, :OLD.col on delete. */
  static Object side(String op, Map<String, Object> oldRow, Map<String, Object> newRow, String col) {
    Map<String, Object> row = "D".equals(op) ? oldRow : newRow;
    return row == null ? null : row.get(col);
  }

  /** TO_CHAR(number) / implicit number concatenation; NULL concatenates as ''. */
  static String num(Object v) {
    if (v == null) return "";
    return v instanceof java.math.BigDecimal bd ? OracleText.number(bd)
        : v instanceof Number nb ? OracleText.number(new java.math.BigDecimal(nb.toString())) : v.toString();
  }

  static String str(Object v) {
    return v == null ? "" : v.toString();
  }

  static String substr30(String s) {
    return s.length() <= 30 ? s : s.substring(0, 30);
  }

  private static String standardsUnit(NamedParameterJdbcTemplate j, String table,
      Map<String, Object> o, Map<String, Object> n) {
    return select(j, "SELECT 'Standards Unit '||standards_unit_id FROM the." + table
        + " WHERE stocking_standard_unit_id = :id", nvl(n, o, "STOCKING_STANDARD_UNIT_ID"));
  }

  private static String layerSpecies(NamedParameterJdbcTemplate j, String suTable, String layerTable,
      Map<String, Object> o, Map<String, Object> n) {
    String prefix = select(j, "SELECT 'SU '||s.standards_unit_id||' Layer '||l.stocking_layer_code"
        + " FROM the." + suTable + " s, the." + layerTable + " l"
        + " WHERE l.stocking_layer_id = :id AND s.stocking_standard_unit_id = l.stocking_standard_unit_id",
        nvl(n, o, "STOCKING_LAYER_ID"));
    return substr30(prefix + " Spp " + str(nvl(n, o, "SILV_TREE_SPECIES_CODE")));
  }

  /** SELECT ... INTO: exactly one row or the trigger raised (NO_DATA_FOUND / TOO_MANY_ROWS). */
  static String select(NamedParameterJdbcTemplate j, String sql, Object id) {
    List<String> v = j.queryForList(sql, new MapSqlParameterSource("id", id), String.class);
    if (v.size() != 1) {
      throw new IllegalStateException("Audit business identifier lookup returned " + v.size()
          + " rows (legacy trigger would raise " + (v.isEmpty() ? "NO_DATA_FOUND" : "TOO_MANY_ROWS") + ")");
    }
    return v.get(0) == null ? "" : v.get(0);
  }

  private static String selectOrNull(NamedParameterJdbcTemplate j, String sql, Object id) {
    List<String> v = j.queryForList(sql, new MapSqlParameterSource("id", id), String.class);
    return v.size() == 1 ? v.get(0) : null;
  }
}
