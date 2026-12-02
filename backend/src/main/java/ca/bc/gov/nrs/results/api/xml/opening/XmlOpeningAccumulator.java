package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningResolver.lpad;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningResolver.stripLeadingZeros;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningResolver.upper;

import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.AmalgTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.TenureTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_XML_SUBMISSION.ACCUMULATE_OPENING}, {@code ACCUMULATE_TENURE} and {@code ACCUMULATE_AMALG} (PROD XS
 * 1197-1611; docs/legacy/esf-submissions.md §5). The temp rows are held in {@link XmlOpeningState}; the lookups the
 * procedures made are run against the live tables. Each procedure stops at its first exception with
 * {@code 'An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.<PROC> procedure'} (fatal, and Java
 * stopped the opening at that call).
 */
@Component
class XmlOpeningAccumulator {

  /**
   * Register R1 (ask the business; keep legacy): PROD commented out the category default (XS 1266-1283), so the
   * submitted {@code openingCategoryCode} is discarded, every new opening becomes {@code FTML} (C.4) and the category
   * rules never fire. {@code true} would restore the DDL behaviour (submitted value upper-cased; FTSBF/FTML default
   * on insert).
   */
  static final boolean KEEP_SUBMITTED_CATEGORY = false;

  static final String OPENING_REVISION = "SELECT revision_count FROM the.opening WHERE opening_id = :id";
  /** accumulate_tenure {@code timber_cur} (XS 1520-1526): the last distinct mark wins. */
  static final String TENURE_TIMBER_MARKS = "SELECT DISTINCT timber_mark FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence AND cut_block_id = :block AND cutting_permit_id = NVL(:cp, ' ')";
  /** accumulate_tenure {@code rev_cur} (XS 1536-1543): last row wins, default 1. */
  static final String TENURE_REVISION = "SELECT revision_count FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence AND cutting_permit_id = :cp AND timber_mark = :mark AND cut_block_id = :block";
  /** accumulate_amalg {@code cur_cboa_tenure} (XS 1414-1421): first row. */
  static final String AMALG_BY_TENURE = "SELECT opening_id, revision_count FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence AND cutting_permit_id = :cp AND cut_block_id = :block";
  /** accumulate_amalg {@code cur_cboa_opening} (XS 1423-1431): the prime licence, first row. */
  static final String AMALG_BY_OPENING = "SELECT forest_file_id, cutting_permit_id, cut_block_id, revision_count"
      + " FROM the.cut_block_open_admin WHERE opening_id = :id AND opening_prime_licence_ind = 'Y'";
  /** The DDL small-business default (only with {@link #KEEP_SUBMITTED_CATEGORY}). */
  static final String SMALL_BUSINESS = "SELECT hs.sb_fund_ind FROM the.harvest_sale hs"
      + " WHERE hs.forest_file_id IN (:licences) ORDER BY hs.sb_fund_ind DESC";

  private final NamedParameterJdbcTemplate jdbc;

  XmlOpeningAccumulator(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** ACCUMULATE_OPENING (XS 1197-1388); sets {@code g_opening_action_code}. */
  boolean accumulateOpening(XmlOpeningWork w, XmlOpeningState s) {
    XmlSubmissionContext ctx = w.submission();
    XmlOpeningInput.Definition d = s.input.definition();
    XmlOpeningInput.NumberKey nk = s.input.keys().openingNumberKey();
    try {
      OpeningTemp t = new OpeningTemp();
      t.openingId = w.openingId;
      List<Long> rev = jdbc.queryForList(OPENING_REVISION, new MapSqlParameterSource("id", w.openingId), Long.class);
      t.revisionCount = rev.isEmpty() || rev.get(rev.size() - 1) == null ? 1 : rev.get(rev.size() - 1);
      t.adminDistrictNo = ctx.adminDistrictNo();
      if (nk != null) {
        // '092' -> ' 92' (LPAD(LTRIM(grid,'0'),3,' ')).
        t.mapsheetGrid = nk.grid() == null ? null : lpad(stripLeadingZeros(nk.grid()), 3, ' ');
        t.mapsheetLetter = upper(nk.letter());
        t.mapsheetSquare = nk.square();
        t.mapsheetQuad = nk.quad();
        t.mapsheetSubQuad = nk.subQuad();
        t.openingNumber = nk.openingNumber() == null ? null
            : upper(lpad(stripLeadingZeros(nk.openingNumber().trim()), 4, ' '));
      }
      t.maxAllowPermAccessPct = d.maxAllowPermAccessPct();
      t.openCategoryCode = KEEP_SUBMITTED_CATEGORY ? ddlCategory(d, s) : null;
      t.openingGrossArea = d.openingGrossArea();
      t.openingLocnName = upper(d.openingLocationName());
      t.prevAgeClassCode = upper(d.previousAgeClassCode());
      t.prevHeightClassCode = upper(d.previousHeightClassCode());
      t.prevSiteIndex = d.previousSiteIndex() == null ? null : new BigDecimal(d.previousSiteIndex());
      t.prevSiteIndexSourceCode = upper(d.previousSiteIndexSource());
      t.prevTreeSpp1Code = upper(d.previousSpecies1Code());
      t.prevTreeSpp2Code = upper(d.previousSpecies2Code());
      t.prevStockingStatusCode = upper(d.previousStandType());
      t.prevStockingClassCode = upper(d.previousStockClassCode());
      t.spExemptInd = d.sitePlanExemption() == null ? "N" : upper(d.sitePlanExemption());
      t.licenseeOpeningId = d.licenseeId();
      t.resultsSubmissionId = ctx.submissionId();
      t.actionCode = d.actionCode();
      t.submittedBy = ctx.submittedBy();
      t.spatialPresentInd = s.geometry != null ? "Y" : "N";
      t.captureMethodCode = d.captureMethodCode();
      t.dataSourceCode = d.dataSourceCode();
      t.observationDate = d.observationDate();
      t.dataQualityComment = d.dataQualityComment();
      s.opening = t;

      w.actionCode = t.actionCode;
      w.openCategoryCode = t.openCategoryCode;
      w.adminDistrictNo = t.adminDistrictNo;
      w.openingSpatialPresent = s.geometry != null;
      return true;
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText(
          XmlOpeningFailures.others(e, ",", "RESULTS_XML_SUBMISSION.ACCUMULATE_OPENING procedure")));
      return false;
    }
  }

  /** ACCUMULATE_TENURE (XS 1503-1611) for one tenure. */
  boolean accumulateTenure(XmlOpeningWork w, XmlOpeningState s, XmlOpeningInput.TenureIn in) {
    try {
      String lic = upper(in.forestFileId());
      String cp = lic != null ? (in.cuttingPermitId() == null ? " " : upper(in.cuttingPermitId()))
          : upper(in.cuttingPermitId());
      String blk = upper(in.cutBlockId());
      String mark = upper(last(jdbc.queryForList(TENURE_TIMBER_MARKS,
          new MapSqlParameterSource("licence", lic).addValue("block", blk).addValue("cp", cp), String.class)));
      // licence_cur back-fill (XS 1562-1570) is dead code: without a licence no mark can be found, and with one the
      // CP is never NULL; its result was not inserted anyway.
      Long rev = last(jdbc.queryForList(TENURE_REVISION, new MapSqlParameterSource("licence", lic)
          .addValue("cp", cp).addValue("mark", mark).addValue("block", blk), Long.class));
      s.tenures.add(new TenureTemp(w.openingId, upper(in.forestFileId()), cp, mark, upper(in.cutBlockId()),
          in.primeLicenceInd(), w.submission().submittedBy(), rev == null ? 1 : rev));
      return true;
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText(
          XmlOpeningFailures.others(e, ",", "RESULTS_XML_SUBMISSION.ACCUMULATE_TENURE procedure")));
      return false;
    }
  }

  /**
   * ACCUMULATE_AMALG (XS 1397-1495) for one candidate. A candidate without a tenure key is accumulated with NULL
   * keys (legacy Java threw a NullPointerException in {@code SubmissionDAO.accumulateAmalgs}: fixed).
   */
  boolean accumulateAmalg(XmlOpeningWork w, XmlOpeningState s, XmlOpeningInput.CandidateIn in) {
    try {
      String lic = upper(in.forestFileId());
      String blk = upper(in.cutBlockId());
      String cp = upper(in.cuttingPermitId());
      if (blk != null && cp == null) cp = " ";
      Long openingId = in.openingId();
      Long rev = null;
      if (openingId == null) {
        List<Map<String, Object>> r = jdbc.queryForList(AMALG_BY_TENURE,
            new MapSqlParameterSource("licence", lic).addValue("cp", cp).addValue("block", blk));
        if (!r.isEmpty()) {
          openingId = toLong(r.get(0).get("OPENING_ID"));
          rev = toLong(r.get(0).get("REVISION_COUNT"));
        }
      } else {
        List<Map<String, Object>> r = jdbc.queryForList(AMALG_BY_OPENING, new MapSqlParameterSource("id", openingId));
        if (!r.isEmpty()) {
          // The prime licence replaces the submitted keys.
          lic = (String) r.get(0).get("FOREST_FILE_ID");
          cp = (String) r.get(0).get("CUTTING_PERMIT_ID");
          blk = (String) r.get(0).get("CUT_BLOCK_ID");
          rev = toLong(r.get(0).get("REVISION_COUNT"));
        }
      }
      s.amalgs.add(new AmalgTemp(openingId, lic, cp, blk, upper(in.primaryOpeningInd()),
          w.submission().submittedBy(), rev));
      return true;
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText(
          XmlOpeningFailures.others(e, ",", "RESULTS_XML_SUBMISSION.ACCUMULATE_AMALG procedure")));
      return false;
    }
  }

  /**
   * The DDL default (XS 1252-1269 before PROD commented it out); its small-business cursor read the tenure temp
   * table, which was still empty when ACCUMULATE_OPENING ran, so an insert without a category became FTML.
   */
  private String ddlCategory(XmlOpeningInput.Definition d, XmlOpeningState s) {
    if ("I".equals(d.actionCode()) && d.openingCategoryCode() == null) {
      return s.tenures.isEmpty() ? "FTML" : smallBusiness(s);
    }
    return upper(d.openingCategoryCode());
  }

  private String smallBusiness(XmlOpeningState s) {
    List<String> v = jdbc.queryForList(SMALL_BUSINESS, new MapSqlParameterSource("licences",
        s.tenures.stream().map(TenureTemp::forestFileId).toList()), String.class);
    return !v.isEmpty() && "Y".equals(v.get(0)) ? "FTSBF" : "FTML";
  }

  static <T> T last(List<T> rows) {
    return rows.isEmpty() ? null : rows.get(rows.size() - 1);
  }

  static Long toLong(Object o) {
    return o == null ? null : ((Number) o).longValue();
  }
}
