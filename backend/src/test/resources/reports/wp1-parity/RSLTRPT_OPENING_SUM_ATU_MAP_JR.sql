-- Reference for WP1 parity (test only): the SELECT of RSLTRPT_OPENING_SUM_ATU_MAP_JR (nr-mof-db scripts/THE/PROCEDURES/V7.02511__RSLTRPT_OPENING_SUM_ATU_MAP_JR.sql)
-- verbatim, except the S3 presigned URL is NULL (GET_S3_PARAMS has no APPLICATION_PREFERENCE row on TEST, so the
-- procedure itself fails with ORA-01403) and V_LENGTH = 9.
SELECT
                 OP.OPENING_ID AS OPENING_ID,
                 ORG.ROLLUP_DIST_NO,
                 ORG.ROLLUP_DIST_CODE,
                 ORG.ORG_UNIT_NAME ROLLUP_DIST_NAME,
                 ORG.ROLLUP_REGION_NO,
                 ORG.ROLLUP_REGION_CODE,
                 RSLTRPT_GET_ORG_NAME(ORG.ROLLUP_REGION_NO) ROLLUP_REGION_NAME,
                 OP.MAPSHEET_GRID ||
                 OP.MAPSHEET_LETTER ||
                 ' ' ||
                 OP.MAPSHEET_SQUARE ||
                 ' ' ||
                 OP.MAPSHEET_QUAD ||
                 '.' ||
                 OP.MAPSHEET_SUB_QUAD ||
                 OP.OPENING_NUMBER AS OPENING_NUMBER,
                 OP.LICENSEE_OPENING_ID,
                 OP.OPENING_STATUS_CODE,
                 OP.OPENING_LOCN_NAME,
                 OP.OPEN_CATEGORY_CODE,
                 CBOA.FOREST_FILE_ID,
                 CBOA.TIMBER_MARK,
                 CBOA.CUT_BLOCK_ID,
                 CBOA.CUTTING_PERMIT_ID,
                 RSLTRPT_FTASCLT_CLIENT_NUMBER (CBOA.FOREST_FILE_ID,
                                                CBOA.CUTTING_PERMIT_ID,
                                                CBOA.CUT_BLOCK_ID,
                                                'L') AS CLIENT_NUMBER,
                 RSLTRPT_FTASCLT_CLIENT_LOCN(CBOA.FOREST_FILE_ID,
                                                CBOA.CUTTING_PERMIT_ID,
                                                CBOA.CUT_BLOCK_ID,
                                                'L') AS CLIENT_LOCN_CODE,
                 RSLTRPT_FTASCLT_CLIENT_NAME (RSLTRPT_FTASCLT_CLIENT_NUMBER (CBOA.FOREST_FILE_ID,
                                                CBOA.CUTTING_PERMIT_ID,
                                                CBOA.CUT_BLOCK_ID,
                                                'L')) AS CLIENT_NAME,
                CBOA.PLANNED_GROSS_BLOCK_AREA,
                CBOA.DISTURBANCE_GROSS_AREA,
                CBOA.OPENING_GROSS_AREA,
                RSLTRPT_GET_FOREST_COVER_AREA (OP.OPENING_ID) AS FOREST_COVER_AREA,
                RSLTRPT_GET_NET_AREA (OP.OPENING_ID) AS NET_AREA,
                ATU.ACTIVITY_TREATMENT_UNIT_ID,
                ATU.ACTIVITY_TU_SEQ_NO,
                ATU.PLANNED_TREATMENT_AMOUNT,
                ATU.TREATMENT_AMOUNT,
                ATU.ACT_PLANTED_NO,
                TO_CHAR(ATU.PLANNED_DATE, 'YYYY-MM-DD') AS PLANNED_DATE,
                TO_CHAR(ATU.ATU_COMPLETION_DATE, 'YYYY-MM-DD') AS ATU_COMPLETION_DATE,
                ATU.SILV_ACTIVITY_MEASUREMENT_CODE,
                ATUMI.ACTIVITY_TU_MAP_IMAGE_ID,
                ATUMI.SILV_IMAGE_TYPE_CODE,
                SCT.DESCRIPTION SILV_IMAGE_TYPE_DESC,
                ATUMI.SPATIAL_LOAD_IND,
                ATUMI.XML_RENDER_COMPLETE_IND,
                NULL atuMapImageURL,
                ATUMI.MIN_X,
                ATUMI.MIN_Y,
                ATUMI.MAX_X,
                ATUMI.MAX_Y,
                ATUMI.ENTRY_USERID,
                ATUMI.ENTRY_TIMESTAMP,
                ATUMI.UPDATE_USERID,
                ATUMI.UPDATE_TIMESTAMP,
                ATUMI.REVISION_COUNT,
                RES.SUBMISSION_TIMESTAMP,
                RES.SUBMITTED_BY,
                ATU.RESULTS_IND AS RESULTS_IND
             , atu.silviculture_project_id
             ,    spr.silv_base_code
               || TRIM (TO_CHAR (spr.fiscal_year))
               || spr_org.org_unit_code
               || TRIM (TO_CHAR (spr.project_sequence)) AS silv_project_id
             , atu.project_unit_id
             , atu.plan_silv_technique_code
             , atu.plan_silv_method_code
             , atu.plan_silv_objective_code_1
             , atu.plan_silv_objective_code_2
             , atu.plan_silv_objective_code_3
             , atu.plan_silv_fund_srce_code
             , atu.actual_treatment_cost
             , atu.planned_treatment_amount
             , atu.planned_treatment_cost
             , atu.min_acceptable_density
             , atu.inter_tree_target_distance
       FROM     OPENING                       OP,
                CUT_BLOCK_OPEN_ADMIN          CBOA,
                ORG_UNIT                      ORG,
                ACTIVITY_TU_MAP_IMAGE         ATUMI,
                RESULTS_ELECTRONIC_SUBMISSION RES,
                ACTIVITY_TREATMENT_UNIT       ATU,
                SILV_IMAGE_TYPE_CODE          SCT
             , silviculture_project spr
             , org_unit spr_org
       WHERE    OP.OPENING_ID                   = :1
       AND      OP.GEO_DISTRICT_NO              = ORG.ORG_UNIT_NO
       AND      OP.OPENING_ID                   = CBOA.OPENING_ID
       AND      CBOA.OPENING_PRIME_LICENCE_IND  = 'Y'
       AND      ATU.OPENING_ID                   = OP.OPENING_ID
       AND      ATU.RESULTS_SUBMISSION_ID        = RES.RESULTS_SUBMISSION_ID (+)
       AND      ATU.ACTIVITY_TREATMENT_UNIT_ID   = ATUMI.ACTIVITY_TREATMENT_UNIT_ID
       AND      ATUMI.SILV_IMAGE_TYPE_CODE       = SCT.SILV_IMAGE_TYPE_CODE
           AND atu.silviculture_project_id = spr.silviculture_project_id(+)
           AND spr.org_unit_no = spr_org.org_unit_no(+)
       ORDER BY ATUMI.UPDATE_TIMESTAMP DESC
