package ca.bc.gov.nrs.results.api.codes;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The SQL of each unfiltered legacy code list, keyed by its legacy lookup code
 * (WEB-INF/packagemap.xml). Translated from RESULTS_CODE_LISTS and
 * SIL_CODE_LISTS_V002 (docs/legacy/plsql-catalog.md §2.15); columns are always
 * code, description, effective_date, expiry_date as text.
 */
final class CodeListSql {

  private CodeListSql() {}

  /** SIL_CONVERT_TO_CHAR / CONVERT_TO_CHAR with the default mask. */
  static String d(String col) {
    return "TO_CHAR(" + col + ",'YYYY-MM-DD')";
  }

  /**
   * RESULTS_CODE_LISTS.EXPIRY_CODE_DESCRIPTION_STRING, evaluated in Oracle so
   * the inclusive, time-of-day {@code SYSDATE NOT BETWEEN eff AND exp} test is
   * exact. A NULL date makes BETWEEN NULL, so the un-starred branch applies.
   */
  static String expiryString(String code, String desc, String eff, String exp, boolean withDescription) {
    String valid = withDescription ? "NVL(" + code + ",' ')||' - '||" + desc : "NVL(" + code + ",' ')";
    String starred = withDescription
        ? "'* '||NVL(" + code + ",' ')||' - '||NVL(" + desc + ",'')||' *'"
        : "'* '||NVL(" + code + ",' ')||' *'";
    return "CASE WHEN SYSDATE NOT BETWEEN " + eff + " AND " + exp + " THEN " + starred + " ELSE " + valid + " END";
  }

  /** code, description, effective, expiry from one table. */
  static String simple(String table, String codeCol, String descExpr, String orderBy) {
    return "SELECT " + codeCol + " AS code, " + descExpr + " AS description, " + d("effective_date")
        + " AS effective_date, " + d("expiry_date") + " AS expiry_date FROM the." + table + " ORDER BY " + orderBy;
  }

  private static String byCode(String table, String codeCol) {
    return simple(table, codeCol, "description", codeCol);
  }

  private static String byDesc(String table, String codeCol) {
    return simple(table, codeCol, "description", "description");
  }

  private static final String ORG_BASE =
      "(org_unit_no = rollup_region_no OR org_unit_no = rollup_dist_no"
          + " OR (org_unit_code LIKE 'H%' AND LENGTH(org_unit_code) = 3))";

  static final Map<String, String> UNFILTERED;

  static {
    Map<String, String> m = new LinkedHashMap<>();
    // ── RESULTS_CODE_LISTS: simple GETs, all rows, ORDER BY code, no SYSDATE filter ──
    m.put("results.lookup.baseCodes", byCode("silv_base_code", "silv_base_code"));
    m.put("results.lookup.techniqueCodes", byCode("silv_technique_code", "silv_technique_code"));
    m.put("results.lookup.methodCodes", byCode("silv_method_code", "silv_method_code"));
    m.put("results.lookup.activityMeasurementCodes",
        byCode("silv_activity_measurement_code", "silv_activity_measurement_code"));
    m.put("results.lookup.ageClassCodes", byCode("age_class_code", "age_class_code"));
    m.put("results.lookup.disturbanceCodes", byCode("disturbance_code", "disturbance_code"));
    m.put("results.lookup.forCovLayCodes", byCode("forest_cover_layer_code", "forest_cover_layer_code"));
    m.put("results.lookup.heightClassCodes", byCode("height_class_code", "height_class_code"));
    m.put("results.lookup.categoryCodes", byCode("open_category_code", "open_category_code"));
    m.put("results.lookup.openingStatCodes", byCode("opening_status_code", "opening_status_code"));
    m.put("results.lookup.auditActionCodes", byCode("results_audit_action_code", "results_audit_action_code"));
    m.put("results.lookup.resAuditActCodes", byCode("results_audit_action_code", "results_audit_action_code"));
    m.put("results.lookup.silvCommSrcCodes", byCode("silv_comment_source_code", "silv_comment_source_code"));
    m.put("results.lookup.silvCommTypCodes", byCode("silv_comment_type_code", "silv_comment_type_code"));
    m.put("results.lookup.silvCutPhaseCodes", byCode("silv_cut_phase_code", "silv_cut_phase_code"));
    m.put("results.lookup.silvDamAgenCodes", byCode("silv_damage_agent_code", "silv_damage_agent_code"));
    m.put("results.lookup.silvFundSrceCodes", byCode("silv_fund_srce_code", "silv_fund_srce_code"));
    m.put("results.lookup.silvImageTypeCodes", byCode("silv_image_type_code", "silv_image_type_code"));
    m.put("results.lookup.silvMapCategCodes", byCode("silv_map_category_code", "silv_map_category_code"));
    m.put("results.lookup.silvMileTypeCodes", byCode("silv_milestone_type_code", "silv_milestone_type_code"));
    m.put("results.lookup.silvObjectiveCodes", byCode("silv_objective_code", "silv_objective_code"));
    m.put("results.lookup.silvReserveCodes", byCode("silv_reserve_code", "silv_reserve_code"));
    m.put("results.lookup.resObjectiveCodes", byCode("silv_reserve_objective_code", "silv_reserve_objective_code"));
    m.put("results.lookup.silvSystemCodes", byCode("silv_system_code", "silv_system_code"));
    m.put("results.lookup.silvSysVarCodes", byCode("silv_system_variant_code", "silv_system_variant_code"));
    m.put("results.lookup.silvTreeSpCodes", byCode("silv_tree_species_code", "silv_tree_species_code"));
    m.put("results.lookup.siteClassCodes", byCode("site_class_code", "site_class_code"));
    m.put("results.lookup.siteIndexSrcCodes", byCode("site_index_source_code", "site_index_source_code"));
    m.put("results.lookup.stndsRegStatCodes", byCode("standards_regime_status_code", "standards_regime_status_code"));
    m.put("results.lookup.stockingClassCodes", byCode("stocking_class_code", "stocking_class_code"));
    m.put("results.lookup.stockingLayerCodes", byCode("stocking_layer_code", "stocking_layer_code"));
    m.put("results.lookup.stockingStatusCodes", byCode("stocking_status_code", "stocking_status_code"));
    m.put("results.lookup.stockingTypeCodes", byCode("stocking_type_code", "stocking_type_code"));
    m.put("results.lookup.treeCovPattCodes", byCode("tree_cover_pattern_code", "tree_cover_pattern_code"));
    m.put("results.lookup.treeSizeUnitCodes", byCode("tree_size_unit_code", "tree_size_unit_code"));
    m.put("results.lookup.treeSpeciesCodes", byCode("tree_species_code", "tree_species_code"));
    m.put("results.lookup.tsaNumberCodes", byCode("tsa_number_code", "tsa_number"));
    m.put("results.lookup.tsbNumberCodes", byCode("tsb_number_code", "tsb_number_code"));
    m.put("results.lookup.regulationCodes", byCode("silv_statute_code", "silv_statute_code"));
    m.put("results.lookup.projectStatus", byCode("silv_project_status_code", "silv_project_status_code"));
    m.put("results.lookup.CrewHire", byCode("crew_contract_hire_code", "crew_contract_hire_code"));
    m.put("results.lookup.UnitBidCodes", byCode("unit_bid_code", "unit_bid_code"));

    // ── RESULTS_CODE_LISTS: derived and cross-reference lists ──
    m.put("results.lookup.dnTechniqueCodes",
        "SELECT DISTINCT x.silv_technique_code AS code, t.description AS description, "
            + d("t.effective_date") + " AS effective_date, " + d("t.expiry_date") + " AS expiry_date"
            + " FROM the.silv_activity_xref x, the.silv_technique_code t"
            + " WHERE x.silv_base_code = 'DN' AND t.silv_technique_code = x.silv_technique_code"
            + " ORDER BY x.silv_technique_code");
    String btm = "SELECT NVL(xref.silv_base_code,' ')||';'||NVL(xref.silv_technique_code,' ')||';'"
        + "||NVL(xref.silv_method_code,' ') AS code, "
        + expiryString("sbc.silv_base_code", "sbc.description", "sbc.effective_date", "sbc.expiry_date", true)
        + "||';'||" + expiryString("tc.silv_technique_code", "tc.description", "tc.effective_date", "tc.expiry_date", true)
        + "||';'||" + expiryString("mc.silv_method_code", "mc.description", "mc.effective_date", "mc.expiry_date", true)
        + " AS description, '1900-01-01' AS effective_date, '9999-12-31' AS expiry_date"
        + " FROM the.silv_activity_xref xref, the.silv_base_code sbc, the.silv_technique_code tc,"
        + " the.silv_method_code mc"
        + " WHERE sbc.silv_base_code = xref.silv_base_code"
        + " AND tc.silv_technique_code(+) = xref.silv_technique_code"
        + " AND mc.silv_method_code(+) = xref.silv_method_code";
    m.put("results.lookup.baseTechMethXref",
        btm + " ORDER BY xref.silv_base_code, xref.silv_technique_code, xref.silv_method_code");
    m.put("results.lookup.baseTechMethXref.341", btm + " AND sbc.silv_base_code NOT IN ('DN','PL','DS')"
        + " ORDER BY xref.silv_base_code, xref.silv_technique_code, xref.silv_method_code");
    String bf = "SELECT NVL(xref.silv_base_code,' ')||';'||NVL(xref.silv_fund_srce_code,' ') AS code, "
        + expiryString("sbc.silv_base_code", "sbc.description", "sbc.effective_date", "sbc.expiry_date", true)
        + "||';'||" + expiryString("fsc.silv_fund_srce_code", "fsc.description", "fsc.effective_date",
        "fsc.expiry_date", true)
        // '1990-01-01' (sic) is what the legacy procedure returns for this list.
        + " AS description, '1990-01-01' AS effective_date, '9999-12-31' AS expiry_date"
        + " FROM the.silv_base_funding_xref xref, the.silv_base_code sbc, the.silv_fund_srce_code fsc"
        + " WHERE sbc.silv_base_code = xref.silv_base_code AND fsc.silv_fund_srce_code = xref.silv_fund_srce_code";
    m.put("results.lookup.baseFundXref", bf + " ORDER BY xref.silv_base_code, xref.silv_fund_srce_code");
    m.put("results.lookup.baseFundXref.341", bf + " AND xref.silv_fund_srce_code NOT IN ('FID','FIL','FIM')"
        + " ORDER BY xref.silv_base_code, xref.silv_fund_srce_code");
    m.put("results.lookup.silvSysVarPhaseXref",
        "SELECT NVL(xref.silv_system_code,' ')||';'||NVL(xref.silv_system_variant_code,' ')||';'"
            + "||NVL(xref.silv_cut_phase_code,' ') AS code, "
            + expiryString("ssc.silv_system_code", "ssc.description", "ssc.effective_date", "ssc.expiry_date", false)
            + "||';'||" + expiryString("ssvc.silv_system_variant_code", "ssvc.description", "ssvc.effective_date",
            "ssvc.expiry_date", false)
            + "||';'||" + expiryString("scpc.silv_cut_phase_code", "scpc.description", "scpc.effective_date",
            "scpc.expiry_date", false)
            + " AS description, '1900-01-01' AS effective_date, '9999-12-31' AS expiry_date"
            + " FROM the.silv_system_xref xref, the.silv_system_code ssc, the.silv_system_variant_code ssvc,"
            + " the.silv_cut_phase_code scpc"
            + " WHERE ssc.silv_system_code = xref.silv_system_code"
            + " AND ssvc.silv_system_variant_code(+) = xref.silv_system_variant_code"
            + " AND scpc.silv_cut_phase_code(+) = xref.silv_cut_phase_code");   // no ORDER BY in legacy
    m.put("results.lookup.silvBaseObjectiveXref",
        "SELECT NVL(xref.silv_base_code,' ')||';'||NVL(xref.silv_objective_code,' ') AS code, "
            + expiryString("sbc.silv_base_code", "sbc.description", "sbc.effective_date", "sbc.expiry_date", false)
            + "||';'||" + expiryString("soc.silv_objective_code", "soc.description", "soc.effective_date",
            "soc.expiry_date", false)
            + " AS description, '1900-01-01' AS effective_date, '9999-12-31' AS expiry_date"
            + " FROM the.silv_base_objective_xref xref, the.silv_base_code sbc, the.silv_objective_code soc"
            + " WHERE sbc.silv_base_code = xref.silv_base_code AND soc.silv_objective_code = xref.silv_objective_code");
    m.put("results.lookup.stockingStatusTypeXref",
        "SELECT NVL(xref.stocking_status_code,' ')||';'||NVL(xref.stocking_type_code,' ') AS code,"
            + " NVL(xref.stocking_status_code,' ')||' - '||NVL(ssc.description,' ')||';'"
            + "||NVL(xref.stocking_type_code,' ')||' - '||NVL(stc.description,' ') AS description, "
            + d("ssc.effective_date") + " AS effective_date, " + d("ssc.expiry_date") + " AS expiry_date"
            + " FROM the.stocking_status_type_xref xref, the.stocking_status_code ssc, the.stocking_type_code stc"
            + " WHERE ssc.stocking_status_code = xref.stocking_status_code"
            + " AND stc.stocking_type_code = xref.stocking_type_code");

    // ── SIL_CODE_LISTS_V002 ──
    m.put("sil.lookup.openingStatus", byDesc("opening_status_code", "opening_status_code"));
    m.put("sil.lookup.districtOrgUnitCode", "SELECT org_unit_no AS code, org_unit_code||' - '||org_unit_name AS description, "
        + d("effective_date") + " AS effective_date, " + d("expiry_date") + " AS expiry_date FROM the.org_unit"
        + " WHERE org_unit_code LIKE 'D%' AND LENGTH(org_unit_code) = 3 AND expiry_date > SYSDATE ORDER BY org_unit_code");
    m.put("sil.lookup.markStatusCode", byCode("mark_status_code", "mark_status_code"));
    m.put("sil.lookup.landDistrictCode", byCode("primary_land_index_code", "primary_land_index_code"));
    // The legacy name is misleading: GET_PRIMARY_ID_CODE reads SECONDARY_LAND_INDEX_CODE.
    m.put("sil.lookup.primaryIdCode", byCode("secondary_land_index_code", "secondary_land_index_code"));
    m.put("sil.lookup.orgunit", "SELECT org_unit_no AS code, org_unit_code||' - '||org_unit_name AS description, "
        + d("effective_date") + " AS effective_date, " + d("expiry_date") + " AS expiry_date FROM the.org_unit"
        + " WHERE " + ORG_BASE + " AND expiry_date > SYSDATE"
        + " ORDER BY DECODE(SUBSTR(org_unit_code,0,1),'D',0,'R',1,'H',2,3), org_unit_code");
    m.put("sil.lookup.orgUnitCodeOnly", "SELECT org_unit_no AS code, org_unit_code AS description, "
        + d("effective_date") + " AS effective_date, " + d("expiry_date") + " AS expiry_date FROM the.org_unit"
        + " WHERE " + ORG_BASE + " ORDER BY org_unit_code");
    m.put("sil.lookup.silvAdminZone", "SELECT dist_admin_zone AS code, admin_zone_desc AS description,"
        + " '1900-01-01' AS effective_date, '9999-12-31' AS expiry_date FROM the.silv_admin_zone ORDER BY admin_zone_desc");
    m.put("sil.lookup.blockStatus", byDesc("block_status_code", "block_status_code"));
    m.put("sil.lookup.openCategory", codeListTable("OPEN_CATEGORY_CD"));
    m.put("sil.lookup.responsibility", codeListTable("RESPONSIBILITY_CD"));
    m.put("sil.lookup.isisFundSrce", codeListTable("SILV_FUND_SRCE_CD"));
    m.put("sil.lookup.requestType", byDesc("request_type_code", "request_type_code"));
    m.put("sil.lookup.intendedUse", byCode("intended_use_code", "intended_use_code"));
    m.put("sil.lookup.vegetation", byCode("vegetation_code", "vegetation_code"));
    m.put("sil.lookup.geneticClass", byCode("genetic_class_code", "genetic_class_code"));
    m.put("sil.lookup.exceptionCause", byDesc("exception_cause_code", "exception_cause_code"));
    m.put("sil.lookup.seedlingStockType",
        simple("seedling_stock_type_code", "seedling_stock_type_code", "SUBSTR(description,1,20)", "seedling_stock_type_code"));
    m.put("sil.lookup.seedlingContainer",
        simple("seedling_container_code", "seedling_container_code", "SUBSTR(description,1,20)", "seedling_container_code"));
    m.put("sil.lookup.seedlingStockAge",
        // Legacy ORDER BY t.description: the full description (the select list's 20-character
        // "description" alias would win over a bare column name), qualified by the table name.
        simple("seedling_stock_age_code", "seedling_stock_age_code", "SUBSTR(description,1,20)",
            "seedling_stock_age_code.description"));
    m.put("sil.lookup.seedPlanZone", byCode("seed_plan_zone_code", "seed_plan_zone_code"));
    m.put("sil.lookup.plantingSeason", byDesc("planting_season_code", "planting_season_code"));
    m.put("sil.lookup.sprRequestStatus", byDesc("spr_request_status_code", "spr_request_status_code"));
    m.put("sil.lookup.sprTenure", byDesc("spr_tenure_code", "spr_tenure_code"));
    m.put("sil.lookup.sparFundSrce", byDesc("spar_fund_srce_code", "spar_fund_srce_code"));
    m.put("sil.lookup.tenureTypeCodes", byCode("tenure_application_type_code", "tenure_application_type_code"));
    m.put("sil.lookup.fileStatusCodes", byCode("file_status_code", "file_status_code"));
    m.put("sil.lookup.fileClientTypeCodes",
        simple("file_client_type_code", "file_client_type_code", "SUBSTR(description,1,25)", "file_client_type_code"));
    m.put("sil.lookup.fileSourceCodes", byCode("file_source_code", "file_source_code"));
    m.put("sil.lookup.fileTypeCodes", byCode("file_type_code", "file_type_code"));
    m.put("sil.lookup.mgmtUnitTypeCode",
        simple("mgmt_unit_type_code", "mgmt_unit_type_code", "mgmt_unit_type_code||' - '||description", "mgmt_unit_type_code"));
    m.put("sil.lookup.baseCodes", byCode("silv_base_code", "silv_base_code"));
    m.put("sil.lookup.salvageTypeCode",
        simple("salvage_type_code", "salvage_type_code", "SUBSTR(description,1,25)", "salvage_type_code"));
    UNFILTERED = Map.copyOf(m);
  }

  private static String codeListTable(String columnName) {
    return "SELECT code_argument AS code, expanded_result AS description, " + d("effective_date")
        + " AS effective_date, " + d("expiry_date") + " AS expiry_date FROM the.code_list_table"
        + " WHERE TRIM(column_name) = '" + columnName + "' ORDER BY expanded_result";
  }
}
