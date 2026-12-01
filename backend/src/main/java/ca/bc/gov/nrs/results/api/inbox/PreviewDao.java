package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval.Preview;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@code RESULTS_INBOX_PREVIEW} reads and writes of {@code RESULTS_INBOX_PREVIEW_PKG} (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00865__RESULTS_INBOX_PREVIEW_PKG.sql}; docs/legacy/plsql-catalog.md
 * "RESULTS_INBOX_PREVIEW_PKG"). The table has no audit trigger. SQL unverified against Oracle.
 */
@Repository
public class PreviewDao {

  static final String COLUMNS = "SELECT results_inbox_preview_id, previewer_userid, date_previewed,"
      + " previewer_comment, revision_count FROM the.results_inbox_preview";

  /** GET / ADD's key predicate: each key compared only when given ({@code p IS NULL OR col = p}). */
  static final String BY_KEY = COLUMNS + " WHERE (:opening IS NULL OR opening_id = :opening)"
      + " AND (:amd IS NULL OR opening_amendment_number = :amd)"
      + " AND (:regime IS NULL OR standards_regime_id = :regime)"
      + " AND (:relief IS NULL OR silv_relief_application_id = :relief)"
      + " AND (:amalg IS NULL OR opening_amalgamation_id = :amalg)";

  static final String BY_ID = COLUMNS + " WHERE results_inbox_preview_id = :id";

  /** ADD: {@code RIP_SEQ.NEXTVAL}; previewer = P_UPDATE_USERID, everything stamped SYSDATE, revision 1. */
  static final String INSERT = "INSERT INTO the.results_inbox_preview (results_inbox_preview_id, opening_id,"
      + " opening_amendment_number, standards_regime_id, silv_relief_application_id, opening_amalgamation_id,"
      + " previewer_userid, date_previewed, previewer_comment, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count) VALUES (:id, :opening, :amd, :regime, :relief, :amalg, :user, SYSDATE,"
      + " :comment, :user, SYSDATE, :user, SYSDATE, 1)";

  static final String NEXT_ID = "SELECT the.rip_seq.NEXTVAL FROM dual";

  /** The RIP of the current amendment (approve_amendment step 7 and the SUB REJECT). */
  static final String DELETE_AMENDMENT = "DELETE FROM the.results_inbox_preview"
      + " WHERE opening_amendment_number = :amd AND opening_id = :opening";

  private final NamedParameterJdbcTemplate jdbc;

  public PreviewDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Preview> byKey(PreviewKey k) {
    return jdbc.query(BY_KEY, keyParams(k), PreviewDao::preview);
  }

  public List<Preview> byId(long id) {
    return jdbc.query(BY_ID, new MapSqlParameterSource("id", id), PreviewDao::preview);
  }

  public long insert(PreviewKey k, String comment, String userId) {
    Long id = jdbc.queryForObject(NEXT_ID, new MapSqlParameterSource(), Long.class);
    jdbc.update(INSERT, keyParams(k).addValue("id", id).addValue("comment", comment).addValue("user", userId));
    return id == null ? 0L : id;
  }

  public int deleteForAmendment(long openingId, Integer amendmentNumber) {
    return jdbc.update(DELETE_AMENDMENT, new MapSqlParameterSource("opening", openingId).addValue("amd",
        amendmentNumber));
  }

  static MapSqlParameterSource keyParams(PreviewKey k) {
    return new MapSqlParameterSource("opening", k.openingId())
        .addValue("amd", k.openingAmendmentNumber())
        .addValue("regime", k.standardsRegimeId())
        .addValue("relief", k.silvReliefApplicationId())
        .addValue("amalg", k.openingAmalgamationId());
  }

  static Preview preview(ResultSet rs, int i) throws SQLException {
    Timestamp d = rs.getTimestamp("date_previewed");
    return new Preview(rs.getLong("results_inbox_preview_id"), rs.getString("previewer_userid"),
        d == null ? null : d.toLocalDateTime(), rs.getString("previewer_comment"), rs.getLong("revision_count"));
  }
}
