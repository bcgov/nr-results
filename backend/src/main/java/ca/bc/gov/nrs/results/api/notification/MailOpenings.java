package ca.bc.gov.nrs.results.api.notification;

import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The opening values the legacy opening e-mails carried from the screen's tombstone
 * ({@code RESULTS_TOMBSTONE.GET}): {@code P_ORG_UNIT_NO} = {@code OPENING.ADMIN_DISTRICT_NO} (the
 * district the online e-mails go to) and the prime licence ({@code CUT_BLOCK_OPEN_ADMIN} with
 * {@code OPENING_PRIME_LICENCE_IND = 'Y'}) for {@code ${LICENSE}}, {@code ${CUTTING-PERMIT}},
 * {@code ${BLOCK}}. A plain read with no view check, so it can run inside a write without
 * affecting it.
 */
@Component
public class MailOpenings {

  /** Values for the opening e-mails; texts are "" where NULL. */
  public record OpeningMailFacts(long openingId, Long adminDistrictNo, String forestFileId,
      String cuttingPermitId, String cutBlockId) {}

  private final NamedParameterJdbcTemplate jdbc;

  public MailOpenings(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public OpeningMailFacts facts(long openingId) {
    List<OpeningMailFacts> rows = jdbc.query(
        "SELECT o.admin_district_no, cboa.forest_file_id, cboa.cutting_permit_id, cboa.cut_block_id"
            + " FROM the.opening o LEFT JOIN the.cut_block_open_admin cboa"
            + "   ON cboa.opening_id = o.opening_id AND cboa.opening_prime_licence_ind = 'Y'"
            + " WHERE o.opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> {
          java.math.BigDecimal d = rs.getBigDecimal(1);
          return new OpeningMailFacts(openingId, d == null ? null : d.longValue(), nz(rs.getString(2)),
              nz(rs.getString(3)), nz(rs.getString(4)));
        });
    return rows.isEmpty() ? new OpeningMailFacts(openingId, null, "", "", "") : rows.get(0);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
