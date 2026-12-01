package ca.bc.gov.nrs.results.api.opening.tenure;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_305_MULTI_TENURE} and
 * {@code RESULTS_CUT_BLOCK_OPEN_ADMIN} (D2: no PL/SQL), translated from
 * nr-mof-db {@code PACKAGE_BODIES/V9.00799__RESULTS_305_MULTI_TENURE.sql} and
 * {@code V9.00857__RESULTS_CUT_BLOCK_OPEN_ADMIN.sql}. One method per legacy
 * statement; the line numbers cite those files.
 *
 * <p>Every INSERT/UPDATE/DELETE of {@code CUT_BLOCK_OPEN_ADMIN} is followed by
 * {@link AuditService#record} for each row it touched (the
 * {@code RESULTS_CBOA_AR_IUD_TRG} trigger fired per row). The rows are read
 * {@code FOR UPDATE} with the statement's own predicate first, so the audit
 * "before" images are exactly the rows the statement changes.
 *
 * <p>{@code FTA_CPFILL_CBOA} (BEFORE INSERT/UPDATE) still fills a NULL
 * cutting permit with {@code ' '} when licence and block are set; it is not
 * duplicated here, and the "after" images are read back so they carry it.
 */
@Repository
public class CboaDao {

  static final String TABLE = "the.cut_block_open_admin";
  static final String AUDIT_TABLE = "CUT_BLOCK_OPEN_ADMIN";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public CboaDao(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  /** Tenure key values of one CBOA row, raw as stored (a "no CP" is {@code ' '}). */
  public record CboaKey(Long id, String forestFileId, String cuttingPermitId, String cutBlockId, String timberMark,
      BigDecimal openingGrossArea) {}

  /** Disturbance roll-up values: area and first/last dates. Any may be null. */
  public record Rollup(BigDecimal area, Timestamp start, Timestamp end) {}

  /** One row of RECONCILE's {@code c_cboa} cursor. */
  public record ReconcileRow(long id, long revisionCount, String primeInd, BigDecimal area, Timestamp start,
      Timestamp end) {}

  /** Opening gross area and disturbance values of a row (REMOVE, 305 body 631-640). */
  public record Snapshot(BigDecimal openingGrossArea, BigDecimal disturbanceGrossArea, Timestamp start,
      Timestamp end) {}

  // ---------------------------------------------------------------- reads

  /** 305 GET (body 27-50), verbatim. The blank (no-tenure) row is hidden by {@code forest_file_id IS NOT NULL}. */
  public List<TenureRow> list(long openingId) {
    return jdbc.query("SELECT cboa.cut_block_open_admin_id, cboa.forest_file_id, cboa.cutting_permit_id,"
            + " cboa.cut_block_id, cboa.timber_mark,"
            + " TO_CHAR(cboa.planned_gross_block_area, 'fm9999990.0999') planned_gross_block_area,"
            + " TO_CHAR(cboa.planned_net_block_area, 'fm9999990.0999') planned_net_block_area,"
            + " DECODE(cboa.opening_prime_licence_ind, 'Y', 'Yes', 'N', 'No') opening_prime_licence_ind,"
            + " cboa.opening_id, cboa.revision_count, pab.forest_file_id blk_forest_file_id,"
            + " pab.cutting_permit_id blk_cut_permit_id, cb.block_status_st"
            + " FROM the.cut_block_open_admin cboa, the.prmt_authzd_blk pab, the.cut_block cb"
            + " WHERE cboa.opening_id = :id"
            + " AND pab.blk_forest_file_id(+) = cboa.forest_file_id"
            + " AND pab.blk_cut_permit_id(+) = cboa.cutting_permit_id"
            + " AND pab.blk_cut_block_id(+) = cboa.cut_block_id"
            + " AND cb.cb_skey(+) = cboa.cb_skey"
            + " AND cboa.forest_file_id IS NOT NULL"
            + " ORDER BY cboa.forest_file_id, cboa.cutting_permit_id, cboa.cut_block_id",
        new MapSqlParameterSource("id", openingId), CboaDao::tenureRow);
  }

  /** {@code SELECT COUNT(*) FROM cut_block_open_admin WHERE opening_id = :id} (tenure count, blank row included). */
  public int countForOpening(long openingId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.cut_block_open_admin WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), Integer.class);
    return n == null ? 0 : n;
  }

  /**
   * The {@code opening_gross_area} of every prime row (callers apply the
   * legacy SELECT INTO / NO_DATA_FOUND handling of their routine).
   */
  public List<BigDecimal> primeGrossAreas(long openingId) {
    return jdbc.query("SELECT opening_gross_area FROM the.cut_block_open_admin"
            + " WHERE opening_id = :id AND opening_prime_licence_ind = 'Y'",
        new MapSqlParameterSource("id", openingId), (rs, i) -> rs.getBigDecimal(1));
  }

  /** 305 CHANGE {@code c_cboa_id} (body 376-381): ids of the prime rows, in fetch order. */
  public List<Long> primeIds(long openingId) {
    return jdbc.query("SELECT cut_block_open_admin_id FROM the.cut_block_open_admin"
            + " WHERE opening_id = :id AND opening_prime_licence_ind = 'Y' ORDER BY cut_block_open_admin_id",
        new MapSqlParameterSource("id", openingId), (rs, i) -> rs.getLong(1));
  }

  /** 305 ADD {@code c_first} (body 230-240): {@code COUNT(1) OVER ()} of the blank rows, 0 when none. */
  public int blankRowCount(long openingId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.cut_block_open_admin WHERE opening_id = :id"
            + " AND forest_file_id IS NULL AND timber_mark IS NULL AND cut_block_id IS NULL"
            + " AND cutting_permit_id IS NULL",
        new MapSqlParameterSource("id", openingId), Integer.class);
    return n == null ? 0 : n;
  }

  /**
   * 305 ADD "tenure already on another opening" (body 276-283): plain
   * equality, so a NULL value never matches, and rows without an opening are
   * not counted ({@code opening_id != :id}).
   */
  public int countTenureOnOtherOpenings(long openingId, TenureValues t) {
    return countTenure("opening_id != :id", openingId, t);
  }

  /** 305 ADD "tenure already exists" on this opening (body 290-297). */
  public int countTenureOnOpening(long openingId, TenureValues t) {
    return countTenure("opening_id = :id", openingId, t);
  }

  private int countTenure(String openingPredicate, long openingId, TenureValues t) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.cut_block_open_admin"
            + " WHERE forest_file_id = :ff AND cut_block_id = :cb AND cutting_permit_id = :cp"
            + " AND timber_mark = :tm AND " + openingPredicate,
        tenureParams(t).addValue("id", openingId), Integer.class);
    return n == null ? 0 : n;
  }

  /** UPDATE_PRIMARY {@code c_no} (body 83-92): the other prime rows of the opening, in fetch order. */
  public List<CboaKey> otherPrimeRows(long openingId, long newPrimeId) {
    return jdbc.query("SELECT cut_block_open_admin_id, forest_file_id, cutting_permit_id, cut_block_id, timber_mark,"
            + " opening_gross_area FROM the.cut_block_open_admin WHERE opening_id = :id"
            + " AND cut_block_open_admin_id != :newId AND opening_prime_licence_ind = 'Y'"
            + " ORDER BY cut_block_open_admin_id",
        new MapSqlParameterSource("id", openingId).addValue("newId", newPrimeId), CboaDao::key);
  }

  /**
   * UPDATE_PRIMARY {@code c_yes} (body 94-101) by id. Restricted to the
   * opening (legacy read any id; a row of another opening would then fail
   * the locked update below anyway).
   */
  public List<CboaKey> rowOfOpening(long openingId, long cboaId) {
    return jdbc.query("SELECT cut_block_open_admin_id, forest_file_id, cutting_permit_id, cut_block_id, timber_mark,"
            + " opening_gross_area FROM the.cut_block_open_admin WHERE cut_block_open_admin_id = :cboaId"
            + " AND opening_id = :id",
        new MapSqlParameterSource("id", openingId).addValue("cboaId", cboaId), CboaDao::key);
  }

  /**
   * ASSIGN_TENURE resolve, block given (CBOA body 711-725), verbatim: the
   * caller applies SELECT INTO (exactly one row).
   */
  public List<CboaKey> resolveByBlock(TenureValues t) {
    return jdbc.query("SELECT cboa.cut_block_open_admin_id, cboa.forest_file_id, cboa.cutting_permit_id,"
            + " cboa.cut_block_id, cboa.timber_mark, cboa.opening_gross_area"
            + " FROM the.cut_block_open_admin cboa WHERE cboa.cut_block_id = :cb AND cboa.forest_file_id = :ff"
            + " AND (cboa.cutting_permit_id = NVL(:cp, ' ') OR cboa.cutting_permit_id IS NULL)"
            + " AND (cboa.timber_mark = NVL(:tm, cboa.timber_mark) OR cboa.timber_mark IS NULL)",
        tenureParams(t), CboaDao::key);
  }

  /**
   * ASSIGN_TENURE resolve, cutting permit given (CBOA body 727-741),
   * verbatim; returns {ff, cp, tm} per row. The caller applies SELECT INTO.
   */
  public List<String[]> resolveByPermit(TenureValues t) {
    return jdbc.query("SELECT ha.forest_file_id, ha.cutting_permit_id, hax.timber_mark"
            + " FROM the.harvesting_authority ha, the.harvesting_hauling_xref hax"
            + " WHERE ha.hva_skey = hax.hva_skey"
            + " AND ((ha.forest_file_id = :ff AND ha.cutting_permit_id = NVL(:cp, ' ')"
            + " AND (hax.timber_mark = NVL(:tm, hax.timber_mark)))"
            + " OR (hax.timber_mark = :tm AND (ha.forest_file_id = :ff OR :ff IS NULL)"
            + " AND (ha.cutting_permit_id = NVL(:cp, ' '))))",
        tenureParams(t), (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)});
  }

  /** RECONCILE {@code c_cboa} (CBOA body 507-532), verbatim: every DN activity, planned or not, prime first. */
  public List<ReconcileRow> reconcileRows(long openingId) {
    return jdbc.query("SELECT cboa.cut_block_open_admin_id, cboa.revision_count, cboa.opening_prime_licence_ind,"
            + " SUM(NVL(a.treatment_amount, 0)) treatment_amount, MIN(a.atu_start_date) disturbance_start_date,"
            + " MAX(a.atu_completion_date) disturbance_end_date"
            + " FROM the.cut_block_open_admin cboa, the.activity_treatment_unit a"
            + " WHERE cboa.opening_id = :id AND a.opening_id(+) = :id AND a.silv_base_code(+) = 'DN'"
            + " AND a.cut_block_open_admin_id(+) = cboa.cut_block_open_admin_id"
            + " GROUP BY cboa.opening_id, cboa.cut_block_open_admin_id, cboa.revision_count,"
            + " cboa.opening_prime_licence_ind, cboa.forest_file_id, cboa.cutting_permit_id, cboa.cut_block_id"
            + " ORDER BY cboa.opening_prime_licence_ind DESC NULLS LAST, cboa.cut_block_open_admin_id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new ReconcileRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getBigDecimal(4),
            rs.getTimestamp(5), rs.getTimestamp(6)));
  }

  /** RECONCILE {@code c_unassigned} (CBOA body 534-542): DN activities linked to no tenure. */
  public Rollup unassignedDisturbance(long openingId) {
    return jdbc.queryForObject("SELECT SUM(NVL(a.treatment_amount, 0)), MIN(a.atu_start_date),"
            + " MAX(a.atu_completion_date) FROM the.activity_treatment_unit a"
            + " WHERE a.opening_id = :id AND a.silv_base_code = 'DN' AND a.cut_block_open_admin_id IS NULL",
        new MapSqlParameterSource("id", openingId), CboaDao::rollup);
  }

  /** 9-arg MAINLINE {@code timber_cur} (CBOA body 318-323): FTA CUT_BLOCK timber marks, in fetch order. */
  public List<String> ftaTimberMarks(String ff, String cp, String cb) {
    return jdbc.query("SELECT timber_mark FROM the.cut_block WHERE forest_file_id = :ff"
            + " AND cutting_permit_id = NVL(:cp, ' ') AND cut_block_id = :cb ORDER BY cb_skey",
        new MapSqlParameterSource("ff", ff).addValue("cp", cp).addValue("cb", cb), (rs, i) -> rs.getString(1));
  }

  /** 9-arg MAINLINE {@code licence_cur} (CBOA body 326-331): FTA CUT_BLOCK {ff, cp}, in fetch order. */
  public List<String[]> ftaLicencePermits(String tm, String cb) {
    return jdbc.query("SELECT forest_file_id, cutting_permit_id FROM the.cut_block"
            + " WHERE timber_mark = :tm AND cut_block_id = :cb ORDER BY cb_skey",
        new MapSqlParameterSource("tm", tm).addValue("cb", cb),
        (rs, i) -> new String[] {rs.getString(1), rs.getString(2)});
  }

  /**
   * 9-arg MAINLINE "old values" cursors (CBOA body 246-288): with
   * {@code byTenure} false {@code prime_cur} / {@code not_prime_cur}
   * (all rows of the opening with that indicator); with it true
   * {@code prime_plus_cur} / {@code not_prime_plus_cur} (plain equality on
   * licence, CP, block and mark).
   */
  public List<Snapshot> rowsByIndicator(long openingId, String ind, boolean byTenure, TenureValues t) {
    String sql = "SELECT opening_gross_area, disturbance_gross_area, disturbance_start_date, disturbance_end_date"
        + " FROM the.cut_block_open_admin WHERE opening_id = :id"
        + (byTenure ? " AND forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id = :cb"
            + " AND timber_mark = :tm" : "")
        + " AND opening_prime_licence_ind = :ind ORDER BY cut_block_open_admin_id";
    return jdbc.query(sql, tenureParams(t).addValue("id", openingId).addValue("ind", ind), CboaDao::snapshot);
  }

  /**
   * 9-arg MAINLINE new values (CBOA body 290-316), verbatim: completed
   * ({@code results_ind = 'Y'}) DN activities of the tenure; for a new prime
   * also the unassigned ones (outer join).
   */
  public Rollup disturbanceOfTenure(long openingId, boolean prime, String ff, String cp, String cb) {
    String sql = prime
        ? "SELECT SUM(treatment_amount), MIN(atu_start_date), MAX(atu_completion_date)"
            + " FROM the.activity_treatment_unit atu, the.cut_block_open_admin cboa"
            + " WHERE atu.silv_base_code = 'DN' AND atu.results_ind = 'Y' AND atu.opening_id = :id"
            + " AND atu.cut_block_open_admin_id = cboa.cut_block_open_admin_id(+)"
            + " AND (cboa.forest_file_id = :ff OR cboa.cut_block_open_admin_id IS NULL)"
            + " AND (cboa.cutting_permit_id = :cp OR cboa.cut_block_open_admin_id IS NULL)"
            + " AND (cboa.cut_block_id = :cb OR cboa.cut_block_open_admin_id IS NULL)"
        : "SELECT SUM(treatment_amount), MIN(atu_start_date), MAX(atu_completion_date)"
            + " FROM the.activity_treatment_unit atu, the.cut_block_open_admin cboa"
            + " WHERE atu.silv_base_code = 'DN' AND atu.results_ind = 'Y' AND atu.opening_id = :id"
            + " AND cboa.forest_file_id = :ff AND cboa.cutting_permit_id = :cp AND cboa.cut_block_id = :cb"
            + " AND atu.cut_block_open_admin_id = cboa.cut_block_open_admin_id";
    return jdbc.queryForObject(sql, new MapSqlParameterSource("id", openingId).addValue("ff", ff)
        .addValue("cp", cp).addValue("cb", cb), CboaDao::rollup);
  }

  /**
   * 305 REMOVE {@code c_disturbance} (body 558-564), verbatim: ANY DN
   * activity of the opening linked to ANY tenure blocks every removal.
   */
  public boolean disturbanceLinked(long openingId) {
    List<Integer> r = jdbc.query("SELECT 1 FROM the.activity_treatment_unit atu, the.cut_block_open_admin cboa"
            + " WHERE atu.opening_id = :id AND atu.silv_base_code = 'DN'"
            + " AND cboa.cut_block_open_admin_id = atu.cut_block_open_admin_id AND ROWNUM = 1",
        new MapSqlParameterSource("id", openingId), (rs, i) -> 1);
    return !r.isEmpty();
  }

  /** 305 REMOVE (body 631-640): the row's areas and dates, by id, restricted to the opening. */
  public List<Snapshot> snapshotOfRow(long openingId, long cboaId) {
    return jdbc.query("SELECT opening_gross_area, disturbance_gross_area, disturbance_start_date,"
            + " disturbance_end_date FROM the.cut_block_open_admin WHERE cut_block_open_admin_id = :cboaId"
            + " AND opening_id = :id",
        new MapSqlParameterSource("id", openingId).addValue("cboaId", cboaId), CboaDao::snapshot);
  }

  // ---------------------------------------------------------------- writes (audited)

  /**
   * ASSIGN_TENURE "claim the FTA row" (CBOA body 747-804): links every
   * matching row that has no opening (or is already this opening's).
   * Optional ASSIGN_TENURE inputs the 305 screen never passes
   * ({@code NVL(NULL, column)}) are no-ops and left out.
   */
  public int claimRow(long openingId, TenureValues resolved, String primeInd, BigDecimal grossArea,
      UserContext user) {
    String where;
    if (resolved.cutBlockId() != null) {
      where = "forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id = :cb";
    } else if (resolved.cuttingPermitId() != null) {
      where = "forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id IS NULL";
    } else {
      where = "forest_file_id = :ff AND cutting_permit_id IS NULL AND cut_block_id IS NULL";
    }
    return update("opening_id = :id, opening_prime_licence_ind = :ind, opening_gross_area = :gross, "
            + AuditColumns.UPDATE_SET,
        where + " AND (opening_id IS NULL OR opening_id = :id)",
        tenureParams(resolved).addValue("id", openingId).addValue("ind", primeInd).addValue("gross", grossArea)
            .addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /** ASSIGN_TENURE "update the blank row" (CBOA body 808-829). */
  public int fillBlankRow(long openingId, TenureValues resolved, String primeInd, BigDecimal grossArea,
      UserContext user) {
    return update("opening_id = :id, forest_file_id = :ff, cutting_permit_id = :cp, timber_mark = :tm,"
            + " cut_block_id = :cb, opening_prime_licence_ind = :ind, opening_gross_area = :gross, "
            + AuditColumns.UPDATE_SET,
        "forest_file_id IS NULL AND cutting_permit_id IS NULL AND cut_block_id IS NULL AND timber_mark IS NULL"
            + " AND opening_id = :id",
        tenureParams(resolved).addValue("id", openingId).addValue("ind", primeInd).addValue("gross", grossArea)
            .addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /** ASSIGN_TENURE INSERT (CBOA body 833-870); cb_skey and the unset optional values stay NULL. */
  public long insertTenure(long openingId, TenureValues resolved, String primeInd, BigDecimal grossArea,
      UserContext user) {
    long id = nextId();
    jdbc.update("INSERT INTO the.cut_block_open_admin (cut_block_open_admin_id, forest_file_id, timber_mark,"
            + " cut_block_id, cutting_permit_id, opening_id, opening_gross_area, opening_prime_licence_ind, "
            + AuditColumns.INSERT_COLUMNS + ") VALUES (:newId, :ff, :tm, :cb, :cp, :id, :gross, :ind, "
            + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValues(tenureParams(resolved).getValues()).addValue("newId", id)
            .addValue("id", openingId).addValue("gross", grossArea).addValue("ind", primeInd));
    audit.record(AUDIT_TABLE, "I", null, readRow(id));
    return id;
  }

  /** ASSIGN_TENURE "remove the leftover blank row" (CBOA body 874-879). */
  public int deleteBlankRows(long openingId) {
    return delete("forest_file_id IS NULL AND cutting_permit_id IS NULL AND cut_block_id IS NULL"
        + " AND timber_mark IS NULL AND opening_id = :id", new MapSqlParameterSource("id", openingId));
  }

  /** SET_PRIME step 1 (CBOA body 602-607): every row of the opening becomes non-prime. */
  public int clearPrime(long openingId, UserContext user) {
    return update("opening_prime_licence_ind = 'N', " + AuditColumns.UPDATE_SET, "opening_id = :id",
        new MapSqlParameterSource("id", openingId).addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /**
   * SET_PRIME step 2 (CBOA body 609-653): the row(s) of the given tenure
   * become prime; plain equality ({@code cutting_permit_id = :cp}, no NVL).
   */
  public int setPrime(long openingId, TenureValues t, UserContext user) {
    String where;
    if (t.cutBlockId() != null) {
      where = "forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id = :cb";
    } else if (t.cuttingPermitId() != null) {
      where = "forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id IS NULL";
    } else if (t.forestFileId() != null) {
      where = "forest_file_id = :ff AND cutting_permit_id IS NULL AND cut_block_id IS NULL";
    } else {
      where = "forest_file_id IS NULL AND cutting_permit_id IS NULL AND cut_block_id IS NULL";
    }
    return update("opening_prime_licence_ind = 'Y', " + AuditColumns.UPDATE_SET, "opening_id = :id AND " + where,
        tenureParams(t).addValue("id", openingId).addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /**
   * RECONCILE UPDATE (CBOA body 568-577): the gross area, when given, goes on
   * every row; no error when the revision moved (legacy ignored 0 rows).
   */
  public int reconcileRow(ReconcileRow r, BigDecimal grossArea, Rollup values, UserContext user) {
    return update("opening_gross_area = NVL(:gross, opening_gross_area), disturbance_gross_area = :area,"
            + " disturbance_start_date = :startDate, disturbance_end_date = :endDate, " + AuditColumns.UPDATE_SET,
        "cut_block_open_admin_id = :cboaId AND revision_count = :rc",
        new MapSqlParameterSource("cboaId", r.id()).addValue("rc", r.revisionCount()).addValue("gross", grossArea)
            .addValue("area", values.area()).addValue("startDate", values.start()).addValue("endDate", values.end())
            .addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /**
   * 9-arg MAINLINE UPDATE (CBOA body 452-477): with one tenure every row of
   * the opening; otherwise the row of the raw licence, {@code NVL(cp,' ')},
   * block and raw timber mark (a NULL mark matches nothing).
   */
  public int updateRollup(long openingId, boolean singleTenure, TenureValues raw, BigDecimal grossArea,
      Rollup values, UserContext user) {
    String where = singleTenure ? "opening_id = :id"
        : "opening_id = :id AND forest_file_id = :ff AND cutting_permit_id = NVL(:cp, ' ')"
            + " AND cut_block_id = :cb AND timber_mark = :tm";
    return update("opening_gross_area = :gross, disturbance_gross_area = :area,"
            + " disturbance_start_date = :startDate, disturbance_end_date = :endDate, " + AuditColumns.UPDATE_SET,
        where, tenureParams(raw).addValue("id", openingId).addValue("gross", grossArea)
            .addValue("area", values.area()).addValue("startDate", values.start()).addValue("endDate", values.end())
            .addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /** UPDATE_PRIMARY step 2 (305 body 115-122): the other prime rows become non-prime (no revision check). */
  public int unsetOtherPrimes(long openingId, long newPrimeId, UserContext user) {
    return update(AuditColumns.UPDATE_SET + ", opening_prime_licence_ind = 'N'",
        "opening_id = :id AND cut_block_open_admin_id != :newId AND opening_prime_licence_ind = 'Y'",
        new MapSqlParameterSource("id", openingId).addValue("newId", newPrimeId)
            .addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /** UPDATE_PRIMARY step 4 (305 body 150-156), revision-checked; also restricted to the opening. */
  public int makePrime(long openingId, long cboaId, long revisionCount, UserContext user) {
    return update(AuditColumns.UPDATE_SET + ", opening_prime_licence_ind = 'Y'",
        "cut_block_open_admin_id = :cboaId AND revision_count = :rc AND opening_id = :id",
        new MapSqlParameterSource("id", openingId).addValue("cboaId", cboaId).addValue("rc", revisionCount)
            .addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /**
   * 305 REMOVE logical delete (body 590-601, 678-689): the row is released
   * back to FTA (opening link, prime, gross area and disturbance cleared),
   * revision-checked; also restricted to the opening.
   */
  public int unlink(long openingId, long cboaId, long revisionCount, UserContext user) {
    return update("opening_id = NULL, opening_prime_licence_ind = NULL, opening_gross_area = NULL,"
            + " disturbance_gross_area = NULL, disturbance_start_date = NULL, disturbance_end_date = NULL, "
            + AuditColumns.UPDATE_SET,
        "cut_block_open_admin_id = :cboaId AND revision_count = :rc AND opening_id = :id",
        new MapSqlParameterSource("id", openingId).addValue("cboaId", cboaId).addValue("rc", revisionCount)
            .addValue(AuditColumns.UPDATE_USERID, user.userId()));
  }

  /** 305 REMOVE physical delete of a partial tenure (body 673-675), revision-checked; restricted to the opening. */
  public int deleteRow(long openingId, long cboaId, long revisionCount) {
    return delete("cut_block_open_admin_id = :cboaId AND revision_count = :rc AND opening_id = :id",
        new MapSqlParameterSource("id", openingId).addValue("cboaId", cboaId).addValue("rc", revisionCount));
  }

  /** 305 REMOVE: the blank prime row that replaces the opening's last tenure (body 643-666). */
  public long insertBlankRow(long openingId, Snapshot s, UserContext user) {
    long id = nextId();
    jdbc.update("INSERT INTO the.cut_block_open_admin (cut_block_open_admin_id, opening_id,"
            + " opening_prime_licence_ind, opening_gross_area, disturbance_gross_area, disturbance_start_date,"
            + " disturbance_end_date, " + AuditColumns.INSERT_COLUMNS + ") VALUES (:newId, :id, 'Y', :gross,"
            + " :area, :startDate, :endDate, " + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValue("newId", id).addValue("id", openingId)
            .addValue("gross", s.openingGrossArea()).addValue("area", s.disturbanceGrossArea())
            .addValue("startDate", s.start()).addValue("endDate", s.end()));
    audit.record(AUDIT_TABLE, "I", null, readRow(id));
    return id;
  }

  // ---------------------------------------------------------------- helpers

  private long nextId() {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.cut_block_open_admin_seq.NEXTVAL FROM dual",
        Long.class);
    if (id == null) throw new IllegalStateException("CUT_BLOCK_OPEN_ADMIN_SEQ returned no value");
    return id;
  }

  /** UPDATE with audit: lock and read the rows the predicate matches, update them, record each change. */
  private int update(String setSql, String whereSql, MapSqlParameterSource p) {
    List<Map<String, Object>> before = jdbc.queryForList(
        "SELECT * FROM " + TABLE + " WHERE " + whereSql + " FOR UPDATE", p);
    int rows = jdbc.update("UPDATE " + TABLE + " SET " + setSql + " WHERE " + whereSql, p);
    for (Map<String, Object> b : before) {
      audit.record(AUDIT_TABLE, "U", b, readRow(((Number) b.get("CUT_BLOCK_OPEN_ADMIN_ID")).longValue()));
    }
    return rows;
  }

  /** DELETE with audit (trigger "D" with the old row). */
  private int delete(String whereSql, MapSqlParameterSource p) {
    List<Map<String, Object>> before = jdbc.queryForList(
        "SELECT * FROM " + TABLE + " WHERE " + whereSql + " FOR UPDATE", p);
    int rows = jdbc.update("DELETE FROM " + TABLE + " WHERE " + whereSql, p);
    for (Map<String, Object> b : before) {
      audit.record(AUDIT_TABLE, "D", b, null);
    }
    return rows;
  }

  private Map<String, Object> readRow(long id) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT * FROM " + TABLE + " WHERE cut_block_open_admin_id = :id", new MapSqlParameterSource("id", id));
    return rows.isEmpty() ? null : rows.get(0);
  }

  static MapSqlParameterSource tenureParams(TenureValues t) {
    return new MapSqlParameterSource("ff", t.forestFileId()).addValue("cp", t.cuttingPermitId())
        .addValue("cb", t.cutBlockId()).addValue("tm", t.timberMark());
  }

  private static CboaKey key(ResultSet rs, int i) throws SQLException {
    return new CboaKey(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
        rs.getBigDecimal(6));
  }

  private static Snapshot snapshot(ResultSet rs, int i) throws SQLException {
    return new Snapshot(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getTimestamp(3), rs.getTimestamp(4));
  }

  private static Rollup rollup(ResultSet rs, int i) throws SQLException {
    return new Rollup(rs.getBigDecimal(1), rs.getTimestamp(2), rs.getTimestamp(3));
  }

  /** Display values: the legacy bean setters trimmed every value and showed NULL as blank. */
  private static TenureRow tenureRow(ResultSet rs, int i) throws SQLException {
    return new TenureRow(rs.getLong(1), t(rs.getString(2)), t(rs.getString(3)), t(rs.getString(4)),
        t(rs.getString(5)), t(rs.getString(6)), t(rs.getString(7)), t(rs.getString(8)), t(rs.getString(9)),
        rs.getLong(10), t(rs.getString(11)), t(rs.getString(12)), t(rs.getString(13)));
  }

  private static String t(String s) {
    return s == null ? "" : s.trim();
  }
}
