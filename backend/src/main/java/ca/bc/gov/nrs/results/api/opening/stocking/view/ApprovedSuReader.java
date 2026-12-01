package ca.bc.gov.nrs.results.api.opening.stocking.view;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads an opening's <b>approved</b> stocking standard units: the live tables
 * ({@code STOCKING_STANDARD_UNIT}, {@code STOCKING_ECOLOGY}, {@code STOCKING_LAYER},
 * {@code STOCKING_LAYER_SPECIES}) plus the obligations derived from {@code STOCKING_MILESTONE}.
 * While an amendment is open (opening status AMD / SUB) these are still the approved values;
 * the proposed ones live in the {@code *_AMD} tables with the <b>same</b>
 * {@code STOCKING_STANDARD_UNIT_ID}, {@code STOCKING_ECOLOGY_ID} and {@code STOCKING_LAYER_ID}
 * ({@code RESULTS_OPENING.CREATE_AMENDMENT} copied them 1:1), so a "changed vs approved"
 * compare (RESULTS312) can match an AMD row to its approved row by those ids, and species by
 * (layer id, species code). An AMD SU with no approved match was added in the amendment.
 *
 * <p>Usage (inside the caller's transaction):
 * <pre>{@code
 * tombstones.requireViewable(openingId, user);              // view security first: this class has none
 * Map<Long, ApprovedSu> approved = reader.readOpening(openingId).stream()
 *     .collect(toMap(ApprovedSu::stockingStandardUnitId, s -> s));
 * Optional<ApprovedSu> one = reader.read(openingId, ssuId); // empty when the SU is not approved
 * }</pre>
 *
 * <p>Obligations follow {@code RESULTS_MILESTONES.DERIVE_STOCKING_STANDARD_INFO} exactly
 * (nr-mof-db {@code PACKAGE_BODIES/V9.00869__RESULTS_MILESTONES.sql}): for each RG / FG / NR
 * milestone the last row read wins, and the indicator is {@code CALCULATE_OBLIGATION_IND}.
 * This is the same derivation {@code CREATE_AMENDMENT} wrote into {@code STOCKING_STANDARD_UNIT_AMD},
 * so an untouched AMD SU equals its approved SU.
 *
 * <p>Read-only; no audit, no locking. Values are raw (format for display yourself).
 */
@Component
public class ApprovedSuReader {

  static final String SSU_SQL = "SELECT ssu.stocking_standard_unit_id, ssu.opening_id, ssu.standards_unit_id,"
      + " ssu.standards_regime_id, ssu.net_area, ssu.max_allow_soil_disturbance_pct, ssu.variance_ind,"
      + " ssu.revision_count"
      + " FROM the.stocking_standard_unit ssu WHERE ssu.opening_id = :openingId";

  static final String ECOLOGY_SQL = "SELECT se.stocking_standard_unit_id, se.stocking_ecology_id, se.bec_region_code,"
      + " se.bgc_zone_code, se.bgc_subzone_code, se.bgc_variant, se.bgc_phase, se.bec_site_series, se.bec_site_type,"
      + " se.bec_seral, se.revision_count"
      + " FROM the.stocking_ecology se WHERE se.opening_id = :openingId ORDER BY se.stocking_ecology_id";

  static final String LAYER_SQL = "SELECT sl.stocking_standard_unit_id, sl.stocking_layer_id, sl.stocking_layer_code,"
      + " sl.target_stocking, sl.residual_basal_area, sl.min_horizontal_distance, sl.min_pref_stocking_standard,"
      + " sl.min_post_spacing, sl.min_stocking_standard, sl.max_post_spacing, sl.max_conifer,"
      + " sl.hght_relative_to_comp, sl.tree_size_unit_code, sl.revision_count"
      + " FROM the.stocking_layer sl WHERE sl.opening_id = :openingId ORDER BY sl.stocking_layer_id";

  static final String SPECIES_SQL = "SELECT sls.stocking_layer_id, sls.species_order, sls.silv_tree_species_code,"
      + " sls.preferred_ind, sls.min_height, sls.revision_count"
      + " FROM the.stocking_layer_species sls"
      + " WHERE sls.stocking_layer_id IN (SELECT sl.stocking_layer_id FROM the.stocking_layer sl"
      + " WHERE sl.opening_id = :openingId)"
      + " ORDER BY sls.stocking_layer_id, sls.species_order";

  /** DERIVE_STOCKING_STANDARD_INFO's cursor (no ORDER BY in legacy; ROWID gives its access order). */
  static final String MILESTONE_SQL = "SELECT sm.stocking_standard_unit_id, sm.silv_milestone_type_code,"
      + " sm.late_offset_years, sm.early_offset_years, sm.declared_date"
      + " FROM the.stocking_milestone sm"
      + " WHERE sm.stocking_standard_unit_id IN (SELECT ssu.stocking_standard_unit_id"
      + " FROM the.stocking_standard_unit ssu WHERE ssu.opening_id = :openingId)"
      + " ORDER BY sm.stocking_standard_unit_id, sm.ROWID";

  private final NamedParameterJdbcTemplate jdbc;

  public ApprovedSuReader(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Every approved SU of the opening, ordered by STANDARDS_UNIT_ID (as RESULTS310 lists them). */
  @Transactional(readOnly = true)
  public List<ApprovedSu> readOpening(long openingId) {
    MapSqlParameterSource p = new MapSqlParameterSource("openingId", openingId);
    List<Object[]> heads = jdbc.query(SSU_SQL + " ORDER BY ssu.standards_unit_id, ssu.stocking_standard_unit_id", p,
        (rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getString(3), longOrNull(rs, 4), rs.getBigDecimal(5),
            rs.getBigDecimal(6), rs.getString(7), longOrNull(rs, 8)});
    if (heads.isEmpty()) return List.of();

    Map<Long, ApprovedSu.Ecology> ecology = new LinkedHashMap<>();
    jdbc.query(ECOLOGY_SQL, p, rs -> {
      // One row per SU; should a second exist, the first (lowest id) is kept.
      ecology.putIfAbsent(rs.getLong(1), new ApprovedSu.Ecology(rs.getLong(2), rs.getString(3), rs.getString(4),
          rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
          longOrNull(rs, 11)));
    });

    Map<Long, List<ApprovedSu.Species>> species = new LinkedHashMap<>();
    jdbc.query(SPECIES_SQL, p, rs -> {
      species.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new ApprovedSu.Species(longOrNull(rs, 2),
          rs.getString(3), rs.getString(4), rs.getBigDecimal(5), longOrNull(rs, 6)));
    });

    Map<Long, List<ApprovedSu.Layer>> layers = new LinkedHashMap<>();
    jdbc.query(LAYER_SQL, p, rs -> {
      long layerId = rs.getLong(2);
      layers.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new ApprovedSu.Layer(layerId,
          rs.getString(3), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
          rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12),
          rs.getString(13), longOrNull(rs, 14), species.getOrDefault(layerId, List.of())));
    });

    Map<Long, ApprovedSu.Obligations> obligations = obligations(openingId);

    List<ApprovedSu> out = new ArrayList<>();
    for (Object[] h : heads) {
      long ssuId = (Long) h[0];
      out.add(new ApprovedSu(ssuId, (Long) h[1], (String) h[2], (Long) h[3], (BigDecimal) h[4], (BigDecimal) h[5],
          (String) h[6], (Long) h[7], ecology.get(ssuId),
          obligations.getOrDefault(ssuId, derive(List.of())), layers.getOrDefault(ssuId, List.of())));
    }
    return out;
  }

  /** One approved SU of the opening, or empty when the opening has no such live SU. */
  @Transactional(readOnly = true)
  public Optional<ApprovedSu> read(long openingId, long stockingStandardUnitId) {
    return readOpening(openingId).stream()
        .filter(s -> s.stockingStandardUnitId() == stockingStandardUnitId)
        .findFirst();
  }

  /**
   * {@code DERIVE_STOCKING_STANDARD_INFO} for every SU of the opening that has milestones
   * (an SU without milestones derives to indicator 'Y' and null offsets; use
   * {@code getOrDefault(id, ...)} or {@link #read}).
   */
  @Transactional(readOnly = true)
  public Map<Long, ApprovedSu.Obligations> obligations(long openingId) {
    Map<Long, List<MilestoneRow>> rows = new LinkedHashMap<>();
    jdbc.query(MILESTONE_SQL, new MapSqlParameterSource("openingId", openingId), rs -> {
      rows.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new MilestoneRow(rs.getString(2),
          rs.getBigDecimal(3), rs.getBigDecimal(4), dateOrNull(rs.getTimestamp(5))));
    });
    Map<Long, ApprovedSu.Obligations> out = new LinkedHashMap<>();
    rows.forEach((ssu, list) -> out.put(ssu, derive(list)));
    return out;
  }

  /** One STOCKING_MILESTONE row as DERIVE_STOCKING_STANDARD_INFO read it. */
  record MilestoneRow(String type, BigDecimal lateOffsetYears, BigDecimal earlyOffsetYears,
      LocalDateTime declaredDate) {}

  /**
   * The loop of {@code DERIVE_STOCKING_STANDARD_INFO}: RG gives the regen delay (late offset)
   * and declared date, FG early/late and declared date, NR early/late and declared date; a
   * later row of the same type overwrites. {@code CALCULATE_OBLIGATION_IND}: 'N' when any NR
   * row exists, else 'Y'. (Each call starts with NULL OUT parameters, so nothing carries over
   * from one SU to the next.)
   */
  static ApprovedSu.Obligations derive(List<MilestoneRow> rows) {
    BigDecimal rgDelay = null;
    LocalDateTime rgDeclared = null;
    BigDecimal fgEarly = null;
    BigDecimal fgLate = null;
    LocalDateTime fgDeclared = null;
    BigDecimal nrEarly = null;
    BigDecimal nrLate = null;
    LocalDateTime nrDeclared = null;
    boolean hasNr = false;
    for (MilestoneRow r : rows) {
      if ("RG".equals(r.type())) {
        rgDelay = r.lateOffsetYears();
        rgDeclared = r.declaredDate();
      } else if ("FG".equals(r.type())) {
        fgEarly = r.earlyOffsetYears();
        fgLate = r.lateOffsetYears();
        fgDeclared = r.declaredDate();
      } else if ("NR".equals(r.type())) {
        nrEarly = r.earlyOffsetYears();
        nrLate = r.lateOffsetYears();
        nrDeclared = r.declaredDate();
        hasNr = true;
      }
    }
    return new ApprovedSu.Obligations(hasNr ? "N" : "Y", rgDelay, rgDeclared, fgEarly, fgLate, fgDeclared,
        nrEarly, nrLate, nrDeclared);
  }

  private static Long longOrNull(ResultSet rs, int col) throws SQLException {
    long v = rs.getLong(col);
    return rs.wasNull() ? null : v;
  }

  private static LocalDateTime dateOrNull(Timestamp t) {
    return t == null ? null : t.toLocalDateTime();
  }
}
