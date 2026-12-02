-- Reference for WP1 parity (test only): the SELECT of RSLTRPT_OPENING_SUM_SP_MAP_JR (nr-mof-db scripts/THE/PROCEDURES/V7.02526__RSLTRPT_OPENING_SUM_SP_MAP_JR.sql)
-- verbatim, except the S3 presigned URL is NULL (GET_S3_PARAMS has no APPLICATION_PREFERENCE row on TEST, so the
-- procedure itself fails with ORA-01403) and V_LENGTH = 9.
SELECT
                 OP.OPENING_ID AS OPENING_ID,
                 Sil_Get_Org_Unit_Code(op.geo_district_no) || ' - ' || Sil_Get_Org_Desc(op.geo_district_no) org_unit_name,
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
                 OMI.OPENING_MAP_IMAGE_ID,
                 OMI.SILV_IMAGE_TYPE_CODE,
                 SCT.DESCRIPTION SILV_IMAGE_TYPE_DESC,
                 OMI.SILV_MAP_CATEGORY_CODE,
                 SMC.DESCRIPTION SILV_MAP_CATEGORY_DESC,
                 OMI.SPATIAL_LOAD_IND,
                 OMI.XML_RENDER_COMPLETE_IND,
                 NULL opMapImageURL,
                 OMI.MAX_X,
                 OMI.MAX_Y,
                 OMI.MIN_X,
                 OMI.MIN_Y,
                 OMI.ENTRY_USERID,
                 OMI.ENTRY_TIMESTAMP,
                 OMI.UPDATE_USERID,
                 OMI.UPDATE_TIMESTAMP,
                 OMI.REVISION_COUNT,
                 RES.SUBMISSION_TIMESTAMP,
                 RES.SUBMITTED_BY,
                 RSLTRPT_GET_SU_DATA_1LINE(OP.OPENING_ID,'STANDARDS_UNIT_ID',             9) AS STANDARDS_UNIT_ID,
                 RSLTRPT_GET_SU_DATA_1LINE(OP.OPENING_ID,'NET_AREA',                      9) AS SSU_NET_AREA,
                 RSLTRPT_GET_SU_DATA_1LINE(OP.OPENING_ID,'MAX_ALLOW_SOIL_DISTURBANCE_PCT',9) AS MAX_ALLOW_SOIL_DISTURBANCE_PCT,
                 RSLTRPT_GET_SU_DATA_1LINE(OP.OPENING_ID,'BGC_ZONE_CODE',                 9) AS BGC_ZONE_CODE
          FROM   OPENING                       OP,
                 CUT_BLOCK_OPEN_ADMIN          CBOA,
                 ORG_UNIT                      ORG,
                 OPENING_MAP_IMAGE             OMI,
                 RESULTS_ELECTRONIC_SUBMISSION RES,
                 SILV_IMAGE_TYPE_CODE          SCT,
                 SILV_MAP_CATEGORY_CODE        SMC
          WHERE  OP.OPENING_ID                   = :1
          AND    OP.RESULTS_SUBMISSION_ID        = RES.RESULTS_SUBMISSION_ID (+)
          AND    OMI.SILV_MAP_CATEGORY_CODE      = 'SP'
          AND    OP.GEO_DISTRICT_NO              = ORG.ORG_UNIT_NO
          AND    OP.OPENING_ID                   = CBOA.OPENING_ID
          AND    CBOA.OPENING_PRIME_LICENCE_IND  = 'Y'
          AND    OMI.OPENING_ID                  = OP.OPENING_ID
          AND    OMI.SILV_IMAGE_TYPE_CODE        = SCT.SILV_IMAGE_TYPE_CODE
          AND    OMI.SILV_MAP_CATEGORY_CODE      = SMC.SILV_MAP_CATEGORY_CODE
