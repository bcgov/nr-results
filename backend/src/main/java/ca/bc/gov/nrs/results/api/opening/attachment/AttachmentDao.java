package ca.bc.gov.nrs.results.api.opening.attachment;

import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_401_ATTACHMENTS}, current S3-key version
 * (nr-mof-db PACKAGE_BODIES V202610091457.29; table after
 * V202610091457.37, which dropped ATTACHMENT_DATA). OPENING_ATTACHMENT_GUID is
 * RAW(16): it is read with RAWTOHEX (the 32 upper-case hex digits that are the
 * legacy object key) and written with HEXTORAW. The table is not audited and
 * the package switched auditing off.
 *
 * <p>Legacy's GET_BLOB_FOR_UPDATE COMMITted right after the insert (and after
 * its name/description update), inside the action's transaction; nothing here
 * commits: the service's transaction does, once.
 */
@Repository
public class AttachmentDao {

  /** A row as the GET cursor returned it (file_size comes from object storage). */
  public record Row(long fileId, long openingId, String name, String description, String mimeTypeCode, String guid,
      String updateUserid, long revisionCount) {}

  private static final String SELECT =
      "SELECT opening_attachment_file_id, opening_id, attachment_name, attachment_description, mime_type_code,"
          + " RAWTOHEX(opening_attachment_guid) AS opening_attachment_guid, update_userid, revision_count"
          + " FROM the.opening_attachment";

  private final NamedParameterJdbcTemplate jdbc;

  public AttachmentDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** GET: {@code WHERE opening_id = :id ORDER BY opening_attachment_file_id}. */
  public List<Row> list(long openingId) {
    return jdbc.query(SELECT + " WHERE opening_id = :id ORDER BY opening_attachment_file_id",
        new MapSqlParameterSource("id", openingId), (rs, i) -> row(rs));
  }

  /** One attachment of the opening (legacy matched id AND opening_id everywhere). */
  public List<Row> find(long openingId, long fileId) {
    return jdbc.query(SELECT + " WHERE opening_attachment_file_id = :fid AND opening_id = :id",
        new MapSqlParameterSource("id", openingId).addValue("fid", fileId), (rs, i) -> row(rs));
  }

  /**
   * SAVE's MIME lookup: {@code SELECT mime_type_code FROM mime_type_code WHERE
   * UPPER(mime_type_code) = UPPER(:code)}, first row, NULL when none (a FETCH
   * raises nothing).
   */
  public String mimeTypeCode(String code) {
    if (code == null || code.isEmpty()) return null;
    List<String> r = jdbc.queryForList(
        "SELECT mime_type_code FROM the.mime_type_code WHERE UPPER(mime_type_code) = UPPER(:c)",
        new MapSqlParameterSource("c", code), String.class);
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code oa_seq.NEXTVAL}. */
  public long nextFileId() {
    Long id = jdbc.queryForObject("SELECT the.oa_seq.NEXTVAL FROM dual", new MapSqlParameterSource(), Long.class);
    if (id == null) throw new IllegalStateException("oa_seq returned no value");
    return id;
  }

  /**
   * GET_BLOB_FOR_UPDATE's insert: {@code revision_count = 0} (as legacy; the
   * package expected a second save for the BLOB), entry/update user and SYSDATE.
   */
  public void insert(long fileId, long openingId, String name, String description, String mimeTypeCode,
      String guid, UserContext user) {
    jdbc.update("INSERT INTO the.opening_attachment (opening_attachment_file_id, opening_id, attachment_name,"
            + " attachment_description, mime_type_code, opening_attachment_guid, revision_count, entry_userid,"
            + " entry_timestamp, update_userid, update_timestamp)"
            + " VALUES (:fid, :id, :name, :descr, :mime, HEXTORAW(:guid), 0, :userid, SYSDATE, :userid, SYSDATE)",
        new MapSqlParameterSource("fid", fileId).addValue("id", openingId).addValue("name", name)
            .addValue("descr", description).addValue("mime", mimeTypeCode).addValue("guid", guid)
            .addValue("userid", user.userId()));
  }

  /**
   * SAVE's update: name, description, MIME code (and, for a replaced file,
   * the new object key), user, SYSDATE, {@code revision_count + 1}
   * {@code WHERE id AND opening_id AND revision_count}. Register R7: no row is
   * {@code record.modified2} (legacy had no row-count check).
   */
  public void update(long openingId, long fileId, long revisionCount, String name, String description,
      String mimeTypeCode, String newGuid, UserContext user) {
    LockedWrite w = LockedWrite.update("the.opening_attachment")
        .set("attachment_name", name)
        .set("attachment_description", description)
        .set("mime_type_code", mimeTypeCode);
    // RAW(16) from the 32 hex digits by Oracle's implicit HEXTORAW, as legacy's VARCHAR2 parameter did.
    if (newGuid != null) w.set("opening_attachment_guid", newGuid);
    w.where("opening_attachment_file_id", fileId)
        .where("opening_id", openingId)
        .revision(revisionCount)
        .by(user)
        .execute(jdbc);
  }

  /**
   * REMOVE: {@code DELETE ... WHERE id AND opening_id AND revision_count}.
   * Register R7: no row is {@code record.modified2}.
   */
  public void delete(long openingId, long fileId, long revisionCount) {
    LockedWrite.delete("the.opening_attachment")
        .where("opening_attachment_file_id", fileId)
        .where("opening_id", openingId)
        .revision(revisionCount)
        .execute(jdbc);
  }

  private static Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Row(rs.getLong("opening_attachment_file_id"), rs.getLong("opening_id"),
        rs.getString("attachment_name"), rs.getString("attachment_description"), rs.getString("mime_type_code"),
        rs.getString("opening_attachment_guid"), rs.getString("update_userid"), rs.getLong("revision_count"));
  }
}
