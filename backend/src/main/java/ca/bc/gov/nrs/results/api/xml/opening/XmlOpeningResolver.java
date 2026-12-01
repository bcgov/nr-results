package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_XML_SUBMISSION.VALID_OPENING} (PROD XS 900-1189; docs/legacy/esf-submissions.md §5
 * "valid_opening"): the planning-status and cut-block checks, the GETXML tombstone, the decision ladder (new opening
 * ids from {@code O_SEQ}) and the org check. Every message goes to the processing list; legacy carried on after
 * rules 1 and 2 inside the procedure, then Java stopped the opening on any message.
 */
@Component
class XmlOpeningResolver {

  /** Rule 1 (XS 970-999) with a cutting permit: exact, case-sensitive comparison. */
  static final String PLANNING_STATUS_CP = "SELECT COUNT(*) FROM the.cut_block_open_admin cboa, the.cut_block cb"
      + " WHERE cb.cb_skey = cboa.cb_skey AND cboa.cut_block_id = :block AND cboa.forest_file_id = :licence"
      + " AND cboa.cutting_permit_id = :cp AND cb.block_status_st IN ('PD', 'PL', 'PE', 'PP')";
  /** Rule 1 without a cutting permit. */
  static final String PLANNING_STATUS_NO_CP = "SELECT COUNT(*) FROM the.cut_block_open_admin cboa, the.cut_block cb"
      + " WHERE cb.cb_skey = cboa.cb_skey AND cboa.cut_block_id = :block AND cboa.forest_file_id = :licence"
      + " AND NVL(cboa.cutting_permit_id, ' ') = ' ' AND cb.block_status_st IN ('PD', 'PL', 'PE', 'PP')";
  static final String OPENING_STATUS = "SELECT opening_status_code FROM the.opening WHERE opening_id = :id";
  static final String NEXT_OPENING_ID = "SELECT the.o_seq.NEXTVAL FROM dual";
  /** {@code sil_get_org_unit_code} (external SIL function): the org unit code of a number. */
  static final String ORG_UNIT_CODE = "SELECT org_unit_code FROM the.org_unit WHERE org_unit_no = :no";

  private final NamedParameterJdbcTemplate jdbc;
  private final XmlOpeningTombstone tombstone;

  XmlOpeningResolver(NamedParameterJdbcTemplate jdbc, XmlOpeningTombstone tombstone) {
    this.jdbc = jdbc;
    this.tombstone = tombstone;
  }

  void resolve(XmlOpeningWork w, XmlOpeningState s) {
    XmlSubmissionContext ctx = w.submission();
    XmlOpeningInput.Keys k = s.input.keys();
    String action = s.input.definition() == null ? null : s.input.definition().actionCode();
    w.openingId = k.openingId();
    try {
      // Rule 1: planning status of the TenureKey block (every action, case-sensitive).
      if (k.cutBlockId() != null && k.forestFileId() != null) {
        MapSqlParameterSource p = new MapSqlParameterSource("block", k.cutBlockId())
            .addValue("licence", k.forestFileId()).addValue("cp", k.cuttingPermitId());
        Integer n = jdbc.queryForObject(k.cuttingPermitId() != null ? PLANNING_STATUS_CP : PLANNING_STATUS_NO_CP, p,
            Integer.class);
        if (n != null && n != 0) w.add(XmlOpeningMessages.validOpeningKey("results.web.usr.database.record.PlanningStatus"));
      }
      // Rule 2: the two cut blocks must agree (case-insensitive).
      if (k.tmCutBlockId() != null && k.cutBlockId() != null
          && !upper(k.tmCutBlockId()).equals(upper(k.cutBlockId()))) {
        w.add(XmlOpeningMessages.validOpeningKey("results.web.usr.database.record.cutblockid"));
      }

      TombstoneKeys keys = tombstoneKeys(k, ctx.clientNumber());
      XmlOpeningTombstone.Result t = tombstone.lookup(keys, ctx.clientNumber(),
          ctx.user() == null ? null : ctx.user().orgUnitNo());
      Long vOpeningId = t.openingId();

      // Step 6: the status of the opening found (NO_DATA_FOUND leaves it NULL).
      String status = null;
      boolean exists = false;
      if (vOpeningId != null) {
        List<String> st = jdbc.queryForList(OPENING_STATUS, new MapSqlParameterSource("id", vOpeningId), String.class);
        exists = !st.isEmpty();
        status = exists ? st.get(0) : null;
      }

      // Step 7: the decision ladder, first match wins.
      boolean newId = false;
      if (t.errorKey() != null && "U".equals(action)) {
        w.add(XmlOpeningMessages.validOpeningKey(t.errorKey()));
      } else if (vOpeningId != null && "RET".equals(status)) {
        w.add(XmlOpeningMessages.validOpeningKey("results.esf.error.opening.retired"));
      } else if (vOpeningId != null && "AMG".equals(status)) {
        w.add(XmlOpeningMessages.validOpeningKey("results.esf.error.opening.amalgmated"));
      } else if ("I".equals(action) && vOpeningId != null) {
        w.add(XmlOpeningMessages.validOpeningKey("results.web.usr.database.record.opening"));
      } else if (("I".equals(action) || "O".equals(action)) && vOpeningId == null
          && XmlOpeningTombstone.NOT_FOUND.equals(t.errorKey())) {
        vOpeningId = nextOpeningId();
        newId = true;
      } else if ("O".equals(action) && k.openingId() == null && vOpeningId != null) {
        // The block identified an existing opening only as a locator: the amalgamation gets a new id.
        vOpeningId = nextOpeningId();
        newId = true;
      } else if (t.errorKey() != null) {
        w.add(XmlOpeningMessages.validOpeningKey(t.errorKey()));
      }

      // Step 8: org check (a NULL org, i.e. a new id, is never compared).
      if (vOpeningId != null) {
        Long org = t.orgUnitNo();
        if (org != null && ctx.adminDistrictNo() != null && !org.equals(ctx.adminDistrictNo())) {
          w.add(XmlOpeningMessages.pro(245, " Value: Opening Org: " + nz(orgUnitCode(org)) + " Submitted Org: "
              + nz(orgUnitCode(ctx.adminDistrictNo()))));
        } else {
          w.openingId = vOpeningId;
        }
      }
      s.openingExists = exists && !newId;
      w.existingOpeningStatusCode = newId ? null : status;
    } catch (EmptyResultDataAccessException e) {
      // l_table_name is never set in VALID_OPENING: hence the double space.
      w.add(XmlOpeningMessages.proText("No Records Found on table  in RESULTS_XML_SUBMISSION.VALID_OPENING procedure"));
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText(
          XmlOpeningFailures.others(e, ",", "RESULTS_XML_SUBMISSION.VALID_OPENING procedure")));
    }
  }

  /** Step 4 (XS 1010-1048): the GETXML keys. */
  static TombstoneKeys tombstoneKeys(XmlOpeningInput.Keys k, String clientNumber) {
    XmlOpeningInput.NumberKey nk = k.openingNumberKey();
    String on1 = null;
    String on2 = null;
    String on3 = null;
    String on4 = null;
    if (nk != null) {
      // The leading zero of the grid is NOT stripped here (it is on store): '092' never matches ' 92' (kept).
      if (nk.grid() != null) on1 = lpad(nk.grid(), 3, ' ') + upper(nk.letter());
      on2 = nk.square();
      if (nk.quad() != null && nk.subQuad() != null) on3 = nk.quad() + "." + nk.subQuad();
      if (nk.openingNumber() != null) {
        String n = stripLeadingZeros(nk.openingNumber().trim());
        on4 = n == null ? null : lpad(n.toUpperCase(Locale.ROOT), 4, ' ');
      }
    }
    // Both blocks given (even equal): the block is dropped from the lookup (§5 gotcha, kept).
    String block = null;
    if (k.cutBlockId() == null && k.tmCutBlockId() != null) {
      block = upper(k.tmCutBlockId());
    } else if (k.tmCutBlockId() == null && k.cutBlockId() != null) {
      block = upper(k.cutBlockId());
    }
    String licence = upper(k.forestFileId());
    String cp = licence != null ? Objects.requireNonNullElse(upper(k.cuttingPermitId()), " ") : upper(k.cuttingPermitId());
    return new TombstoneKeys(null, clientNumber, null, on1, on2, on3, on4,
        k.openingId() == null ? null : Long.toString(k.openingId()), null, licence, cp, upper(k.timberMark()), block);
  }

  private Long nextOpeningId() {
    return jdbc.queryForObject(NEXT_OPENING_ID, new MapSqlParameterSource(), Long.class);
  }

  private String orgUnitCode(Long no) {
    List<String> v = jdbc.queryForList(ORG_UNIT_CODE, new MapSqlParameterSource("no", no), String.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** PL/SQL {@code LPAD(s, n, c)}: pads on the left, truncates to n. NULL stays NULL. */
  static String lpad(String s, int n, char c) {
    if (s == null) return null;
    if (s.length() >= n) return s.substring(0, n);
    return String.valueOf(c).repeat(n - s.length()) + s;
  }

  /** {@code TRIM(LEADING '0' FROM s)}; an all-zero value becomes NULL (Oracle: empty string). */
  static String stripLeadingZeros(String s) {
    if (s == null) return null;
    int i = 0;
    while (i < s.length() && s.charAt(i) == '0') i++;
    String r = s.substring(i);
    return r.isEmpty() ? null : r;
  }

  static String upper(String s) {
    return s == null ? null : s.toUpperCase(Locale.ROOT);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
