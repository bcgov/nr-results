package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * STOCKING_LAYER and STOCKING_LAYER_SPECIES for RESULTS311: {@code RESULTS_311_SUB_LAYERS} GET/SAVE/REMOVE
 * (V9.00803), {@code RESULTS_311_SUB_SPECIES} GET/SAVE/REMOVE (V9.00804), the entity packages
 * {@code RESULTS_STOCKING_LAYER} (V9.00886: change, validate_remove, convert_layers, remove_su) and
 * {@code RESULTS_STOCKING_LAYER_SPECIES} (V9.00889: validate, add, change, remove, remove_su),
 * {@code RESULTS_STANDARDS.create_layer_spp_for_regime / _no_regime} (V9.00880:2368, 2459) and
 * {@code RESULTS_COPY_STND_LAYER.copy_layers_311} (V9.00856). Every row change is audited
 * ({@code RESULTS_SL_AR_IUD_TRG}, {@code RESULTS_SLS_AR_IUD_TRG}) under the event in force.
 */
@Repository
public class Su311LayerDao {

  /** The ten data columns, in STOCKING_LAYER order. */
  static final List<String> DATA = List.of("target_stocking", "residual_basal_area", "min_horizontal_distance",
      "min_pref_stocking_standard", "min_post_spacing", "min_stocking_standard", "max_post_spacing", "max_conifer",
      "hght_relative_to_comp", "tree_size_unit_code");

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public Su311LayerDao(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  /** The ten layer values as written (numbers already parsed; tree size unit as typed). */
  public record LayerValues(BigDecimal targetStocking, BigDecimal residualBasalArea, BigDecimal minHorizontalDistance,
      BigDecimal minPrefStockingStandard, BigDecimal minPostSpacing, BigDecimal minStockingStandard,
      BigDecimal maxPostSpacing, BigDecimal maxConifer, BigDecimal hghtRelativeToComp, String treeSizeUnitCode) {

    static final LayerValues EMPTY = new LayerValues(null, null, null, null, null, null, null, null, null, null);

    List<Object> asList() {
      List<Object> l = new ArrayList<>();
      l.add(targetStocking);
      l.add(residualBasalArea);
      l.add(minHorizontalDistance);
      l.add(minPrefStockingStandard);
      l.add(minPostSpacing);
      l.add(minStockingStandard);
      l.add(maxPostSpacing);
      l.add(maxConifer);
      l.add(hghtRelativeToComp);
      l.add(treeSizeUnitCode);
      return l;
    }
  }

  // ── reads ────────────────────────────────────────────────────────────

  /** The SU's layers, ordered by code (I, 4, 3, 2, 1 order is the screen's). Full rows, upper-case columns. */
  public List<Map<String, Object>> layers(long ssu) {
    return jdbc.queryForList("SELECT * FROM the.stocking_layer WHERE stocking_standard_unit_id = :ssu"
        + " ORDER BY stocking_layer_code", new MapSqlParameterSource("ssu", ssu));
  }

  /** {@code RESULTS_311_SUB_SPECIES.GET}: code, {@code code||' - '||UPPER(description)}, min height, revision. */
  public List<Su311Views.Species> species(long layerId, String preferredInd) {
    return jdbc.query("SELECT sls.silv_tree_species_code, sls.silv_tree_species_code || ' - '"
            + " || UPPER(stsc.description) species_description, sls.min_height, sls.revision_count"
            + " FROM the.stocking_layer_species sls, the.silv_tree_species_code stsc"
            + " WHERE sls.stocking_layer_id = :layer AND sls.preferred_ind = :pref"
            + " AND stsc.silv_tree_species_code = sls.silv_tree_species_code ORDER BY sls.species_order",
        new MapSqlParameterSource("layer", layerId).addValue("pref", preferredInd),
        (rs, i) -> new Su311Views.Species(rs.getString(1), rs.getString(2), Su311Dao.text(rs.getBigDecimal(3)),
            rs.getLong(4)));
  }

  /** Counts of the layer's preferred and acceptable ({@code preferred_ind != 'Y'} or NULL) species. */
  public int[] speciesCounts(long layerId) {
    Map<String, Object> r = jdbc.queryForMap("SELECT COUNT(CASE WHEN preferred_ind = 'Y' THEN 1 END) pref,"
        + " COUNT(CASE WHEN preferred_ind = 'Y' THEN NULL ELSE 1 END) acc"
        + " FROM the.stocking_layer_species WHERE stocking_layer_id = :layer",
        new MapSqlParameterSource("layer", layerId));
    return new int[] {((Number) r.get("PREF")).intValue(), ((Number) r.get("ACC")).intValue()};
  }

  /** True when a species of the layer has no min height (copyLayerMinHeightReq). */
  public boolean speciesWithoutHeight(long layerId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_layer_species"
        + " WHERE stocking_layer_id = :layer AND min_height IS NULL", new MapSqlParameterSource("layer", layerId),
        Integer.class);
    return n != null && n > 0;
  }

  // ── layer writes ─────────────────────────────────────────────────────

  /** {@code RESULTS_STOCKING_LAYER.add} ({@code sl_seq}); returns the new id. */
  public long insertLayer(long openingId, long ssu, String code, LayerValues v, UserContext user) {
    long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.sl_seq.NEXTVAL FROM dual", Long.class);
    MapSqlParameterSource p = AuditColumns.forInsert(user).addValue("id", id).addValue("ssu", ssu)
        .addValue("opening", openingId).addValue("code", code);
    List<Object> vals = v.asList();
    for (int i = 0; i < DATA.size(); i++) p.addValue(DATA.get(i), vals.get(i));
    jdbc.update("INSERT INTO the.stocking_layer (stocking_layer_id, stocking_standard_unit_id, opening_id,"
        + " stocking_layer_code, " + String.join(", ", DATA) + ", " + AuditColumns.INSERT_COLUMNS + ")"
        + " VALUES (:id, :ssu, :opening, :code, :" + String.join(", :", DATA) + ", " + AuditColumns.INSERT_VALUES
        + ")", p);
    audit.record("STOCKING_LAYER", "I", null, layerRow(id));
    return id;
  }

  /**
   * {@code RESULTS_STOCKING_LAYER.change}: the ten values, update user/time, revision + 1, keyed by id and the
   * loaded revision. Register R7: a stale revision is "record modified" (legacy ignored the package error).
   */
  public void updateLayer(long layerId, long revisionCount, LayerValues v, UserContext user) {
    Map<String, Object> before = layerRowForUpdate(layerId);
    LockedWrite w = LockedWrite.update("the.stocking_layer");
    List<Object> vals = v.asList();
    for (int i = 0; i < DATA.size(); i++) w.set(DATA.get(i), vals.get(i));
    w.where("stocking_layer_id", layerId).revision(revisionCount).by(user).execute(jdbc);
    audit.record("STOCKING_LAYER", "U", before, layerRow(layerId));
  }

  /** {@code RESULTS_STOCKING_LAYER.remove_su} after {@code RESULTS_STOCKING_LAYER_SPECIES.remove_su}. */
  public void removeSu(long ssu) {
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssu);
    List<Map<String, Object>> species = jdbc.queryForList("SELECT * FROM the.stocking_layer_species"
        + " WHERE stocking_layer_id IN (SELECT stocking_layer_id FROM the.stocking_layer"
        + " WHERE stocking_standard_unit_id = :ssu) FOR UPDATE", p);
    for (Map<String, Object> s : species) {
      deleteSpeciesRow(s);
    }
    for (Map<String, Object> l : jdbc.queryForList(
        "SELECT * FROM the.stocking_layer WHERE stocking_standard_unit_id = :ssu FOR UPDATE", p)) {
      jdbc.update("DELETE FROM the.stocking_layer WHERE stocking_layer_id = :id",
          new MapSqlParameterSource("id", l.get("STOCKING_LAYER_ID")));
      audit.record("STOCKING_LAYER", "D", l, null);
    }
  }

  /**
   * {@code RESULTS_STANDARDS.create_layer_spp_for_regime}: per regime layer (by layer id) a STOCKING_LAYER copy,
   * then its species ordered by species code, with {@code species_order} re-derived per list
   * ({@code NVL(MAX,0)+1}); the regime's own species_order is not copied.
   */
  public void createForRegime(long openingId, long ssu, long regimeId, UserContext user) {
    List<Map<String, Object>> layers = jdbc.queryForList("SELECT srl.* FROM the.standards_regime sr,"
            + " the.standards_regime_layer srl WHERE sr.standards_regime_id = :id"
            + " AND srl.standards_regime_id = sr.standards_regime_id"
            + " ORDER BY srl.standards_regime_id, srl.standards_regime_layer_id",
        new MapSqlParameterSource("id", regimeId));
    for (Map<String, Object> rl : layers) {
      LayerValues v = new LayerValues(dec(rl, "TARGET_STOCKING"), dec(rl, "RESIDUAL_BASAL_AREA"),
          dec(rl, "MIN_HORIZONTAL_DISTANCE"), dec(rl, "MIN_PREF_STOCKING_STANDARD"), dec(rl, "MIN_POST_SPACING"),
          dec(rl, "MIN_STOCKING_STANDARD"), dec(rl, "MAX_POST_SPACING"), dec(rl, "MAX_CONIFER"),
          dec(rl, "HGHT_RELATIVE_TO_COMP"), (String) rl.get("TREE_SIZE_UNIT_CODE"));
      long layerId = insertLayer(openingId, ssu, (String) rl.get("STOCKING_LAYER_CODE"), v, user);
      List<Map<String, Object>> spp = jdbc.queryForList("SELECT silv_tree_species_code, preferred_ind, min_height"
              + " FROM the.standards_regime_layer_species WHERE standards_regime_layer_id = :id"
              + " ORDER BY silv_tree_species_code",
          new MapSqlParameterSource("id", rl.get("STANDARDS_REGIME_LAYER_ID")));
      for (Map<String, Object> s : spp) {
        insertSpecies(layerId, (String) s.get("SILV_TREE_SPECIES_CODE"), dec(s, "MIN_HEIGHT"),
            (String) s.get("PREFERRED_IND"), user);
      }
    }
  }

  /** {@code RESULTS_STANDARDS.create_layer_spp_no_regime}: one empty 'I' layer. */
  public void createNoRegime(long openingId, long ssu, UserContext user) {
    insertLayer(openingId, ssu, "I", LayerValues.EMPTY, user);
  }

  /**
   * {@code RESULTS_STOCKING_LAYER.convert_layers}: single to multi ('I' recoded '4', empty 1-3 added; the species
   * stay on the layer); multi to single (the highest code recoded 'I', every other layer and its species deleted).
   * Both kinds present: {@code indeterminateLayer}. No layers: legacy inserted an 'I' row into
   * STOCKING_LAYER_AMD (defect, unreachable: the button needs a layer); refused here as indeterminate.
   *
   * @return the violation, or null when converted
   */
  public RuleViolation convert(long openingId, long ssu, UserContext user) {
    List<Map<String, Object>> layers = layers(ssu);
    long even = layers.stream().filter(l -> "I".equals(l.get("STOCKING_LAYER_CODE"))).count();
    long uneven = layers.stream().filter(l -> List.of("1", "2", "3", "4").contains(l.get("STOCKING_LAYER_CODE")))
        .count();
    if (even > 0 && uneven == 0) {
      for (Map<String, Object> l : layers) {
        if ("I".equals(l.get("STOCKING_LAYER_CODE"))) recode(l, "4", user);
      }
      for (String c : List.of("1", "2", "3")) insertLayer(openingId, ssu, c, LayerValues.EMPTY, user);
      return null;
    }
    if (uneven > 0 && even == 0) {
      List<Map<String, Object>> desc = jdbc.queryForList("SELECT * FROM the.stocking_layer"
          + " WHERE stocking_standard_unit_id = :ssu AND stocking_layer_code IN ('1','2','3','4')"
          + " ORDER BY stocking_layer_code DESC FOR UPDATE", new MapSqlParameterSource("ssu", ssu));
      boolean first = true;
      for (Map<String, Object> l : desc) {
        if (first) {
          recode(l, "I", user);
          first = false;
        } else {
          long id = ((Number) l.get("STOCKING_LAYER_ID")).longValue();
          for (Map<String, Object> s : jdbc.queryForList("SELECT * FROM the.stocking_layer_species"
              + " WHERE stocking_layer_id = :id FOR UPDATE", new MapSqlParameterSource("id", id))) {
            deleteSpeciesRow(s);
          }
          jdbc.update("DELETE FROM the.stocking_layer WHERE stocking_layer_id = :id",
              new MapSqlParameterSource("id", id));
          audit.record("STOCKING_LAYER", "D", l, null);
        }
      }
      return null;
    }
    return RuleViolation.error("results.web.usr.database.record.indeterminateLayer");
  }

  /**
   * {@code copy_layers_311}: per target code, in the order given: no layer of that code gets a copy of the
   * focus layer and its species (species_order copied); an empty one (ten values NULL, no species) is updated
   * from the focus and gets its species; any other aborts with {@code layerRecordExists:<code>} (the caller
   * rolls back). SSU variance and the opening revision are not touched.
   */
  public RuleViolation copy311(long openingId, long ssu, long focusLayerId, List<String> targets, UserContext user) {
    Map<String, Object> focus = layerRow(focusLayerId);
    if (focus == null) return null;
    List<Object> focusValues = new ArrayList<>();
    for (String c : DATA) focusValues.add(focus.get(c.toUpperCase()));
    for (String code : targets) {
      List<Map<String, Object>> existing = jdbc.queryForList("SELECT * FROM the.stocking_layer"
              + " WHERE opening_id = :opening AND stocking_standard_unit_id = :ssu AND stocking_layer_code = :code",
          new MapSqlParameterSource("opening", openingId).addValue("ssu", ssu).addValue("code", code));
      if (existing.isEmpty()) {
        long id = insertLayer(openingId, ssu, code, values(focusValues), user);
        copySpecies(focusLayerId, id, user);
      } else if (existing.size() == 1 && isEmpty(existing.get(0))) {
        Map<String, Object> before = existing.get(0);
        long id = ((Number) before.get("STOCKING_LAYER_ID")).longValue();
        LockedWrite w = LockedWrite.update("the.stocking_layer").set("stocking_layer_code", code);
        for (int i = 0; i < DATA.size(); i++) w.set(DATA.get(i), focusValues.get(i));
        w.setSql("revision_count", "revision_count + 1").where("stocking_layer_id", id).by(user).execute(jdbc);
        audit.record("STOCKING_LAYER", "U", before, layerRow(id));
        copySpecies(focusLayerId, id, user);
      } else {
        return RuleViolation.error("results.web.usr.database.record.layerRecordExists", code);
      }
    }
    return null;
  }

  // ── species writes ───────────────────────────────────────────────────

  /**
   * {@code RESULTS_STOCKING_LAYER_SPECIES.validate} (online): the same code in the same list (other than the row
   * being updated, matched by its old code), else the same code in the other list.
   */
  public RuleViolation validateSpecies(long layerId, String code, String preferredInd, String oldCode) {
    Integer dup = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_layer_species WHERE stocking_layer_id = :layer"
            + " AND silv_tree_species_code = :code AND preferred_ind = :pref AND silv_tree_species_code != :old",
        new MapSqlParameterSource("layer", layerId).addValue("code", code).addValue("pref", preferredInd)
            .addValue("old", oldCode == null || oldCode.isEmpty() ? "!" : oldCode), Integer.class);
    boolean preferred = "Y".equals(preferredInd);
    if (dup != null && dup > 0) {
      return RuleViolation.error("results.web.usr.database.species.exists", preferred ? "Preferred" : "Acceptable");
    }
    Integer other = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_layer_species"
            + " WHERE stocking_layer_id = :layer AND silv_tree_species_code = :code AND preferred_ind != :pref",
        new MapSqlParameterSource("layer", layerId).addValue("code", code).addValue("pref", preferredInd),
        Integer.class);
    if (other != null && other > 0) {
      return RuleViolation.error("results.web.usr.database.species.exists", preferred ? "Acceptable" : "Preferred");
    }
    return null;
  }

  /** {@code RESULTS_STOCKING_LAYER_SPECIES.add}: species_order = NVL(MAX,0)+1 within (layer, list). */
  public void insertSpecies(long layerId, String code, BigDecimal minHeight, String preferredInd, UserContext user) {
    MapSqlParameterSource p = AuditColumns.forInsert(user).addValue("layer", layerId).addValue("code", code)
        .addValue("height", minHeight).addValue("pref", preferredInd);
    jdbc.update("INSERT INTO the.stocking_layer_species (stocking_layer_id, silv_tree_species_code, min_height,"
        + " species_order, preferred_ind, " + AuditColumns.INSERT_COLUMNS + ")"
        + " VALUES (:layer, :code, :height, (SELECT NVL(MAX(species_order), 0) + 1"
        + " FROM the.stocking_layer_species WHERE stocking_layer_id = :layer AND preferred_ind = :pref),"
        + " :pref, " + AuditColumns.INSERT_VALUES + ")", p);
    audit.record("STOCKING_LAYER_SPECIES", "I", null, speciesRow(layerId, code));
  }

  /**
   * {@code RESULTS_STOCKING_LAYER_SPECIES.change}: min height and list (the code itself is never updated), keyed by
   * layer, code and the loaded revision. Register R7: 0 rows is "record modified" (legacy ignored it).
   */
  public void updateSpecies(long layerId, String code, BigDecimal minHeight, String preferredInd,
      long revisionCount, UserContext user) {
    Map<String, Object> before = speciesRow(layerId, code);
    LockedWrite.update("the.stocking_layer_species").set("min_height", minHeight).set("preferred_ind", preferredInd)
        .where("stocking_layer_id", layerId).where("silv_tree_species_code", code).revision(revisionCount).by(user)
        .execute(jdbc);
    audit.record("STOCKING_LAYER_SPECIES", "U", before, speciesRow(layerId, code));
  }

  /**
   * {@code RESULTS_STOCKING_LAYER_SPECIES.remove}: keyed by layer, code and revision (R7: 0 rows is "record
   * modified"). The species_order re-numbering is a no-op in legacy (it filtered on the deleted code), so gaps stay.
   */
  public void deleteSpecies(long layerId, String code, long revisionCount) {
    Map<String, Object> before = speciesRow(layerId, code);
    LockedWrite.delete("the.stocking_layer_species").where("stocking_layer_id", layerId)
        .where("silv_tree_species_code", code).revision(revisionCount).execute(jdbc);
    audit.record("STOCKING_LAYER_SPECIES", "D", before, null);
  }

  // ── internals ────────────────────────────────────────────────────────

  public Map<String, Object> layerRow(long layerId) {
    List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM the.stocking_layer WHERE stocking_layer_id = :id",
        new MapSqlParameterSource("id", layerId));
    return r.isEmpty() ? null : r.get(0);
  }

  private Map<String, Object> layerRowForUpdate(long layerId) {
    List<Map<String, Object>> r = jdbc.queryForList(
        "SELECT * FROM the.stocking_layer WHERE stocking_layer_id = :id FOR UPDATE",
        new MapSqlParameterSource("id", layerId));
    return r.isEmpty() ? null : r.get(0);
  }

  private Map<String, Object> speciesRow(long layerId, String code) {
    List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM the.stocking_layer_species"
            + " WHERE stocking_layer_id = :layer AND silv_tree_species_code = :code",
        new MapSqlParameterSource("layer", layerId).addValue("code", code));
    return r.isEmpty() ? null : r.get(0);
  }

  private void deleteSpeciesRow(Map<String, Object> s) {
    jdbc.update("DELETE FROM the.stocking_layer_species WHERE stocking_layer_id = :layer"
            + " AND silv_tree_species_code = :code",
        new MapSqlParameterSource("layer", s.get("STOCKING_LAYER_ID")).addValue("code",
            s.get("SILV_TREE_SPECIES_CODE")));
    audit.record("STOCKING_LAYER_SPECIES", "D", s, null);
  }

  private void recode(Map<String, Object> before, String code, UserContext user) {
    long id = ((Number) before.get("STOCKING_LAYER_ID")).longValue();
    LockedWrite.update("the.stocking_layer").set("stocking_layer_code", code)
        .setSql("revision_count", "revision_count + 1").where("stocking_layer_id", id).by(user).execute(jdbc);
    audit.record("STOCKING_LAYER", "U", before, layerRow(id));
  }

  private void copySpecies(long fromLayer, long toLayer, UserContext user) {
    List<Map<String, Object>> spp = jdbc.queryForList("SELECT * FROM the.stocking_layer_species"
        + " WHERE stocking_layer_id = :id", new MapSqlParameterSource("id", fromLayer));
    for (Map<String, Object> s : spp) {
      MapSqlParameterSource p = AuditColumns.forInsert(user).addValue("layer", toLayer)
          .addValue("ord", s.get("SPECIES_ORDER")).addValue("code", s.get("SILV_TREE_SPECIES_CODE"))
          .addValue("pref", s.get("PREFERRED_IND")).addValue("height", s.get("MIN_HEIGHT"));
      jdbc.update("INSERT INTO the.stocking_layer_species (stocking_layer_id, species_order, silv_tree_species_code,"
          + " preferred_ind, min_height, " + AuditColumns.INSERT_COLUMNS + ") VALUES (:layer, :ord, :code, :pref,"
          + " :height, " + AuditColumns.INSERT_VALUES + ")", p);
      audit.record("STOCKING_LAYER_SPECIES", "I", null, speciesRow(toLayer, (String) s.get("SILV_TREE_SPECIES_CODE")));
    }
  }

  private boolean isEmpty(Map<String, Object> layer) {
    for (String c : DATA) {
      if (layer.get(c.toUpperCase()) != null) return false;
    }
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_layer_species WHERE stocking_layer_id = :id",
        new MapSqlParameterSource("id", layer.get("STOCKING_LAYER_ID")), Integer.class);
    return n == null || n == 0;
  }

  private static LayerValues values(List<Object> v) {
    return new LayerValues(bd(v.get(0)), bd(v.get(1)), bd(v.get(2)), bd(v.get(3)), bd(v.get(4)), bd(v.get(5)),
        bd(v.get(6)), bd(v.get(7)), bd(v.get(8)), (String) v.get(9));
  }

  private static BigDecimal dec(Map<String, Object> row, String col) {
    return bd(row.get(col));
  }

  static BigDecimal bd(Object o) {
    if (o == null) return null;
    if (o instanceof BigDecimal b) return b;
    return new BigDecimal(o.toString());
  }
}
