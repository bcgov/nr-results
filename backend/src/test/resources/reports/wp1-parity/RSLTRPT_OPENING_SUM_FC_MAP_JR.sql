-- Reference for WP1 parity (test only): the SELECT of RSLTRPT_OPENING_SUM_FC_MAP_JR (nr-mof-db scripts/THE/PROCEDURES/V7.02519__RSLTRPT_OPENING_SUM_FC_MAP_JR.sql)
-- verbatim, except the S3 presigned URL is NULL (GET_S3_PARAMS has no APPLICATION_PREFERENCE row on TEST, so the
-- procedure itself fails with ORA-01403) and V_LENGTH = 9. The FOREST_COVER_MAP_IMAGE_CONTENT join is dropped (not readable by the application user), and
-- RSLTRPT_GET_FC_SUBMT_TIMESTAMP / _SUBMITTED_BY / _DATA_1LINE2 are NULL: the application user has no EXECUTE on them
-- (those columns are hand-checked in Java by Wp1ReportParityOracleIT instead).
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
                 FCMI.FOREST_COVER_MAP_IMAGE_ID       AS OPENING_MAP_IMAGE_ID,
                 NULL                                 AS SILV_IMAGE_TYPE_CODE,
                 NULL                                 AS SILV_IMAGE_TYPE_DESC,
                 NULL                                 AS SILV_MAP_CATEGORY_CODE,
                 NULL                                 AS SILV_MAP_CATEGORY_DESC,
                 NULL                                 AS SPATIAL_LOAD_IND,
                 FCMI.XML_RENDER_COMPLETE_IND,
                 NULL fcMapImageURL,
                 FCMI.MAX_X,
                 FCMI.MAX_Y,
                 FCMI.MIN_X,
                 FCMI.MIN_Y,
                 FCMI.ENTRY_USERID,
                 FCMI.ENTRY_TIMESTAMP,
                 FCMI.UPDATE_USERID,
                 FCMI.UPDATE_TIMESTAMP,
                 FCMI.REVISION_COUNT,
                 NULL AS SUBMISSION_TIMESTAMP,
                 NULL         AS SUBMITTED_BY,
                 NULL AS STANDARDS_UNIT_ID,
                 NULL AS SILV_POLYGON_NO,
                 NULL AS SILV_POLYGON_AREA,
                 NULL AS REFERENCE_YEAR,
                 NULL AS SITE_INDEX,
                 NULL AS STOCKING_STATUS_CODE,
                 NULL AS STOCKING_TYPE_CODE
          FROM   OPENING                       OP,
                 CUT_BLOCK_OPEN_ADMIN          CBOA,
                 ORG_UNIT                      ORG,

--               RESULTS_ELECTRONIC_SUBMISSION RES,
--               OPENING_MAP_IMAGE             OMI,
--               SILV_IMAGE_TYPE_CODE          SCT,
--               SILV_MAP_CATEGORY_CODE        SMC

                 OPENING_LAND_STATUS            OLS,
                 FOREST_COVER_MAP_IMAGE         FCMI

          WHERE  OP.OPENING_ID                   = :1
          AND    OP.GEO_DISTRICT_NO              = ORG.ORG_UNIT_NO
          AND    OP.OPENING_ID                   = CBOA.OPENING_ID
          AND    CBOA.OPENING_PRIME_LICENCE_IND  = 'Y'

          AND    OP.OPENING_ID                   = OLS.OPENING_ID
          AND    OLS.OPENING_ID                  = FCMI.OPENING_ID
          AND    OLS.OPENING_LAND_STATUS_DATE    = FCMI.OPENING_LAND_STATUS_DATE

--        AND    OP.RESULTS_SUBMISSION_ID        = RES.RESULTS_SUBMISSION_ID (+)
--        AND    OMI.SILV_MAP_CATEGORY_CODE      = 'FC'
--        AND    OMI.OPENING_ID                  = OP.OPENING_ID
--        AND    OMI.SILV_IMAGE_TYPE_CODE        = SCT.SILV_IMAGE_TYPE_CODE
--        AND    OMI.SILV_MAP_CATEGORY_CODE      = SMC.SILV_MAP_CATEGORY_CODE
ORDER BY OLS.OPENING_LAND_STATUS_DATE DESC

