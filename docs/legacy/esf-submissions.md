# Legacy RESULTS ESF submissions: reference for re-implementation

> Status: reverse-engineered from source, November 2026. This describes how the legacy system behaves, not how it should behave. Where the code is ambiguous or the repos are incomplete, this document says so. It does not guess.
>
> Repos read:
> - `nr-resultsvc` (agents, at `98d2e09`), referred to below as **SVC**.
> - `nr-results` (web app and DB DDL, at `b410143`), referred to below as **RES**.
>
> File references are relative to the repo root and prefixed `SVC:` or `RES:`. `file:line` refers to the file at the commit above.

## 0. Read this first: which PL/SQL source is authoritative

- `RES:database/ddl/**` is **not** what runs in production. It is older.
- `RES:scripts/4.33.0/database-prod/{pkg,proc,fnc,vw}` is a dump of the production schema (`DBP01.THE`, header "Generated...: 10-OCT-23"). That dump is the source of truth for PL/SQL behaviour.
- Material differences found between the two versions:
  - `RESULTS_XML_SUBMISSION`: prod adds `p_climate_based_seed_xfer_ind` (CBST) to `accumulate_plant` and `p_ext_feas_declared_ind` to `accumulate_milestone`. It also comments out the block that defaulted the opening category code.
  - `RESULTS_PROCESS_XML`: prod writes `planting_rslt.climate_based_seed_xfer_ind` and `stocking_milestone.extent_feasible_declared_ind`.
  - `RESULTS_MILESTONES`: prod adds the `p_ext_feas_declared_ind` parameter, defaulted with `NVL(...,'N')`.
  - `RESULTS_ACTIVITY_VALIDATION`: prod passes the opening category to the treated-area tolerance check, `RESULTS_IS_TRTD_AREA_IN_TOLRNC`.
  - `RESULTS_FOR_COVER_VALIDATION`: prod adds an `open_category_code LIKE 'FT%'` rule and widens the layer-code sets to include layers 3/3S/4/4S.
- Later releases (`RES:scripts/4.34.0`, `4.35.0`, `4_36_00`) change other packages. The S3 image work is in `RESULTS_MAP_IMAGE` and the `*_GUID` columns; see §11.
- **Before go-live, diff each package against the live `THE` schema.** This document cites prod-dump line numbers where the analysis used them, and `database/ddl` otherwise.
- Not in either repo, so not covered here:
  - ESF itself: the web front end, the `ESF_*` tables, XSD validation, status/audit handling and email.
  - The `esf-baseagent` and `vixb` libraries.
  - `MOF_SPATIAL_VALIDATION`, which holds the geometry fix and validate logic.
  - The `results-agent-model` jar, which provides `ca.bc.gov.mof.results.model.agent.Opening`.
  - The WebADE preference values: role names, user message texts, spatial settings.

## 1. Big picture

```
Licensee  --(XML/GML file upload)-->  ESF web app  (external; validates envelope + content against registered XSD)
                                         |  stores submission in ESF tables (ESF_SUBMISSION etc., external)
                                         |  enqueues FileMessage on Oracle AQ  RESULTS_Q   (subscriber RESULTS_AGENT)
                                         v
SVC ResultsAgent (Tomcat, WebADE task manager)  — one message = one ESF submission (1 file, N openings)
   1. WebADE permissions for submittedBy (BCEID\USER | IDIR\USER)           [fatal if fails]
   2. schema name/version check vs WebADE prefs                             [fatal]
   3. JDBC connection from the AQ session (same transaction as dequeue)
   4. role pre-check: user has any "submitter" role                         [fatal]
   5. SAX parse (NO schema validation here) -> extractors -> processors, streaming:
        SubmissionMetadataProcessor           (esf:submissionMetadata)
        ResultsSubmissionMetadataProcessor    (district code -> org unit; RESULTS_XML_SUBMISSION.USER_SUBMISSION_DATA)
        OpeningProcessor (per <rst:Opening>)  -> savepoint
             spatial validate+fix (RESULTS_SPATIAL_UTIL.validate_and_fix_geometry)
             RESULTS_XML_SUBMISSION.VALID_OPENING            (resolves/creates opening_id)
             Java security check (roles x org/client, P87, user_can_update_opening)
             RESULTS_XML_SUBMISSION.ACCUMULATE_*              (-> RESULTS_ACCUMU_*_TEMP, per element)
             mapsheet calc from BCGS 20K grid (insert/amalgamation only) -> RESULTS_PROCESS_XML.SET_MAPSHEET_INFO
             RESULTS_OPENING_VALIDATION.OPENING_VALIDATION
             RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION   (if FC polygons present)
             RESULTS_ACTIVITY_VALIDATION.ACTIVITY_VALIDATION        (if activities/disturbances present)
             RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION(p_post='Y'|'N')   -> real tables
             if error or validation-only: ROLLBACK TO SAVEPOINT
             else: init *_MAP_IMAGE rows (P), enqueue ObjectMessage to RESULTS_RENDERING_Q and RESULTS_SEA_Q
   6. ResultsStatusAgent -> ESF status message (ACC / PTL / REJ / SUB) with HTML message text
   7. return removeMessage -> esf-baseagent commits (dequeue + all DB work) or rolls back & leaves msg on queue
                                         |
           +-----------------------------+-------------------------------+
           v                                                             v
SVC RenderAgent (RESULTS_RENDERING_Q)                     SVC SEAAgent (RESULTS_SEA_Q)
  ArcGIS Server export -> JPG -> S3 (MinIO)                 POST opening GML to SEA web service
  RESULTS_MAP_IMAGE.*ImageUpdate (guid, extent)             -> OPENING_SLOPE_ASPECT_ELEVATION (RESULTS_SEA)
  *_MAP_IMAGE.xml_render_complete_ind Y/N                   audit message to ESF
```

Key file references:

| Step | Reference |
|---|---|
| Agent entry point | `SVC:source/ear/src/main/java/ca/bc/gov/mof/results/agents/resultsagent/ResultsAgent.java:178-284` |
| Extractor/processor wiring (element path to Java class) | `ResultsAgentConstants.java:22-67` |
| Per-opening orchestration | `processors/OpeningProcessor.java:59-218` |
| PL/SQL call boundary, all procedure names and parameter order | `dao/SubmissionDAO.java` |
| Call order of accumulate procedures | `dao/OpeningCOP.java:130-140` |
| Status computation and message | `agents/resultsagent/ResultsStatusAgent.java` |
| Queues (`RESULTS_Q`, `RESULTS_RENDERING_Q`, `RESULTS_SEA_Q`, `ESF_STATUS_Q`) | `SVC:playbooks/templates/JMSConfig.xml.j2` and `tasks.xml.j2`; subscribers `RESULTS_AGENT`, `RESULTS_RENDERING_AG`, `RESULTS_SEA_AGENT` |
| `RESULTS_SEA_Q` setup (`max_retries` 400, `retry_delay` 1800 s) | `SVC:source/oracle/scripts/results_create_queues.sql` |

The documented sequence is also in the package header comment at `RES:database/ddl/pkg/RESULTS_XML_SUBMISSION.PKS:1-21`.

### 1.1 What changes in the new app

| Legacy | New app |
|---|---|
| ESF web upload | React upload |
| AQ message | Spring Boot job |
| ESF tables and blob | S3 object plus our own submission table |
| PL/SQL accumulate, validate and process | Java writing directly to Oracle |

Everything between "parse" and "process" must reproduce the PL/SQL rules in §5–§10 exactly. ESF also provided several services that the new app must now own:

- XSD validation (§2.6)
- the submission id
- status lifecycle
- the submitter email/notification
- retry semantics

## 2. Submission envelope and schemas

Source files:

| File | Role |
|---|---|
| `SVC:source/schema/xsd/MOF/esf-submission.xsd` | ESF envelope (v0.6) |
| `SVC:source/schema/xsd/MOF/mof-results.xsd` | RESULTS content (`version="5"`) |
| `SVC:source/schema/xsd/MOF/mof-base.xsd` | MOF base GML types |
| `SVC:source/schema/xsd/MOF/mof-simpleTypes.xsd` | Simple types |
| `SVC:source/schema/xsd/GML-2.12/{feature,geometry,xlinks}.xsd` | OGC GML 2.1.2 |

`SVC:source/schema/schema-metadata.xml` declares `mof-results.xsd` as the base schema. `SVC:source/schema/summary.xsl` is an FTA copy and is irrelevant to RESULTS.

Namespaces:

| Prefix | URI |
|---|---|
| `esf` | `http://www.for.gov.bc.ca/schema/esf` |
| `rst` | `http://www.for.gov.bc.ca/schema/results` |
| `mof` | `http://www.for.gov.bc.ca/schema/base` |
| `gml` | `http://www.opengis.net/gml` |

All schemas use `elementFormDefault="qualified"`.

There is one submission type: a `rst:ResultsSubmission` holding 0..n `rst:Opening`. What a submission does is decided per feature by `actionCode`, plus which child features are present: definition, tenure, standards, amendment, disturbance, activity, forest cover, milestone. The submission sub-types that the PL/SQL derives (amendment, site plan, prescription, update-only, spatial-only, minor amendment, variation, correction) are in §5.

The schema name and versions the agent accepts come from the WebADE preferences `schema-name` and `schema-versions`, which are comma-separated (`ResultsAgent.java:119-120,388-409`). The values are not in the repo. The `RESULTS_PROCESS_XML` header mentions "v3 schema backward compatibility" (PT#29521).

### 2.1 ESF envelope (`esf-submission.xsd`)

| Element | Type | Card. | Notes |
|---|---|---|---|
| `esf:ESFSubmission` | ESFSubmissionType | 1 | root |
| `└ esf:submissionMetadata` | ESFSubmissionMetadataType | 1 | |
| `   ├ esf:emailAddress` | xs:anyURI | 1 | submitter email (ESF uses it for notification) |
| `   └ esf:telephoneNumber` | TelephoneNumberType | 1 | pattern `[0-9]{10}` |
| `└ esf:submissionContent` | ESFSubmissionContentType | 1 | `xs:any namespace="##other" processContents="strict"`; exactly one child, which must be `rst:ResultsSubmission` |

### 2.2 Simple types (`mof-simpleTypes.xsd`)

| Type | Restriction |
|---|---|
| AlphaNumericN (N = 1,2,3,4,5,6,7,8,10,13,25,30,50,62,120,250,255,2000,4000) | `xs:string` maxLength N |
| Alpha1 | pattern `\D` (exactly one non-digit char) |
| Alpha7 | pattern `\D{0,7}` |
| NonNegativeIntegerND (N = 1..10) | `xs:nonNegativeInteger` maxInclusive 9, 99, ... 9999999999 |
| Integer10D / Integer8D | `xs:integer` totalDigits 10 / 8 |
| Decimal3D1d | decimal totalDigits 3, fractionDigits 1 (max 99.9) |
| Decimal6D1d | decimal totalDigits 6, fractionDigits 1 (max 99999.9) |
| Decimal11D4d, Decimal13D2d | defined, unused by RESULTS |
| TelephoneNumberType | pattern `[0-9]{10}` |
| DataSourceCodeType | enum: `AirPhoto, CDMS, ForestCoverMaps, TRIM, Satellite, Survey, Unknown` |
| CaptureMethodCodeType | enum: `CoordinateGeometryWithControl, DifferentialGPS, MonoRestitution, NondifferentialGPS, OrthoPhotography, Photogrammetric, RubberSheeting, SatelliteImagery, Scanning, SketchMap, TabletDigitizing, Unknown` |
| ActionCodeType | enum: `I, U, V, A, O, M` |
| rst:SpeciesCodeType | string, minLength 1, maxLength 4 |

Action code meanings come from `SVC:.../model/xml/ActionConstants.java`:

| Code | Meaning |
|---|---|
| `I` | insert |
| `U` | update |
| `V` | approved variation |
| `A` | amend standards |
| `O` | opening amalgamation |
| `M` | minor amendment |

The PL/SQL maps these to internal codes; see `true_action_code` in §5.

### 2.3 RESULTS content (`mof-results.xsd` v5): every element

Notation: `1` = required, `0..1` = optional, `0..n` / `1..n` = repeating. Every feature (`Opening`, `OpeningDefinition`, `Standards`, `Disturbance`, `SilviculturalActivity`, `ForestCoverPolygon`, `MilestoneDeclaration`) inherits the GML feature attribute `@fid` (xs:ID, optional) and optional `gml:description`, `gml:name`, `gml:boundedBy`.

Feature collections make `gml:boundedBy` **mandatory**. These are `ResultsSubmission` and `Opening`. Its content is `gml:Box` (2 `gml:coord` or one `gml:coordinates`) or `gml:null`.

MOF features also carry optional `mof:spatialMetaData`. These are `OpeningDefinition`, `Standards`, `Disturbance`, `SilviculturalActivity` and `ForestCoverPolygon`. `MilestoneDeclaration` extends plain `gml:AbstractFeatureType` and has no spatial metadata.

**`mof:spatialMetaData`** (0..1, on spatial features)

| Element | Type | Card. |
|---|---|---|
| dataSourceCode | DataSourceCodeType (enum above) | 0..1 |
| captureMethodCode | CaptureMethodCodeType (enum above) | 0..1 |
| observationDate | xs:date | 0..1 |
| dataQualityComment | AlphaNumeric2000 | 0..1 |

**`rst:ResultsSubmission`** (root of content)

| Element | Type | Card. |
|---|---|---|
| gml:description / gml:name | string | 0..1 each |
| gml:boundedBy | Box \| null | 1 |
| submissionMetadataProperty/SubmissionMetadata | ResultsSubmissionMetadataType | 1 |
| submissionItem/Opening | OpeningType | 0..n |

**`SubmissionMetadata`** (ResultsSubmissionMetadataType)

| Element | Type | Card. | Used for |
|---|---|---|---|
| districtCode | AlphaNumeric3 | 1 | → org unit via `RESULTS_ORG_UNIT_NO_GET`; failure is fatal for the whole file |
| clientCode | AlphaNumeric8 | 1 | client number (matched against the user's WebADE clients, §12) |
| clientLocationCode | AlphaNumeric2 | 1 | client location |
| licenseeContact | AlphaNumeric50 | 1 | extracted, not passed to the DB by the agent |
| telephoneNumber | TelephoneNumberType | 1 | extracted, not passed to the DB |
| emailAddress | xs:anyURI | 1 | extracted, not passed to the DB |
| batchReferenceDate | xs:date | 1 | extracted, not passed to the DB |
| validationIndicator | xs:boolean | 1 | `true` = validate only. Everything runs, then rolls back to the savepoint (§3.3) |

**`Opening`** (OpeningType)

The opening key group is 0..1 each, in this order:

| Element | Type | Card. | Notes |
|---|---|---|---|
| openingNumberKey | | 0..1 | |
| ├ mapsheetGrid | NonNegativeInteger3D | 1 | leading zero stripped in PL/SQL (Rel 2.1) |
| ├ mapsheetLetter | Alpha1 | 1 | |
| ├ mapsheetSquare | AlphaNumeric3 | 1 | |
| ├ mapsheetQuad | NonNegativeInteger1D | 1 | |
| ├ mapsheetSubQuad | NonNegativeInteger1D | 1 | |
| └ openingNumber | AlphaNumeric4 | 1 | |
| timberMarkKey | | 0..1 | |
| ├ timberMark | AlphaNumeric6 | 1 | |
| └ cutblock | AlphaNumeric10 | 1 | |
| tenureKey | | 0..1 | |
| ├ licenceNumber | AlphaNumeric10 | 1 | |
| ├ cuttingPermitID | AlphaNumeric3 | 0..1 | |
| └ cutblock | AlphaNumeric10 | 1 | |
| openingID | Integer10D | 0..1 | |
| definedBy/OpeningDefinition | | 0..1 | |
| openingItem/(Disturbance \| SilviculturalActivity \| ForestCoverPolygon \| MilestoneDeclaration) | substitution group `_OpeningFeature` | 0..n | |

Java extraction quirk: `OpeningExtractor` holds a **single** `cutBlock` field shared by `timberMarkKey` and `tenureKey` (`extractors/OpeningExtractor.java:20-40`). If both keys are supplied, the last `cutblock` parsed wins for both.

**`OpeningDefinition`**

| Element | Type | Card. |
|---|---|---|
| extentOf | Polygon \| MultiPolygon | 0..1 |
| previousStandType | AlphaNumeric3 | 0..1 |
| previousSpecies1Code / previousSpecies2Code | SpeciesCodeType | 0..1 each |
| previousAgeClassCode / previousHeightClassCode / previousStockClassCode | AlphaNumeric1 | 0..1 each |
| previousSiteIndex | NonNegativeInteger2D | 0..1 |
| previousSiteIndexSource | AlphaNumeric1 | 0..1 |
| openingGrossArea | Decimal6D1d (ha) | 0..1 |
| maximumAllowablePermanentAccessPercentage | Decimal3D1d | 0..1 |
| sitePlanExemption | Alpha1 | 0..1 |
| openingCategoryCode | AlphaNumeric7 | **1** |
| openingLocationName | AlphaNumeric30 | 0..1 |
| licenseeID | AlphaNumeric30 | 0..1 |
| actionCode | ActionCodeType | **1** |
| tenureProperty/Tenure | | 0..n |
| ├ tenureKey (licenceNumber 1, cuttingPermitID 0..1, cutblock 1) | | 1 |
| └ primeLicenceIndicator | xs:boolean | 1 |
| standardsProperty/Standards | | 0..n |
| openingAmalgamationList | | 0..1 |
| └ OpeningAmalgamationCandidate | | 1..n |
|    ├ tenureKey | | 0..1 |
|    ├ openingID | Integer10D | 0..1 |
|    └ primaryOpeningIndicator | xs:boolean | 1 |

Java bug risk: `SubmissionDAO.accumulateAmalgs` dereferences `getTenureKey()` without a null check (`dao/SubmissionDAO.java:828-831`). A candidate identified only by `openingID` will throw a NullPointerException.

**`Standards`** (standards unit)

| Element | Type | Card. |
|---|---|---|
| extentOf | Polygon \| MultiPolygon | 0..1 |
| standardsUnitID | AlphaNumeric4 | **1** |
| netArea | Decimal6D1d | 0..1 |
| bgcZone | AlphaNumeric4 | 0..1 |
| bgcSubzone | AlphaNumeric3 | 0..1 |
| bgcVariant | AlphaNumeric1 | 0..1 |
| bgcPhase | AlphaNumeric1 | 0..1 |
| bgcSiteSeries | AlphaNumeric4 | 0..1 |
| bgcSiteType | AlphaNumeric2 | 0..1 |
| bgcSeral | AlphaNumeric4 | 0..1 |
| maximumAllowableSoilDisturbancePercentage | Decimal3D1d | 0..1 |
| standardsRegimeID | NonNegativeInteger10D | 0..1 |
| standardsAmendmentProperty/StandardsAmendment | | 0..1 |
| ├ standardsAmendmentRationale | AlphaNumeric4000 | 1 (the DB limit is 2000, error 304) |
| ├ regenObjectivesProperty/RegenObjective | | 1 |
| │  ├ regenObligationInd | xs:boolean | 1 |
| │  ├ regenOffset | NonNegativeInteger2D | 0..1 |
| │  ├ earlyOffset | NonNegativeInteger2D | 0..1 |
| │  └ lateOffset | NonNegativeInteger2D | 1 |
| └ standardLayerList | | 0..n |
|    └ StandardLayer | | 1..n |
|       ├ stockingLayerCode | AlphaNumeric2 | 0..1 |
|       ├ wellSpaced | NonNegativeInteger5D | 0..1 |
|       ├ minPrefWellSpaced | NonNegativeInteger5D | 0..1 |
|       ├ residualBasalArea | NonNegativeInteger5D | 0..1 |
|       ├ minHorizontalDistance | Decimal3D1d | 0..1 |
|       ├ minPostSpacing / maxPostSpacing | NonNegativeInteger10D | 0..1 each |
|       ├ minStockingStandard | NonNegativeInteger5D | 0..1 |
|       ├ maxConifer | NonNegativeInteger10D | 0..1 |
|       ├ heightRelativeToComp | NonNegativeInteger5D | 0..1 |
|       ├ heightRelativeToCompCode | AlphaNumeric3 | 0..1 |
|       └ standardLayerSpeciesList | | 0..n |
|          └ StandardLayerSpecies | | 1..n |
|             ├ speciesCode | AlphaNumeric8 | 0..1 |
|             ├ minHeight | Decimal3D1d | 0..1 |
|             └ preferredSpeciesInd | xs:boolean | 0..1 |

Java bug risk: `StandardsLayerSpeciesExtractor` calls `toBoolean(preferredSpeciesInd).booleanValue()`. The XSD makes the element optional, but if it is absent the call throws a NullPointerException.

**`Disturbance`**

| Element | Type | Card. |
|---|---|---|
| extentOf | Polygon \| MultiPolygon | 0..1 |
| tenureKey | | 0..1 |
| disturbanceCode | AlphaNumeric1 | 0..1 |
| silviculturalSystem | AlphaNumeric5 | 0..1 |
| silviculturalVariant | AlphaNumeric3 | 0..1 |
| silviculturalCutPhase | AlphaNumeric5 | 0..1 |
| disturbanceStartDate / disturbanceCompleteDate | xs:date | 0..1 each |
| grossArea | Decimal6D1d | 0..1 |
| harvestCompleteOnCutBlock | xs:boolean | 0..1 |
| licenseeID | AlphaNumeric30 | 0..1 |
| actionCode | ActionCodeType | **1** |

**`SilviculturalActivity`**

| Element | Type | Card. |
|---|---|---|
| extentOf | Polygon \| MultiPolygon | 0..1 |
| activityBase | AlphaNumeric2 | **1** |
| activityTechnique | AlphaNumeric2 | 0..1 |
| activityMethod | AlphaNumeric5 | 0..1 |
| objective1 / objective2 / objective3 | AlphaNumeric3 | 0..1 each |
| fundingSource | AlphaNumeric3 | 0..1 |
| fundingProject | AlphaNumeric10 | 0..1 |
| actualDateIndicator | xs:boolean | 0..1 |
| activityDate | xs:date | 0..1 |
| netAreaTreated | Decimal6D1d | 0..1 |
| activityCost | NonNegativeInteger8D | 0..1 |
| licenseeID | AlphaNumeric30 | 0..1 |
| actionCode | ActionCodeType | **1** |
| plantingStockProperty/PlantingStock | | 0..n |
| ├ seedlot-Veglot | AlphaNumeric5 | 1 |
| ├ species | SpeciesCodeType | 1 |
| ├ numberPlanted | NonNegativeInteger7D | 1 |
| ├ excessOfTransferLimit | NonNegativeInteger10D | 0..1 |
| └ climateBasedSeedTransferInd | xs:boolean | 0..1 (**defaults to `true` in Java when absent**: `extractors/PlantingStockExtractor.java`, fix #15) |

**`ForestCoverPolygon`**

| Element | Type | Card. |
|---|---|---|
| extentOf | Polygon \| MultiPolygon | 0..1 |
| standardsUnitID | AlphaNumeric4 | 0..1 |
| licenseeID | *(untyped in XSD)* | 0..1. Java also accepts the legacy v3 element `polygonStrata` as licenseeID (`ForestCoverPolygonExtractor.java`) |
| area | Decimal6D1d | 0..1 |
| referenceYear | xs:gYear | 0..1 |
| reserveTypeCode | AlphaNumeric1 | 0..1 |
| reserveObjectiveCode | AlphaNumeric3 | 0..1 |
| siteIndex | NonNegativeInteger2D | 0..1 |
| siteIndexSource | AlphaNumeric1 | 0..1 |
| treeCoverPattern | AlphaNumeric1 | 0..1 |
| re-entryYear | xs:gYear | 0..1 |
| stockingStatus / stockingType | AlphaNumeric3 | 0..1 each |
| layerList/Layer | | 0..n |
| ├ layerCode | AlphaNumeric2 | 1 |
| ├ crownClosure | NonNegativeInteger3D | 0..1 |
| ├ totalStems, totalWellSpaced, wellSpaced, freeGrowing | NonNegativeInteger6D | 0..1 each |
| ├ basalArea | NonNegativeInteger3D | 0..1 |
| ├ treeSpeciesList/TreeSpecies | | 0..n |
| │  ├ speciesCode | SpeciesCodeType | 1 |
| │  ├ speciesPercent | NonNegativeInteger3D | 0..1 |
| │  ├ averageAge | NonNegativeInteger3D | 0..1 |
| │  └ averageHeight | Decimal3D1d | 0..1 |
| └ damageAgentList/DamageAgent | | 0..n |
|    ├ damageAgentCode | AlphaNumeric3 | 1 |
|    ├ incidencePercent | NonNegativeInteger3D | 0..1 |
|    └ incidenceArea | Decimal6D1d | 0..1 |
| nonMappableComponentList/NonMappableComponent | | 0..n |
| ├ nmcId | AlphaNumeric3 | 1 |
| ├ stockingStatus | AlphaNumeric3 | 1 |
| ├ stockingType | AlphaNumeric3 | 0..1 |
| └ nmcArea | Decimal6D1d | 1 |

**`MilestoneDeclaration`**

| Element | Type | Card. |
|---|---|---|
| standardsUnitID | AlphaNumeric4 | 1 |
| milestoneType | AlphaNumeric2 | 1 |
| declarationDate | xs:date | 1 |
| comment | AlphaNumeric2000 | 0..1 |
| extentFeasibleDeclaredInd | xs:boolean | 1 |

### 2.4 Java value coercion

This matters if the new app does not validate against the XSD. Fields are copied by element local name into public String fields, with `-` stripped (`extractors/ResultsExtractor.java`). Conversion rules:

- Numbers that fail to parse become "null" (`NullConstants`). There is no error.
- Dates use `yyyy-MM-dd` via `SimpleDateFormat.parse(ParsePosition)`. Trailing text is ignored and unparseable values become null (`common/util/DateUtils.java:88`).
- Booleans: `"1"` or `"true"` (any case) is true; anything else non-blank is false.
- Element names match case-insensitively.
- Elements the extractor does not know about are silently ignored.

### 2.5 GML / spatial requirements

**Geometry types**

`extentOf` accepts `gml:Polygon` or `gml:MultiPolygon` (`mof-base.xsd` SingleOrMultiplePolygonPropertyType).

The Java GML parser (`SVC:.../extractors/GMLGeometryExtractor.java`, `ExtentOfExtractor.java`) also accepts Point, LineString, LinearRing, Box, MultiPoint, MultiLineString and MultiGeometry. The DB layer then accepts polygons only: `RESULTS_SPATIAL_UTIL.validate_polygon` requires gtype `mod 100` to be 3 or 7.

| Construct | Rule |
|---|---|
| `gml:Polygon` | 1 `outerBoundaryIs/LinearRing`, 0..n `innerBoundaryIs/LinearRing` |
| `gml:LinearRing` | ≥4 `gml:coord`, or a `gml:coordinates` string; must be closed (JTS `createLinearRing`) |
| Multi geometries (`MultiPolygon` etc.) | `@srsName` is **required** by the XSD (GML 2.1.2) |
| Primitives | `@srsName` optional |

**Coordinates**

- `gml:coordinates` is parsed as tuples separated by spaces, with values separated by commas.
- The `decimal`, `cs` and `ts` attributes are **ignored**.
- Allowed characters are `0-9 . , - space CR LF`. Anything else gives "There is an invalid character [c] with code [n]".
- `gml:coord/X,Y,Z` is also supported.
- Z is parsed but not used.

**SRS**

- The EPSG number is taken as the text after the first `:` in `@srsName`. `EPSG:42102` works. A URL form such as `http://...#42102` fails with "Invalid EPSG Code: The EPSG code '...' on line N is not a number."
- If there is no `srsName` at all, the error is "There is no coordinate system specified in the GML".
- SRID 42102 is BC Albers in the old ESRI/EPSG numbering. The new app should accept it and treat it as EPSG:3005.
- If the source SRID differs from the WebADE preference `destination-csr`, the geometry is reprojected by `ProjectionPrecisionValidationDriver.esfDrive`, which is in an external library.
- The preference value is not in the repo; it is believed to be 42102.
- Before writing to Oracle, Java swaps SRID `42102` for Oracle SRID `1000003005` (`MofSridConverter.java`). Geometries whose SRID is not 42102 at that point are passed as **null**, which means they are silently dropped (`MofSridConverter.convert`).

**Precision and validation**

- The WebADE preference `precision-model` sets the JTS PrecisionModel scale for reprojection. `spatial-validation-flag` toggles JTS validation in `esfDrive`.
- On read-back from Oracle, the PrecisionModel scale is fixed at 1000 (`ResultsSpatialUtilsDAO.PRECISION_MODEL`), which is millimetre precision.

**DB validate-and-fix**

Every non-null geometry goes through this before any accumulate call (`OpeningProcessor.validateAndFixGeometry`, `OpeningProcessor.java:423-496`):

- It calls `RESULTS_SPATIAL_UTIL.validate_and_fix_geometry(SDO_GEOMETRY)`, which in turn calls `MOF_SPATIAL_VALIDATION.VALIDATE_AND_FIX(geom, C_BCALBERS_SDO_TOLERANCE)` (`RES:database/ddl/pkg/RESULTS_SPATIAL_UTIL.PKS:809-834`).
- That function attempts to fix common problems, such as duplicate points and self-intersections caused by spikes at tolerance.
- **The fixed geometry replaces the submitted one.**
- The tolerance constant lives in the external package. A commented-out local constant gives `0.0005` m, and `clean_gaps` hard-codes 0.0005.
- On failure, the Oracle error goes through `format_error` (`RESULTS_SPATIAL_UTIL.PKS:175-213`), which maps:

| ORA code | Message |
|---|---|
| 13022 | "ORA-13367: Polygon crosses itself." |
| 13023 | "ORA-13023: Interior element intracts with exterior element." |
| 13349 | "ORA-13349: Polygon boundary crosses itself." |
| 13350 | "ORA-13350: Two or more rings of a complex polygon touch." |
| 13351 | "ORA-13351: Two or more rings of a complex polygon overlap." |
| 13366 | "ORA-13366: Invalid combination of interior/exterior rings." |
| 13367 | "ORA-13367: Wrong orientation for interior/exterior rings" |
| 13356 | "ORA-13356: Duplicate points detected." |
| other | raw text |

- The ESF message is built by Java as `"<Prefix> geometry is invalid - <error> Value: <key>"`, where Prefix is `Opening`, `Standards Unit`, `Disturbance`, `Activity` or `Forest Cover Polygon`. The value is the opening key, SU id, or ErrorKeyGenerator text, e.g. `Disturbance from 2020-01-01 to 2020-02-01`.
- These are validation errors: the opening is not processed.

**Area**

- `RESULTS_SPATIAL_UTIL.get_feature_area` = `sdo_geom.sdo_area(geom, tol) / 10000`, rounded to 4 decimals, giving hectares (`RESULTS_SPATIAL_UTIL.PKS:384-405`).
- From CR#027 (2007, `RESULTS_PROCESS_XML` header): **the attribute area is used over the spatial area in all cases. SUs never derive their area from spatial.**

**Containment checks** (used by validation packages; see §7)

These use `RESULTS_SPATIAL_UTIL.PKS:619-800`:

| Function | Checks |
|---|---|
| `valid_su_geom` | SU geometry must `RELATE 'CONTAINS+COVERS+EQUAL'` with the union of the opening geometry |
| `valid_fc_geom` | Same check, FC inside SU; reserves with `silv_reserve_code` R/W/O are excluded |
| `valid_activity_geom` | Same check, ATU inside opening |

All three return TRUE if there is no parent geometry.

**Gaps and generation**

- `generate_opening` unions FC geometries and removes interior rings smaller than `gap_area_tolerance = 50` m² (`clean_gaps`).
- `amalgamate_openings` does `sdo_union` across amalgamated openings.

**Mapsheet / opening number**

- Applies only to `actionCode` `I` or `O` with an opening geometry (`OpeningProcessor.handleMapsheetInfo`, `calc/MapsheetCalculator.java`).
- Java queries the warehouse BCGS 20K grid table (`whse_basemapping.bcgs_20k_grid`, from the preference `whse-table-bcgs-grid`) with `sdo_anyinteract`. It uses a direct JDBC connection with the `whse*` preferences.
- It picks the tile with the **largest JTS intersection area**.
- It parses `map_tile` as grid = chars 0-2, letter = char 3, square = chars 4-6.
- If no key was submitted, or the grid/letter/square differ from the submitted key, it calls `RESULTS_PROCESS_XML.SET_MAPSHEET_INFO(opening_id, grid, letter, square)`, which also assigns the opening number (§9).
- A failure adds an application error and stops this opening without a rollback call. The outer flow still never commits partial work, because the error status prevents processing.

### 2.6 Where XSD validation happens

- **The agent does not validate against the XSD.** `XmlUtils.getSAXParser(null)` turns schema validation off (`SVC:.../util/XmlUtils.java`). XSD conformance was enforced upstream by ESF, whose `submissionContent` uses `processContents="strict"`.
- **The new app must validate uploads against these XSDs itself**, then apply the Java coercions in §2.4 to the values.
- Schema failures in ESF never reached RESULTS. Their message text and format come from ESF and are not in these repos.

## 3. End-to-end flow, statuses and error semantics

### 3.1 Agent steps and what is fatal

Referenced from `ResultsAgent.handleMessage`, `ResultsAgent.java:223-284`. Errors are collected in `ResultsErrorReporter` (one top-level reporter, plus one sub-reporter per processed object) in four categories:

| Category | Produced by | Effect |
|---|---|---|
| GML validator errors | `ExtentOfExtractor` / `GMLGeometryExtractor` | Opening not processed, unless `validationIndicator=true`, in which case DB validation still runs to collect more errors (`OpeningProcessor.java:73-85`) |
| Validation errors | spatial validate-and-fix; the three `*_VALIDATION` packages (cursor of messages) | Rollback to savepoint, opening rejected |
| Application processing errors, non-recoverable | missing org unit, `USER_SUBMISSION_DATA` failure, any accumulate procedure returning an error string, `PROCESS_XML_SUBMISSION` cursor rows, security failure | Opening (or file) rejected, rollback to savepoint |
| Application processing errors, recoverable | any `SQLException` (`DAOBase.handleException` sets recoverable=true), savepoint create/rollback failures, ESF status send failure | Status `SUB`; **message left on the queue** and redelivered by AQ; admin notified (`NOTIFY_ADMIN`) |

Pre-parse steps are fatal for the whole file:

1. WebADE permission lookup. `submittedBy` is `DIRECTORY\ACCOUNT`, upper-cased.
2. Schema name and version.
3. Database connection.
4. Role pre-check (`ResultsSecurityManager.checkPreParseSecurity`): the user must hold at least one `submitter-role`, in any organisation.

Submission id `0` is the internal "RESULTS Opening Spatial Conversion" (ROSC) path. It skips the security, `USER_SUBMISSION_DATA` and accumulate steps. Only geometry is processed, and an opening is ignored if it already has non-ROSC spatial (`RESULTS_MAP_IMAGE.CheckLicenceeSpatial`). The new app can drop this path unless conversions are still needed.

`ResultsSubmissionMetadataProcessor` handles the metadata (`processors/ResultsSubmissionMetadataProcessor.java`):

- It must be parsed **before** any `Opening`. That holds because of element order.
- `districtCode` → `RESULTS_ORG_UNIT_NO_GET`. On failure it adds messages `error-orgUnit` and `error-submission-start` and stops all further processing (`continueProcessing=false`).

### 3.2 Per-opening transaction model

Each opening is processed independently inside **one** database transaction for the whole file:

- `RESULTS_TRANSACTION.SAVEPOINT_CREATE` runs before each opening, and `SAVEPOINT_ROLLBACK` runs on any error (`dao/TransactionDAO.java`).
- A good opening stays applied even if a later opening in the same file fails. That gives status `PTL` (partial).
- The commit happens once, after the whole file, done by `esf-baseagent` when `receiveMessage` returns true. The AQ dequeue and the DB work commit atomically.
- If any recoverable error occurs, the whole transaction is rolled back and the message is retried. **Retries re-run the whole file.**

The new app needs the same model: a transaction per file, a savepoint per opening, partial acceptance, and an all-or-nothing retry for infrastructure errors.

### 3.3 Validation-only submissions (`validationIndicator=true`)

The full pipeline runs, including `PROCESS_XML_SUBMISSION` with `p_post='N'`. The opening is then always rolled back to its savepoint, and no render or SEA messages are sent (`OpeningProcessor.java:181-190`). Success message key: `opening-validation-success`. **However, see §10: as coded, `PROCESS_XML_SUBMISSION('N')` always returns error 316, so in practice a validation-only run reports a processing failure.**

### 3.4 Submission statuses (sent to ESF)

These are sent by `ResultsStatusAgent.getSubmissionStatus` (`ResultsStatusAgent.java:268-289`), with codes from `ResultsAgentConstants.java:9-16`:

| Code | ESF text | When |
|---|---|---|
| `SUB` | Submitted | initial state (ESF); re-sent when a recoverable error occurs (will retry) |
| `PRO` | InProgress | defined, not sent by RESULTS |
| `ACC` | Accepted | no errors anywhere |
| `PTL` | Partial | errors, and at least one `Opening` sub-reporter had none |
| `REJ` | Rejected | errors, and every `Opening` failed. Also used for file-level fatal errors, because then no opening succeeded |

Notification flags on the status message:

| Flag | When |
|---|---|
| `NOTIFY_ADMIN` | any recoverable error |
| `NOTIFY_NOW` | ACC, REJ or PTL |
| `NOTIFY_REGULAR` | otherwise |

ESF turns these into the email to the submitter at `esf:emailAddress`; see §13.

### 3.5 Status message text

Built in `ResultsStatusAgent.buildStatusMessage` (`ResultsStatusAgent.java:156-264`):

```
Outcome of submission: <id>:
<per opening>
Opening ID: <id> / OPN #: <grid><letter> <square> <quad>.<subquad>-<number> / Lic: <lic> CP: <cp> Blk: <blk> / TM: <tm> Blk: <blk>
<text of WebADE message key>      e.g. opening-processing-success | opening-validation-success |
                                  opening-validation-failure | opening-gml-failure |
                                  opening-processing-failure-recoverable | opening-processing-failure-nonrecoverable
<GML errors...>
<validation errors...>          (DB messages, '%helpURL:...:[N]% text')
<application errors...>         (message key looked up in WebADE 'messages' preference set; raw text if not a key)
```

- Newlines become `<BR>`.
- Each `%helpURL:<page>:<label>%` token becomes `<a target="_blank" href="{help-url}<page>">label</a> ` when `enable-help-url-replacement` is true (`HelpUrlProcessor.java`).
- DB messages are formatted by `RESULTS_XML_ERRORS.get_formatted_esf_message` as `%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_<N>.htm:[<N>]% <error_out_string>`.
- Messages longer than 2000 chars are chopped on `<BR>` and sent as several status messages, with the status code only on the last one.

The message-key texts (`messages` preference set, keys listed in `ResultsAgentConstants.MessageKeys`) are **not in the repo**. Get them from the WebADE `PREFERENCE` table, `APPLICATION_ACRONYM='RESULTSVC'`, `PREFERENCE_SET_NAME='messages'`:

`opening-validation-success`, `opening-processing-success`, `opening-validation-failure`, `opening-processing-failure-recoverable`, `opening-processing-failure-nonrecoverable`, `opening-gml-failure`, `error-connection-db`, `error-connection-queues`, `error-user`, `error-user-invalid`, `error-orgUnit`, `error-submission-start`, `error-security-milestones`, `error-security-roles`, `error-parse`, `error-schema-name`, `error-schema-version`

Hard-coded Java messages:

- "Cannot process security without an Opening Id"
- "RESULTSSecurityManager: there are no webade permissions for the user."
- "handleMapsheetInfo failed: <ex>"
- "Unable to send message to rendering agent."
- "Unable to send ESF Status message: ..."
- "<Prefix> geometry is invalid - ... Value: ..."
- the GML parser messages in §2.5:
  - "Invalid coordinate specified (v) at line N!"
  - "Error parsing coordinate points at line N! ..."
  - "Error constructing a LinearRing/Polygon/LineString/Point at line N! ..."
  - "Expected 2 coordinates for the GML Box ..."
  - "Error constructing a Box! ..."
  - "Error building final Geometry! ..."
  - "Error while validating/reprojecting/applying precision to geometry: ..."


## 4. What is stored about each submission

| Store | Owner | Contents | Reference |
|---|---|---|---|
| ESF submission tables (`ESF_SUBMISSION`, `ESF_MESSAGE`, status and audit history, the original file) | ESF (external) | Original XML file, submitter, timestamps, ESF status (`SUB`/`ACC`/`PTL`/`REJ`), the HTML status message text and audit messages from the agents | Not in these repos. The agent only receives a `FileMessage` with: submissionId, submittedBy, sentTimeStamp, originalFilename, schemaName/Version, and a temp file path (`ResultsAgent.createDocument`, `ResultsAgent.java:308-368`; temp dir `/apps_data/datafiles/RESULTSVC/ResultsAgent/temp/`) |
| `RESULTS_ELECTRONIC_SUBMISSION` | RESULTS | One row per ESF submission id that posted at least one opening: `results_submission_id` (= ESF id; **no sequence**), `submission_timestamp`, `submitted_by`, `org_unit_no` (district), `client_number`, `client_locn_code`, `user_filename`, plus audit columns. Insert-once | §9 C.3 (`RESULTS_PROCESS_XML.process_user_data`). Read by the inbox search (`RES:database/ddl/pkg/RESULTS_201_INBOX_SRCH.PKS`) and the map packages |
| `RESULTS_SUBMISSION_ID` on business rows | RESULTS | The ESF id is stamped on rows created or changed by the submission. These include `OPENING`, `ACTIVITY_TREATMENT_UNIT`, `FOREST_COVER`, `STOCKING_STANDARD_UNIT`, `STOCKING_MILESTONE`, the event and history tables, and others; see §9. Openings created by the ROSC conversion carry id `0` | 658 references across the DDL |
| Temp (staging) tables, session-scoped and cleared by `RESULTS_XML_SUBMISSION.clear_temp_tables` at the start of each opening | RESULTS | `RESULTS_XML_SUBMISSION_TEMP` (user and submission context), `RESULTS_TOMBSTONE_TEMP`, `RESULTS_ACCUMU_{OPENING,TENURE,AMALG,STANDARDS,LAYER,SPECIES,POLYGON,NONMAP,SILVIC,PLANT,DAMAGE,MILESTONE}_TEMP`, `RESULTS_XML_GEOMETRY_TEMP`, `RESULTS_VRIMS_OID_TEMP` | §5, §6 |
| Error lists | RESULTS | `RESULTS_VAL_XML_SUBS_TEMP(errors)`: validation errors, returned by the `*_VALIDATION` packages. `RESULTS_PRO_XML_SUBS_TEMP(errors)`: accumulate and processing errors. Both are **temporary**; nothing is persisted after the transaction. The only persistent copy of the error text is the ESF status message | `RES:database/ddl/pkg/RESULTS_XML_ERRORS.PKS` |
| Error catalogue | RESULTS | `RESULTS_ERROR_REFERENCE(results_error_reference_id, error_in_string, error_out_string)` | Appendix A |
| Audit and history | RESULTS | `RESULTS_AUDIT_EVENT` and audit detail (codes such as `ES`, `UPD`), `OPENING_AMENDMENT_HISTORY`, `*_HIST` and `*_ARCHIVE` tables for standards and forest cover, `STOCKING_EVENT_HISTORY` | §9 C.11 |
| Map images | RESULTS + S3 | `OPENING_MAP_IMAGE`, `ACTIVITY_TU_MAP_IMAGE`, `FOREST_COVER_MAP_IMAGE`: render status (`spatial_load_ind`, `xml_render_complete_ind` P/Y/N), extent, and a GUID pointing to the S3 object | §11 |
| Slope/aspect/elevation | RESULTS | `OPENING_SLOPE_ASPECT_ELEVATION` | §11.3 |

**Implication for the new app**

Today the original XML is kept only by ESF, and RESULTS keeps no durable record of rejected submissions or of their error lists. The new app replaces ESF, so it must persist all of the following:

- the uploaded file, in S3;
- a submission record with id, user, client, district, file name, timestamps, status, and validation-only flag;
- the per-opening outcome and error list.

It must also keep writing `RESULTS_ELECTRONIC_SUBMISSION` and `results_submission_id` exactly as today, because existing RESULTS screens and reports read them.

The submission id should come from a dedicated sequence. It must not collide with existing ESF ids already present in `RESULTS_ELECTRONIC_SUBMISSION`, and the value `0` is reserved for ROSC.

## 5. Submission context, opening resolution, and opening/tenure/amalgamation accumulation (`RESULTS_XML_SUBMISSION`, part 1)

### RESULTS_XML_SUBMISSION, part 1: submission context, opening resolution, opening/tenure/amalgamation accumulation

#### Sources and line-number conventions

- **Authoritative source**: the production dump `nr-results/scripts/4.33.0/database-prod/` (DBP01, generated 10-OCT-23). Abbreviated below as **PROD**:
  - `PROD/pkg/RESULTS_XML_SUBMISSION.PKS` (abbr. **XS**)
  - `PROD/pkg/RESULTS_TOMBSTONE.PKS` (**TS**)
  - `PROD/pkg/RESULTS_XML_ERRORS.PKS` (**XE**)
  - `PROD/proc/RESULTS_TENURE_VALIDATION.PRC` (**TV**)
  - `PROD/pkg/RESULTS_CONSTANTS.PKS`, `PROD/pkg/RESULTS_OPENING.PKS`, `PROD/fnc/RESULTS_GET_TIMBER_MARK.FNC`
- **Older source**: `nr-results/database/ddl/...` (**DDL**). Apart from the dump header, the PROD and DDL files differ only as described in "PROD vs DDL differences" below. The line offsets are fixed:
  - XS: PROD = DDL + 14 in the package body. In the spec, PROD = DDL + 10 up to line 325 and +11/+12 after that.
  - TS and XE: PROD = DDL + 12 in the body.
  - TV and RESULTS_GET_TIMBER_MARK: PROD = DDL + 9.
- **Error text**: comes from `nr-results/database/dml/RESULTS_ADD_ERROR_REFERENCE.sql` (**ERR**). I checked the newer DML (`scripts/4.27.0/00/dml/RESULTS_ERROR_REFERENCE.INSERT.sql`, `...UPDATE.sql`, `scripts/4.28.0/00/dml/RESULTS_ERROR_REFERENCE_UPDATE.sql`). It touches only IDs 2, 44, 62, 63, 106, 142, 150, 242, 275, 304, 332 and 333, so none of the messages in this fragment change.
- **Java caller**: `nr-resultsvc/source/ear/src/main/java/ca/bc/gov/mof/results/dao/SubmissionDAO.java` (**DAO**) and `.../dao/OpeningCOP.java` (**COP**).
- PROD files have CRLF line endings and long runs of trailing blanks. The line numbers below count physical lines.

#### PROD vs DDL differences (in scope)

1. **The opening-category default is commented out in PROD.** In `accumulate_opening`, DDL 1252-1269 defaulted `open_category_code` to `FTSBF`/`FTML` or copied the submitted value. In PROD the whole block, including the `ELSE v_open_category_code := p_open_category_code` branch, is inside `/* ... */` (XS 1266-1283). `v_open_category_code` is therefore always NULL, and the insert writes `UPPER(v_open_category_code)` = **NULL** (XS 1339). **In production the submitted `OpeningCategory` is discarded.**
   - Downstream effects in PROD, outside my scope but checked:
     - `RESULTS_OPENING_VALIDATION` validates the category only when it is not null (`PROD/pkg/RESULTS_OPENING_VALIDATION.PKS:525-534`, error 57), so that check never fires.
     - `RESULTS_PROCESS_XML` inserts new openings with `NVL(opening_rec.open_category_code,'FTML')` (`PROD/pkg/RESULTS_PROCESS_XML.PKS:1892`), so every ESF-created opening becomes `FTML`.
     - The "spatial only" detector requires `t.open_category_code IS NULL` (`RESULTS_OPENING_VALIDATION.PKS:1535`), which is now always true.
   - **Decide deliberately whether to reproduce this.**
2. The PROD spec and body add `p_climate_based_seed_xfer_ind` to `accumulate_plant` (XS 336, 2638, 2674, 2681) and `p_ext_feas_declared_ind` to `accumulate_milestone` (XS 405, 3158, 3210, 3219). Both procedures are outside this fragment.
3. TS, XE, TV, RESULTS_CONSTANTS, RESULTS_OPENING and RESULTS_GET_TIMBER_MARK are logically identical between PROD and DDL.

#### Package state (session globals)

These globals carry state between calls, so a Spring port must keep equivalent per-submission context.

| Variable | Set by | Used by |
|---|---|---|
| `g_opening_action_code` | `accumulate_opening` (XS 1377) | other accumulate procedures |
| `g_date_processed` = SYSDATE | `user_submission_data` (XS 878) | geometry rows |
| `g_results_submission_id` | `user_submission_data` (XS 879) | geometry rows. `accumulate_opening` writes this global, not its own `p_results_submission_id` parameter, into `results_xml_geometry_temp` (XS 1370) |

Declarations: XS 421-423.

#### Call order used by the Java agent

1. `startSubmission` calls `USER_SUBMISSION_DATA` (DAO 95-125).
2. `OpeningCOP.validate` calls `VALID_OPENING` (COP 49-59, DAO 219-307).
3. `accumulateOpeningDef` calls, in this order (COP 150-173):
   - `ACCUMULATE_OPENING` (COP 156)
   - `ACCUMULATE_TENURE` for each tenure (COP 163)
   - `ACCUMULATE_STANDARDS` …
   - `ACCUMULATE_AMALG` for each candidate (COP 170)

   This happens only when an `OpeningDefinition` is present.

`ACCUMULATE_OPENING` therefore runs **before** any tenure rows exist. In DDL, the small-business default cursor (which reads `results_accumu_tenure_temp`) could never find a row, so DDL would always have defaulted to `FTML`. The point is moot in PROD (difference 1).

#### Fatal vs warning: how errors stop processing

- Every procedure in this fragment writes errors to **`RESULTS_PRO_XML_SUBS_TEMP(ERRORS)`**, not to `RESULTS_VAL_XML_SUBS_TEMP`. The writers are:
  - local `insert_xml_errors` (XS 707-733), which inserts raw text
  - local `insert_errors` (XS 742-781), which looks up the message key
  - `results_xml_errors.insert_xml_pro_errors` (XE 257-296), which looks up by number
- `return_errors` (XS 662-698) concatenates **every** row of `RESULTS_PRO_XML_SUBS_TEMP` with `;` into `p_error_message`.
- The Java wrapper `executePangaeaProc` / `checkForPangaeaErrors` (DAO 1033-1053) throws `DAOException(errorMsg)` whenever the last OUT parameter is non-null. The submission is aborted at that call.
- **Every error in this fragment is therefore fatal.** There are no warnings here.
- Within `valid_opening`, processing continues after the first two checks (#1, #2). Later checks can append more rows, and the final `p_error_message` contains all of them joined by `;`.

**Message format.**
- `insert_errors(key)` takes the substring before the first `:` and calls `results_xml_errors.get_formatted_esf_message(<string>)` (XS 753-755, XE 197-215). That function returns:
  `'%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_'||N||'.htm:['||N||']% '||error_out_string`
- **Gotcha:** on an unknown key it returns `'NO_DATA_FOUND for Error Number:<key>'`, and on a duplicated key (TOO_MANY_ROWS) it returns `'EXCEPTION for Error Number:<key>'` (XE 210-213). It never returns NULL, so the `NVL(v_error_string, p_error_message)` fallback at XS 766 is dead code.
- Text after the `:` in tombstone messages is discarded. For example, the NRF detail such as "Opening ID" never reaches the user.
- `v_package_name` in `valid_opening` is declared but never assigned (XS 940), so nothing is ever appended to the message.

#### Action codes (`RESULTS_CONSTANTS`, PROD 51-57)

| Code | Meaning |
|---|---|
| `I` | Insert |
| `O` | Amalgamation (`C_OPEN_ACTION_AMALG`) |
| `U` | Update |
| `C` | Correction (never submitted directly; derived) |
| `V` | Variation |
| `A` | Major amendment |
| `M` | Minor amendment |

#### Helper functions (submission-type determination)

##### `forest_cover_submitted` (spec XS 94; body XS 430-441)
- Returns TRUE when `COUNT(*) FROM results_accumu_polygon_temp > 0`.
- Caller: `RESULTS_MILESTONES` (PROD 468).

##### `su_has_polygon(p_stocking_standard_unit_id)` (spec XS 90; body XS 541-575)
- Loops over `results_accumu_polygon_temp fc LEFT JOIN results_xml_geometry_temp geom ON forest_cover_id`, filtered to `fc.stocking_standard_unit_id = p_id`.
- Returns TRUE if `fc.stocking_standard_unit_id IS NOT NULL`. Otherwise it tries `results_spatial_util.calculate_su(geom, opening_id, TRUE/FALSE)`.
- In PROD, `calculate_su` always returns NULL (`PROD/pkg/RESULTS_SPATIAL_UTIL.PKS:544-559`, "feature rolled back"). The function therefore reduces to: *at least one submitted polygon row carries this SU id*.
- The join is effectively redundant, because the WHERE clause already forces a non-null SU id.
- Caller: `RESULTS_MILESTONES` (PROD 466), for FG/NR declarations (error 273, outside scope).

##### `intention_is_update_only(p_opening_id, p_action_code)` (spec XS 97; body XS 460-530)
- `p_action_code` is unused.
- Returns TRUE ("update only, not full replace"; schema v3 compatibility) only if all three conditions hold:
  1. No row in `results_accumu_standards_temp` has any of `max_allow_soil_disturbance_pct`, `standards_regime_id`, `regen_delay_offset_yrs`, `regen_obligation_ind`, `early_offset_yrs`, `late_offset_yrs` or `amendment_rationale_comment` non-null (cursor `c_su`, XS 468-478, test XS 503).
  2. `results_accumu_stock_layer` is empty (`c_layers`, XS 480-483, test XS 514).
  3. Every `results_accumu_standards_temp.stocking_standard_unit_id` already exists in `stocking_standard_unit` for the opening, i.e. there are no new SUs (`c_add`, XS 485-491, test XS 526).
     - **Gotcha:** this uses `NOT IN (subquery)`. If any existing SU row had a NULL id, the result would be unknown and the count 0. The PK makes this unlikely.
- It reads temp tables, so it is meaningful only after the standards and layers have been accumulated.

##### `is_site_plan_amendment(p_opening_id, p_action_code)` (spec XS 102; body XS 587-596)
- `p_action_code = 'A' AND results_opening.is_site_plan(p_opening_id)`.

##### `is_prescription_amendment(p_opening_id, p_action_code)` (spec XS 107; body XS 608-617)
- `p_action_code = 'A' AND NOT results_opening.is_site_plan(p_opening_id)`.
- The comment at XS 614 wrongly says "Opening is Site Plan".

`results_opening.is_site_plan` (`PROD/pkg/RESULTS_OPENING.PKS:185`, DDL body 173-198):
- Reads the **existing DB** `stocking_standard_unit` rows for the opening, not the submission.
- Returns TRUE if `COUNT(*) > 0 AND COUNT(standards_regime_id) > 0`, i.e. at least one SU and at least one SU with a regime.
- For a brand-new opening (no SUs in the DB) it is always FALSE.

##### `true_action_code(p_opening_id, p_submitted_action_code)` (spec XS 112; body XS 629-654)
- Returns the submitted code unchanged unless it is `U`. For `U`:
  - If `is_site_plan(opening)`, return **`V`** (Variation; XS 641).
  - Otherwise, if `intention_is_update_only`, return **`M`** (Minor amendment; XS 645).
  - Otherwise return **`C`** (Correction; XS 648).
- Callers:
  - `RESULTS_PROCESS_XML` (PROD 893)
  - `RESULTS_STANDARDS` (PROD 1203)
  - `RESULTS_DIST_RECORD_COUNT.FNC` (DDL fnc:49)
- In `RESULTS_PROCESS_XML`, the "spatial-only" decision is made separately by `results_opening_validation.standard_spatial_only` (PROD 896), which is outside this scope.
- **Inconsistency:** `RESULTS_PROCESS_XML` (PROD ~930-945) maps a Site Plan `U` to audit action `UPD`, per a 2016 comment, while `true_action_code` still returns `V` for it.

#### `return_errors(p_error_message OUT)` (spec XS 410; body XS 662-698)
- Builds `p_error_message` = all `RESULTS_PRO_XML_SUBS_TEMP.ERRORS` joined with `;`. The row order is unspecified because there is no ORDER BY.
- On an exception it inserts `'An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.RETURN_ERRORS package/procedure'`, and in that case `p_error_message` stays NULL (XS 686-697).
- **Risk:** in that case Java would see "no error".

#### `insert_errors(p_error_message IN OUT, p_package_name DEFAULT NULL)` (private; XS 742-781)
- Inserts `get_formatted_esf_message(substr-before-':')`, followed by `' '||p_package_name` if one is given, into `RESULTS_PRO_XML_SUBS_TEMP`.
- On failure it inserts the SQLERRM text and calls `return_errors`.

#### `insert_xml_errors(p_error_message IN OUT)` (private; XS 707-733)
- Inserts the raw text into `RESULTS_PRO_XML_SUBS_TEMP`. It is used for unexpected-exception messages.

#### `clear_temp_tables` (spec XS 413; body XS 788-828)
- DELETEs, in this order:
  1. `results_accumu_opening_temp`
  2. `results_accumu_tenure_temp`
  3. `results_accumu_standards_temp`
  4. `results_accumu_stock_layer`
  5. `results_accumu_stock_lyr_spp`
  6. `results_accumu_polygon_temp`
  7. `results_accumu_nonmap_temp`
  8. `results_accumu_layer_temp`
  9. `results_accumu_species_temp`
  10. `results_accumu_damage_temp`
  11. `results_accumu_milestone_temp`
  12. `results_accumu_plant_temp`
  13. `results_accumu_silvic_temp`
  14. `results_val_xml_subs_temp`
  15. `results_pro_xml_subs_temp`
  16. `results_tombstone_temp`
  17. `results_accumu_amalg_temp`
  18. `results_xml_geometry_temp`
- It does **not** clear `results_xml_submission_temp`.
- It is called at the start of `valid_opening` (XS 965), so each opening in a file starts with clean temp tables.

#### `user_submission_data` (spec XS 117-126; body XS 836-891)

**Signature and Java mapping (DAO 95-125).**

| Parameter | Value supplied by Java |
|---|---|
| `p_results_submission_id` | submission id |
| `p_submitted_by` | user id |
| `p_client_number` | the submitting user's client number (NULL for ministry users) |
| `p_client_locn_code` | client location |
| `p_admin_district_no` | `orgUnit`, the document's district |
| `p_submission_timestamp` | `dateSent` |
| `p_user_filename` | file path |
| `p_user_authority` | **hard-coded `"AC"`** (DAO 116) |
| `p_error_message` | OUT |

**Behaviour.**
- `DELETE FROM results_xml_submission_temp` (XS 853).
- Inserts one row (XS 857-875):

| Column | Value |
|---|---|
| `results_submission_id` | `p_results_submission_id` |
| `user_is_ministry_ind` | **`DECODE(p_client_number, NULL, 'Y', 'N')`**, i.e. ministry if no client number |
| `submission_timestamp` | `p_submission_timestamp` |
| `submitted_by` | `p_submitted_by` |
| `user_filename` | `p_user_filename` |
| `client_number` | `p_client_number` |
| `client_locn_code` | `p_client_locn_code` |
| `admin_district_no` | `p_admin_district_no` |
| `user_authority` | `p_user_authority` |

- Sets `g_date_processed := SYSDATE` and `g_results_submission_id` (XS 878-879).
- `user_client_number` and `user_client_locn_code` are filled in later by `valid_opening`, using an UPDATE without a WHERE clause (XS 960-962; the comment calls it an "interim measure for 3.4").
- **Authorization:** this procedure performs **none**. Authorization happens inside `valid_opening` → `RESULTS_TOMBSTONE.GET` (see below).
- Error: any exception is fatal. It produces `'An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.USER_SUBMISSION_DATA procedure'` (XS 881-890).
- Note: `user_is_ministry_ind` here is derived from the client number. The tombstone derives it differently, from the user org unit (TS 591-595). A BCTS user, who has both a client number and an org unit, is `N` here but `Y` in the tombstone.

#### `valid_opening` (spec XS 128-149; body XS 900-1189)

**Parameters and XML sources (DAO 219-307).**

| Parameter | Source |
|---|---|
| `p_opening_id` IN OUT | `OpeningId` from the XML if present; otherwise passed NULL, and the resolved id is read back (DAO 296-298) |
| `p_mapsheet_grid`, `_letter`, `_square`, `_quad`, `_subquad`, `p_opening_number` | `OpeningNumberKey` |
| `p_timber_mark`, `p_tm_cut_block_id` | `TimberMarkKey` (mark, cut block) |
| `p_cut_block_id`, `p_forest_file_id`, `p_cutting_permit_id` | `TenureKey` |
| `p_admin_district_no` | the document's (submission) district org unit |
| `p_client_number` | user's client number |
| `p_action_code` | `OpeningDefinition/ActionCode`. NULL if there is no OpeningDefinition, in which case none of the action-specific branches match |
| `p_submitted_by` | user |
| `p_user_is_ministry_ind` | **always NULL** (DAO 283) |
| `p_user_client_number` | user's client number (the same value again) |
| `p_user_client_locn_code` | user's client location |
| `p_user_org_unit_no` | user's default org unit, or NULL for licensee users (DAO 288-292) |

##### Steps

**1. Record user info and clear temp tables.**
- `UPDATE results_xml_submission_temp SET user_client_number, user_client_locn_code` (XS 960-962).
- Then `clear_temp_tables` (XS 965).

**2. Planning-status check (rule 1; XS 970-999).**
- Applies only if **both** `p_cut_block_id` and `p_forest_file_id` (the TenureKey values) are not null.
- Counts `cut_block_open_admin cboa JOIN cut_block cb ON cb.cb_skey = cboa.cb_skey` where:
  - `cboa.cut_block_id = p_cut_block_id`
  - `cboa.forest_file_id = p_forest_file_id`
  - `cutting_permit_id = p_cutting_permit_id`, or `NVL(cutting_permit_id,' ') = ' '` when no CP was submitted
  - `cb.block_status_st IN ('PD','PL','PE','PP')`
- The raw values are compared **without UPPER()**, so the check is case-sensitive.
- It applies to **every action code**, not just inserts, despite the comment.

**3. Cut-block consistency (rule 2; XS 1002-1008).**
- Error when both block ids are present and `UPPER(p_tm_cut_block_id) <> UPPER(p_cut_block_id)`.

**4. Build tombstone keys (XS 1010-1048).**

| Key | Derivation |
|---|---|
| `v_opening_number_1` | `LPAD(p_mapsheet_grid,3,' ') \|\| UPPER(p_mapsheet_letter)`, only if the grid is not null. **The leading zero is NOT stripped here**, whereas `accumulate_opening` strips it (XS 1287). If Java passes `"092"`, the tombstone compares `'092'` with the stored `' 92'` and does not match. Verify whether Java normalises. |
| `v_opening_number_2` | `p_mapsheet_square`, raw. The tombstone LPADs it to 3 with `'0'`. |
| `v_opening_number_3` | `quad\|\|'.'\|\|subquad`, only if **both** are present |
| `v_opening_number_4` | `LPAD(UPPER(TRIM(leading '0' from TRIM(p_opening_number))),4,' ')` |
| `v_opening_id` | `TO_CHAR(p_opening_id)` |
| `v_timber_mark` | `UPPER(p_timber_mark)` |
| `v_cut_block_id` | `UPPER(tm block)` if only the TM block is given; `UPPER(tenure block)` if only the tenure block is given. **If both are given (even if equal), `v_cut_block_id` stays NULL** (XS 1032-1038). |
| `v_forest_file_id` | `UPPER(p_forest_file_id)` |
| `v_cutting_permit_id` | `NVL(UPPER(cp),' ')` when a licence is present, otherwise `UPPER(cp)` |

- **Gotcha (both block ids given):** with `v_cut_block_id` NULL, a submission identified by licence plus block falls through to tombstone criterion 6 (licence + CP, with CP defaulting to `' '`). The search then filters on `opening_prime_licence_ind='Y'` without the block. It can match a different opening of the same licence/CP or return "too many".

**5. Call the tombstone (XS 1053-1092).**
- Calls `results_tombstone.mainline('GETXML', …)`.
- **All "old" values are NULL**, and `P_NEW_ORG_UNIT_NO` is NULL, so there is no org filter.
- Arguments passed:
  - `P_NEW_CLIENT_NUMBER` = the user's client number
  - `P_NEW_CLIENT_LOCN_CODE` = NULL, so the client search path is never used
  - `P_NEW_OPENING_NUMBER_1..4`, `P_NEW_OPENING_ID`, `P_NEW_FOREST_FILE_ID`, `P_NEW_CUTTING_PERMIT_ID`, `P_NEW_TIMBER_MARK`, `P_NEW_CUT_BLOCK_ID`
  - the user context parameters
- Outputs read back:
  - `v_org_unit_no`, the opening's `admin_district_no` (via `P_NEW_ORG_UNIT_NO`)
  - `v_opening_id`
  - `v_error_message`
- See "Tombstone lookup" below.

**6. Opening status (XS 1095-1105).**
- If `v_opening_id` is not null: `SELECT opening_status_code FROM opening`. NO_DATA_FOUND leaves it NULL.

**7. Decision ladder (first match wins; XS 1108-1155).**

| Order | Condition | Result |
|---|---|---|
| a | tombstone error AND action = `U` | error (tombstone key) |
| b | opening found AND status = `RET` | error 330 |
| c | opening found AND status = `AMG` | error 331 |
| d | action = `I` AND `v_opening_id` not null | error 42 |
| e | action IN (`I`,`O`) AND `v_opening_id` null AND tombstone key = `results.web.usr.database.no.records.found` | **new opening: `v_opening_id := o_seq.NEXTVAL`** |
| f | action = `O` AND `p_opening_id` (submitted) is null AND `v_opening_id` not null (an existing opening was found via block keys and the user has access) | **new opening id from `o_seq.NEXTVAL`**. The identified block is only a locator. |
| g | any other tombstone error | error (tombstone key) |

- **Gotcha (insert with a non-existent OpeningId):** if the tombstone does not find the opening, `P_NEW_OPENING_ID` is not cleared on the exception path. `v_opening_id` keeps the submitted value, so rule (d) fires: "already exists" (misleading).
- **Gotcha (amalgamation with an existing OpeningId):** action `O` with an existing `p_opening_id` matches no branch. The existing id is used.

**8. Org check (rule 7; XS 1158-1171).**
- Applies when `v_opening_id` is not null and `v_org_unit_no != p_admin_district_no`.
- Error 245 via `insert_xml_pro_errors(245, ' Value: Opening Org: '||sil_get_org_unit_code(v_org_unit_no)||' Submitted Org: '||sil_get_org_unit_code(p_admin_district_no))`.
- `sil_get_org_unit_code` is not in this repository; it is an external function, presumably ORG_UNIT_NO → ORG_UNIT_CODE.
- For new ids from (e), `v_org_unit_no` is NULL. `NULL != x` is not TRUE, so no check is made.
- Otherwise `p_opening_id := TO_NUMBER(v_opening_id)`. This also happens after errors (a)-(d)/(g), but Java throws anyway.

##### Tombstone lookup (`RESULTS_TOMBSTONE.GET`, TS 397-1541; `MAINLINE` TS 1552-1650)

**User type.** If `p_user_is_ministry_ind IS NULL` and `p_user_org_unit_no IS NOT NULL`, the user is treated as ministry: `p_user_is_ministry_ind := 'Y'` (TS 591-595). For ESF this means *the user has a default org unit*.

**Search criteria.** The first set present decides the search (TS 598-630):
1. opening id
2. all four opening-number parts (grid+letter, square, quad.subquad, number)
3. licensee opening id + client + location (never used by ESF)
4. timber mark + block
5. licence + block
6. licence + CP

If none of these is present, the result is `results.web.tombstone.minimum.criteria` (TS 791, 1534).

**WHERE clause.**
- Built from **every** non-null key, not only the triggering set:

| Key | Condition |
|---|---|
| opening number | `LPAD(o.MAPSHEET_GRID,3)` = chars 1-3; `MAPSHEET_LETTER` = char 4; `LPAD(o.MAPSHEET_SQUARE,3,0)` = `LPAD(square,3,0)`; `MAPSHEET_QUAD` / `MAPSHEET_SUB_QUAD` = chars 1/3 of `quad.subquad`; `trim(LPAD(o.OPENING_NUMBER,4)) = trim(num)` |
| tenure | `cboa.TIMBER_MARK`, `cboa.CUT_BLOCK_ID`, `cboa.FOREST_FILE_ID`, `cboa.CUTTING_PERMIT_ID` |

- If an opening id is present, it **replaces** the whole WHERE with `o.OPENING_ID = id AND cboa.OPENING_PRIME_LICENCE_IND='Y'` (TS 853-857).
- Query: `OPENING o JOIN CUT_BLOCK_OPEN_ADMIN cboa ON opening_id JOIN OPENING_STATUS_CODE`, plus `cboa.OPENING_PRIME_LICENCE_IND='Y'` when no cut block was given (TS 1016-1018).
- **Gotcha:** an opening with **no** CBOA row cannot be found by the tombstone at all.

**Result count (TS 1021-1029, 1510, 1527).**
- 0 rows: `results.web.usr.database.no.records.found`
- more than 1 row: `results.web.tombstone.toomany`
- exactly 1 row: run the access check below

**Access check, non-client path (TS 1264-1505).** `l_client_view_ok` starts FALSE and becomes TRUE if any of the following holds:
1. **Ministry user** (`ind='Y'`), checked at TS 1332-1372:
   - If the user also has a client number (BCTS) and the opening's prime licence is not null:
     - Look up `harvest_sale.bcts_org_unit` for that licence (cursor `c_bcts_org`, TS 577, which uses `p_forest_file_id`).
     - If it differs from the user's org unit: OK only if `dist_tenr_deflt.client_number` for that BCTS org equals the user's client.
     - Otherwise (equal, **or NULL, i.e. not a BCTS file**, because `NULL <> x` is not TRUE): OK.
       - **Risk:** a BCTS ministry user passes for any non-BCTS licence. The comment says "cannot update".
   - Ministry user with a client number but no licence: fall through to the client checks.
   - Ministry user without a client number: OK.
2. The opening's category/status is viewable in `open_viewable_category` with `viewable_ind='Y'` (cursor `cur_viewable`, TS 521; check TS 1381-1386). This is where pre-1987 and similar categories become accessible to all licensees.
3. The opening's first CBOA row (cursor `c_opening_tenure`, TS 483, not necessarily the prime row) has no block, licence or CP.
4. The user has no client number (TS 1395-1398).
5. Client match on the prime-licence block, in this order (TS 1405-1450):
   - Any `cut_block_client` with type `R` (responsibility) exists: OK only if the user's client equals one of them.
   - Otherwise, any type `O` (obligation) exists: OK only on a match.
   - Otherwise: OK if `forest_file_client` type `A` (licensee) matches.

If none of these holds, the result is `results.error.opening.licensee` (TS 1504, 1536). All outputs are nulled.

`MAINLINE` accepts only `GET`, `GETXML` and `Sort`; anything else gives `results.web.usr.database.invalid.function` (TS 1600, ~1648). This is unreachable from ESF because the action is hard-coded to `GETXML`.

**Note:** the "does this user have authority to *update*" check (`results_opening.user_can_update_opening`, `RESULTS_OPENING` spec PROD ~82) is **not** called here. If it is enforced, that happens in `RESULTS_OPENING_VALIDATION`, which is outside this fragment.

##### `valid_opening` validation rules

| # | Condition | Error # | Exact message (ERR) | Fatal? | Location |
|---|---|---|---|---|---|
| 1 | TenureKey block and licence present and a CBOA row for licence/CP/block has `cut_block.block_status_st IN ('PD','PL','PE','PP')` | 313 | Can not create opening, the cut block status is still Pending | Fatal (any PRO row means Java throws); processing continues within the procedure | XS 970-999; ERR 924 |
| 2 | TimberMarkKey block and TenureKey block both given and differ (case-insensitive) | 177 | The cut block submitted with the timber mark does not match the cutblock submitted with the tenure. | Fatal; continues within the procedure | XS 1002-1008; ERR 528 |
| 3a | Tombstone: no minimum key set (no opening id, no complete opening number, no TM+block, no licence+block, no licence+CP) and not covered by (e) | 178 | An opening could not be found for the submission based on the criteria supplied. | Fatal | TS 791, 1534; XS 1108-1111 / 1152-1154; ERR 531 |
| 3b | Tombstone: 0 rows, and the action is not `I`/`O` with a null id (for `I`/`O` this means "create new opening") | 19 | Opening not found in RESULTS. | Fatal | TS 1527, 1538; XS 1108 / 1152; ERR 60 |
| 3c | Tombstone: more than 1 row | 180 | Multiple openings were found for the submission based on the criteria supplied. | Fatal | TS 1510, 1540; ERR 537 |
| 3d | Tombstone: opening found but the user fails the access check | 179 | You do not have the authority to view the selected opening.  It belongs to another licensee. | Fatal | TS 1504, 1536; ERR 534 |
| 4 | Opening found and `opening_status_code = 'RET'` (not reached if action `U` already failed 3x) | 330 | Not able to update retired opening through electronic submission.  Only able to view Online. | Fatal | XS 1112-1117; ERR 969 |
| 5 | Opening found and status `AMG` | 331 | Unable to update any Openings undergoing amalgamation. | Fatal | XS 1119-1124; ERR 972 |
| 6 | Action `I` and an opening id resolved (opening exists, **or** a submitted OpeningId that was not found; see gotcha) | 42 | The opening submitted for insert already exists in Results. | Fatal | XS 1126-1130; ERR 129 |
| 7 | Opening resolved and its `admin_district_no` ≠ submitted district | 245 | `Org Unit specified does not match Opening Org Unit.` followed by ` Value: Opening Org: <code> Submitted Org: <code>` (ERR row has NULL `error_in_string`) | Fatal | XS 1158-1167; ERR 732 |
| 8 | Unexpected NO_DATA_FOUND | none | `No Records Found on table  in RESULTS_XML_SUBMISSION.VALID_OPENING procedure` (`l_table_name` is never set, hence the double space) | Fatal | XS 1172-1179 |
| 9 | Any other exception | none | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.VALID_OPENING procedure` | Fatal | XS 1180-1188 |

Messages 1-7 are emitted as `%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_N.htm:[N]% <text>`.

#### `accumulate_opening` (spec XS 151-184; body XS 1197-1388)

**Parameters (XML `OpeningDefinition`).**
- `p_opening_id`, the resolved id
- `p_admin_district_no`, the document org unit
- mapsheet grid, letter, square, quad and subquad
- `p_opening_number`
- `p_max_allow_permnt_access_pct`
- `p_open_category_code`
- `p_opening_gross_area`
- `p_opening_locn_name`
- previous stand data: `prev_age_class_code`, `prev_height_class_code`, `prev_site_index` (VARCHAR2 → `to_number`), `prev_site_index_source_code`, `prev_tree_spp1_code`, `prev_tree_spp2_code`, `stocking_status_code`, `prev_stocking_class_code`
- `p_sp_exempt_ind`
- `p_licensee_opening_id`
- `p_results_submission_id` (VARCHAR2 → `to_number`)
- `p_action_code`
- `p_submitted_by`
- spatial: `p_geometry` (SDO_GEOMETRY), `p_feature_class_skey`, `p_capture_method_code`, `p_data_source_code`, `p_observation_date`, `p_data_quality_comment`, `p_spatial_present_ind`

**Lookups.**
- `opening.revision_count` for `p_opening_id` (cursor `rev_cur`, XS 1240-1244, loop at XS 1258-1264). Defaults to 1 if the opening is not found.
- `small_bus_cur` (`results_accumu_tenure_temp` × `harvest_sale.sb_fund_ind`) is declared at XS 1246-1253 but **unused in PROD**.

**Derived values.**
- `mapsheet_grid` = `LPAD(LTRIM(grid,'0'),3,' ')`, e.g. `'092'` → `' 92'` (XS 1286-1288).
- `opening_number` = `UPPER(LPAD(TRIM(leading '0' from TRIM(num)),4,' '))` (XS 1290-1293, 1337).
- **`open_category_code` = NULL always in PROD** (XS 1266-1283 commented out; XS 1339).
  - In DDL: if action `I` and no category was submitted, `FTSBF` when any tenure licence has `harvest_sale.sb_fund_ind='Y'`, else `FTML`; otherwise `UPPER(submitted)`.

**Insert into `results_accumu_opening_temp` (XS 1297-1361).**

| Column(s) | Value |
|---|---|
| `opening_id` | `p_opening_id` |
| `admin_district_no` | `p_admin_district_no` |
| `mapsheet_grid` | derived value above |
| `mapsheet_letter` | `UPPER(letter)` |
| `mapsheet_square` | raw |
| `mapsheet_quad`, `mapsheet_sub_quad` | raw |
| `opening_number` | derived value above |
| `max_allow_permnt_access_pct` | raw |
| `open_category_code` | NULL (PROD) |
| `opening_gross_area` | raw |
| `opening_locn_name` | `UPPER` |
| `prev_*` codes | `UPPER` |
| `prev_site_index` | `to_number` |
| `prev_stocking_status_code` | `UPPER(p_stocking_status_code)` |
| `sp_exempt_ind` | `NVL(UPPER(...),'N')` |
| `licensee_opening_id` | raw, **not** uppercased |
| `results_submission_id` | `to_number` |
| `action_code` | raw; **not** uppercased and not transformed by `true_action_code` |
| `submitted_by` | `p_submitted_by` |
| `revision_count` | from lookup, default 1 |
| `spatial_present_ind` | raw |
| `feature_class_skey`, `capture_method_code`, `data_source_code`, `observation_date`, `data_quality_comment` | raw |

**Geometry.** If `p_spatial_present_ind = 'Y'`, insert into `results_xml_geometry_temp(results_submission_id = g_results_submission_id, date_processed = g_date_processed, opening_id, geometry)` (XS 1363-1374).

**Side effect.** Sets `g_opening_action_code := p_action_code` (XS 1377).

**Validations.** None of its own. All business checks run later in `RESULTS_OPENING_VALIDATION`.

| # | Condition | Error # | Message | Fatal? | Location |
|---|---|---|---|---|---|
| 1 | Any exception, e.g. `to_number` failure on `prev_site_index` or `results_submission_id`, or a value too large for a column | none | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_OPENING procedure` | Fatal | XS 1379-1387 |

#### `accumulate_amalg` (spec XS 186-193; body XS 1397-1495)

**Parameters (XML `OpeningAmalgamationCandidate`, DAO 819-840).**
- `p_opening_id` = the **candidate's** `OpeningId`, not the new opening's id. Java ignores the `openingId` argument it receives (DAO 830).
- Candidate `TenureKey` licence, CP and block.
- `p_primary_opening_ind`.
- `p_submitted_by`.

**Normalisation (XS 1434-1441).**
- UPPER licence, block and CP.
- If a block is present, `cp := NVL(cp,' ')`.

**Resolution.**
- If `p_opening_id` IS NULL: `SELECT opening_id, revision_count FROM cut_block_open_admin WHERE forest_file_id = :lic AND cutting_permit_id = :cp AND cut_block_id = :blk`. This is the first row (cursor `cur_cboa_tenure`, XS 1414-1421; fetch XS 1446-1454).
- Else: `SELECT forest_file_id, cutting_permit_id, cut_block_id, revision_count FROM cut_block_open_admin WHERE opening_id = :id AND opening_prime_licence_ind = 'Y'` (cursor `cur_cboa_opening`, XS 1423-1431; fetch XS 1456-1466). This overwrites any submitted tenure keys with the prime licence.
- In both cases, when **no row is found**, the PL/SQL FETCH leaves the variables unchanged: the opening id stays NULL, or the submitted keys are kept. **No error is raised here.**
- Existence and validity of candidates are left to `RESULTS_OPENING_VALIDATION`.

**Insert into `results_accumu_amalg_temp` (XS 1470-1484).**

| Column | Value |
|---|---|
| `opening_id` | resolved (the candidate's id) |
| `forest_file_id`, `cutting_permit_id`, `cut_block_id` | resolved |
| `primary_opening_ind` | `UPPER(p_primary_opening_ind)` |
| `submitted_by` | `p_submitted_by` |
| `revision_count` | the CBOA `revision_count`, or NULL if not found (no default of 1 here) |

| # | Condition | Error # | Message | Fatal? | Location |
|---|---|---|---|---|---|
| 1 | Any exception | none | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_AMALG procedure` | Fatal | XS 1485-1494 |

#### `accumulate_tenure` (spec XS 203-210; body XS 1503-1611)

**Parameters (XML `OpeningDefinition/Tenure`, DAO 309-334).**
- `p_opening_id`
- `TenureKey` licence (`p_forest_file_id`), CP and block
- `p_prime_licence_ind`, passed with `setBoolean(...)` (DAO 324). Its rendering as 'Y'/'N' depends on the Pangaea wrapper; verify.
- `p_submitted_by`

**Normalisation (XS 1546-1554).**
- `v_lic = UPPER(lic)`.
- `v_cp = NVL(UPPER(cp),' ')` if a licence is present, else `UPPER(cp)`.
- `v_blk = UPPER(blk)`.

**Lookups.**
1. Timber mark: `SELECT DISTINCT timber_mark FROM cut_block_open_admin WHERE forest_file_id = v_lic AND cut_block_id = v_blk AND cutting_permit_id = NVL(v_cp,' ')`. If there are several, the last row wins (cursor `timber_cur`, XS 1520-1526; loop XS 1558-1560). The result is uppercased.
   - The DDL `l_table_name` comment says HARVESTING_AUTHORITY, but the code reads CBOA.
2. Licence/CP back-fill: `SELECT forest_file_id, cutting_permit_id FROM cut_block WHERE timber_mark = v_mark AND cut_block_id = v_blk` (cursor `licence_cur`, XS 1528-1534; loop XS 1562-1570). This runs only if `v_lic` or `v_cp` is null.
   - **Effectively dead code:** if the licence is null, step 1 cannot find a mark; and when a licence is present, `v_cp` is never null.
   - Even when it runs, the insert ignores the back-filled licence (see below).
3. Revision count: `SELECT revision_count FROM cut_block_open_admin WHERE forest_file_id = v_lic AND cutting_permit_id = v_cp AND timber_mark = v_mark AND cut_block_id = v_blk` (cursor `rev_cur`, XS 1536-1543; XS 1574-1580). Defaults to 1. With a NULL mark the equality fails, so the default 1 applies.

**Insert into `results_accumu_tenure_temp` (XS 1584-1600).**

| Column | Value |
|---|---|
| `opening_id` | `p_opening_id` |
| `forest_file_id` | **`UPPER(p_forest_file_id)`**, the raw submitted value, not `v_lic` |
| `cutting_permit_id` | `v_cp` (`' '` when a licence is given without a CP) |
| `timber_mark` | `v_mark` (may be NULL) |
| `cut_block_id` | `UPPER(p_cut_block_id)` |
| `prime_licence_ind` | `p_prime_licence_ind`, raw |
| `submitted_by` | `p_submitted_by` |
| `revision_count` | from lookup, default 1 |

**Validations.** None here. Tenure existence, timber-mark/district and duplicate-tenure checks happen in `RESULTS_OPENING_VALIDATION`, outside this fragment. ERR 309 `results.esf.error.tenure.duplicated` exists for that purpose.

| # | Condition | Error # | Message | Fatal? | Location |
|---|---|---|---|---|---|
| 1 | Any exception | none | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_TENURE procedure` | Fatal | XS 1601-1610 |

#### `RESULTS_TENURE_VALIDATION` (PROD `proc/RESULTS_TENURE_VALIDATION.PRC`, signature TV 27-33)

**It is NOT on the ESF/XML path.** In PROD it is called only by the online screens:
- `RESULTS_302_ADD_OPENING.edit_tenure` (PROD pkg 113)
- `RESULTS_305_MULTI_TENURE` (PROD pkg 376)

No `RESULTS_XML_SUBMISSION`, `RESULTS_OPENING_VALIDATION` or `RESULTS_PROCESS_XML` code references it. It is documented here because its rules are the online equivalent.

**Signature.**
- `p_admin_district_no` IN
- `p_open_category_code` IN
- `p_forest_file_id` IN OUT
- `p_cutting_permit_id` IN OUT
- `p_cut_block_id` IN OUT
- `p_timber_mark` IN OUT
- `p_error_message` IN OUT

`p_error_message` accumulates `key;` strings. Because they contain no `:`, passing them to `insert_errors` would produce a `NO_DATA_FOUND for Error Number:` message, which is moot off-path.

**Logic.**
- **Tenure required** if `p_open_category_code` is in `open_category_site_plan_code`, effective as of SYSDATE (TV 78-89).
- If a block was given: look up the first CBOA row matching block and licence, where CP is NVL(cp,' ') or NULL and mark is NVL(mark,mark) or NULL (cursor `c_cboa`, TV 45-55; use TV 96-103).
- Else, if a CP was given: look up by licence/CP/(mark), or by mark/(licence)/(CP) (cursor `c_cp`, TV 57-68; use TV 104-111).
- If a lookup found a row, its values are returned (when there are no errors; TV 178-183) and the existence checks are skipped.
- **Mark district** check: `harvesting_authority.forest_district` via `harvesting_hauling_xref` for the mark (cursor `c_mark_org`, TV 70-75; check TV 168-175).

| # | Condition | Key | Error # / message (ERR) | Location |
|---|---|---|---|---|
| T1 | Category is a site-plan category and licence or block is missing | `results.web.usr.database.tenure.mandatory` | **Not in ERR** (would render as `NO_DATA_FOUND for Error Number:...`) | TV 91-94 |
| T2 | Lookup failed and licence not in `prov_forest_use` | `results.web.usr.database.record.LicenceNotFound` | **Duplicated in ERR as 30 and 64** (same text: "The licence number submitted does not exist in RESULTS."). String lookup raises TOO_MANY_ROWS and renders `EXCEPTION for Error Number:...` | TV 116-123; ERR 93, 195 |
| T3 | Licence exists, CP or block given, and `results_get_timber_mark(lic,cp)` is NULL (CBOA `DISTINCT timber_mark` for licence + NVL(cp,' '); FNC PROD 31-35) | `...record.LicenceCPNotFound` **and** `...record.CPNoMark` (both appended) | 65 "The licence number and cutting permit does not exist in RESULTS." / 31 "The licence number and cutting permit must be associated with a timber mark." | TV 130-135; ERR 198, 96 |
| T4 | Lookup failed, mark submitted, and not in `hauling_authority` | `...record.badMark` | 213 "The Timber Mark submitted does not exist." | TV 144-154; ERR 636 |
| T5 | Resolved mark's district ≠ `p_admin_district_no` (no error if the district is NULL) | `...record.MarkDistrict` | 66 "The district submitted does not exist in RESULTS for the timber mark submitted." | TV 168-175; ERR 201 |

- `results_get_timber_mark` uses `SELECT DISTINCT ... INTO`. If a licence/CP has **several** marks, TOO_MANY_ROWS is **not** handled (only NO_DATA_FOUND), so the caller gets an exception.
- The caller `302.edit_tenure` additionally adds `results.web.usr.database.record.tenureOpening` when the tenure already belongs to an opening. That key is not in ERR (DDL `RESULTS_302_ADD_OPENING.pks` ~114-125).

#### Small helpers referenced but not used by this fragment's procedures

- **`RESULTS_GET_TENURE_KEYS`** (DDL `prc/RESULTS_GET_TENURE_KEYS.prc`): resolves licence/CP ↔ timber mark via `harvesting_authority` ⨝ `harvesting_hauling_xref`, returning NULLs if not found. It has **no callers** in `database/ddl/pkg`.
- **`RESULTS_GET_PRIME_LICENCE`** (DDL `prc/RESULTS_GET_PRIME_LICENCE.prc`): returns licence/CP/block/mark from CBOA where `opening_prime_licence_ind='Y'`. Used by `RESULTS_316_DISTURB_RSLTS` (DDL pkg 863), not by ESF.

#### Port checklist / risks

1. In PROD, the submitted opening category is discarded and every new opening becomes `FTML`. Decide whether to preserve this.
2. Every error in this fragment is fatal. Errors land in `RESULTS_PRO_XML_SUBS_TEMP` and are returned `;`-joined. Java aborts the submission on the first procedure call that returns a non-null message.
3. If both TimberMarkKey and TenureKey blocks are supplied, the block is dropped from the opening lookup. The opening may be mis-resolved, or "too many" may be returned.
4. Insert with an unknown OpeningId gives "already exists" (error 42), not "not found".
5. The mapsheet grid leading zero is not stripped in the lookup but is stripped on store.
6. The planning-status check is case-sensitive, applies to every action, and checks only the TenureKey block.
7. Authorization:
   - ministry users (with an org unit and no client) can access any opening;
   - BCTS ministry users pass for non-BCTS files;
   - licensees pass for viewable categories, for tenure-less openings, or on an R, then O, then A client match on the prime block.
8. Error detail after `:` in tombstone keys is lost. Unknown or duplicate keys produce `NO_DATA_FOUND for Error Number:` / `EXCEPTION for Error Number:` text instead of failing.
9. `user_submission_data.user_is_ministry_ind` (based on the client number) disagrees with the tombstone's ministry derivation (based on the org unit) for BCTS users.
10. `accumulate_tenure` stores the raw licence, even if it back-fills a different licence internally. `revision_count` defaults to 1 for tenure but stays NULL for amalgamation.

## 6. Accumulation of standards, disturbances, activities, planting, forest cover and milestones (`RESULTS_XML_SUBMISSION`, part 2)

### RESULTS_XML_SUBMISSION – accumulate procedures, part 2 (standards → milestone)

**Source files and abbreviations used in citations**

| Abbrev | File |
|---|---|
| `S` | `/Users/marcovilleneuve/IdeaProjects/nr-results/database/ddl/pkg/RESULTS_XML_SUBMISSION.PKS` (the file in scope; the same as `scripts/4.24.0/00/ddl/pkg/...`) |
| `P` | `/Users/marcovilleneuve/IdeaProjects/nr-results/scripts/4.33.0/database-prod/pkg/RESULTS_XML_SUBMISSION.PKS` (extracted from DBP01 PROD on 10-OCT-23, `P`:4-5) |
| `DAO` | `/Users/marcovilleneuve/IdeaProjects/nr-resultsvc/source/ear/src/main/java/ca/bc/gov/mof/results/dao/SubmissionDAO.java` |
| `COP` | `/Users/marcovilleneuve/IdeaProjects/nr-resultsvc/source/ear/src/main/java/ca/bc/gov/mof/results/dao/OpeningCOP.java` |
| `ERR` | `/Users/marcovilleneuve/IdeaProjects/nr-results/database/dml/RESULTS_ADD_ERROR_REFERENCE.sql` |
| `XE` | `/Users/marcovilleneuve/IdeaProjects/nr-results/database/ddl/pkg/RESULTS_XML_ERRORS.PKS` |
| `BGC` | `/Users/marcovilleneuve/IdeaProjects/nr-results/database/ddl/fnc/RESULTS_VALIDATE_BGC.fnc` |
| `K` | `/Users/marcovilleneuve/IdeaProjects/nr-results/database/ddl/pkg/RESULTS_CONSTANTS.PKS` |

> **Version drift (important):** `S` is **not** what runs in production. `P` (the PROD extract) differs from `S` in exactly two places in this section: (1) `accumulate_plant` has an extra IN parameter `p_climate_based_seed_xfer_ind`, written to `results_accumu_plant_temp.climate_based_seed_xfer_ind` (`P`:336, 2638, 2674, 2681); (2) `accumulate_milestone` has an extra IN parameter `p_ext_feas_declared_ind`, written to `results_accumu_milestone_temp.extent_feasible_declared_ind` (`P`:405, 3158, 3210, 3219). The Java agent binds both parameters (`DAO`:612, `DAO`:413), so it only works against `P`. Build the new app to match **`P`**. The only other difference anywhere in the package is in `accumulate_opening`, which is outside this section (`P`:1266-1283 comments out the default for the category code). Citations below use `S` line numbers unless a line exists only in `P`.

**The PROD dump `P` is authoritative.** Everywhere else in this section, its code matches `S` line for line, apart from a constant line offset. Body citations given as `S`:n map to `P` as follows:

| `S` line range | `P` line | Anchor check |
|---|---|---|
| 404-2622 (package body through the `accumulate_plant` params) | n + 14 | `accumulate_standards` `S`:1606 = `P`:1620; `accumulate_disturbance` `S`:2205 = `P`:2219; `accumulate_silviculture` `S`:2416 = `P`:2430; `g_opening_action_code :=` `S`:1363 = `P`:1377; `return_errors` `S`:648 = `P`:662; `insert_errors` `S`:728 = `P`:742 |
| 2623-2658 (rest of the plant proc up to the insert column list) | n + 15 | |
| 2659-3139 (polygon through the milestone params) | n + 17 | `accumulate_polygon` `S`:2684 = `P`:2701; `accumulate_nonmap_area` `S`:2892 = `P`:2909; `accumulate_layer` `S`:2934 = `P`:2951; `accumulate_species` `S`:3010 = `P`:3027; `accumulate_damage` `S`:3078 = `P`:3095; `accumulate_milestone` `S`:3135 = `P`:3152 |
| 3140-3213 (milestone body) | n + 18 to n + 20 | the extra lines are at `P`:3158, 3210, 3219 |

The package spec, lines 1-402 of `S`, is offset by +10 (header comment) and then by +11/+12 after the added params. `accumulate_plant` is at `P`:330, `accumulate_milestone` at `P`:399.

**Error reference**: id 303 (`results.web.error.rationalCommentsOverlimit`) is not touched by the newer DML files `scripts/4.27.0/00/dml/RESULTS_ERROR_REFERENCE.INSERT.sql`, `scripts/4.27.0/00/dml/RESULTS_ERROR_REFERENCE.UPDATE.sql` or `scripts/4.28.0/00/dml/RESULTS_ERROR_REFERENCE_UPDATE.sql` (grep for `303` and `rationalComments` finds nothing). The base seed text at `ERR`:894 is therefore still current.

#### Common mechanics (apply to every procedure below)

- **Call order (Java)**: `COP.accumulate` runs `accumulateOpeningDef` (opening, tenures, **standards**, amalgamations), then disturbances, then **milestones**, then activities (each followed by its planting stock), then polygons (each followed by its NMAs, then its layers, and each layer by its species and damage agents) (`COP`:130-137, 150-171, 285-457). Standards are accumulated **only when `OpeningDefinition` is present** (`COP`:155). Standards layers and layer species are accumulated **only when the Standards element has a `StandardsAmendment` child** (`COP`:218-224), and species only when the layer has a species list (`COP`:244).
- **Error channel**: these procedures do **not** write to `RESULTS_VAL_XML_SUBS_TEMP`. Every error here goes into `RESULTS_PRO_XML_SUBS_TEMP(ERRORS)`, through either the package-private `insert_xml_errors` (literal text, `S`:693-719) or `insert_errors` (looks up `RESULTS_ERROR_REFERENCE.error_in_string` = the text before the first `:` and formats it with `results_xml_errors.get_formatted_esf_message`, `S`:728-752). Next, `return_errors` concatenates **every** row currently in `RESULTS_PRO_XML_SUBS_TEMP`, joined with `;`, into `p_error_message` (`S`:648-671).
- **Fatality**: the Java wrapper declares one extra trailing OUT VARCHAR parameter (`DAO`:1023-1030) and throws `DAOException(errorMsg)` whenever that parameter is non-null (`DAO`:1047-1053). **So every error raised in this section is fatal and aborts accumulation immediately.** Nothing here is a warning. Business validation runs later, in `RESULTS_OPENING_VALIDATION`, `RESULTS_ACTIVITY_VALIDATION` and `RESULTS_FOR_COVER_VALIDATION` (`S`:21-23).
- **Formatted message** (for the `insert_errors` path): `'%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_'||id||'.htm:['||id||']% '||error_out_string` (`XE`:194). If the key has no reference row, the result is `'NO_DATA_FOUND for Error Number:'||key` (`XE`:196-198). `insert_errors` falls back to the raw input only when the formatted string is NULL (`S`:752).
- **WHEN OTHERS**: every procedure catches all exceptions and converts them to the literal `'An '||SQLCODE||','||SQLERRM||' error has occurred in RESULTS_XML_SUBMISSION.<PROC> procedure'`. The one exception is `ACCUMULATE_STANDARDS_LAYER`, whose text has no SQLCODE and names the wrong procedure (see below). This happens for any DB error: constraint violations, value or size errors on temp columns, TOO_MANY_ROWS on a bare SELECT INTO, invalid TO_NUMBER, and so on. Because each of these errors is fatal, **a temp-table column-length or datatype violation acts as an implicit validation**.
- **Booleans from Java**: `setBoolean(Boolean)` binds `'Y'`, `'N'` or NULL. `setString(boolean)` binds `'Y'` or `'N'`, never NULL (`DAO`:1006-1014 spatial indicator, `DAOStoredProcedure.java`:14-15, 272-280, 571-573).
- **Package globals used**: `g_results_submission_id` and `g_date_processed := SYSDATE` are set in `user_submission_data` (`S`:864-865). `g_opening_action_code := p_action_code` is the **raw submitted** opening action code, not `true_action_code`, and it is set at the end of `accumulate_opening` (`S`:1363).
- **"Prescription amendment" test** used by the standards procedures: `is_prescription_amendment` = `g_opening_action_code = 'A'` (case-sensitive) AND `NOT results_opening.is_site_plan(opening_id)` (`S`:594-603, `K`:46).
- **Action-code constants**: disturbance I/U (`K`:49-50), silviculture I/U (`K`:52-53). Comparisons are **case-sensitive** and run before the `UPPER()` that is applied on insert.
- **Geometry**: when `p_spatial_present_ind = 'Y'`, a row is written to `RESULTS_XML_GEOMETRY_TEMP(results_submission_id, date_processed, <key id>, geometry)`. Java sends `'Y'` iff the geometry is non-null and non-empty (`DAO`:1006-1014). The geometry is converted to the MOF SRID by `MofSridConverter.convert` before binding (for example `DAO`:434).

---

#### ACCUMULATE_STANDARDS (`S`:1606-1907)

**Purpose**: loads one `Standards` element (a stocking standards unit, SU) into `RESULTS_ACCUMU_STANDARDS_TEMP`. It also returns the stocking_standard_unit_id and stocking_ecology_id, which Java needs for the layers.

**Parameters ← XML/Java** (`DAO`:429-506)

| Proc param | Java source | Notes |
|---|---|---|
| `p_stocking_standard_unit_id` OUT | → `standards.setStockingStandardUnitId` (`DAO`:501) | |
| `p_stocking_ecology_id` OUT | → `standards.setStockingEcologyId` (`DAO`:502) | |
| `p_standards_regime_id` | `getStandardsRegimeId()` | not validated here |
| `p_opening_id` | from valid_opening | |
| `p_net_area` | `getNetArea()` | |
| `p_bgc_zone_code` … `p_bgc_phase` | `getBgcZone/SubZone/Variant/Phase()` | |
| `p_bec_site_series` | `getBgcSiteSeries()` | |
| `p_bec_seral` | `getBgcSeral()` | positional order: seral before site type (`DAO`:450-451) |
| `p_bec_site_type` | `getBgcSiteType()` | stored as `bec_site_type` |
| `p_max_allow_soil_disturb_pct` | `getMaximumAllowableSoilDisturbancePercentage()` | |
| `p_standards_unit_id` | `getStandardsUnitId()` | UPPERed (`S`:1673) |
| `p_geometry`, `p_feature_class_skey`, capture/source/obs date/quality comment, `p_spatial_present_ind` | geometry, `doc.getStandardsFeatureSKey()`, `SpatialMetaData` (NULLs if absent), spatial indicator | `DAO`:456-478 |
| `p_regen_delay_offset_yrs`, `p_regen_obligation_ind`, `p_early_offset_yrs`, `p_late_offset_yrs` | `StandardsAmendment/RegenObjective`: `getRegenOffset()`, `isRegenObligationObjective()` → `StringUtils.toString`, `getEarlyOffset()`, `getLateOffset()` | NULL if no amendment or no objective (`DAO`:481-503) |
| `p_amendment_rationale_comment` | `StandardsAmendment.getStandardsAmendmentRationale()` | NULL if no amendment (`DAO`:496, 503) |

**Processing steps**

1. Sets `v_standards_unit_id := UPPER(p_standards_unit_id)` (`S`:1673).
2. **BEC formatting**: TRIMs all seven BEC inputs into `r_bec` (`S`:1676-1682), then calls `results_validate_bgc(...)` with IN OUT params (`S`:1683-1690). The returned validity `v_valid` is **ignored**; the comment says "call validation but ignore validity - only called for formatting" (`S`:1675).
   - `RESULTS_VALIDATE_BGC` builds a dynamic query against `BEC_CODE_TABLE` outer-joined to `BEC_SITE_SERIES` (`BGC`:36-50). For criteria it UPPERs the input, TRIMs it and maps `'`, `%` and CHR(1) to CHR(1) (`BGC`:52-65). When a child level is supplied, any parent level left blank must be blank in the DB (`BGC`:70-129). Zone is always required (`BGC`:132).
   - **Only if a row is found**, the IN OUT params are overwritten with the TRIMmed DB values, and only for the levels the user supplied (`BGC`:141-163). Net effect: a valid BEC is stored in DB casing. An **invalid BEC is stored as the TRIMmed raw input, not uppercased**, because UPPER only applies to the local criteria copy. The BEC is rejected later in validation, not here.
3. **Amendment comment length check** (`S`:1692-1694): this runs for **every** action code, not only amendments.
4. **Branch A – prescription amendment** (`is_prescription_amendment(p_opening_id, g_opening_action_code)`, `S`:1696-1799):
   - First looks up an existing **amended** SU: `stocking_standard_unit_amd s JOIN stocking_ecology_amd e ON e.stocking_standard_unit_id = s.stocking_standard_unit_id WHERE s.opening_id = p_opening_id AND s.standards_unit_id = UPPER(su_id)`. It fetches only the first row (`S`:1661-1671, 1699-1707).
   - If none is found, it looks up the existing **live** SU through the same join on `stocking_standard_unit` / `stocking_ecology` (`S`:1649-1659, 1710-1721).
   - **Derives regen_obligation_ind** (`S`:1724-1733): `UPPER(p_regen_obligation_ind)`. If that is NULL: `'Y'` when `regen_delay_offset_yrs` is not null, else `'N'` when early or late offset is not null, else NULL.
   - Inserts into the temp table, with the derived indicator (`S`:1737-1799).
5. **Branch B – everything else** (`S`:1800-1877): looks up the live SU only (`S`:1802-1810) and inserts `UPPER(p_regen_obligation_ind)` **without derivation** (`S`:1859).
6. If `p_spatial_present_ind = 'Y'`, inserts into `RESULTS_XML_GEOMETRY_TEMP(results_submission_id=g_results_submission_id, date_processed=g_date_processed, stocking_standard_unit_id, geometry)` (`S`:1879-1890).

**Matching existing records**: by `(opening_id, UPPER(standards_unit_id))`, with an **inner join to the ecology row**. An SU that has no `stocking_ecology` row does not match, so a new id is generated (`S`:1655-1659). Only the first row is used; there is no ORDER BY.

**Temp table `RESULTS_ACCUMU_STANDARDS_TEMP` columns** (both branches, `S`:1737-1795 / 1814-1872)

| Column | Value |
|---|---|
| stocking_standard_unit_id | `NVL(existing id, ssu_seq.NEXTVAL)` |
| standards_regime_id | `p_standards_regime_id` |
| opening_id | `p_opening_id` |
| stocking_ecology_id | `NVL(existing eco id, se_seq.NEXTVAL)` |
| net_area | `p_net_area` |
| bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase | formatted `r_bec.*` |
| bec_site_series | `r_bec.bec_site_series_cd` |
| bec_site_type | `r_bec.bec_site_series_phase_cd` |
| bec_seral | `r_bec.bec_seral` |
| max_allow_soil_disturbance_pct | `p_max_allow_soil_disturb_pct` |
| standards_unit_id | `UPPER(p_standards_unit_id)` |
| regen_delay_offset_yrs, early_offset_yrs, late_offset_yrs | as passed |
| regen_obligation_ind | Branch A: derived (step 4); Branch B: `UPPER(p)` |
| amendment_rationale_comment | as passed |
| submitted_by | `p_submitted_by` |
| revision_count | `NVL(existing SU revision_count, 1)` |
| eco_revision_count | `NVL(existing eco revision_count, 1)` |
| spatial_present_ind, feature_class_skey, capture_method_code, data_source_code, observation_date, data_quality_comment | as passed |
| results_submission_id | `g_results_submission_id` (the package global, not a parameter) |

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | `LENGTH(p_amendment_rationale_comment) > 2000`. Raised **before** any insert, so no temp row is written and the OUT ids are left NULL | 303 (`error_in_string` = `results.web.error.rationalCommentsOverlimit`) | `%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_303.htm:[303]% Your amendment comment is over the allowed limit of 2000 characters. Please edit and re-submit.` | Fatal: `insert_errors` writes to PRO_XML temp, `return_errors` sets the OUT param, Java throws (`DAO`:1047-1053) | `S`:1647, 1692-1694, 1893-1896; `ERR`:892-894; `XE`:185-194 |
| 2 | Any DB exception (for example a temp column overflow, or a bad BEC length) | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS procedure` | Fatal (same basis) | `S`:1898-1906 |
| – | Invalid BEC combination | none | not raised here; the validity is ignored | n/a (handled later in opening validation) | `S`:1675, 1683-1690 |

---

#### ACCUMULATE_STANDARDS_LAYER (`S`:1916-2074)

**Called** only for `Standards` that have a `StandardsAmendment`, once per `StandardsLayer` (`COP`:218-224, 233-240).

**Parameters ← Java** (`DAO`:520-557)

| Proc param | Java | Note |
|---|---|---|
| `p_opening_id` | openingId | |
| `p_standards_unit_id` | `Standards.getStandardsUnitId()` (raw, not uppercased by Java) | |
| `p_stocking_layer_code` | `layer.getStockingLayerCode()` | |
| `p_stocking_layer_id` OUT | → `layer.setStockingLayerId` (`DAO`:553) | Java binds NULL as input too |
| `p_stocking_standard_unit_id` | OUT value from `accumulate_standards` | |
| `p_target_stocking` | **`layer.getWellSpaced()`** | XML "well spaced" becomes target stocking |
| `p_residual_basal_area` | `getResidualBasalArea()` | |
| `p_min_horizontal_distance` | `getMinHorizontalDistance()` | |
| `p_min_pref_stocking_standard` | `getMinPrefWellSpaced()` | |
| `p_min_post_spacing` | `getMinPostSpacing()` | |
| `p_min_stocking_standard` | `getMinStockingStandard()` | |
| `p_max_post_spacing` | `getMaxPostSpacing()` | |
| `p_max_conifer` | `getMaxConifer()` | |
| `p_hght_relative_to_comp` | `getHeightRelativeToComp()` | |
| `p_tree_size_unit_code` | **`getHeightRelativeToCompCode()`** | |

**Lookups**

- `cur_layer`: `stocking_layer WHERE stocking_standard_unit_id = p_ssu_id AND stocking_layer_code = UPPER(code)` (`S`:1940-1946).
- `cur_layer_amd`: the same query against `stocking_layer_amd` (`S`:1948-1954).
- In a prescription amendment, the amd table is checked first and the live table is the fallback (`S`:1958-1979). Otherwise only the live table is checked (`S`:2018-2026). The match key is **the SSU id passed in plus the layer code**, so it only hits when `accumulate_standards` reused an existing SSU id.

**Temp table `RESULTS_ACCUMU_STOCK_LAYER`** (identical in both branches, `S`:1981-2017 / 2028-2064): `opening_id`; `standards_unit_id = UPPER(p)`; `stocking_layer_code = UPPER(p)`; `stocking_layer_id = NVL(existing, sl_seq.NEXTVAL)`; `stocking_standard_unit_id = p` (the code comments it "assume passed-in"); target_stocking, residual_basal_area, min_horizontal_distance, min_pref_stocking_standard, min_post_spacing, min_stocking_standard, max_post_spacing, max_conifer and hght_relative_to_comp as passed; `tree_size_unit_code = UPPER(p)`; submitted_by; `revision_count = NVL(existing, 1)`. The new id is returned through `RETURNING ... INTO p_stocking_layer_id`. The table has no results_submission_id column, and no geometry is written.

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception | none (literal) | `An <SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS_LAYER_SPP procedure`. **Copy-paste bug**: it names the `_SPP` procedure and omits SQLCODE | Fatal | `S`:2066-2073 |

---

#### ACCUMULATE_STANDARDS_LAYER_SPP (`S`:2083-2197)

**Parameters ← Java** (`DAO`:564-595): opening_id; standards_unit_id; `stocking_layer_code` (from the parent layer); `p_silv_tree_species_code = species.getSpeciesCode()`; `p_stocking_layer_id` (OUT of the layer call, `COP`:248); `p_stocking_standard_unit_id`; `p_preferred_ind = getPreferredSpeciesInd()`, a primitive boolean that becomes `'Y'`/`'N'` (never NULL); `p_min_height = getMinHeight()`.

**Lookup (for revision_count only)**: `stocking_layer_species WHERE stocking_layer_id = p AND silv_tree_species_code = UPPER(p) AND preferred_ind = UPPER(p)` (`S`:2099-2105), plus the same against `_amd` (`S`:2107-2113). The order is amd first and then live for a prescription amendment (`S`:2117-2136), else live only (`S`:2160-2165). Note: the header history says Rls 2.4 should "remove preferred_ind from existence check" (`S`:62-63), but the cursors **still filter on preferred_ind**. A species that switches between preferred and acceptable therefore gets revision_count 1.

**Temp table `RESULTS_ACCUMU_STOCK_LYR_SPP`** (`S`:2138-2158 / 2167-2187): `opening_id`; `standards_unit_id = UPPER`; `stocking_layer_code = UPPER`; `silv_tree_species_code = UPPER`; `stocking_layer_id` and `stocking_standard_unit_id` as passed ("assume passed-in"); `preferred_ind = UPPER`; `min_height`; `submitted_by`; `revision_count = NVL(found, 1)`. No id is generated.

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception | none (literal) | `An <SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS_LAYER_SPP procedure` (no SQLCODE) | Fatal | `S`:2189-2196 |

---

#### ACCUMULATE_DISTURBANCE (`S`:2205-2408)

A disturbance is an ATU with `silv_base_code = 'DN'`. Since 2005 it is stored in the same temp table as silviculture activities (`S`:45-46).

**Parameters ← Java** (`DAO`:847-916)

| Proc param | Java |
|---|---|
| `p_activity_treatment_unit_id` OUT | → `disturbance.setActivityTreatmentUnitId` (`DAO`:911) |
| `p_opening_id` | openingId |
| `p_admin_district_no` | `document.getOrgUnit()` |
| `p_forest_file_id`, `p_cutting_permit_id`, `p_cut_block_id` | `TenureKey.getLicenceNumber/CuttingPermitId/CutBlock()`, or NULLs if there is no TenureKey (`DAO`:865-873) |
| `p_disturbance_code` | `getDisturbanceCode()` |
| `p_silv_system_code` / `_variant_code` / `p_silv_cut_phase_code` | `getSilviculturalSystem/Variant/CutPhase()` |
| `p_disturbance_start_date` | `getDisturbanceStartDate()` |
| `p_atu_completion_date` | `getDisturbanceCompleteDate()` |
| `p_disturbance_gross_area` | `getGrossArea()` |
| `p_disturbance_completed_ind` | `getCompleteOnCutBlock()` (Boolean → Y/N/NULL) |
| `p_disturbance_licensee_id` | `getLicenseeId()` |
| `p_results_submission_id` (declared VARCHAR2) | submissionId, bound as a string (`DAO`:885 "proc param type is wrong") |
| `p_action_code` | `getActionCode()` |
| geometry and metadata | `doc.getDisturbanceFeatureSKey()` (`DAO`:895) |

**ATU resolution**

- **Action `'U'`** (`K`:50; `S`:2268-2301), which is case-sensitive:
  1. `activity_cur` (`S`:2243-2250): `activity_treatment_unit WHERE opening_id = p AND activity_licensee_id = p_disturbance_licensee_id AND silv_base_code = 'DN'`. The licensee id is compared **raw**, so the match is case-sensitive and nothing is trimmed. The loop takes the **last** row if several match (`S`:2269-2272).
  2. **"UNDOCUMENTED FEATURE"** (CR#027, `S`:64, 2273-2283). If nothing was found and the licensee id contains only digits (`TRIM(TRANSLATE(id,'1234567890 ','          ~')) IS NULL` maps digits to spaces and an embedded space to `~`), the code tries `activity_treatment_unit WHERE opening_id = p AND activity_treatment_unit_id = TO_NUMBER(id)` (`S`:2252-2259). On a hit, it **replaces the licensee id with the ATU's real `activity_licensee_id`** (`S`:2281). This cursor does **not** filter on `silv_base_code = 'DN'`, so a numeric id can resolve to a non-disturbance ATU. A NULL licensee id also passes the numeric test, but `TO_NUMBER(NULL)` finds nothing.
  3. Fallback (`S`:2284-2301): a single-row SELECT on `silv_base_code = 'DN' AND opening_id AND atu_completion_date = p_atu_completion_date AND treatment_amount = p_disturbance_gross_area`. NO_DATA_FOUND and TOO_MANY_ROWS are swallowed, so the id stays NULL ("handled in the activity validations").
- **Action `'I'`** (`K`:49; `S`:2303-2311): `atu_seq.NEXTVAL` with revision_count 1.
- **Any other action code** (NULL, lowercase, `'D'`, and so on): neither branch runs. The ATU id and revision count stay NULL, and the row is still inserted.

**Derivations**

- `cutting_permit_id`: if `p_forest_file_id` is NOT NULL then `NVL(UPPER(cp), ' ')` (**a single space when the CP is blank**), else `UPPER(cp)` (`S`:2316-2320).
- `silv_technique_code` is always NULL. PT#28870 says "do not default technique to HV for Disturbance" (`S`:59, 2359).
- `results_ind = NVL(v_results_ind,'Y')`. `v_results_ind` is never assigned, so the value is **always `'Y'`** (`S`:2240, 2362).
- `disturbance_completed_ind = NVL(UPPER(p),'N')` (`S`:2372).
- `silv_ind = 'N'`, which marks the row as a disturbance (`S`:2375).
- `admin_district_no` is the submitter's org unit (`DAO`:861).

**Temp table `RESULTS_ACCUMU_SILVIC_TEMP`** (`S`:2324-2382):

| Column | Value |
|---|---|
| activity_licensee_id | the licensee id, raw, or the real one when matched by ATU id |
| activity_treatment_unit_id | the resolved id, or NULL |
| opening_id | `p_opening_id` |
| admin_district_no | `p_admin_district_no` |
| silv_base_code | `'DN'` |
| silv_technique_code | NULL |
| atu_start_date | the start date |
| atu_completion_date | the completion date |
| results_ind | `'Y'` |
| treatment_amount | the gross area |
| action_code | `UPPER(action)` |
| forest_file_id | `UPPER` |
| cutting_permit_id | as derived above |
| cut_block_id | `UPPER` |
| disturbance_code, silv_system_code, silv_system_variant_code, silv_cut_phase_code | `UPPER` each |
| disturbance_completed_ind | as derived above |
| results_submission_id | `TO_NUMBER(p_results_submission_id)` |
| submitted_by | `p_submitted_by` |
| silv_ind | `'N'` |
| revision_count | the resolved revision count |
| spatial and metadata columns | as passed |

Geometry, when the spatial indicator is `'Y'`: `RESULTS_XML_GEOMETRY_TEMP(g_results_submission_id, g_date_processed, activity_treatment_unit_id = p_activity_treatment_unit_id, geometry)` (`S`:2384-2395). If the ATU id is NULL, a geometry row with a NULL key is written.

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception (for example a non-numeric `p_results_submission_id`, or a column overflow) | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_DISTURBANCE procedure` | Fatal | `S`:2398-2407 |
| – | Update with no ATU match, or an ambiguous match | none | swallowed silently; the ID stays NULL and is left to activity validation | n/a | `S`:2284-2300 |

---

#### ACCUMULATE_SILVICULTURE (`S`:2416-2610)

**Parameters ← Java** (`DAO`:751-815)

| Proc param | Java |
|---|---|
| `p_activity_treatment_unit_id` OUT | → `activity.setActivityTreatmentUnitId` (`DAO`:808) |
| `p_activity_licensee_id` | `getLicenseeId()` |
| `p_opening_id` | openingId |
| `p_admin_district_no` | `document.getOrgUnit()` |
| `p_silv_base_code` / `p_silv_technique_code` / `p_silv_method_code` | `getActivityBase/Technique/Method()` |
| `p_completion_date` | `getActivityDate()` |
| `p_silv_objective_code_1..3` | `getObjective1..3()` |
| `p_silv_fund_srce_code` | `getFundingSource()` |
| `p_fia_project_id` | `getFundingProject()` |
| `p_results_ind` | `getActualDateIndicator()` (Boolean → Y/N/NULL) |
| `p_treatment_amount` | `getNetAreaTreated()` |
| `p_planned_treatment_cost` | `getActivityCost()` |
| `p_action_code` | `getActionCode()` |
| `p_results_submission_id` | submissionId |
| geometry and metadata | `doc.getSilvFeatureSKey()` (`DAO`:792) |

**ATU resolution**

- **Action `'U'`** (`K`:53; `S`:2471-2513), which is case-sensitive:
  1. Only if the licensee id is NOT NULL: `activity_cur` runs `activity_treatment_unit WHERE opening_id = p AND activity_licensee_id = p_activity_licensee_id`, with a raw, case-sensitive compare and **no base-code filter**. The **last** matching row wins (`S`:2451-2457, 2475-2479).
  2. **"UNDOCUMENTED FEATURE"** (`S`:2480-2490): if the licensee id is all digits, it matches the ATU by `activity_treatment_unit_id = TO_NUMBER(licensee_id)` within the opening and **substitutes the real `activity_licensee_id`**. This also has no base-code filter (`S`:2459-2466).
  3. Fallback when still not found (`S`:2493-2513): a single-row SELECT on `opening_id = p AND silv_base_code = UPPER(base) AND (silv_technique_code = NVL(UPPER(tech),' ') OR silv_technique_code IS NULL) AND (silv_method_code = NVL(UPPER(method),' ') OR silv_method_code IS NULL)`. In effect, a submitted technique or method matches the same value or a NULL in the DB, and a blank one matches only NULL in the DB. NO_DATA_FOUND and TOO_MANY_ROWS are swallowed (PT#24586, PT#25647; `S`:39-44).
- **Anything other than `'U'`** (`'I'`, NULL, lowercase `'u'`, `'D'`, and so on): **`atu_seq.NEXTVAL` with revision_count 1** (`S`:2515-2524). This differs from disturbance, which leaves the id NULL for unknown codes.

**Derivations**: base, technique, method, the three objectives and the funding source are all UPPERed (`S`:2560-2567). **`results_ind = NVL(UPPER(p_results_ind),'Y')`** (PT#23987; `S`:36, 2569). `silv_ind = 'Y'`, which marks the row as silviculture (`S`:2575). `fia_project_id` is not uppercased (`S`:2568). Technique is **not** defaulted.

**Temp table `RESULTS_ACCUMU_SILVIC_TEMP`** (`S`:2528-2582): `activity_licensee_id` (possibly substituted), `activity_treatment_unit_id`, `opening_id`, `admin_district_no`, `silv_base_code`, `silv_technique_code`, `silv_method_code`, `atu_completion_date = p_completion_date`, `silv_objective_code_1..3`, `silv_fund_srce_code`, `fia_project_id`, `results_ind`, `treatment_amount`, `action_code = UPPER`, `results_submission_id = p_results_submission_id`, `submitted_by`, `revision_count`, `silv_ind = 'Y'`, the spatial and metadata columns, and `planned_treatment_cost`. The disturbance-only columns (start date, tenure, disturbance and system codes, completed ind) are left NULL.

Geometry is keyed by `v_activity_treatment_unit_id` (`S`:2584-2595).

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_SILVICULTURE procedure` | Fatal | `S`:2600-2609 |
| – | Update not found or ambiguous | none | swallowed; the id stays NULL and is left to activity validation | n/a | `S`:2494-2512 |

---

#### ACCUMULATE_PLANT (`S`:2618-2676; PROD `P`:2632-2690)

**Called** once per `PlantingStock` of an activity, after that activity is accumulated. It receives the ATU id that the activity call returned (`COP`:332, 337-349).

**Parameters ← Java** (`DAO`:598-622)

| Proc param | Java |
|---|---|
| `p_activity_treatment_unit_id` | the ATU id |
| `p_seedlot_number` | `getSeedlotVeglot()` |
| `p_silv_tree_species_code` | `getSpecies()` |
| `p_number_planted` | `getNumberPlanted()` |
| `p_planted_no_beyond_xfer_limit` | `getExcessOfTransferLimit()` |
| **PROD only:** `p_climate_based_seed_xfer_ind` | `getClimateBasedSeedTransferInd()` (Boolean → Y/N/NULL, `DAO`:612; `P`:2638) |

**Lookup**: `planting_rslt WHERE activity_treatment_unit_id = p AND seedlot_number = UPPER(p_seedlot) AND silv_tree_species_code = UPPER(p)` gives revision_count, defaulting to 1 (`S`:2632-2649). **That value is dead**: it is never inserted, because the temp table has no revision_count column in the insert (`S`:2653-2665). The lookup also compares the **un-padded** seedlot, while the insert pads it.

**Temp table `RESULTS_ACCUMU_PLANT_TEMP`** (`S`:2653-2665; `P`:2669-2683):

- `activity_treatment_unit_id`
- **`seedlot_number = UPPER(TO_CHAR(LPAD(p_seedlot_number, 5, '0')))`**: left-pads with zeros to 5 characters. A value longer than 5 characters is **truncated to its first 5** (Oracle LPAD semantics).
- `silv_tree_species_code = UPPER`
- `number_planted`
- `planted_no_beyond_xfer_limit`
- (PROD) `climate_based_seed_xfer_ind` as passed, **not uppercased and not defaulted**
- `submitted_by`

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_PLANT procedure` | Fatal | `S`:2666-2675 |

---

#### ACCUMULATE_POLYGON (`S`:2684-2884)

**Parameters ← Java** (`DAO`:662-722)

| Proc param | Java |
|---|---|
| `p_forest_cover_id` OUT | → `poly.setForestCoverId` (`DAO`:715) |
| `p_opening_id` | openingId |
| `p_standards_unit_id` | `getStandardsUnitId()` |
| **`p_silv_polygon_no`** | **`poly.getLicenseeId()`** (`DAO`:679) |
| `p_silv_polygon_area` | `getArea()` |
| `p_reference_year` | `getReferenceYear()` |
| `p_silv_reserve_code` | `getReserveTypeCode()` |
| `p_silv_reserve_objective_code` | `getReserveObjectiveCode()` |
| `p_site_index` | `getSiteIndex()` |
| `p_site_index_source_code` | `getSiteIndexSource()` |
| `p_tree_cover_pattern_code` | `getTreeCoverPattern()` |
| `p_reentry_year` | `getReEntryYear()` |
| `p_stocking_status_code` | `getStockingStatus()` |
| `p_stocking_type_code` | `getStockingType()` |
| `p_results_submission_id` | submissionId |
| geometry and metadata | `doc.getPolygonFeatureSKey()` (`DAO`:699) |

**Spatial-only detection** (`S`:2733-2780): if **every** non-key attribute is NULL (standards_unit_id, area, reference year, reserve code, reserve objective, site index, SI source, tree cover pattern, re-entry year, stocking status, stocking type) **and** `p_spatial_present_ind = 'Y'`, the procedure looks up the existing polygon:

```sql
SELECT forest_cover_id
  FROM forest_cover
 WHERE opening_id = p_opening_id
   AND silv_polygon_no = p_silv_polygon_no
```

The polygon number is compared raw and case-sensitive. Only NO_DATA_FOUND is handled, so **TOO_MANY_ROWS becomes a fatal error** (`S`:2770-2779). The rationale is in the comments (`S`:2735-2752). The existing id is reused so that the geometry attaches to the existing polygon, and validation later decides whether the submission really is spatial-only.

**Otherwise** the id is `fc_seq.NEXTVAL` (`S`:2783-2787). In a non-spatial-only submission every polygon gets a new forest_cover_id.

**SU link** (`S`:2789-2807): the procedure first looks in **`results_accumu_standards_temp`** (SUs from the current submission) on `(opening_id, UPPER(standards_unit_id))`, then falls back to the live `stocking_standard_unit`. In both cases it takes the first row. If neither matches, the link stays NULL and is not an error here. (The `l_table_name` labels are swapped; this is cosmetic.)

**Temp table `RESULTS_ACCUMU_POLYGON_TEMP`** (`S`:2811-2857):

- `opening_id`, `forest_cover_id`, `stocking_standard_unit_id` (resolved)
- `standards_unit_id = UPPER`
- `silv_polygon_no` (**raw, not uppercased**)
- `silv_polygon_area`, `reference_year`
- `silv_reserve_code = UPPER`, `silv_reserve_objective_code = UPPER`
- `site_index`, `site_index_source_code = UPPER`
- `tree_cover_pattern_code = UPPER`
- `reentry_year`
- `stocking_status_code = UPPER`, `stocking_type_code = UPPER`
- `results_submission_id = p_results_submission_id`
- `submitted_by`, plus the spatial and metadata columns

Geometry is written with `results_submission_id = p_results_submission_id` (the **parameter**, whereas the other procedures use the global) and keyed by `forest_cover_id` (`S`:2859-2870).

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Spatial-only polygon matches more than one `forest_cover` row for (opening, polygon no) → TOO_MANY_ROWS | none (literal) | `An -1422,ORA-01422: exact fetch returns more than requested number of rows error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON procedure` | Fatal | `S`:2770-2779, 2874-2883 |
| 2 | Any other DB exception | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON procedure` | Fatal | `S`:2874-2883 |

---

#### ACCUMULATE_NONMAP_AREA (`S`:2892-2926)

**Parameters ← Java** (`DAO`:726-748): `p_forest_cover_id` (OUT of the polygon call, `COP`:380-381); `p_non_mapped_area_id = nmc.getNmcId()`; `p_non_mapped_area = getArea()`; `p_stocking_status_code = getStockingStatus()`; `p_stocking_type_code = getStockingType()`. There is no `submitted_by` parameter.

**Lookups**: none.

**Temp table `RESULTS_ACCUMU_NONMAP_TEMP`** (`S`:2905-2915):

| Column | Value |
|---|---|
| forest_cover_id | as passed |
| non_mapped_area_id | raw, not uppercased |
| non_mapped_area | as passed |
| stocking_status_code | `UPPER` |
| stocking_type_code | `UPPER` |

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_NONMAP_AREA procedure` | Fatal | `S`:2916-2925 |

---

#### ACCUMULATE_LAYER (`S`:2934-3002)

**Parameters ← Java** (`DAO`:626-659)

| Proc param | Java |
|---|---|
| `p_forest_cover_id` | forestCoverId |
| `p_forest_cover_layer_id` OUT | → `layer.setLayerId` (`DAO`:653) |
| `p_forest_cover_layer_code` | `getLayerCode()` |
| `p_crown_closure_pct` | `getCrownClosure()` |
| `p_total_stems_per_ha` | `getTotalStems()` |
| `p_total_well_spaced_stems` | `getTotalWellSpaced()` |
| `p_well_spaced_stems_per_ha` | `getWellSpaced()` |
| `p_free_growing_stems_per_ha` | `getFreeGrowing()` |
| `p_basal_area` | `getBasalArea()` |

**Processing**

1. `fclr_seq.NEXTVAL` is **always** used for a new id, because no existing layer is matched (`S`:2955-2957).
2. A bare `SELECT opening_id INTO v_opening_id FROM results_accumu_polygon_temp WHERE forest_cover_id = p_forest_cover_id` (`S`:2961-2964). The value is **unused**, but the query works as an existence check: no parent polygon row, or duplicate rows, raises a fatal error.

**Temp table `RESULTS_ACCUMU_LAYER_TEMP`** (`S`:2968-2988):

- `forest_cover_id`, `forest_cover_layer_id`
- **`forest_cover_layer_code`** is stored **raw: not uppercased and not defaulted**. The 2008 change says "can be null, don't default to I" (`S`:68).
- `crown_closure_pct`, `total_stems_per_ha`
- `total_well_spaced_stems_per_ha` ← `p_total_well_spaced_stems`
- `well_spaced_stems_per_ha`, `free_growing_stems_per_ha`, `basal_area`, `submitted_by`

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | No `results_accumu_polygon_temp` row for the forest_cover_id (NO_DATA_FOUND), or more than one (TOO_MANY_ROWS) | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_LAYER procedure`. NO_DATA_FOUND gives SQLCODE `100` with `ORA-01403: no data found` | Fatal | `S`:2961-2964, 2992-3001 |
| 2 | Any other DB exception | none (literal) | same literal | Fatal | `S`:2992-3001 |

---

#### ACCUMULATE_SPECIES (`S`:3010-3070)

**Parameters ← Java** (`DAO`:338-364): `forest_cover_id`; `forest_cover_layer_id` (OUT of the layer call); `p_tree_species_code = getSpeciesCode()`; `p_tree_species_pct = getSpeciesPercent()`; `p_avg_age = getAverageAge()`; `p_avg_height = getAverageHeight()`.

**Derivation – species_order** (`S`:3024-3041): `MAX(species_order)` from `results_accumu_species_temp` for the same `(forest_cover_id, forest_cover_layer_id)`. The result is 1 if none exist, else max + 1. **The order is the XML document order within the layer**, starting at 1. No existing DB lookup is done.

**Temp table `RESULTS_ACCUMU_SPECIES_TEMP`** (`S`:3043-3059):

| Column | Value |
|---|---|
| forest_cover_id | as passed |
| forest_cover_layer_id | as passed |
| tree_species_code | `UPPER` |
| tree_species_pct | as passed |
| avg_age | as passed |
| avg_height | as passed |
| species_order | derived above |
| submitted_by | as passed |

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception (for example species_order overflowing NUMBER(3) beyond 999) | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_SPECIES procedure` | Fatal | `S`:3022, 3060-3069 |

---

#### ACCUMULATE_DAMAGE (`S`:3078-3127)

**Parameters ← Java** (`DAO`:367-395). The positional order is fc_id, layer_id, opening_id: `forest_cover_id`; `forest_cover_layer_id`; `opening_id`; `p_silv_damage_agent_code = getDamageAgentCode()`; `p_incidence_pct = getIncidencePercent()`; `p_incidence_area = getIncidenceArea()`.

**Processing**: the id is always new, from `fr_seq.NEXTVAL` (`S`:3094-3096). There are no lookups.

**Temp table `RESULTS_ACCUMU_DAMAGE_TEMP`** (`S`:3100-3116):

| Column | Value |
|---|---|
| forhealth_rslt_id | `fr_seq.NEXTVAL` |
| forest_cover_id | as passed |
| forest_cover_layer_id | as passed |
| opening_id | as passed |
| silv_damage_agent_code | `UPPER` |
| incidence_pct | as passed |
| incidence_area | as passed |
| submitted_by | as passed |

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_DAMAGE procedure` | Fatal | `S`:3117-3126 |

---

#### ACCUMULATE_MILESTONE (`S`:3135-3213; PROD `P`:3152-3232)

**Called** once per `MilestoneDeclaration` of the opening. This happens after the disturbances and before the activities (`COP`:133-137, 285-298).

**Parameters ← Java** (`DAO`:398-425)

| Proc param | Java |
|---|---|
| `p_opening_id` | openingId |
| `p_standards_unit_id` | `getStandardsUnitId()` |
| `p_silv_milestone_type_code` | `getMilestoneType()` |
| `p_declared_date` | `getDeclarationDate()` |
| `p_comment_text` | `getComment()` |
| **PROD only:** `p_ext_feas_declared_ind` | `getExtentFeasibleDeclaredInd()` (Boolean → Y/N/NULL, `DAO`:413; `P`:3158) |
| `p_results_submission_id` | submissionId |

**Lookups**

1. Finds the SSU id from the **live** `stocking_standard_unit WHERE opening_id = p AND standards_unit_id = UPPER(p)`. The last row wins (`S`:3151-3171). It does **not** check `results_accumu_standards_temp`, so an SU that is new in this submission resolves to NULL.
2. Reads revision_count from `stocking_milestone WHERE silv_milestone_type_code = UPPER(p) AND stocking_standard_unit_id = <ssu>`, defaulting to 1 (`S`:3158-3182).
3. The SSU id itself is **not** stored in the temp table; only `standards_unit_id` is.

**Temp table `RESULTS_ACCUMU_MILESTONE_TEMP`** (`S`:3186-3202; `P`:3205-3222):

| Column | Value |
|---|---|
| standards_unit_id | `UPPER` |
| silv_milestone_type_code | `UPPER` |
| opening_id | as passed |
| declared_date | as passed |
| comment_text | raw |
| (PROD) extent_feasible_declared_ind | raw |
| results_submission_id | as passed |
| submitted_by | as passed |
| revision_count | from the lookup, default 1 |

**Validation rules**

| # | Condition | Error number | Exact message | Fatal/warning | file:line |
|---|---|---|---|---|---|
| 1 | Any DB exception (for example comment_text longer than the column) | none (literal) | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_MILESTONE procedure` | Fatal | `S`:3203-3212 |

---

#### Risky or surprising behaviour to reproduce (or consciously fix)

1. **The checked-in DDL is stale**. PROD has the CBST indicator on planting and the extent-feasible indicator on milestones (`P`:2638, 3158). The Java agent requires both.
2. **Only one coded validation exists in this whole section**: amendment comment > 2000 characters → error 303, fatal (`S`:1692). It applies to any action code, even though the comment is only passed when a `StandardsAmendment` exists. Everything else is a WHEN OTHERS literal and fatal, so DB constraint and column-size failures act as validations.
3. **Errors go to `RESULTS_PRO_XML_SUBS_TEMP`**, not `RESULTS_VAL_XML_SUBS_TEMP`. `p_error_message` returns **all** accumulated PRO errors joined with `;`, so a later procedure would re-report earlier errors (`S`:655-668).
4. **The BEC validity result is discarded**. A valid BEC is normalized to DB casing; an invalid one is stored TRIMmed but not uppercased (`S`:1675-1690; `BGC`:141-163).
5. **regen_obligation_ind is derived only for prescription amendments** (action `'A'` on a non-site-plan): Y if a regen delay is given, N if an early or late offset is given (`S`:1724-1733).
6. **The SU match requires a `stocking_ecology` row** (inner join). Without one, a new SSU id is generated (`S`:1655-1659).
7. **The ATU id hidden in the licensee id** (undocumented): an all-digit licensee id matches `activity_treatment_unit_id` within the opening and swaps in the real licensee id. It has no base-code filter, even for disturbances (`S`:2252-2259, 2273-2283, 2459-2466, 2480-2490).
8. **Silviculture treats any action other than `'U'` as an insert** (new ATU id). **Disturbance leaves the ATU id NULL** for codes other than `'I'`/`'U'`. Both comparisons are case-sensitive, before the `UPPER` on insert (`S`:2268, 2303, 2471, 2515).
9. **Update fallbacks are fuzzy**: disturbance matches on completion date plus gross area (`S`:2288-2296). Silviculture matches on base, technique or NULL, and method or NULL (`S`:2498-2508). Ambiguous or no matches are swallowed. The licensee-id cursor loops take the **last** row.
10. **Disturbance values**: `results_ind` is always `'Y'` (`v_results_ind` is never set, `S`:2362). `silv_technique_code` is NULL. The CP becomes `' '` when a file id is present and the CP is blank (`S`:2316-2320).
11. **Seedlot is LPADded/truncated to 5 characters** (`S`:2661). The planting revision_count lookup is dead code.
12. **Polygon**: `silv_polygon_no` comes from the XML polygon licensee id. A new forest_cover_id is generated unless the polygon is spatial-only, in which case the existing id is looked up and duplicates are fatal (`S`:2757-2787). The SU link checks the temp SUs first, then the live ones.
13. **Milestone SU lookup uses only the live `stocking_standard_unit`**, never the temp table (`S`:3151-3156).
14. **Forest cover layer code is not uppercased or defaulted** (`S`:2981). Species order is the XML order per layer (`S`:3037-3041).
15. **`ACCUMULATE_STANDARDS_LAYER`'s error text names the wrong procedure** (`_SPP`) and has no SQLCODE (`S`:2068-2071).
16. **The standards layer spp existence check still filters on `preferred_ind`**, despite the Rls 2.4 history note saying it was removed (`S`:62-63, 2105, 2113).
17. **Java field remaps**: `StandardsLayer.wellSpaced` → `target_stocking`; `heightRelativeToCompCode` → `tree_size_unit_code` (`DAO`:538, 547).

## 7. Validation rules: opening, tenure, amalgamation, standards, milestones

### D. Opening validation (`RESULTS_OPENING_VALIDATION`)

Source of truth: the DBP01 production dump of Oct 2023 at `scripts/4.33.0/database-prod/{pkg,fnc}` (cp1252). **All file:line citations point into that dump.** `ROV:n` means `scripts/4.33.0/database-prod/pkg/RESULTS_OPENING_VALIDATION.PKS` line n. A bare `X.PKS:n` is in `.../database-prod/pkg/`, and `fnc/X.FNC:n` is in `.../database-prod/fnc/`. A whitespace-insensitive diff shows that the validation logic in RESULTS_OPENING_VALIDATION, RESULTS_OPENING, RESULTS_XML_ERRORS, RESULTS_STANDARDS, RESULTS_STOCKING_LAYER(_AMD/_SPECIES/_SPP_AMD) and the fnc helpers used here is identical to `database/ddl`. Only the header lines differ, so ddl line = prod line − 12 in package bodies. RESULTS_MILESTONES and RESULTS_XML_SUBMISSION have prod-only changes (the `ext_feas_declared_ind` and `climate_based_seed_xfer_ind` columns, and FTSBF default-category code commented out at prod RESULTS_XML_SUBMISSION.PKS:1266-1283). None of these changes touches a rule in this section. `Sil_Get_Sb_Fund_Ind` is not in either tree. Message text comes from `database/dml/RESULTS_ADD_ERROR_REFERENCE.sql` with `scripts/4.27.0/00/dml/RESULTS_ERROR_REFERENCE.{INSERT,UPDATE}.sql` and `scripts/4.28.0/00/dml/RESULTS_ERROR_REFERENCE_UPDATE.sql` applied on top. Those updates touch ids 44, 142 and 242 in this section, and the text is unchanged.

#### D.0 Conventions that apply to every rule below

- **Action codes** (`RESULTS_CONSTANTS.PKS:51-57`): `I` = insert, `O` = amalgamation, `U` = update, `C` = correction, `V` = approved variation, `A` = major amendment, `M` = minor amendment. "Adding" (`b_adding`) means `I` or `O` (ROV:522).
- **How errors are emitted.** Every rule calls `Results_Xml_Errors.insert_xml_errors2(n, suffix, NULL, p_results)` (`RESULTS_XML_ERRORS.PKS:306-346`). That inserts one row into `RESULTS_VAL_XML_SUBS_TEMP.errors`. The row text is `'%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_<n>.htm:[<n>]% ' || ERROR_OUT_STRING || suffix` (`RESULTS_XML_ERRORS.PKS:171-188`). An id that is missing from the table produces `NO_DATA_FOUND for Error Number:<n>`. The suffix is usually `' Value: <x>'`. The tables below show the suffix after the message.
- **Fatal vs warning.** This package has no warning tier. `OPENING_VALIDATION` (ROV:1996-2015) runs `validate_opening`, `validate_amalg`, `validate_tenure`, `validate_standards` and `validate_milestones` in that order. It then calls `return_errors2`, which opens the result cursor on `RESULTS_VAL_XML_SUBS_TEMP` and deletes the rows (`RESULTS_XML_ERRORS.PKS:140-162`). The `RESULTS_XML_SUBMISSION` header (`RESULTS_XML_SUBMISSION.PKS:31-33`) says `PROCESS_XML_SUBMISSION` runs only "if no errors returned". So **every row written is fatal: the submission is rejected**. All validators run and collect errors; they do not stop at the first one. The exceptions are noted below.
- **Unexpected exceptions.** Each sub-procedure has a `WHEN OTHERS` handler that writes the literal text `'An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_OPENING_VALIDATION.<PROC> package/procedure ...'` with error number 0. That row is fatal, and the rest of that sub-procedure is skipped. The other sub-procedures still run (ROV:955-958, 1427-1429, 1892-1895, 1981-1984, 2010-2013). `validate_amalg` has no handler, so an exception there propagates to `OPENING_VALIDATION`'s handler, and the later validators (tenure, standards, milestones) do not run (ROV:1092, 2010).
- **Code-table validity.** "Active" below means `effective_date <= SYSDATE AND expiry_date >= SYSDATE`. It is evaluated at validation time, not against the submission date (ROV:421-460).
- **Temp tables read:** `RESULTS_ACCUMU_OPENING_TEMP`, `RESULTS_ACCUMU_TENURE_TEMP`, `RESULTS_ACCUMU_AMALG_TEMP`, `RESULTS_ACCUMU_STANDARDS_TEMP`, `RESULTS_ACCUMU_MILESTONE_TEMP`, `RESULTS_ACCUMU_STOCK_LYR_SPP`/`RESULTS_ACCUMU_STOCK_LAYER`, and `RESULTS_XML_SUBMISSION_TEMP` (submitter: `client_number`, `client_locn_code`, `user_client_number`, `user_client_locn_code`, `user_is_ministry_ind`, `admin_district_no`, `submission_timestamp`). The code assumes one opening per submission (ROV:1343-1346). For an `I` (insert), the temp `opening_id` already holds a new `o_seq.NEXTVAL` (`RESULTS_XML_SUBMISSION.PKS:1126-1140`). For an `O` (amalgamation), it holds a new id when the opening is identified by block (`RESULTS_XML_SUBMISSION.PKS:1144-1150`). The update authorization check (who may update an existing opening) happens before this package, in `results_xml_submission.valid_opening` (ROV:110-111).

#### D.1 Spatial-only determinations (skip conditions)

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| S1 | `opening_spatial_only(opening_id)` is TRUE only when all three hold. (a) Exactly 1 row exists in `RESULTS_ACCUMU_OPENING_TEMP` for the opening that joins to an existing `OPENING` row and has `action_code='U'`. That row must have all of these NULL: `max_allow_permnt_access_pct`, `open_category_code`, `opening_gross_area`, `opening_locn_name`, `prev_age_class_code`, `prev_height_class_code`, `prev_site_index`, `prev_site_index_source_code`, `prev_tree_spp1_code`, `prev_tree_spp2_code`, `prev_stocking_status_code`, `prev_stocking_class_code`, `licensee_opening_id`. It must also have `NVL(sp_exempt_ind,'N')='N'` and `spatial_present_ind='Y'`. (b) No rows exist in `RESULTS_ACCUMU_TENURE_TEMP` for the opening. (c) Either no `RESULTS_ACCUMU_STANDARDS_TEMP` rows exist for the opening, or `standard_spatial_only` is TRUE. | n/a | n/a | Skip condition. When TRUE, it skips all of `validate_opening`'s opening checks (ROV:520) and its tenure-loop checks (ROV:866). It also suppresses error 236 (ROV:1879). It does **not** skip `validate_tenure`, `validate_amalg` or `validate_milestones`. `RESULTS_PROCESS_XML.PKS:1852,2059` uses it as well. | ROV:1519-1592 |
| S2 | `standard_spatial_only(opening_id)` is TRUE when all three hold. (a) The submitted SU count in `RESULTS_ACCUMU_STANDARDS_TEMP` for the opening is > 0. (b) The submitted count equals the existing `STOCKING_STANDARD_UNIT` count for the opening. (c) The number of submitted SUs that are "spatial only" equals the existing count. A submitted SU is "spatial only" when these are all NULL: `max_allow_soil_disturbance_pct`, `bgc_zone_code`, `bgc_subzone_code`, `bec_site_series`, `bgc_variant`, `bgc_phase`, `standards_regime_id`, `net_area`, `regen_delay_offset_yrs`, `regen_obligation_ind`, `early_offset_yrs`, `late_offset_yrs`, `amendment_rationale_comment`. It must also have `spatial_present_ind='Y'`, and both `stocking_standard_unit_id` and `standards_unit_id` must match an existing SSU of the opening. So every existing SU must be resubmitted with geometry only. `bec_site_type`, `bec_seral` and layer data are **not** checked. | n/a | n/a | Skip condition. When TRUE, all SU edits in `VALIDATE_STANDARDS` are skipped (ROV:1753). It is all-or-nothing per opening. `RESULTS_PROCESS_XML.PKS:896` uses it as well. | ROV:1440-1510 |

#### D.2 CHECK_LICENSEE (insert/amalg authorization). Called from VALIDATE_OPENING and raises error 41.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| L1 | Skip (returns 'T', meaning authorized) if `action_code NOT IN ('I','O')`. Updates are authorized earlier in `results_xml_submission.valid_opening`. A NULL action also returns 'T', because `NULL NOT IN` is not TRUE, so the code falls through to the later checks. | n/a | n/a | skip | ROV:153-155 |
| L2 | The tenure used is the **last** row of `RESULTS_ACCUMU_TENURE_TEMP` for the opening, ordered by `forest_file_id, cutting_permit_id, timber_mark, cut_block_id`. Only that one tenure is checked. Its cutting permit defaults to `' '` when NULL. | n/a | n/a | how the input is chosen | ROV:158-164 |
| L3 | Private-mark adjustment. If `RESULTS_FILE_IS_PRIVATE_MARK(file)='Y'` or `SUBSTR(RESULTS_GET_FILE_TYPE_CODE(file),1,3)='A06'`, set cutting permit to NULL and timber mark to the file id. The private-mark test is: `PROV_FOREST_USE.file_type_code` joins to `PRIVATE_MARK_TYPE_CODE`. The file type comes from `PROV_FOREST_USE`. | n/a | n/a | how the input is chosen | ROV:168-172; fnc/RESULTS_FILE_IS_PRIVATE_MARK.FNC:20-32; fnc/RESULTS_GET_FILE_TYPE_CODE.FNC:23-32 |
| L4 | Skip (return 'T') if no tenure was submitted (`forest_file_id IS NULL`). | n/a | n/a | skip | ROV:175-177 |
| L5 | Skip (return 'T') if `RESULTS_XML_SUBMISSION_TEMP.user_client_number` (last row) is NULL, meaning the submitter is not a client (e.g. a ministry user with no client). The **user's** client is used, not the client named in the submission (PT#29521). The client location is ignored. | n/a | n/a | skip | ROV:179-186, ROV:52-55 |
| L6 | Authorized if at least one row in this union has `forest_file_id = submitted file`, `client_number = user_client_number`, `cut_block_id LIKE NVL(submitted cut_block_id,'%')` and `cb_skey IS NOT NULL`. Union part 1: `FOREST_FILE_CLIENT` with `forest_file_client_type_code='A'` (licensee of the file), joined to every `CUT_BLOCK` of the file. Union part 2: `CUT_BLOCK_CLIENT` with `cut_block_client_type_code IN ('O','R')` (block licensee or obligation holder), joined to `CUT_BLOCK` on `cb_skey`. The cutting-permit predicate `(NVL(cb.cutting_permit_id,v_cp) IS NOT NULL OR UPPER(cb.cutting_permit_id) LIKE NVL(UPPER(v_cp),'%'))` is always TRUE when v_cp=`' '` (the non-private-mark case), so **the cutting permit is not matched**. In the private-mark case (v_cp NULL) it keeps only blocks with a non-NULL cutting permit. `LIKE` makes `%`/`_` in the submitted cut_block_id act as wildcards. | n/a | n/a | authorization rule | ROV:188-217 |
| L7 | Fallback. If the L6 count is 0 and `Sil_Get_Sb_Fund_Ind(file)='Y'`, the submitter is authorized (a BCTS small-business-fund file). `Sil_Get_Sb_Fund_Ind` is an external SIL function that is **not in this repo**. Its name suggests it reads `HARVEST_SALE.SB_FUND_IND`. | n/a | n/a | authorization rule | ROV:219-229 |
| L8 | Not authorized: `check_licensee` returns 'F' and VALIDATE_OPENING writes error 41 with suffix `' Value: '||opening_id`. Note the value is the internal opening_id, which for an insert is the new sequence value. | 41 | The submitting client does not match the opening submitted. | Fatal (row written) | ROV:564-569 |
| L9 | An exception inside CHECK_LICENSEE writes the literal `'An <code>,<msg> error has occurred in RESULTS_ACTIVITY_VALIDATION.CHECK_LICENSEE function.'` (the package name is wrong in the source) straight into `RESULTS_VAL_XML_SUBS_TEMP` and returns NULL. The NULL return means no 41 is raised, but the literal row is still fatal. | literal | (see condition) | Fatal (row written) | ROV:238-244 |

#### D.3 VALIDATE_OPENING: opening header rules (loop over `RESULTS_ACCUMU_OPENING_TEMP` outer-joined to `OPENING`)

These checks are skipped entirely when `opening_spatial_only` is TRUE (ROV:520).

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| O1 | If `open_category_code` is submitted and it is not an active `OPEN_CATEGORY_CODE`, raise 57 with suffix `' Value: '||code`. | 57 | The open category code submitted is not a valid value. | Fatal | ROV:525-535, 456-460 |
| O2 | `b_viewable_category := RESULTS_IS_CATEGORY_VIEWABLE(code)`. The function returns 'Y' if an `OPEN_VIEWABLE_CATEGORY` row exists with that category and `opening_status_code IS NULL`, else 'N'. It is set **only when a valid category was submitted**. Otherwise it stays NULL, and **every previous-stand rule O9-O19 is skipped** because they all test `= 'N'`. | n/a | n/a | gate | ROV:539-541; fnc/RESULTS_IS_CATEGORY_VIEWABLE.FNC:26-36 |
| O3 | If action=`V` and the opening is not a Site Plan, raise 263. `results_opening.is_site_plan` is TRUE when the existing `STOCKING_STANDARD_UNIT` count for the opening is > 0 and at least one SSU has a non-NULL `standards_regime_id`. | 263 | Approved Variation submission is only allowed for Site Plans. | Fatal | ROV:544-551; RESULTS_OPENING.PKS:185-210 |
| O4 | If action=`M` and the opening is a Site Plan (same test as O3), raise 328. | 328 | Minor Amendment action is not allowed on a Site Plan. Please re-submit with the correct action code. | Fatal | ROV:554-561 |
| O5 | Licensee authorization (see D.2). Raises 41. | 41 | The submitting client does not match the opening submitted. | Fatal | ROV:564-569 |
| O6 | Status check for update. If action IN (`U`,`V`,`M`) and the existing `OPENING.opening_status_code NOT IN ('APP','FG')`, raise 43 with suffix `' Value: '||status`. If the opening row is missing, the status is NULL and no error is raised. The status variable is not reset between rows. Actions `C` and `A` are not covered by this branch. | 43 | To update an opening the status of the opening must be Approved or Free Growing. | Fatal | ROV:572-588 |
| O7 | Status check for amendment (the ELSIF branch of O6). If `is_prescription_amendment` (action=`A` and NOT `is_site_plan`) and the status is `NOT IN ('APP','AMD')`, raise 233. A Site Plan with action `A` is not checked here. | 233 | To amend an opening the status of the opening must be approved or amended. | Fatal | ROV:590-595; RESULTS_XML_SUBMISSION.PKS:608-617 |
| O8a | Opening-key existence. Only when all of `mapsheet_grid`, `mapsheet_letter`, `mapsheet_square`, `mapsheet_quad`, `mapsheet_sub_quad` and `opening_number` are non-NULL. Look up the `OPENING` row with exact equality on all six (`get_opening_id_from_mapsheet`, first row). If none is found and action IN (`U`,`V`,`M`), raise 44 with suffix `' Value: '||grid||letter||' '||square||' '||quad||'.'||subquad||' '||number`. | 44 | The opening keys submitted do not exist in RESULTS. | Fatal | ROV:599-618; RESULTS_OPENING.PKS:652-681 |
| O8b | Same lookup as O8a. If a row is found and action IN (`I`,`O`), raise 142 with the same suffix. Actions `C` and `A` are not checked. | 142 | The opening keys submitted already exists in RESULTS. | Fatal | ROV:619-624 |
| O8c | If `TRIM(mapsheet_grid)` is non-NULL and not in `'82','83','92','93','94','082','083','092','093','102','103','104','105','114'`, raise 45. | 45 | The mapsheet grid number submitted is not valid. | Fatal | ROV:628-634 |
| O8d | If `mapsheet_letter` is non-NULL and not in `A`-`P` or `W` (case-sensitive), raise 46. `mapsheet_square` and `opening_number` have no format check here. | 46 | The mapsheet letter submitted is not valid. | Fatal | ROV:636-642 |
| O8e | If `mapsheet_quad` is non-NULL and not in `'0'`..`'4'`, raise 187. | 187 | The mapsheet quad submitted is not valid. | Fatal | ROV:644-650 |
| O8f | If `mapsheet_sub_quad` is non-NULL and not in `'0'`..`'4'`, raise 188. | 188 | The mapsheet sub quad submitted is not valid. | Fatal | ROV:652-658 |
| O9 | Only when viewable='N'. If `prev_stocking_status_code` is submitted and is not an active `STOCKING_STATUS_CODE`, raise 48. | 48 | The previous stocking status code submitted is not a valid value. | Fatal | ROV:661-671 |
| O10 | Only when viewable='N'. If `prev_stocking_status_code` is NULL and the action is adding (`I`/`O`), raise 279 with suffix `' Not submitted: Stand Type'`. | 279 | The following Previous Stand information must be provided: Stand Type, First Species and Site Index. | Fatal | ROV:672-678 |
| O11 | Only when viewable='N'. If `prev_tree_spp1_code` is submitted and is not an active `TREE_SPECIES_CODE`, raise 49. | 49 | The first previous tree species code submitted is not a valid value. | Fatal | ROV:683-695 |
| O12 | Only when viewable='N'. If `prev_tree_spp2_code` is submitted and is not an active `TREE_SPECIES_CODE`, raise 50. | 50 | The second previous tree species code submitted is not a valid value. | Fatal | ROV:698-710 |
| O13 | Only when viewable='N'. If both `prev_tree_spp1_code` and `prev_tree_spp2_code` are NULL and the action is adding, raise 279 with suffix `' Not submitted: First Species'`. Spp2 alone is accepted, because it is moved to spp1 on insert. | 279 | (as O10) | Fatal | ROV:714-723 |
| O14 | Only when viewable='N'. If `prev_age_class_code` is submitted and is not an active `AGE_CLASS_CODE`, **or** it is NULL and the action is adding, raise 51 with suffix `' Value: '||code` (empty when NULL). | 51 | The previous age class code submitted is not a valid value. | Fatal | ROV:726-744 |
| O15 | Only when viewable='N'. Same pattern as O14 for `prev_height_class_code` / `HEIGHT_CLASS_CODE`. | 52 | The previous height class code submitted is not a valid value. | Fatal | ROV:747-765 |
| O16 | Only when viewable='N'. Same pattern as O14 for `prev_stocking_class_code` / `STOCKING_CLASS_CODE`. | 53 | The previous stocking class code submitted is not a valid value. | Fatal | ROV:768-786 |
| O17 | Only when viewable='N'. If both `prev_site_index_source_code` and `prev_site_index` are submitted and the source code is not an active `SITE_INDEX_SOURCE_CODE`, raise 54. The numeric range of the site index is not checked here. | 54 | The previous site index source code submitted is not a valid value. | Fatal | ROV:789-800 |
| O18 | Only when viewable='N'. If the site index is submitted but the source code is NULL, raise 55 with suffix `' Value: '||site_index`. | 55 | The previous site index source code is mandatory when site index submitted. | Fatal | ROV:801-805 |
| O18b | Only when viewable='N'. If the source code is submitted but the site index is NULL, raise 56. | 56 | The previous site index source code must be blank when site index is not submitted. | Fatal | ROV:806-810 |
| O19 | Only when viewable='N'. If `prev_site_index` is NULL and the action is adding, raise 279 with suffix `' Not submitted: Site Index'`. | 279 | (as O10) | Fatal | ROV:814-822 |
| O20 | Tenure-mandatory category on insert. If `open_category_code` is submitted (valid or not), it exists in `OPEN_CATEGORY_SITE_PLAN_CODE` (count=1), `RESULTS_ACCUMU_TENURE_TEMP` has 0 rows (any opening), and action=`I` (not `O`), raise 181 with suffix `' Value: '||category`. | 181 | Tenure must be submitted with this category of opening. | Fatal | ROV:825-840 |
| O21 | Gross-area tolerance. This runs when `NVL(opening_gross_area,0) >= 0`, which is always except for a negative area; a negative area gets no error here. Exhibit A area = `SUM(CUT_BLOCK_OPEN_ADMIN.planned_gross_block_area)` over the rows whose `(forest_file_id,cutting_permit_id,cut_block_id)` is in (the submitted tenure UNION the existing CBOA tenure of this opening). Tuple `IN` never matches NULL cutting permits. The area is **out of tolerance only when `gross_area > 1000` AND `gross_area >= exhibit_A * 1.25`**. A NULL gross area or a NULL exhibit A area counts as in tolerance. Suffix: `' Value: Opening Gross Area '||gross||' Exhibit A Area: '||exhA`. | 251 | Opening Gross Area is not within allowed range. | Fatal | ROV:844-855, 484-494; RESULTS_OPENING.PKS:258-278 |

#### D.4 VALIDATE_OPENING: tenure loop (over all `RESULTS_ACCUMU_TENURE_TEMP` rows)

These checks are skipped per row when `opening_spatial_only(tenure.opening_id)` is TRUE (ROV:866). The loop reuses `v_open_category_code` and `v_action_code` from the **last** opening row (ROV:515-517).

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| T0 | Key derivation, not a check. Cutting permit := `NVL(cp,' ')`. If `timber_mark` is NULL, take `CUT_BLOCK.timber_mark` where file = file AND cp = cp (so a CUT_BLOCK with a NULL cp never matches `' '`); the last row wins. If file IS NULL (the cp is never NULL after NVL), take file/cp from `CUT_BLOCK` where timber_mark = tm AND cut_block_id = cb. | n/a | n/a | derivation | ROV:868-885, 467-475 |
| T1 | Only when a category is submitted and it is in `OPEN_CATEGORY_SITE_PLAN_CODE`. If `cut_block_id IS NULL` and action ≠ `O`, raise 58 with suffix `' Value: '||category`. With a NULL action, `!=` evaluates to NULL and no error is raised. | 58 | Tenure information must be submitted for this category of Opening. | Fatal | ROV:889-901 |
| T2 | ELSIF file, cp and tm are all NULL: raise 59. **Unreachable**, because cp is never NULL after NVL. | 59 | Tenure information must be submitted for this category of Opening. | Fatal (dead code) | ROV:902-908 |
| T3 | ELSIF file is non-NULL, cp NULL and tm NULL: raise 60. **Unreachable** for the same reason. | 60 | Tenure information must be submitted for this category of Opening. | Fatal (dead code) | ROV:909-915 |
| T4 | ELSIF file is NULL (not derivable), cp non-NULL and tm NULL (not derivable): raise 61. | 61 | Tenure information must be submitted for this category of Opening. | Fatal | ROV:916-923 |
| T5 | Intended rule: when action IN (`U`,`V`,`M`) with a site-plan category, the submitted tenure set (file, cp, tm, cb, prime ind) must equal the existing CBOA set, in both directions (MINUS). Raise 175. **Dead code**: it fires only `IF v_error = 0`, and `v_error` is NULL or nonzero, never 0. | 175 | The opening submitted for update must include any tenure that exists for that opening. | Fatal (never raised) | ROV:925-949 |

#### D.5 VALIDATE_AMALG (loop over `RESULTS_XML_SUBMISSION_TEMP` x `RESULTS_ACCUMU_AMALG_TEMP` **inner-joined** to `OPENING`)

Amalg rows whose `opening_id` is not in `OPENING` are dropped silently: no error is raised and they are not counted. The action comes from the first `RESULTS_ACCUMU_OPENING_TEMP` row (ROV:1017-1019). This procedure has no spatial-only skip and no exception handler.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| A1 | If amalg rows exist and action ≠ `O`, raise 229 once with suffix `' Value: Action '||action`. The message text says `'A'`, but the code requires `O`. With a NULL action, `!=` is NULL, so the ELSE (amalg) branch runs instead. | 229 | Action must be 'A' if amalgamating Openings. | Fatal | ROV:1028-1032 |
| A2 | Per row: if `results_opening.user_can_update_opening(opening_id, user_is_ministry_ind, admin_district_no(user org), user_client_number, user_client_locn_code)` is FALSE, raise 227. The suffix is `' Value: Opening ID <id> Licence/CP/Block <f>/<cp>/<cb>'` with `Not submitted` for NULLs. The function grants access in this order. (1) The opening's category/status is viewable: an `OPEN_VIEWABLE_CATEGORY` row with `viewable_ind='Y'` where the status matches or the status is NULL. Anyone may then proceed. (2) BCTS user (`user_is_ministry_ind='Y'` and client not NULL): the client is `FOREST_FILE_CLIENT` type 'A' on any CBOA file of the opening, or `CUT_BLOCK_CLIENT` type 'O'/'R' on any CBOA block. Failing that, the user org equals `RESULTS_GET_BCTS_ORG_UNIT_NO`, which is `HARVEST_SALE.bcts_org_unit` for the prime-licence CBOA file. (3) Ministry user: the user org equals `OPENING.admin_district_no`, or the district has `ORG_UNIT.rollup_region_no = user org`, or the user org has `org_level_code='H'`. (4) Client: same A/O/R test as (2). (5) Otherwise denied. | 227 | You do not have authority to amalgamate this opening. | Fatal | ROV:1041-1048; RESULTS_OPENING.PKS:356-473; fnc/RESULTS_GET_BCTS_ORG_UNIT_NO.fnc |
| A3 | Per row: if `OPENING.opening_status_code ≠ 'APP'`, raise 228 (`opening_can_be_amalgamated` = status `'APP'` only; the message text also mentions FG). | 228 | Opening Status must be Approved or Free Growing in order to amalgamate. | Fatal | ROV:1050-1053; RESULTS_OPENING.PKS:285-291 |
| A4 | Per row: if `OPENING.admin_district_no` differs from the previous row's, raise 231. Each mismatch between consecutive rows raises one error; the row order is unspecified. | 231 | All openings submitted for amalgamation must be from the same district. | Fatal | ROV:1056-1062 |
| A5 | Action=`O` and fewer than 2 (joined) amalg rows: raise 230 with suffix `' Value: Submitted Openings=<n>'`. | 230 | You must include at least two Openings to amalgamate. | Fatal | ROV:1066-1072 |
| A6 | Action=`O` and more than 1 row with `primary_opening_ind='Y'`: raise 242. Having **no** primary is not checked. | 242 | Only one Opening in an Amalgamation may be the Primary Opening. | Fatal | ROV:1074-1078 |
| A7 | Action=`O`: for each distinct (file, cp, cb) among amalg rows whose `opening_id` occurs more than once in `RESULTS_ACCUMU_AMALG_TEMP`, raise 243 with suffix `' Value: Amalg Licence/CP/Block: f/cp/cb'`. | 243 | Opening was submitted for Amalgamation more than once. | Fatal | ROV:1081-1087, 1004-1013 |

#### D.6 VALIDATE_TENURE (each `RESULTS_ACCUMU_OPENING_TEMP` row x each `RESULTS_ACCUMU_TENURE_TEMP` row, with no opening filter)

This procedure has no spatial-only skip. Cutting permit := `NVL(cp,' ')` (ROV:1209). `v_new_forest_file_id` and `v_timber_org` are **not reset** between rows.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| N1 | If action=`O` and at least one tenure row exists, raise the user exception, write 244 once, and **end VALIDATE_TENURE**. This skips 309/69/70 and the checks for all remaining rows. | 244 | Tenure information may not be submitted with an Amalgamation request. | Fatal | ROV:1201-1204, 1424-1426 |
| N2 | If the file is submitted and is not in `PROV_FOREST_USE.forest_file_id`, raise 64 with suffix `' Value: '||file`. Because the "found" variable is never reset, a bad file after a good one is not flagged. | 64 | The licence number submitted does not exist in RESULTS. | Fatal | ROV:1213-1223, 1172-1175 |
| N3 | Intended rule: file + cp + tm submitted, and no `CUT_BLOCK_OPEN_ADMIN` row for file + cp, raise 65. **Unreachable**: the test is `v_timber_mark IS NULL` after a loop that only overwrites a non-NULL mark. | 65 | The licence number and cutting permit does not exist in RESULTS. | Fatal (dead code) | ROV:1226-1239, 1177-1181 |
| N4 | District match. If the timber mark (submitted, or the last distinct CBOA mark for file+cp from N3) is non-NULL, compare `RESULTS_XML_SUBMISSION_TEMP.admin_district_no` with `HARVESTING_AUTHORITY.forest_district`, joined via `HARVESTING_HAULING_XREF.hva_skey` where `timber_mark=tm` (last row). Raise 66 with suffix `' Value: '||tm` when both are non-NULL and differ. | 66 | The district submitted does not exist in RESULTS for the timber mark submitted. | Fatal | ROV:1242-1257, 1183-1192 |
| N5 | Only if `cut_block_id` is submitted. Count `CUT_BLOCK` rows matching (tm, file, cp=`NVL(cp,' ')`, cb). If 0, match (file, cp, cb). If 0, match (tm, cb). If still 0, raise 67 with suffix `' Value: Licence No. f Cutting Permit cp Cut Block cb'`. A `CUT_BLOCK` with a NULL cp only matches through the (tm, cb) step. | 67 | The tenure information submitted does not exist in FTA. | Fatal | ROV:1260-1286, 1310-1314 |
| N6 | Only if `cut_block_id` is submitted. Count `CUT_BLOCK_OPEN_ADMIN` rows matching (file, cp, cb, tm). If 0, match (file, cp, tm). If 0, match file only. If 0 and action IN (`U`,`V`,`M`), raise 68 (same suffix as N5). In effect this only requires the licence to exist somewhere in CBOA. | 68 | The tenure information submitted does not exist in RESULTS. | Fatal | ROV:1289-1309, 1315-1321 |
| N7 | Tenure already used. Raise 13 if any `CUT_BLOCK_OPEN_ADMIN` row has the same file, `cp=NVL(cp,' ')`, cb and tm, with `opening_id IS NOT NULL AND opening_id <> this opening`. Because of the equality on tm and cb, a NULL tm or cb never matches. Applies to every action except `O`. | 13 | The tenure submitted already exists in RESULTS. | Fatal | ROV:1326-1339 |
| N8 | Duplicate tenure in the submission. Raise 309 if the tenure row count for the opening ≠ the count of distinct (file, cp, cb, tm). | 309 | ESF submission has duplicated tenures | Fatal | ROV:1348-1364 |
| N9 | Prime licence. Build the resulting tenure set as the submitted rows (left-joined to **any** CBOA on file/cp/cb, with no opening filter) UNION the existing CBOA rows of this opening (left-joined to the submitted rows). A row is prime when `NVL(submitted prime_licence_ind, cboa.opening_prime_licence_ind)='Y'`. Raise 69 if the prime count > 1. | 69 | Your submission would have resulted in more than one prime licence for the opening. | Fatal | ROV:1373-1408 |
| N10 | Same calculation as N9. Raise 70 if the prime count = 0, the tenure count > 0 and action ≠ `O`. This also fires on an update that submits no tenure when the existing CBOA has no prime. With a NULL action, `!=` is NULL and no error is raised. | 70 | There must be one prime licence for the tenure information submitted. | Fatal | ROV:1409-1418 |

#### D.7 VALIDATE_STANDARDS (orchestration; the detailed SU, layer and milestone edits are in the sub-fragments)

`rec_sub` is the first row of `RESULTS_ACCUMU_OPENING_TEMP` x `RESULTS_XML_SUBMISSION_TEMP`. The approve date is `OPENING.approve_date` when the opening row exists; that value can be NULL. Otherwise it is `TRUNC(submission_timestamp)` (ROV:1657-1668, 1724-1726). The approve date is passed to the layer validators.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| G1 | Action=`M` and a submitted `standards_unit_id` is not in the existing `STOCKING_STANDARD_UNIT` of the opening: raise 261. Omitting (deleting) an SU is not detected here. | 261 | For a Minor Amendment new SU may not be added. | Fatal | ROV:1728-1737, 1670-1678 |
| G2 | `p_edit_ssid_action` passed to the edits is `'U'` unless the action is `I`/`O`. A NULL action resolves to `'I'`. | n/a | n/a | parameter | ROV:1740-1746 |
| G3 | Per SU row (`RESULTS_ACCUMU_STANDARDS_TEMP` outer-joined to `STOCKING_STANDARD_UNIT`, the 'RG' `STOCKING_MILESTONE` and `STOCKING_STANDARD_UNIT_AMD`), when NOT `standard_spatial_only`, for a prescription amendment (`A` and not a Site Plan): call `results_standards.edit_standard_amd`, passing opening id NULL for `I`/`O` and ssu id NULL if there is no AMD row, the submitter `client_number`/`client_locn_code`, and the submission timestamp. Then call `results_stocking_layer_amd.validate_submission(opening, ssu, approve_date)`. | see sub-fragment | | Fatal (edits write to the same temp table with `p_submission_ind='Y'`) | ROV:1762-1796 |
| G4 | Otherwise (not an amendment): call `results_standards.edit_standard`. It is passed `v_opening_id` (the computed NULL-for-insert `v_call_opening_id` is **unused** on this branch), ssu id NULL if new, and the submitter client, action and timestamp. Then, if `true_action_code ≠ 'M'`, call `edit_standard_obligation`, `results_milestones.regen_no_regen_edit` and `results_stocking_layer.validate_submission`. `true_action_code` maps `U` as follows: on a Site Plan, `U` becomes `V`. On a non-Site-Plan, `U` becomes `M` when no standards temp row has soil disturbance, regime, regen delay, regen obligation, early/late offset or rationale set, **and** `RESULTS_ACCUMU_STOCK_LAYER` is empty, **and** every submitted SSU already exists. Otherwise `U` becomes `C`. Every other action is unchanged. **Argument bug:** `regen_no_regen_edit` gets `p_old_regen_obligation_ind` = the *submitted* `regen_obligation_ind` and `p_new_regen_obligation_ind` = `'Y'` if an RG `STOCKING_MILESTONE` already exists for the SSU, else NULL (ROV:1700, 1854-1860). These look reversed relative to the parameter names; see D.10. | see sub-fragment | | Fatal | ROV:1799-1867; RESULTS_XML_SUBMISSION.PKS:460-530, 629-654 |
| G5 | Spatial-only SU submission combined with a prescription amendment: raise 237 per SU row, with suffix `' Value: Spatial-only Stocking Standard Submission'`. | 237 | Cannot submit spatial-only when Action is 'A' - Amendment. | Fatal | ROV:1868-1872 |
| G6 | No SU rows submitted, action IS NOT NULL (i.e. a Form A) and NOT `opening_spatial_only`: raise 236. | 236 | At least one Stocking Standard must be submitted. | Fatal | ROV:1877-1881 |
| G7 | Preferred-species rule 325 (each SU/layer that has species must have at least one `preferred_ind='Y'`). This rule is **commented out** (reverted 2013-06-14); `no_preferred_species` is never called. | (325) | At least one Preferred Species must be provided. | Not enforced | ROV:1602-1624, 1883-1888 |

#### D.8 VALIDATE_MILESTONES (loop over `RESULTS_ACCUMU_MILESTONE_TEMP`)

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| M1 | Read `OPENING.opening_status_code`. The variable is not reset, and it stays NULL if the opening is missing. If NOT `results_milestones.milestones_can_be_declared(status)`, raise 238 (no suffix) for each milestone row. The helper returns `status IN ('APP','FG')`. A NULL status (a new opening, or an opening missing from the DB) makes `NOT NULL` evaluate to NULL, so the ELSE branch runs and **238 is not raised** (see D.10). | 238 | Milestones may only be declared for Approved and Free Growing Openings. | Fatal | ROV:1941-1954, 87-88 |
| M2 | Otherwise, take `stocking_standard_unit_id` from `STOCKING_STANDARD_UNIT` (opening, standards_unit_id) UNION `RESULTS_ACCUMU_STANDARDS_TEMP` (opening, standards_unit_id), using the first row. If it is NULL, raise 211 with suffix `' Value: Standards Unit ID <su> Milestone Type: <type> Declared Date: YYYY-MM-DD'`. | 211 | The Stocking Standard could not be found for the Milestone Declaration submitted. | Fatal | ROV:1957-1966, 1925-1934 |
| M3 | If the SU is found and `declared_date IS NOT NULL`, call `results_milestones.declare_edits(opening, ssu, type, declared_date, 'Y', ...)` (see the sub-fragment). If `declared_date` is NULL, no edits run. | see sub-fragment | | Fatal | ROV:1968-1976 |

#### D.9 Helper edits called from VALIDATE_STANDARDS: RESULTS_STANDARDS


Source: `RESULTS_STANDARDS.PKS` (cp1252). All three procedures are called by `RESULTS_OPENING_VALIDATION.VALIDATE_STANDARDS` with `p_submission_ind = 'Y'`.

**How errors are raised.** Every rule below goes through `edit_standard_raise_error` (RESULTS_STANDARDS.PKS:375-392). When `p_submission_ind = 'Y'`, it calls `results_xml_errors.insert_xml_errors2(<num>, <sub_error_string>, NULL, p_results)`. That writes one row to `RESULTS_VAL_XML_SUBS_TEMP`, in the form `'%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_<n>.htm:[<n>]% ' || ERROR_OUT_STRING || <sub_error_string>`. Every row in that table is returned to the caller and blocks processing, so every rule here is **fatal**. There is no warning tier.

- The message keys such as `'results.web.usr.database.record.regimeNRF;'` are only used online (`p_submission_ind = 'N'`), where they are appended to `p_error_message`.
- None of these edit procedures calls `RAISE_APPLICATION_ERROR`. The only `RAISE_APPLICATION_ERROR` in the package is in `recalc_standards_from_geom` (line 359), which is not a validation.
- Execution does not stop at the first error. All rules run and accumulate errors.

**Inputs from the caller (VALIDATE_STANDARDS, RESULTS_OPENING_VALIDATION.PKS:1753-1865):**
- `p_stocking_standard_unit_id`
  - For `edit_standard`: NULL when the temp SSU id is not in `STOCKING_STANDARD_UNIT` (new SU).
  - For `edit_standard_amd`: NULL when there is no `STOCKING_STANDARD_UNIT_AMD` row.
- `p_edit_ssid_action` = `'I'` for actions I and O, and `'U'` for all others.
- `p_sub_client_number` = `RESULTS_XML_SUBMISSION_TEMP.client_number`. This is the submitted client, not `user_client_number`.
- `p_submit_date` = `RESULTS_XML_SUBMISSION_TEMP.submission_timestamp`, not truncated.
- `p_audit_mode` is never passed, so it is NULL.

**Derived values used in the rules:**
- `b_update_only` = `results_xml_submission.intention_is_update_only` (RESULTS_XML_SUBMISSION.PKS:460-530). It is TRUE when all three of these hold:
  - No temp SU has any of max soil disturbance, regime, regen offset, obligation ind, early/late offset or rationale.
  - `RESULTS_ACCUMU_STOCK_LAYER` is empty.
  - Every temp SSU id already exists in `STOCKING_STANDARD_UNIT` for the opening.

  It does not look at the action code.
- `v_true_action_code` = `true_action_code` (RESULTS_XML_SUBMISSION.PKS:629-654). Only action `U` is remapped:
  - Site plan → `V`.
  - Otherwise, if `b_update_only` → `M`.
  - Otherwise → `C`.
- Site plan (`results_opening.is_site_plan`, RESULTS_OPENING.PKS:185-210): the opening has at least one SSU and at least one SSU with a non-null `standards_regime_id`.
- Constants:
  - `C_SSID_GRACE_PERIOD_DATE` = 2007-12-31
  - `C_RESULTS_PROD_RLS_DATE` = 2003-12-01
  - `C_SPATIAL_CONVERSION_DATE` = 2005-05-01

  Source: RESULTS_CONSTANTS.PKS:76,81,85.

##### Opening context used by edit_standard and edit_standard_amd

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| C1 | Opening values are read first from the DB: `OPENING` ⋈ `CUT_BLOCK_OPEN_ADMIN` (`opening_prime_licence_ind='Y'`) ⟕ `CUT_BLOCK` (via `cb_skey`). That gives `admin_district_no`, `open_category_code`, CBOA `opening_gross_area`, `CUT_BLOCK.sp_exempt_ind` and `approve_date`. Each value is then overridden by the non-null `RESULTS_ACCUMU_OPENING_TEMP` value. Gross area = `NVL(temp.opening_gross_area, area of submitted opening geometry)`. Approve date = `NVL(opening.approve_date, p_submit_date)`. If the opening has no prime CBOA row, every DB value is NULL. | n/a | n/a | context only | RESULTS_STANDARDS.PKS:977-1007, 1111-1130; 2020-2049, 2143-2161 |

##### edit_ssid (private; called from edit_standard and edit_standard_amd)

Parameters: `p_standards_unit_id` receives the **DB key** `p_stocking_standard_unit_id` (28JUN2017 change, lines 1928, 2562), so `" SU: "` in these messages shows the numeric SSU id, or nothing for a new SU. `p_admin_district_no` = opening district from C1. "Change condition" (CC) means one of these is true:
- An existing SSU row is found (`STOCKING_STANDARD_UNIT.stocking_standard_unit_id` = passed id) with a non-null regime that differs from the submitted regime.
- An existing SSU row is found with a NULL regime.
- `p_edit_ssid_action <> 'U'`.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| S1 | Skip everything if `p_standards_regime_id IS NULL`. | — | — | skip | RESULTS_STANDARDS.PKS:585 |
| S2 | Regime not in `STANDARDS_REGIME`. Nothing else in edit_ssid runs when this fires. | 82 | The standard regime submitted does not exist in RESULTS. (+ `' SU: <ssu_id> Regime: <id>'`) | fatal (VAL temp) | RESULTS_STANDARDS.PKS:594-604 |
| S3 | `standards_regime_status_code != 'APP'`. Checking continues after this error. | 109 | The standard submitted for the opening must have an approved standard regime. | fatal | RESULTS_STANDARDS.PKS:607-618 |
| S4 | `(expiry_date < TRUNC(SYSDATE) OR effective_date > TRUNC(SYSDATE))` AND CC. A NULL expiry or effective date never trips the check. For a new SU (no row found) under action `'U'`, CC is false, so an expired regime is **not** flagged. | 110 | The standard regime submitted has expired. | fatal | RESULTS_STANDARDS.PKS:621-640 |
| S5 | Client ownership: `p_client_number IS NOT NULL` AND CC AND the regime has at least one `STANDARDS_REGIME_CLIENT` row AND there is no row with `client_number = p_client_number`. A regime with no client rows is usable by anyone. Location code is not checked. If the submitter has no client number, the check is skipped. | 172 | The standard regime is not valid for the submitting client. | fatal | RESULTS_STANDARDS.PKS:644-670 |
| S6 | District: no `ORG_UNIT` row with `org_unit_no = <opening admin district>` such that the district itself, its `rollup_region_no`, or its `rollup_dist_no` is in `STANDARDS_REGIME_ORG_UNIT` for the regime, or any regime org unit has `org_level_code='H'` (head office = province-wide). This is always checked when the regime exists, with no CC gate. A NULL district always fails. | 174 | The standard regime is not valid for the submitting district. | fatal | RESULTS_STANDARDS.PKS:551-571, 672-690 |

##### edit_standard (non-amendment path: actions I, O, U, V, M, and A on a site plan)

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| E1 | `length(amendment_rationale_comment) > 2000` | 304 | The length of rationale comments can not exceed 2000. (+ `' Value: <SU>'`) | fatal | RESULTS_STANDARDS.PKS:1144-1154 |
| E2 | `bgc_zone_code` NULL or blank after TRIM | 306 | BGC Zone is mandatory | fatal | RESULTS_STANDARDS.PKS:1158-1167 |
| E3 | `bgc_subzone_code` NULL or blank after TRIM | 307 | BGC Subzone is mandatory | fatal | RESULTS_STANDARDS.PKS:1169-1177 |
| E4 | `regime IS NOT NULL AND p_audit_mode='MIN' AND NOT results_is_election197(regime)`. **Never fires in ESF**: it tests the parameter `p_audit_mode`, which is NULL, not the derived `v_audit_mode`. | 318 | Standards ID is not valid for FRPA 197 Rollover. | fatal (dead in ESF) | RESULTS_STANDARDS.PKS:1183-1192 |
| E5 | Audit side effects, not errors. The derived audit mode is AMD, SPA, MIN, VAR or COR (lines 1227-1254). If mode ≠ SPA and the old regime is NULL or not election-197, and the new regime is election-197, then `results_audit.audit_frpa197_regime_change` is called. Election-197 means the regime is in `FSP_STANDARDS_REGIME_XREF` for an FSP with `FRPA197_ELECTION_IND='Y'` (RESULTS_IS_ELECTION197.FNC:17-34). | — | — | not a validation (writes audit) | RESULTS_STANDARDS.PKS:1257-1268 |
| E6 | Site Plan Amendment (action A + site plan) where the old regime ≠ the new regime (both non-null) and the **old** regime has no FSP link (`results_get_fsp_id_list(old)` is NULL, from `FSP_STANDARDS_REGIME_XREF`), and the new regime is not election-197, and the new regime **is** linked to some FSP. In the other SPA branches only an audit row is written. | 318 | Standards ID is not valid for FRPA 197 Rollover. | fatal | RESULTS_STANDARDS.PKS:1270-1319 |
| E7 | `NVL(old_regime,-1) <> NVL(submitted_regime,-1)` AND `results_isFreeGrowingDeclared(ssu_id)`. FG declared means a `STOCKING_MILESTONE` row with type `'FG'` and `DECLARE_IND='Y'` (fnc/RESULTS_ISFREEGROWINGDECLARED.FNC:26-33). This also fires when the regime is **omitted** (NULL) on an existing SU that has a regime and FG declared. | 320 | Cannot amend SUs that have FG declared. (+ `' SU: <SU>'`) | fatal | RESULTS_STANDARDS.PKS:1326-1334 |
| E8 | New SU (`b_new_rec`) and `max_allow_soil_disturbance_pct IS NULL` | 310 | Maximum Soil Disturbance is mandatory for new standards | fatal | RESULTS_STANDARDS.PKS:1341-1352 |
| E9 | New SU and true action = `V` (an explicit V, or U on a site plan) | 271 | Cannot add or delete SU''s in a Site Plan Update or Approved Variation. Must be submitted as a Site Plan Amendment. (doubled quote as stored) | fatal | RESULTS_STANDARDS.PKS:1356-1370 |
| E10 | Duplicate `standards_unit_id`: more than one `RESULTS_ACCUMU_STANDARDS_TEMP` row with the same opening_id and standards_unit_id. Raised once per offending row, so it repeats. | 72 | The standard unit information submitted already exists in RESULTS. | fatal | RESULTS_STANDARDS.PKS:1373-1387 |
| E11 | `NOT b_update_only` AND (submitted action = `A` OR true action = `V`) AND `regime IS NULL` AND there is no complete layer/species. A complete one needs a temp SU with `late_offset_yrs` not null, joined to a temp layer with `stocking_layer_code`, `target_stocking` and `max_conifer` not null, joined to a temp species with `preferred_ind='Y'` and `min_height` not null. The join is on `p_stocking_standard_unit_id`, which is NULL for a new SU, so **any new SU without a regime fails**. | 247 | Stocking Standards will be completely replaced with the submitted data. Please submit complete Stocking Standard information for the Opening. | fatal | RESULTS_STANDARDS.PKS:1410-1441 |
| E12 | New SU and a `STOCKING_STANDARD_UNIT_AMD` row exists for the same opening_id and standards_unit_id | 234 | Cannot add Stocking Standard that exists in a current Amendment. | fatal | RESULTS_STANDARDS.PKS:1444-1462 |
| E13 | Spatial required: `NVL(spatial_present_ind,'N')='N'` AND `NOT b_update_only` AND true action ≠ `M` AND `results_is_spatial_required(opening, category, approve_date, p_submit_date)`. The function (fnc/RESULTS_IS_SPATIAL_REQUIRED.FNC:52-65) returns TRUE when `p_submit_date >` `OPENING_SPATIAL_REQUIREMENT.spatial_required_date` (for the category, business area `'OPENING'`) AND NOT (`approve_date < 2003-12-01` AND the latest `OPENING_MAP_IMAGE.update_timestamp` with type `'SP'` and `xml_render_complete_ind='Y'` is earlier than 2005-05-01, defaulting to 0001-01-01). If there is no requirement row or the submit date is NULL, the result is FALSE. | 205 | Spatial information must be provided for this opening category. (+ `' Value: Category <cat> Spatial Required As Of YYYY-MM-DD'`) | fatal | RESULTS_STANDARDS.PKS:1466-1486 |
| E14 | True action = `V` AND not a new SU AND `NVL(regime,-99999) != NVL(old_regime,-99999)`. Omitting the regime also counts as a change. | 262 | Standards Regime may not be changed in an Approved Variation. | fatal | RESULTS_STANDARDS.PKS:1511-1524 |
| E15 | `regime IS NULL` AND site plan amendment (submitted action `A` + site plan) | 267 | Standards Regime is mandatory for Site Plans. | fatal | RESULTS_STANDARDS.PKS:1527-1540 |
| E16 | Not new, regime not null, `NOT b_update_only`, true action ≠ M, **`p_audit_mode != 'SPA'`**, milestones declared (any `STOCKING_MILESTONE.declared_date` not null), regime ≠ old, and `NVL(submit,SYSDATE) > 2007-12-31`. **Never fires in ESF**: `p_audit_mode` is NULL, so `NULL != 'SPA'` is NULL. | 75 | The SU cannot be amended to a different Standards Regime Id once the SU has milestone declarations. | fatal (dead in ESF) | RESULTS_STANDARDS.PKS:1547-1566 |
| E17 | Not new, regime not null, `NOT b_update_only`, (true action = `M` OR `p_audit_mode='SPA'`, and the second is never true in ESF), FG declared, regime ≠ old, and submit date > 2007-12-31. | 75 | (same as E16) | fatal | RESULTS_STANDARDS.PKS:1568-1587 |
| E18 | `net_area < 0`, OR `net_area IS NULL` when not (`b_update_only` or true action `M`) | 76 | The net area for the standard must be greater than or equal to zero. (+ `' SU: x Net Area: <n or not submitted>'`) | fatal | RESULTS_STANDARDS.PKS:1614-1636 |
| E19 | `net_area > opening gross area` (from C1). A NULL gross area means no error. | 77 | The net area for the standard must not be greater than the opening gross area. | fatal | RESULTS_STANDARDS.PKS:1638-1648 |
| E20 | Total net area > gross area, compared as `NVL(total,0) > NVL(gross,0)`, so an unknown gross area plus any positive net area fails. The total is computed one of two ways. **Update-only or true M:** the sum of existing SSU net_area for SSUs not in temp, plus `COALESCE(temp.net_area, existing.net_area, 0)` for temp rows. **Otherwise:** the sum of `NVL(temp.net_area,0)` for the opening. This is evaluated per SU, so it can repeat. | 196 | Total of all Net Areas for this Opening exceeds the Opening Gross Area. | fatal | RESULTS_STANDARDS.PKS:1040-1064, 1654-1694 |
| E21 | If any BEC piece is non-null (zone, subzone, variant, phase, site series, site series phase, seral), it must pass `results_validate_bgc`. Otherwise: if site series, series phase or seral is non-blank → 134, else → 78. | 134 / 78 | 134: The bgc site series submitted is not valid for the zone/subzone/variant/phase submitted. 78: The combination of zone, subzone, phase and variant are not a valid Biogeoclimatic Ecosystem Classification. | fatal | RESULTS_STANDARDS.PKS:1697-1754 |
| E21a | `results_validate_bgc` match logic, with all inputs UPPER-cased and trimmed. It looks for at least one row in `BEC_CODE_TABLE` ⟕ `BEC_SITE_SERIES` (joined on zone and subzone, with phase and variant compared using NVL '!'). Zone must equal `bgc_zone_code`. Each piece supplied must match. Once any **more specific** piece is supplied (checked in the order seral → series phase → site series → phase → variant → subzone), every **less specific** piece that was omitted must be NULL in the table. There are no effective or expiry date checks. When the match is valid, the IN OUT parameters are normalized to DB values. | (feeds E21) | — | — | fnc/RESULTS_VALIDATE_BGC.FNC:46-180 |
| E22 | All BEC pieces NULL AND **submitted** action (`p_submission_action`) = `V` | 286 | BEC attributes must be provided for an approved variation | fatal | RESULTS_STANDARDS.PKS:1756-1772 |
| E23 | Subzone not null and zone NULL | 79 | When a bgc sub zone is submitted a bgc zone must also be submitted. | fatal | RESULTS_STANDARDS.PKS:1775-1786 |
| E24 | New SU, zone or subzone NULL, and the opening category is in `OPEN_CATEGORY_SITE_PLAN_CODE` | 113 | The bgc zone and subzone are mandatory for openings that are not site plan exempt. | fatal | RESULTS_STANDARDS.PKS:1790-1809 |
| E25 | `max_allow_soil_disturbance_pct > 100` AND true action ≠ M | 80 | The maximum allowable soil disturbance percent cannot be greater than 100%. | fatal | RESULTS_STANDARDS.PKS:1812-1823 |
| E26 | Not new, soil % submitted (not null), true action NOT IN (M, A, V), and the submitted value ≠ the existing `NVL(max_allow_soil_disturbance_pct,0)` | 199 | The Max Allowable Soil Disturbance Pct can not be updated. Use either the amendment or approved variation process. | fatal | RESULTS_STANDARDS.PKS:1827-1852 |
| E27 | Not new, true action ≠ M, existing soil % > 0, and submitted soil % is NULL or 0 | 311 | You can not set blank to Maximum Soil Disturbance if there is existing value in database | fatal | RESULTS_STANDARDS.PKS:1858-1879 |
| E28 | Regime mandatory: new SU, `NOT b_update_only`, regime NULL, `sp_exempt_ind='N'` (from C1; NULL means no error), and `approve_date >= 2002-12-17`. The submission branch does **not** exclude true action M, unlike the online branch at line 1887. | 81 | The standard regime must be submitted for an opening that is not site plan exempt. | fatal | RESULTS_STANDARDS.PKS:1912-1922 |
| E29 | If E28 does not apply (ELSIF) and the regime is not null, run edit_ssid (S2-S6). | 82/109/110/172/174 | see edit_ssid | fatal | RESULTS_STANDARDS.PKS:1923-1936 |
| E30 | Delete protection, when not (`b_update_only` or true M). For each existing SSU of the opening whose `stocking_standard_unit_id` is not in temp (it will be deleted), error if any polygon maps to that SU. The polygons are the submitted forest cover polygons (`RESULTS_ACCUMU_POLYGON_TEMP` + geometry), or the existing `FOREST_COVER` geometry if none were submitted. Mapping uses `results_spatial_util.calculate_su(geom, opening, TRUE) = ssu_id`. | 241 | An existing Stocking Standard was not included in your submission and was therefore flagged for deletion but cannot be deleted as Forest Cover exists for the Stocking Standard. (+ `' Existing SU: <su> Regime: <id>'`) | fatal | RESULTS_STANDARDS.PKS:434-477, 1940-1958 |

##### edit_standard_amd (prescription amendment: submitted action A on a non-site-plan opening)

`b_new_rec` is TRUE when there is no `STOCKING_STANDARD_UNIT_AMD` row and no `STOCKING_STANDARD_UNIT` row for the passed id. VALIDATE_STANDARDS passes a NULL id whenever no AMD row exists (RESULTS_OPENING_VALIDATION.PKS:1764-1768). So on the **first** amendment, every SU, including existing ones, is treated as new (RESULTS_STANDARDS.PKS:2186-2205).

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| A1 | Duplicate `standards_unit_id` in temp for the opening (count > 1) | 72 | The standard unit information submitted already exists in RESULTS. | fatal | RESULTS_STANDARDS.PKS:2208-2222 |
| A2 | Passed SSU id not null (an AMD row exists) AND regime NULL AND no complete layer/species. Same completeness test as E11. | 247 | Stocking Standards will be completely replaced with the submitted data. Please submit complete Stocking Standard information for the Opening. | fatal | RESULTS_STANDARDS.PKS:2245-2273 |
| A3 | Spatial required: `NVL(spatial_present_ind,'N')='N'` AND `NVL(submit_date,SYSDATE) > spatial_required_date` (category, `'OPENING'`) AND NOT (`NVL(approve,submit) < 2003-12-01` AND last SP map image timestamp < 2005-05-01). Unlike E13, there are no update-only or M exclusions. | 205 | Spatial information must be provided for this opening category. | fatal | RESULTS_STANDARDS.PKS:2279-2307 |
| A4 | Not new, regime not null, FG declared, regime ≠ old, and `NVL(submit,SYSDATE) > 2007-12-31` | 75 | The SU cannot be amended to a different Standards Regime Id once the SU has milestone declarations. | fatal | RESULTS_STANDARDS.PKS:2311-2327 |
| A5 | `NVL(net_area,-1) < 0`, so net area is mandatory | 76 | The net area for the standard must be greater than or equal to zero. | fatal | RESULTS_STANDARDS.PKS:2330-2340 |
| A6 | `net_area > gross area` | 77 | The net area for the standard must not be greater than the opening gross area. | fatal | RESULTS_STANDARDS.PKS:2342-2350 |
| A7 | `NVL(SUM(NVL(temp.net_area,0)),0) > NVL(gross,0)`. The sum runs over all temp SU rows, outer-joined to geometry temp. | 196 | Total of all Net Areas for this Opening exceeds the Opening Gross Area. | fatal | RESULTS_STANDARDS.PKS:2080-2085, 2356-2384 |
| A8 | Not new, regime not null, the existing RG milestone `due_late_date` has YYYY-MM earlier than **SYSDATE**'s YYYY-MM, and submit date > 2007-12-31 | 198 | The current Regen Due Date has passed. This Stocking Standard ID may not be modified. | fatal | RESULTS_STANDARDS.PKS:2387-2413 |
| A9 | Zone NULL or blank | 306 | BGC Zone is mandatory | fatal | RESULTS_STANDARDS.PKS:2417-2426 |
| A10 | Subzone NULL or blank | 307 | BGC Subzone is mandatory | fatal | RESULTS_STANDARDS.PKS:2428-2436 |
| A11 | BEC validated only when **zone is not null** (E21 instead triggers on any piece). Invalid with series, series phase or seral present → 134, else → 78. | 134 / 78 | as E21 | fatal | RESULTS_STANDARDS.PKS:2441-2493 |
| A12 | Subzone without zone | 79 | When a bgc sub zone is submitted a bgc zone must also be submitted. | fatal | RESULTS_STANDARDS.PKS:2496-2507 |
| A13 | New SU, zone or subzone NULL, category in `OPEN_CATEGORY_SITE_PLAN_CODE` | 113 | The bgc zone and subzone are mandatory for openings that are not site plan exempt. | fatal | RESULTS_STANDARDS.PKS:2511-2530 |
| A14 | Soil % > 100 (no M exclusion) | 80 | The maximum allowable soil disturbance percent cannot be greater than 100%. | fatal | RESULTS_STANDARDS.PKS:2533-2543 |
| A15 | New SU, regime NULL, `sp_exempt_ind='N'`, approve date ≥ 2002-12-17 (no update-only exclusion) | 81 | The standard regime must be submitted for an opening that is not site plan exempt. | fatal | RESULTS_STANDARDS.PKS:2547-2557 |
| A16 | edit_ssid (S1-S6) is always called. With a NULL regime it does nothing. | 82/109/110/172/174 | see edit_ssid | fatal | RESULTS_STANDARDS.PKS:2560-2568 |
| A17 | Delete protection, always in submission mode: same rule as E30. | 241 | (as E30) | fatal | RESULTS_STANDARDS.PKS:2571-2586 |

These edit_standard rules do **not** run for amendments: 304, 310, 311, 199, 234, 262, 267, 271, 286, 318 and 320.

##### edit_standard_obligation

It is called only on the non-amendment path, and only when `true_action_code != 'M'` (RESULTS_OPENING_VALIDATION.PKS:1838). The SSU id passed is the **temp** `stocking_standard_unit_id`, not the nulled call id. All checks sit under `p_submission_ind='Y'` (RESULTS_STANDARDS.PKS:736). NULL comparisons never fire.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| O1 | `regen_obligation_ind='Y'` AND `regen_delay_offset_yrs IS NULL` | 314 | You must supply values for the Regen and Late fields when the Regen Obligations button is set | fatal | RESULTS_STANDARDS.PKS:739-747 |
| O2 | `regen_obligation_ind='Y'` AND `late_offset_yrs IS NULL` | 315 | You must supply values for the Regen and Late fields when the Regen Obligations button is set | fatal | RESULTS_STANDARDS.PKS:748-755 |
| O3 | `early_offset_yrs > late_offset_yrs` | 224 | Early Offset Years cannot be greater than Late Offset Years. | fatal | RESULTS_STANDARDS.PKS:759-771 |
| O4 | `regen_obligation_ind='N'` AND `regen_delay_offset_yrs IS NOT NULL` | 225 | Regen Delay Offset Years may not be specified when there is no Regen Obligation (i.e. Regen Obligation Ind = N). | fatal | RESULTS_STANDARDS.PKS:774-787 |
| O5 | Rules O5-O7 run only when the SSU id is not null. They use existing `STOCKING_MILESTONE` values from `results_milestones.derive_stocking_standard_info` (RESULTS_MILESTONES.PKS:593-639): RG gives late_offset as the regen delay, plus declared_date; FG and NR give early/late offsets plus declared_date. **O5:** NR `declared_date` not null AND (NR early ≠ submitted early OR NR late ≠ submitted late) | 268 | No Regen is declared on this Stocking Standard -- offset value cannot be modified. | fatal | RESULTS_STANDARDS.PKS:789-825 |
| O6 | RG `declared_date` not null AND RG late_offset ≠ submitted `regen_delay_offset_yrs` AND the submitted regime is **not** election-197 | 269 | Regen is declared on this Stocking Standard - early/late offsets cannot be modified. | fatal | RESULTS_STANDARDS.PKS:827-843 |
| O7 | FG `declared_date` not null AND (FG early ≠ submitted early OR FG late ≠ submitted late) | 270 | Free Growing is declared on this Stocking Standard - early/late offsets cannot be modified. | fatal | RESULTS_STANDARDS.PKS:845-863 |

##### Dead or buggy code relevant to the port

1. **E4 and E16 never fire in ESF.** Both test the parameter `p_audit_mode`, which is always NULL in ESF, not the derived `v_audit_mode`. With NULL, `p_audit_mode != 'SPA'` evaluates to NULL, so E16 (the "milestones declared → regime can't change" check) is unreachable. E17 is the only 75 check that remains for non-amendment submissions.
2. **E7 (320) fires when the regime is omitted.** If an existing SU has FG declared, omitting the regime counts as a change because of the NVL(-1) comparison.
3. **E11 / 247 always fails new SUs without a regime.** The completeness query joins on a NULL SSU id, so any new SU with no regime in an A (site plan) or V submission fails.
4. **New SU under action U skips the regime expiry and client checks (S4/S5).** edit_ssid gets a NULL SSU id, and `p_edit_ssid_action` = `'U'` for every action other than I and O, so a new SU added under an update action is not checked for expiry or client ownership.
5. **edit_ssid messages show the numeric SSU id.** `p_standards_unit_id` receives the numeric SSU id, and `prev_standard_cur` matches it to `stocking_standard_unit_id`. Messages therefore show the DB id, or blank, not the business SU id.
6. **The update-only net area total (E20) can come out wrong.**
   - The update-only cursor uses `NOT IN (SELECT stocking_standard_unit_id FROM temp)`. If any temp SSU id is NULL, the existing-SU portion becomes empty.
   - The outer join to `RESULTS_XML_GEOMETRY_TEMP` can double-count when an SU has several geometry rows.
   - The same outer join to `RESULTS_XML_GEOMETRY_TEMP` is used in A7.
7. **edit_standard_amd treats every SU as new on the first amendment (no AMD row yet).** This turns on the new-record rules (113, 81) for existing SUs and skips A4 (75) and A8 (198).
8. **A8 uses SYSDATE, not the submit date.** It compares the regen due month with the current month.
9. **The two spatial-required checks behave differently.** E13 gives no error when the submit date is NULL, because `results_is_spatial_required` gets a NULL date. A3 uses `NVL(p_submit_date, SYSDATE)`.
10. **Regime and client checks ignore effective-dated client links and FSP status.** Ownership is a plain membership test in `STANDARDS_REGIME_CLIENT` against the submitted `client_number`.


#### D.10 Helper edits: stocking layers/species and milestones

##### Error emission in these helpers (applies to all tables below)

- `results_xml_errors.add_error(n, str)` (RESULTS_XML_ERRORS.PKS:356-375) and `results_xml_errors.insert_xml_errors2(n, str, NULL, p_results)` (RESULTS_XML_ERRORS.PKS:306-346) both insert one row into `RESULTS_VAL_XML_SUBS_TEMP`. The row text is `'%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_<n>.htm:[<n>]% ' || ERROR_OUT_STRING || <str>` (RESULTS_XML_ERRORS.PKS:180).
- These rows are returned by `return_errors2` at the end of `OPENING_VALIDATION`. Per the RESULTS_XML_SUBMISSION header (RESULTS_XML_SUBMISSION.PKS:31-33), processing runs only "if no errors returned". Every rule below is therefore **fatal**. None of these helpers has a warning tier.
- The layer and species `validate_submission` procedures have no exception handler. An unexpected exception propagates to the `WHEN OTHERS` in `RESULTS_OPENING_VALIDATION.VALIDATE_STANDARDS`, which writes one generic error-0 row. The loop over the remaining SUs then stops.
- In submission mode (`p_submission_ind='Y'`, which RESULTS_OPENING_VALIDATION always passes), the milestone helpers write to the cursor. The non-submission branches append message keys to `p_error_message` instead. RESULTS_OPENING_VALIDATION passes `v_dummy`/`v_error_message` for that parameter and ignores it.

##### RESULTS_STOCKING_LAYER.validate_submission (non-amendment SU layers)

Called once per SU from VALIDATE_STANDARDS (non-amendment branch, only when `true_action_code != 'M'`). `p_opening_approved_date` is `opening.approve_date` for an existing opening, otherwise `TRUNC(submission_timestamp)`. Source rows: `results_accumu_stock_layer WHERE opening_id=p_opening_id AND stocking_standard_unit_id=p_ssu_id`. The cursor has no ORDER BY (RESULTS_STOCKING_LAYER.PKS:938-958). The message suffix `v_msg` is `' SU: '||UPPER(standards_unit_id)||' Layer: '||UPPER(stocking_layer_code)`. `v_msg` is VARCHAR2(50), so a long SU id would overflow and raise an exception.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | `stocking_layer_code` must exist in `STOCKING_LAYER_CODE` with `SYSDATE BETWEEN effective_date AND expiry_date` (`results_is_stocking_layer_cd`, RESULTS_IS_STOCKING_LAYER_CD.fnc). If it fails, the duplicate and even/uneven checks (#2, #3) are skipped for that layer. | 218 | The stocking layer code submitted is not a valid value. + `v_msg` | Fatal (add_error into RESULTS_VAL_XML_SUBS_TEMP) | RESULTS_STOCKING_LAYER.PKS:967-968 |
| 2 | Duplicate layer: each of codes `I`,`1`,`2`,`3`,`4` may appear at most once per SU in the submission. Each repeat after the first raises the error. Other valid codes are not tracked. | 222 | Stocking Layer may only be submitted once per Stocking Standard Unit. + `v_msg` | Fatal (add_error) | RESULTS_STOCKING_LAYER.PKS:970-992 |
| 3 | Even and uneven aged layers cannot be mixed. After processing a valid layer, the error fires if layer `I` and any of `1`–`4` have both been seen so far. It fires again on every later valid layer, so the number of 223 rows depends on cursor order (no ORDER BY). | 223 | Cannot mix even and uneven-aged Layers. + `v_msg` | Fatal (add_error) | RESULTS_STOCKING_LAYER.PKS:995-999 |
| 4 | `hght_relative_to_comp` and `tree_size_unit_code` must both be null or both be non-null. | 219 | Height Relative to Competition and Height Relative To Comp Code must be entered together if either is entered. + `v_msg||' Height Relative to Comp '||hght||' Height Relative to Comp Code '||code` | Fatal (add_error) | RESULTS_STOCKING_LAYER.PKS:1002-1010 |
| 5 | If `tree_size_unit_code` is not null, it must exist in `TREE_SIZE_UNIT_CODE` with `SYSDATE BETWEEN effective_date AND expiry_date` (`results_is_tree_size_unit_cd`). | 220 | Height Relative To Comp Code is not a valid value. + `v_msg||' Height Relative to Comp Code '||code` | Fatal (add_error) | RESULTS_STOCKING_LAYER.PKS:1012-1018 |
| 6 | `min_post_spacing > max_post_spacing` (only when both are non-null; a null comparison does not fire). Bug: the min-value text is overwritten, so the suffix shows only `' Max Post Spacing '||max`. | 221 | Max Post Spacing Density must be greater than or equal to Min Post Spacing Density. + `v_msg||' Max Post Spacing '||max` | Fatal (add_error) | RESULTS_STOCKING_LAYER.PKS:1020-1025 |
| 7 | For every layer row, whether valid or not, species validation is called: `results_stocking_layer_species.validate_submission(opening_id, ssu_id, stocking_layer_id, p_opening_approved_date)`. See the species table below. | — | — | — | RESULTS_STOCKING_LAYER.PKS:1027-1031 |

No other layer fields are validated here: target_stocking, residual_basal_area, min_horizontal_distance, min_pref/min_stocking_standard and max_conifer have no range or relational checks.

##### RESULTS_STOCKING_LAYER_SPECIES.validate_submission (non-amendment layer species)

Source: `results_accumu_stock_lyr_spp WHERE opening_id, stocking_standard_unit_id, stocking_layer_id` match, `ORDER BY preferred_ind DESC, silv_tree_species_code` (RESULTS_STOCKING_LAYER_SPECIES.PKS:624-639). The suffix `v_error_string` is `'Value: Standard '||standards_unit_id||' Preferred'|' Acceptable'||' Species '||silv_tree_species_code`. It has no leading space, so it runs straight on from the message text. `' Preferred'` is used when `preferred_ind='Y'`; any other value, including null, gives `' Acceptable'`.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | `silv_tree_species_code` must be valid per `sil_is_silv_tree_species()`. This is an external SIL function with no source in this repo, so its exact effective/expiry semantics cannot be verified here. If it fails, #2–#5 are skipped. | 154 | The tree species submitted is not a valid value. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPECIES.PKS:654-656 |
| 2 | Duplicate preferred species: more than one row in the same opening/SSU/layer with the same species and `preferred_ind='Y'` (`is_dup_submission`: COUNT > 1). Reported once per duplicate row, so N copies give N errors. | 214 | The same Preferred Species has been submitted more than once. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPECIES.PKS:557-585, 659-669 |
| 3 | Duplicate acceptable species: same as #2 but `preferred_ind` is not 'Y'. The query matches `preferred_ind = p_preferred_ind`, so rows with a null preferred_ind never match. | 215 | The same Acceptable Species has been submitted more than once. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPECIES.PKS:664-669 |
| 4 | Species is both preferred and acceptable: a row with `preferred_ind='Y'` has a sibling row with the same species and `preferred_ind != 'Y'` (`is_dup_pref_acc_submission`: COUNT > 0). | 216 | The Preferred Species was also submitted as an Acceptable Species. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPECIES.PKS:587-614, 671-683 |
| 5 | The reverse of #4: a row with acceptable `preferred_ind` has a sibling row with `preferred_ind='Y'`. Both #4 and #5 normally fire as a pair. | 217 | The Acceptable Species was also submitted as a Preferred Species. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPECIES.PKS:677-682 |
| 6 | Minimum height is required for the Regen layer: `NVL(min_height,0)=0` (null or 0), `p_opening_approved_date >= DATE '1994-04-01'` (`C_ISIS_PROD_RLS_DATE`, RESULTS_CONSTANTS.PKS:78) and `stocking_layer_code='4'`. This check runs even when the species code is invalid. | 259 | Minimum Height (m) is required for Regen Layer (Stocking Layer Code=4). + suffix `||' Min. Height '||NVL(TO_CHAR(min_height),'N/A')` | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPECIES.PKS:686-692 |
| 7 | Same as #6 but for `stocking_layer_code='I'` (even aged). | 260 | Minimum Height (m) is required for Even Aged Stocking Standards. + same suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPECIES.PKS:693-697 |

Note: "at least one preferred species" (error 325, `no_preferred_species`) is **not** enforced. The call is commented out in VALIDATE_STANDARDS.

##### RESULTS_STOCKING_LAYER_AMD.validate_submission (amendment SU layers)

Called from VALIDATE_STANDARDS in the amendment branch (`is_prescription_amendment`). Its logic is line-for-line identical to RESULTS_STOCKING_LAYER.validate_submission and reads the same temp table, `results_accumu_stock_layer`. It calls `results_stocking_layer_spp_amd.validate_submission` instead of the non-amendment species procedure.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | Invalid stocking layer code (same rule as the non-amendment #1). | 218 | The stocking layer code submitted is not a valid value. + `v_msg` | Fatal (add_error) | RESULTS_STOCKING_LAYER_AMD.PKS:965-966 |
| 2 | Duplicate layer I/1/2/3/4 within the SU. | 222 | Stocking Layer may only be submitted once per Stocking Standard Unit. + `v_msg` | Fatal (add_error) | RESULTS_STOCKING_LAYER_AMD.PKS:968-990 |
| 3 | Mixed even (I) and uneven (1–4) layers. Repeats on later layers, as in the non-amendment version. | 223 | Cannot mix even and uneven-aged Layers. + `v_msg` | Fatal (add_error) | RESULTS_STOCKING_LAYER_AMD.PKS:993-997 |
| 4 | Height relative to competition and its code must both be present or both absent. | 219 | Height Relative to Competition and Height Relative To Comp Code must be entered together if either is entered. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_AMD.PKS:1000-1008 |
| 5 | Invalid tree_size_unit_code (effective/expiry date window). | 220 | Height Relative To Comp Code is not a valid value. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_AMD.PKS:1010-1016 |
| 6 | Min post spacing greater than max post spacing. Same overwritten-suffix bug as the non-amendment version. | 221 | Max Post Spacing Density must be greater than or equal to Min Post Spacing Density. + `v_msg||' Max Post Spacing '||max` | Fatal (add_error) | RESULTS_STOCKING_LAYER_AMD.PKS:1018-1023 |
| 7 | Calls `results_stocking_layer_spp_amd.validate_submission`. | — | — | — | RESULTS_STOCKING_LAYER_AMD.PKS:1025-1029 |

##### RESULTS_STOCKING_LAYER_SPP_AMD.validate_submission (amendment layer species)

Identical to the non-amendment species validation, with the same cursor, suffix and duplicate functions (RESULTS_STOCKING_LAYER_SPP_AMD.PKS:443-501). There is **one difference**: the min-height date test uses a strict `>` instead of `>=` (RESULTS_STOCKING_LAYER_SPP_AMD.PKS:575).

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | Species code fails `sil_is_silv_tree_species` (external function); if so, the duplicate checks are skipped. | 154 | The tree species submitted is not a valid value. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPP_AMD.PKS:541-543 |
| 2 | Duplicate preferred species (COUNT > 1). | 214 | The same Preferred Species has been submitted more than once. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPP_AMD.PKS:546-556 |
| 3 | Duplicate acceptable species. | 215 | The same Acceptable Species has been submitted more than once. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPP_AMD.PKS:551-556 |
| 4 | Preferred species also submitted as acceptable. | 216 | The Preferred Species was also submitted as an Acceptable Species. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPP_AMD.PKS:559-569 |
| 5 | Acceptable species also submitted as preferred. | 217 | The Acceptable Species was also submitted as a Preferred Species. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPP_AMD.PKS:564-569 |
| 6 | Regen layer (`4`) needs min height: `NVL(min_height,0)=0 AND approved_date > 1994-04-01`. | 259 | Minimum Height (m) is required for Regen Layer (Stocking Layer Code=4). + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPP_AMD.PKS:573-579 |
| 7 | Even-aged layer (`I`) needs min height, same condition as #6. | 260 | Minimum Height (m) is required for Even Aged Stocking Standards. + suffix | Fatal (add_error) | RESULTS_STOCKING_LAYER_SPP_AMD.PKS:580-584 |

Approved-date caveat for both species procedures: in VALIDATE_STANDARDS, `cur_appr` returns `opening.approve_date` first. If an existing opening has a null `approve_date`, the procedure receives null, the date comparison is null, and errors 259 and 260 **never fire**.

##### RESULTS_MILESTONES.milestones_can_be_declared

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | Returns `p_opening_status_code IN ('APP','FG')`. When the status is null (an opening not yet in the DB), it returns null, not FALSE. The caller's `IF NOT ...` is then null and drops to the ELSE branch, so **no error 238 is raised for new openings**. | (238 raised by caller) | Milestones may only be declared for Approved and Free Growing Openings. | Fatal (caller uses insert_xml_errors2) | RESULTS_MILESTONES.PKS:270-276 |

##### RESULTS_MILESTONES.declare_edits

Called from RESULTS_OPENING_VALIDATION.validate_milestones only when the SU exists (in DB or submitted) and `declared_date IS NOT NULL`, with `p_submission_ind='Y'`. The SU id shown in messages is the submitted `standards_unit_id` (precedence 1) over the existing one (RESULTS_MILESTONES.PKS:409-421). The milestone type code itself is **not** validated here. Only `'FG'` and `'NR'` have rules; any other type, including `'RG'`, passes untouched.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | FG only: `p_declared_date < due_early_date` of the **existing** `stocking_milestone` row (`silv_milestone_type_code='FG'`) for the SSU. Null `due_early_date` becomes 0001-01-01, so it never fails. If there is no existing FG row (for example a new SU), `r_fg` is null and it never fails. Dates are compared without TRUNC. The due date is **not** recomputed from offsets submitted in the same file. The header comment mentions a fallback to the late due date when there is no early offset, but the code does not implement it. | 246 | Free Growing Milestone declaration date cannot be earlier than due date -- amendment required. + `' Value: SU '||su||' FG Declared Date='||YYYY-MM-DD||' Due date='||YYYY-MM-DD` | Fatal (insert_xml_errors2) | RESULTS_MILESTONES.PKS:395-400, 439-460 |
| 2 | FG or NR needs forest cover. The error fires only when all three hold: (a) no row in `results_accumu_polygon_temp` has `stocking_standard_unit_id = p_ssu_id` (`results_xml_submission.su_has_polygon`, RESULTS_XML_SUBMISSION.PKS:541-575); (b) `results_accumu_polygon_temp` is completely empty (`forest_cover_submitted`, RESULTS_XML_SUBMISSION.PKS:430-441); (c) no row exists in `forest_cover WHERE opening_id = p_opening_id` (opening level, not SU level). Any submitted polygon for any SU, or any existing forest cover on the opening, suppresses the error. | 273 | Can not set declare date for an SU that has no Forest Cover. + `' Value: SU '||su||' Milestone Type '||type` | Fatal (insert_xml_errors2) | RESULTS_MILESTONES.PKS:403-407, 462-479 |

Not used by declare_edits: there are no RG declaration rules (the RG declare code was removed in 2008, header line 93), no declaration-ordering rules (for example RG before FG), and no check against late or future dates. RESULTS_VALID_DATE, RESULTS_MILESTONES_REGEN_DATE and results_isFreeGrowingDeclared are **not** called by any procedure in this scope.

##### RESULTS_MILESTONES.regen_no_regen_edit

Called from VALIDATE_STANDARDS (non-amendment, `true_action_code != 'M'`) with these arguments:

- `p_old_regen_obligation_ind` is the **submitted** `t.regen_obligation_ind`.
- `p_new_regen_obligation_ind` is `DECODE(rg.stocking_standard_unit_id,NULL,NULL,'Y')`: 'Y' if the **existing** SU has an `RG` stocking_milestone row, otherwise null.

The arguments are semantically reversed relative to the parameter names.

| # | rule/condition | error number | exact message | fatal or warning (basis) | file:line |
|---|---|---|---|---|---|
| 1 | old='Y' and new='N': error if the SSU has any `stocking_milestone` of type `RG` or `FG` with `declared_date`, `declared_userid` and `declare_ind` all non-null. **Unreachable from ESF**, because the "new" argument is only ever 'Y' or null. | 240 | Milestones declared - cannot update Regen Obligation. + `' Value: Regen Obligation=false'` | Fatal (insert_xml_errors2) — dead from ESF | RESULTS_MILESTONES.PKS:517-525, 537-559 |
| 2 | old='N' and new='Y': error if the SSU has an `NR` milestone with `declared_date`, `declared_userid` and `declare_ind` all non-null. From ESF this means: submitted `regen_obligation_ind='N'`, the existing SU has an RG milestone row, **and** an NR milestone on that SU is declared. In practice this almost never matches, because an obligated SU normally has no NR row. | 240 | Milestones declared - cannot update Regen Obligation. + `' Value: Regen Obligation=true'` | Fatal (insert_xml_errors2) | RESULTS_MILESTONES.PKS:527-535, 561-582 |
| 3 | Any other combination (submitted null, same value, new SU with no RG row): no check. | — | — | — | RESULTS_MILESTONES.PKS:538-583 |

## 8. Validation rules: activities, disturbances, planting stock, forest cover

### E. Activity and forest cover validation (RESULTS_ACTIVITY_VALIDATION, RESULTS_FOR_COVER_VALIDATION)

#### E.0 Sources, versions and conventions

**Which source is authoritative.** The production dump `scripts/4.33.0/database-prod/` (exported from DBP01.THE, generated 10-OCT-23) is authoritative. It is newer than `database/ddl/`. Each citation below gives both locations:
- `AV 612 → prod 625` means line 612 of the `database/ddl` file and line 625 of the production-dump file.
- File keys:
  - **AV** = `pkg/RESULTS_ACTIVITY_VALIDATION.PKS`
  - **FV** = `pkg/RESULTS_FOR_COVER_VALIDATION.PKS`
  - **RA** = `pkg/RESULTS_ACTIVITY.PKS`
- Other helpers are cited by their `database/ddl` path. They were checked against the production dump and match it, except where noted.
- Error text comes from `database/dml/RESULTS_ADD_ERROR_REFERENCE.sql` ("ERR Lnnn"). One later update applies: message **150** was replaced by `scripts/4.28.0/00/dml/RESULTS_ERROR_REFERENCE_UPDATE.sql`. Message 332 was also inserted by `scripts/4.27.0/00/dml/RESULTS_ERROR_REFERENCE.INSERT.sql`, with the same text.

**Differences between production and `database/ddl`** (production behaviour is the one to replicate):

| # | Item | database/ddl | Production (DBP01, Oct 2023) |
|---|---|---|---|
| D1 | Activity treated-area tolerance (257) | `results_activity.is_treated_area_in_tolerance(base,tech,method,amount,gross)` RA 289 → prod 302 | Takes a 6th parameter, `p_open_category_code` (prod RA 302-343; same logic as prod `fnc/RESULTS_IS_TRTD_AREA_IN_TOLRNC.FNC`). AV passes `v_open_category_code` (prod AV 1042-1047), which is **declared but never assigned** in `validate_activity` (prod AV 458; its only assignment is inside a commented-out block, prod AV 1093). It is therefore always NULL, so `NULL <> 'NREQ'` is not true and the **ELSE branch always runs**: out of tolerance only if base NOT IN ('FE','PC','SU','DN','JS','PR','RC','RD','SP','EP','CC','DS','CM','SX','AU','BR','PL') AND UOM='HA' AND amount > gross×1.25. In practice, 257 never fires for any listed base, including PL, DS, SP, JS and BR. |
| D2 | Disturbance area tolerance (256) | `is_treated_area_in_tolerance('DN',…)` RA 780 → prod 809 | Passes `p_open_category_code`, which is the opening category from `sub_cur` (prod RA 809). If category ≠ 'NREQ' (and not NULL): 256 fires when amount > gross×1.25. If category = 'NREQ' or NULL: the ELSE branch excludes 'DN', so **256 never fires**. |
| D3 | 274 (forest cover without a disturbance) | Checked for every polygon FV 671 → prod 684 | Wrapped in `IF l_open_category_code LIKE 'FT%'` (prod FV 683-689). **Ordering bug:** `l_open_category_code` is fetched later in the same loop (prod FV 700-702). On the first polygon it is NULL, so 274 is skipped. On later polygons it holds the category of the existing `OPENING` row; for a new opening it is NULL. |
| D4 | 145 (well-spaced stems required) layer exclusion | `NOT IN ('1','1S','2','2S')` FV 1491 → prod 1506 | `NOT IN ('1','1S','2','2S','3','3S','4','4S')` (prod FV 1506) |
| D5 | 150 (basal area not allowed) layer set | `IN ('2','2S','3','3S','4','4S')` FV 1555 → prod 1570 | `IN ('3','3S','4','4S')` (prod FV 1570). The message was also updated (see the 150 row). |

**Error message format.**
- `insert_xml_errors(n, suffix, …)` AV 133 → prod 145 FV 135 → prod 147 and `results_xml_errors.insert_xml_errors2` (used by `edit_disturbance`, `database/ddl/pkg/RESULTS_XML_ERRORS.PKS:294`) build the stored text as `results_xml_errors.get_formatted_esf_message(n)` followed by the suffix.
- `get_formatted_esf_message` (`RESULTS_XML_ERRORS.PKS:159-176`) returns `%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_<n>.htm:[<n>]% <ERROR_OUT_STRING>`. If n is missing from the table it returns `NO_DATA_FOUND for Error Number:<n>`.
- The "Exact message" column below gives ERROR_OUT_STRING, then `+` and the suffix the code appends.
- `{id}` = `NVL(activity_licensee_id, TO_CHAR(activity_treatment_unit_id))`.
- `{poly}` = ` (Polygon: <silv_polygon_no or 'Not present'>)`.
- `{lyr}` = ` (Polygon: <no> Lyr: <layer code or 'Not present'>)`.

**Fatal or warning.** Every rule in this section is **fatal (blocking)**:
- The packages have no severity concept. Every error is a row in `RESULTS_VAL_XML_SUBS_TEMP` and is returned through the ref cursor by `return_errors` AV 98 → prod 110 FV 103 → prod 115.
- The `RESULTS_XML_SUBMISSION` header (`database/ddl/pkg/RESULTS_XML_SUBMISSION.PKS:20-23`) states that `PROCESS_XML_SUBMISSION` runs only "If no errors returned".
- The online loader treats any row as failure (`source/.../data/loader/ForestCoverStore.java:293-298`, `return errorCount == 0`).
- "Fatal" in the tables means this. No warnings exist.

**Error handling.**
- In AV, each sub-procedure has `WHEN OTHERS`, which writes the literal `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_ACTIVITY_VALIDATION.<PROC> package/procedure at error number <last v_error>` and abandons the rest of that sub-procedure only (AV 1145 → prod 1159, AV 1363 → prod 1377, AV 1647 → prod 1661).
- In FV, only the top-level `FOREST_COVER_VALIDATION` has a handler FV 2088 → prod 2103. Any exception aborts all remaining FV validators and adds `An …error has occurred in RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION package/procedure`.
- The FV `insert_xml_errors` fallback text wrongly names `RESULTS_OPENING_VALIDATION.INSERT_ERRORS` FV 169 → prod 181.

**`v_error` is not reset between records** in AV. This matters only for the 317/285 quirk (AV-19).

**Call order.**
- `ACTIVITY_VALIDATION` AV 1666 → prod 1680: `validate_activity`, then `validate_disturbance`, then `validate_planting_stock`, then `return_errors`.
- `FOREST_COVER_VALIDATION` FV 2073 → prod 2088: `VALIDATE_FOREST_COVER`, then `VALIDATE_NONMAP_AREA`, `VALIDATE_LAYER`, `VALIDATE_LAYER_SPECIES`, `VALIDATE_FORHEALTH_RSLT`, `VALIDATE_MILESTONE`, then `RETURN_ERRORS`.

**Constants** (`RESULTS_CONSTANTS.PKS:41-53`): silv action I = insert, U = update; opening action O = amalgamation, A = major amendment.

**Accumulator behaviour these validators depend on** (`RESULTS_XML_SUBMISSION.PKS`):
- Silv activity, action U (2467-2516): look up an existing ATU in this order: `activity_licensee_id` on the opening; if the ID is numeric, try it as the ATU id; then a single-row match on base, plus tech/method using `col = NVL(UPPER(x),' ') OR col IS NULL`. Not found, or more than one match, leaves `activity_treatment_unit_id` NULL.
- Any other action (2516-2524) gets `atu_seq.NEXTVAL`, a new id that has no `ACTIVITY_TREATMENT_UNIT` row.
- Disturbance, action U (2268-2303): look up by licensee ID with base DN, then numeric ATU id, then base DN + completion date + gross area.
- Seedlot numbers are stored as `UPPER(LPAD(lot,5,'0'))` (2661).
- `silv_ind`: 'Y' = silviculture activity row; otherwise a disturbance row.

#### E.1 Spatial-only determinations and skip conditions

| Determination | Exact condition | Effect | file:line |
|---|---|---|---|
| `silv_activity_spatial_only(atu_id)` | TRUE when exactly one row joins `RESULTS_ACCUMU_SILVIC_TEMP a` to `ACTIVITY_TREATMENT_UNIT s` on `activity_treatment_unit_id` = atu_id, with: `silv_objective_code_1/2/3` all NULL, `silv_fund_srce_code` NULL, `fia_project_id` NULL, `silv_ind='Y'`, `spatial_present_ind='Y'`. The ATU must already exist in RESULTS. | All of `validate_activity` after the 278 action check is skipped for that activity. **`validate_planting_stock` does NOT skip spatial-only activities.** | AV 185-219 → prod 197-231, skip AV 548 → prod 561/AV 1121 → prod 1135 |
| `disturbance_spatial_only(atu_id)` | TRUE when exactly one row matches: objectives 1-3, fund source and fia_project_id all NULL; `silv_ind='N'`; forest_file_id, cutting_permit_id, cut_block_id, disturbance_code, silv_system_variant_code, silv_cut_phase_code and atu_start_date all NULL; `spatial_present_ind='Y'`; and the ATU exists in `ACTIVITY_TREATMENT_UNIT` with `silv_base_code='DN'`. `silv_system_code` is **not** in the test. | `edit_disturbance` is skipped. The 278 action check still runs. | AV 227-270 → prod 239-282, skip AV 1306 → prod 1320 |
| FC `is_spatial_only` | TRUE when the polygon temp table has more than 0 rows AND every row matches an existing `FOREST_COVER` (same `opening_id`, `TRIM(silv_polygon_no)` equal) with all of these NULL: silv_polygon_area, reference_year, silv_reserve_code, silv_reserve_objective_code, site_index, site_index_source_code, tree_cover_pattern_code, reentry_year, stocking_status_code, stocking_type_code; and `spatial_present_ind='Y'`. | All per-polygon rules and rule 255 are skipped; only 206 is checked. The later FV validators (non-mappable, layer, species, damage, milestone) still run. | FV 356-411 → prod 368-423, FV 637-655 → prod 649-667 |
| Reserve (`is_reserve`) | `TRIM(NVL(silv_reserve_code,'N')) != 'N'` AND `stocking_status_code IN ('MAT','IMM','NSR')` | Relaxes 204 (required only for reserves), 283, 145, 150 and 329 | FV 420-436 → prod 432-448 |
| Category plan (`is_category_plan`) | The opening category exists in `OPEN_CATEGORY_SITE_PLAN_CODE`. The category comes from the existing `OPENING` row (`c_opening_category`, a cartesian join with `RESULTS_XML_SUBMISSION_TEMP`). For a new opening there is no row, so the previous or NULL value is kept and the result is FALSE. | Gates 283 | FV 611-617 → prod 623-629, FV 685-689 → prod 700-704, FV 2105-2125 → prod 2120-2140 |
| Silviculture layer present (`silvi_layer_present`) | A `RESULTS_ACCUMU_LAYER_TEMP` row exists for the same forest_cover_id with code `'S'` (when the layer is 'I') or `<code>||'S'` | Used by 145 | FV 445-462 → prod 457-474 |
| Plant stock mandatory (`is_plant_stock_mandatory`) | `NVL(method,'~') NOT IN ('LAYOT','VEXAR')` AND base = 'PL' AND `NVL(tech,'~') NOT IN ('CG','SE')` AND `NVL(method,'~') != 'BAGS'`. DS is never mandatory (PT#39325). | Used by 111, 100 and 105 | AV 391-411 → prod 403-423 |

#### E.2 How existing ATU and forest cover records are cross-referenced

- **Silv activity updates the accumulator could not resolve** (`activity_treatment_unit_id IS NULL`, `silv_ind='Y'`, action 'U'): `check_activity_exists` re-runs this query: `opening_id` = p AND (`activity_licensee_id` = p OR (base = p AND (tech = NVL(p,' ') OR tech IS NULL) AND (method = NVL(p,' ') OR method IS NULL))). It returns 207 for no row and 209 for more than one row. AV 319-337 → prod 331-349
- **Disturbance updates not resolved** (`silv_ind != 'Y'`, action 'U'): `opening_id` = p AND base = 'DN' AND (licensee ID = p OR (treatment_amount = p AND atu_completion_date = p)). It returns 208 or 210. AV 300-317 → prod 312-329
- `results_atu.init(atu_id)` loads the existing `ACTIVITY_TREATMENT_UNIT` row (`RESULTS_ATU.PKS:2515-2518`). `get_silv_base_code` and `get_results_ind` drive rules 85 and 281. Inserts carry a new sequence id, so these getters return NULL and the rules cannot fire.
- **Duplicate activities** (`results_activity.is_dup_activity`, RA 171-243 → prod 184-256), with submission_ind = 'Y'. Two counts are taken:
  - `RESULTS_ACCUMU_SILVIC_TEMP` rows on the opening with the same base, technique (NULL-safe), method (NULL-safe) and treatment_amount (NULL-safe), and either both completion dates NULL or the same date AND `results_ind` = p_results_ind ('Y' is always passed for silv activities).
  - The same filter against `ACTIVITY_TREATMENT_UNIT`.
  - It is a duplicate if (existing count > 0 AND insert) OR (existing count > 1 AND update) OR submitted count > 1.
  - For disturbances, method is passed as NULL, so only rows with NULL method match. results_ind is the submitted value.
- **Activity count:** the number of `RESULTS_ACCUMU_SILVIC_TEMP` rows (silv activities and disturbances) for the opening plus the number of `ACTIVITY_TREATMENT_UNIT` rows (all bases) must be 100 or fewer. Updated rows are counted twice.
- **Opening gross area** (rules 257, 256, 255): first `RESULTS_ACCUMU_OPENING_TEMP.opening_gross_area`, then `CUT_BLOCK_OPEN_ADMIN.opening_gross_area` where `opening_prime_licence_ind='Y'` (`RESULTS_OPENING.PKS:209-231`). Rule 255 additionally falls back to the submitted opening geometry area before CBOA.
- **NAR for rule 258:** `SUM(RESULTS_ACCUMU_STANDARDS_TEMP.net_area)` for the opening; if NULL, `SUM(STOCKING_STANDARD_UNIT.net_area)` (`RESULTS_STANDARDS.PKS:286-301`).
- **Forest cover:**
  - Rule 152 compares against `FOREST_COVER.reference_year`, matching opening_id and exact `silv_polygon_no` (no TRIM).
  - The spatial-only test matches `FOREST_COVER` using `TRIM(silv_polygon_no)`.
  - SU existence (rules 193 and 74): `standards_unit_id` + opening in `RESULTS_ACCUMU_STANDARDS_TEMP` UNION `STOCKING_STANDARD_UNIT`.
  - Rule 170 compares against existing `STOCKING_MILESTONE` rows.
  - Rule 274 counts disturbances with `results_dist_record_count(opening, TRUE)` (`database/ddl/fnc/RESULTS_DIST_RECORD_COUNT.FNC`): existing ATUs with base DN, plus submitted temp rows with `silv_ind='N'` and base DN, plus DN ATUs on openings listed in `RESULTS_ACCUMU_AMALG_TEMP` when the true action is 'O'.
- **Geometry area fallback:** `results_spatial_util.get_feature_area(geom,1)` returns hectares (sdo_area / 10000), rounded to 1 decimal place. It returns NULL when the geometry is NULL and **0** when the geometry is invalid (`RESULTS_SPATIAL_UTIL.PKS:384-417`). The fallback is used for polygon area (FV for_cov_cur and the non-mappable cursor) and for the disturbance treatment_amount when the `SILV_ACTIVITY_XREF` measurement code is 'HA' AV 1217-1220 → prod 1231-1234. The silv activity cursor joins geometry and xref but **uses the raw `treatment_amount`**, with no geometry fallback AV 482 → prod 495.
- **SU derivation from geometry:** `results_spatial_util.calculate_su` **always returns NULL**; the feature was rolled back (`RESULTS_SPATIAL_UTIL.PKS:532-545`, same in production).

#### E.3 RESULTS_ACTIVITY_VALIDATION.validate_activity (silv activities, `silv_ind='Y'`)

The cursor reads activities with `activity_treatment_unit_id IS NOT NULL` AV 462-500 → prod 475-513. A separate pre-loop handles unresolved updates AV 511-526 → prod 524-539. Unless noted, rules after AV-3 run only when the activity is not spatial-only.

| # | Rule / condition | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| AV-1 | Action U, ATU id NULL, no matching ATU (query in E.2) | 207 | "The Silviculture Activity submitted for update could not be located in RESULTS." + ` Value: Activity ID <licId>[ Base: b][ Tech: t][ Method: m][ Area: a][ Completion Date: YYYY-MM-DD]` (ERR L618) | Fatal | AV 319-337 → prod 331-349, AV 356-380 → prod 368-392 |
| AV-2 | Same as AV-1, but more than one ATU matches | 209 | "The Silviculture Activity submitted for update could not be uniquely identified in RESULTS.  Please resubmit with more information." + same suffix (ERR L624) | Fatal | AV 334-336 → prod 346-348 |
| AV-3 | `action_code NOT IN ('I','U')`. Runs **before** the spatial-only skip. | 278 | "Valid Action Codes are I (insert) and U (update)." + ` Value: Activity ID {id} Base <b> Action <a>` (ERR L831) | Fatal | AV 530-541 → prod 543-554 |
| AV-4 | Duplicate activity: `is_dup_activity(NULL for I / atu_id for U, opening, licId, base, tech, method, treatment_amount, completion_date, 'Y','Y')` (see E.2) | 183 | "The activity submitted for the opening must be unique to that opening." + ` Value: Activity ID {id} Opening ID <o> Base: <b> Tech: <t> Method: <m> Area: <a> Completion Date: <d>` (ERR L546) | Fatal | AV 551-587 → prod 564-600 |
| AV-5 | `silv_base_code IS NULL` | 317 | "Activity base is mandatory field." + ` Value: Activity ID {id} Base ` (ERR L936) | Fatal | AV 593-601 → prod 606-614 |
| AV-6 | Base not NULL and not in `SILV_BASE_CODE` with `effective_date <= SYSDATE AND expiry_date >= SYSDATE` | 83 | "The activity base submitted is not a valid value." + ` Value: Activity ID {id} Base <b>` (ERR L249) | Fatal | AV 603-620 → prod 616-633 |
| AV-7 | Base = 'DN' (a silv activity cannot be a disturbance) | 84 | "The activity base submitted cannot be denudation." (ERR L252) | Fatal | AV 623-632 → prod 636-645 |
| AV-8 | Action U and the existing ATU base `!=` the submitted base. A NULL on either side means no error. The `ELSIF` branch for ATU id NULL AV 647-656 → prod 660-669 is unreachable because the cursor requires a non-NULL id. | 85 | "The activity base cannot be changed once added." + ` Value: Activity ID {id} Base <existing base>` (ERR L255) | Fatal | AV 635-656 → prod 648-669 |
| AV-9 | Technique not NULL and not in `SILV_TECHNIQUE_CODE` (effective/expiry window around SYSDATE) | 86 | "The activity technique submitted is not a valid value." (ERR L258) | Fatal | AV 659-676 → prod 672-689 |
| AV-10 | Method not NULL and not in `SILV_METHOD_CODE` (effective window) | 87 | "The activity method submitted is not a valid value." (ERR L261) | Fatal | AV 679-696 → prod 692-709 |
| AV-11 | Only when method is not NULL: no `SILV_ACTIVITY_XREF` row with base = b AND technique = t AND method = m. Plain `=`, so a NULL technique always fails. Not checked when method is NULL. | 88 | "The activity base/technique/method code combination is not valid." + suffix ` Value: Activity ID {id}  Base <METHOD> Technique <t> Method <m>`. The suffix prints the method in the Base slot (bug). (ERR L264) | Fatal | AV 699-720 → prod 712-733 |
| AV-12 | Objective 1, 2 or 3 not NULL and not in `SILV_OBJECTIVE_CODE` (effective window) | 89 / 90 / 91 | "The first / second / third objective submitted is not a valid value." (ERR L267/270/273) | Fatal | AV 723-780 → prod 736-793 |
| AV-13 | Objective 1 not NULL and no `SILV_BASE_OBJECTIVE_XREF` row (objective_1, base) | 191 | "The activity base/first objective combination is not a valid value." (ERR L570) | Fatal | AV 783-801 → prod 796-814 |
| AV-14 | Same as AV-13 for objective 2 | 190 | "The activity base/second objective combination is not a valid value." (ERR L567) | Fatal | AV 804-822 → prod 817-835 |
| AV-15 | Same as AV-13 for objective 3 | 189 | "The activity base/third objective combination is not a valid value." (ERR L564) | Fatal | AV 825-843 → prod 838-856 |
| AV-16 | obj1 = obj2 (both non-NULL), **else if** obj2 = obj3, **else if** obj1 = obj3. At most one of these is reported. | 92 / 93 / 94 | "The first and second objectives cannot be the same value." / "The second and third…" / "The first and third…" (ERR L276/279/282) | Fatal | AV 846-876 → prod 859-889 |
| AV-17 | Fund source not NULL and not in `SILV_FUND_SRCE_CODE` (effective window) | 95 | "The funding source submitted is not a valid value." + ` Value: Activity ID {id} Funding Source <f>` (ERR L285) | Fatal | AV 879-894 → prod 892-907 |
| AV-18 | Fund source valid, base not NULL, and no `SILV_BASE_FUNDING_XREF` row (base, fund) (`database/ddl/fnc/RESULTS_VALID_BASE_FUND.FNC`) | 285 | "The Funding Source submitted is not valid for the Activity Base submitted." + ` Value: Activity ID {id} Funding Source <f> Base <b>` (ERR L852) | Fatal | AV 897-917 → prod 910-930 |
| AV-19 | Quirk: fund source valid and base NULL. 317 is raised again unless the most recent `v_error` was already 317. | 317 | as AV-5, with the funding suffix | Fatal | AV 898-903 → prod 911-916 |
| AV-20 | Fund source NULL and `results_ind='Y'` (completed activity) | 280 | "Funding Source is mandatory for a Completed Activity." + ` Value: Activity ID {id}` (ERR L837) | Fatal | AV 920-926 → prod 933-939 |
| AV-21 | Existing ATU `results_ind='Y'` and submitted `results_ind='N'` | 281 | "An Activity cannot be modified from Completed to Planned." (ERR L840) | Fatal | AV 930-936 → prod 943-949 |
| AV-22 | `atu_completion_date IS NULL` and `results_ind='Y'`. **The completion date is required whatever results_ind is** (see AV-23). | 276 | "The Silviculture Activity Completion Date must be specified." + ` Value: Activity ID {id}` (ERR L825) | Fatal | AV 938-947 → prod 951-960 |
| AV-23 | `atu_completion_date IS NULL` and `results_ind` not 'Y' (including NULL) | 284 | "The Silviculture Activity Planned Completion Date must be specified." (ERR L849) | Fatal | AV 943-947 → prod 956-960 |
| AV-24 | Completion date present and its year is outside 1901-2049. `RESULTS_VALID_DATE` accepts years > 1900 and < 2050 (`database/ddl/fnc/RESULTS_VALID_DATE.FNC`). | 96 | "The activity date submitted does not fall within the acceptable date range." + ` Value: Activity ID {id} Completion Date <d>` (ERR L288) | Fatal | AV 950-960 → prod 963-973 |
| AV-25 | `results_ind='Y'` and completion date > `TRUNC(SYSDATE)` | 194 | "The activity completion date submitted cannot be in the future." (ERR L579) | Fatal | AV 963-972 → prod 976-985 |
| AV-26 | Completion date present, `results_ind='Y'`, fund source IN ('FRP','FTL','FTM','GFS'), and `planned_treatment_cost` (which holds the actual cost for actuals) IS NULL. The old rule 321 (funding project for FIL/FTL/FTM) was removed (header, AV 62 → prod 72). | 327 | "Actual Cost is mandatory for completed activities with a Funding Source of FRP, FTL, FTM or GFS." + ` Value: Activity ID {id} Funding Source <f>` (ERR L960) | Fatal | AV 976-986 → prod 989-999 |
| AV-27 | `atu_start_date > atu_completion_date` (a NULL on either side means no error) | 249 | "The Silviculture Activity Start Date must be less than or equal to the Silviculture Activity Completion Date." + ` Value: Activity ID {id} Start Date <d> Completion Date <d>` (ERR L744) | Fatal | AV 991-1001 → prod 1004-1014 |
| AV-28 | `treatment_amount IS NULL OR <= 0`. The raw submitted value is used, with no geometry fallback. | 97 | "The net area treated submitted must be greater than zero." + ` Value: Activity ID {id} Area <a>` (ERR L291) | Fatal | AV 1005-1013 → prod 1018-1026 |
| AV-29 | Otherwise, area tolerance. Gross area = submitted opening gross area, else CBOA prime licence.<br>**ddl:** error if base NOT IN ('PC','SU','FE') AND (base='DN' OR UOM from `SILV_ACTIVITY_XREF.silv_activity_measurement_code` = 'HA') AND amount > gross × **1.25**. A NULL gross area means no error.<br>**Production:** see D1. The category is always NULL, so error only if base NOT IN (FE,PC,SU,DN,JS,PR,RC,RD,SP,EP,CC,DS,CM,SX,AU,BR,PL) AND UOM='HA' AND amount > gross × 1.25. | 257 | "Activity Treated Area is not within the allowed range." + ` Value: Activity ID {id} Area <a>` (ERR L768) | Fatal | AV 1015-1041 → prod 1028-1055; RA 289-314 → prod 302-343; prod RA 302-343 |
| AV-30 | No `RESULTS_ACCUMU_PLANT_TEMP` rows for the ATU AND `results_ind='Y'` AND `is_plant_stock_mandatory` | 111 | "Planting results must be submitted when the activity base is planting or direct seeding." + ` Value: Activity ID {id} Base <b>` (ERR L333) | Fatal | AV 1044-1061 → prod 1058-1075 |
| AV-31 | Else if plant rows exist AND base NOT IN ('PL','DS') | 184 | "Planting results must not be submitted when the activity base is not planting or direct seeding." (ERR L549) | Fatal | AV 1062-1071 → prod 1076-1085 |
| AV-32 | After the loop, for the **last** cursor row's opening: temp silvic row count (all rows on the opening) plus `ACTIVITY_TREATMENT_UNIT` count > **100**. Not skipped for spatial-only activities. | 185 | "The maximum number of activities allowed for an opening is 100." + ` Value: <total>` (ERR L552) | Fatal | AV 1126-1144 → prod 1140-1158 |
| AV-x | Commented-out code (**not** enforced): spatial-required check 205 for activities, and licensee-ID uniqueness 108. | - | - | - | AV 1073-1120 → prod 1087-1134 |

#### E.4 RESULTS_ACTIVITY_VALIDATION.validate_disturbance (`silv_ind != 'Y'`)

**Context fetched first** (`sub_cur`, first row, ordered by source) AV 1240-1267 → prod 1254-1281:
- Submitted opening category (`RESULTS_ACCUMU_OPENING_TEMP`) is preferred over the existing `OPENING.open_category_code`.
- Submission date = `TRUNC(NVL(submission_timestamp,SYSDATE))`.
- Org unit = `RESULTS_XML_SUBMISSION_TEMP.admin_district_no`.

**Treatment amount** = `NVL(treatment_amount, geometry area in ha to 1 dp)` when the xref measurement code is 'HA'; otherwise the raw value AV 1217-1220 → prod 1231-1234.

**Rule placement:** rules DI-4 to DI-26 come from `results_activity.edit_disturbance` RA 332-810 → prod 361-839, called with submission_ind = 'Y'. The ATU id is passed as NULL on insert. The call is skipped when the disturbance is spatial-only AV 1306-1339 → prod 1320-1353.

| # | Rule / condition | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| DI-1 | Action U, ATU id NULL, no DN ATU found (query in E.2) | 208 | "The Disturbance submitted for update could not be located in RESULTS." + `[ Activity ID x][ Opening ID o][ Silv System <method>][ Area a][ Completion Date d]` (ERR L621) | Fatal | AV 1272-1287 → prod 1286-1301, AV 300-317 → prod 312-329, AV 341-380 → prod 353-392 |
| DI-2 | Same as DI-1, more than one DN ATU matches | 210 | "The Disturbance submitted for update could not uniquely be identified in RESULTS.  Please resubmit with more information." (ERR L627) | Fatal | AV 314-316 → prod 326-328 |
| DI-3 | `action_code NOT IN ('I','U')`. Runs before the spatial-only skip. | 278 | "Valid Action Codes are I (insert) and U (update)." + ` Value: <action>` (ERR L831) | Fatal | AV 1298-1303 → prod 1312-1317 |
| DI-4 | Update (ATU id not NULL) and the opening_id does not exist in `OPENING` | 29 | "The opening submitted with the disturbance does not exist in RESULTS." + ` Value: Activity ID {id} Opening ID <o>` (ERR L90) | Fatal | RA 421-437 → prod 450-466 |
| DI-5 | forest_file_id not NULL and not in `PROV_FOREST_USE` | 30 | "The licence number submitted does not exist in RESULTS." + ` Value: Activity ID {id} File <f>` (ERR L93) | Fatal | RA 440-455 → prod 469-484 |
| DI-6 | forest_file_id or cutting_permit_id not NULL. The timber mark is the first `DISTINCT cboa.timber_mark` joined through `CUT_BLOCK` and `HARVESTING_AUTHORITY` to `ORG_UNIT`, filtered by **forest_file_id only**. Error if that timber mark is NULL AND the first `RESULTS_ACCUMU_TENURE_TEMP.timber_mark` for the opening is not NULL. | 31 | "The licence number and cutting permit must be associated with a timber mark." (ERR L96) | Fatal | RA 369-381 → prod 398-410, RA 457-476 → prod 486-505 |
| DI-7 | Else if the submission org unit (`admin_district_no`) `!=` the timber mark's `hva.forest_district`. NULL on either side means no error. | 66 | "The district submitted does not exist in RESULTS for the timber mark submitted." + ` Value: Activity ID {id} Org <org_unit_code>` (ERR L201) | Fatal | RA 477-485 → prod 506-514 |
| DI-8 | Any of forest_file_id, cutting_permit_id or cut_block_id not NULL, and no `CUT_BLOCK_OPEN_ADMIN` row matching (ffid, cut_block_id, `cutting_permit_id = NVL(cp,' ')`, opening_id) and no `RESULTS_ACCUMU_TENURE_TEMP` row with the same keys. A NULL ffid or cut block never matches. | 27 | "The tenure information submitted with the disturbance does not exist for the opening submitted." + ` Value: Activity ID {id} File f Cut Block cb Cutting Permit cp` (ERR L84) | Fatal | RA 488-518 → prod 517-547 |
| DI-9 | Duplicate (see E.2; method = NULL, results_ind as submitted) | 183 | "The activity submitted for the opening must be unique to that opening." + ` Value: Activity ID {id} Opening ID o Base: b Tech: t System: s Area: a Completion Date: d` (ERR L546) | Fatal | RA 521-544 → prod 550-573 |
| DI-10 | disturbance_code not NULL and not in `DISTURBANCE_CODE` (effective window) | 33 | "The disturbance code submitted is not a valid value." (ERR L102) | Fatal | RA 547-562 → prod 576-591 |
| DI-11 | disturbance_code NULL | 250 | "Disturbance Code must be submitted for the Disturbance." (ERR L747) | Fatal | RA 563-571 → prod 592-600 |
| DI-12 | Technique not NULL and no `SILV_ACTIVITY_XREF` row with base = submitted base (normally DN) and that technique | 212 | "The Technique specified is not valid for a Disturbance." (ERR L633) | Fatal | RA 574-589 → prod 603-618 |
| DI-13 | disturbance_code NOT IN ('S','L') AND any of silv_system, variant or cut phase is not NULL. A NULL disturbance code skips to the ELSE branch. | 37 | "The combination of silviculture system, silviculture variant and silviculture cut phase code is not valid or has not been supplied." + ` Value: Activity ID {id}` (ERR L114) | Fatal | RA 592-601 → prod 621-630 |
| DI-14 | ELSE branch: system not NULL and not in `SILV_SYSTEM_CODE` (effective window) | 34 | "The silviculture system code submitted is not a valid value." (ERR L105) | Fatal | RA 604-619 → prod 633-648 |
| DI-15 | ELSE branch: system NULL and disturbance_code IN ('L','S') | 287 | "Silviculture system must be entered when Disturbance Code equals L - Logged or S - Salvage." (ERR L858) | Fatal | RA 622-631 → prod 651-660 |
| DI-16 | ELSE branch: variant not NULL and not in `SILV_SYSTEM_VARIANT_CODE` (effective window) | 35 | "The silviculture system variant code submitted is not a valid value." (ERR L108) | Fatal | RA 634-650 → prod 663-679 |
| DI-17 | ELSE branch: cut phase not NULL and not in `SILV_CUT_PHASE_CODE` (effective window) | 36 | "The silviculture system cut phase code submitted is not a valid value." (ERR L111) | Fatal | RA 653-669 → prod 682-698 |
| DI-18 | ELSE branch: system not NULL and no `SILV_SYSTEM_XREF` row (system, `NVL(variant,'!')`, phase). A NULL phase always fails (`database/ddl/fnc/RESULTS_GET_SILV_SYS_XREF_ID.FNC`). | 37 | same text as DI-13 + ` Value: Activity ID {id} System s Variant v Phase p` | Fatal | RA 672-684 → prod 701-713 |
| DI-19 | atu_start_date NULL | 282 | "The Start Date must be submitted for the Disturbance." (ERR L843) | Fatal | RA 688-695 → prod 717-724 |
| DI-20 | Else, start date year not in 1901-2049 | 38 | "The disturbance start date entered does not fall within the acceptable date range." (ERR L117) | Fatal | RA 698-706 → prod 727-735 |
| DI-21 | Completion date not NULL and year not in 1901-2049 | 39 | "The disturbance complete date entered does not fall within the acceptable date range." (ERR L120) | Fatal | RA 709-718 → prod 738-747 |
| DI-22 | start date > completion date | 248 | "The Disturbance Start Date must be less than or equal to the Disturbance Completion Date." (ERR L741) | Fatal | RA 721-730 → prod 750-759 |
| DI-23 | `TRUNC(completion) > TRUNC(SYSDATE)`, whatever results_ind is | 195 | "The disturbance completion date submitted cannot be in the future." (ERR L582) | Fatal | RA 733-742 → prod 762-771 |
| DI-24 | `disturbance_completed_ind='Y'` AND completion date NULL | 288 | "Cannot leave Disturbance End Date blank if Disturbance has been completed" + ` Value: Activity ID {id} Completion Date : NULL` (ERR L861) | Fatal | RA 745-754 → prod 774-783 |
| DI-25 | Amount (after geometry fallback) not NULL and <= 0. A NULL amount is not an error. | 40 | "The gross area for the disturbance must be greater than zero." + ` Value: Activity ID {id} Gross Area a` (ERR L123) | Fatal | RA 757-765 → prod 786-794 |
| DI-26 | Else, tolerance. Gross area = submitted opening gross area, else CBOA prime licence.<br>**ddl:** amount > gross × 1.25.<br>**Production:** only when the opening category is not NULL and ≠ 'NREQ' (D2). | 256 | "Disturbance Area (ha) is not within the allowed range." + ` Value: Activity ID {id} Gross Area a` (ERR L765) | Fatal | RA 766-789 → prod 795-818; prod RA 809 |
| DI-27 | cut_block_id NULL AND opening multi-tenure. Multi-tenure = more than one distinct (ffid, cp, cb) across all `RESULTS_ACCUMU_TENURE_TEMP` rows (not filtered by opening) UNION existing CBOA rows for the opening. | 277 | "The Opening is multi-tenure; Cut Block must be specified for the Disturbance." + ` Value: Activity ID {id}` (ERR L828) | Fatal | RA 390-412 → prod 419-441, RA 792-808 → prod 821-837 |
| DI-28 | Activity count > 100, computed as in AV-32. The suffix shows **only the existing count**. Can duplicate AV-32. | 185 | "The maximum number of activities allowed for an opening is 100." + ` Value: <existing count>` | Fatal | AV 1344-1362 → prod 1358-1376 |
| DI-x | The spatial-required check (205) is not done for disturbances. It was removed from `edit_disturbance` (PT#34008) even though the AV header mentions it. | - | - | - | RESULTS_ACTIVITY.PKS (header) header |

#### E.5 RESULTS_ACTIVITY_VALIDATION.validate_planting_stock

The outer cursor reads activities with `silv_ind='Y'` AND base IN ('PL','DS') AV 1397-1421 → prod 1411-1435. Rows are **not** skipped for spatial-only. The inner `planting_cur` is `SELECT DISTINCT` over the plant temp rows for the ATU, so identical rows collapse AV 1423-1437 → prod 1437-1451.

| # | Rule / condition | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| PS-1 | Any `RESULTS_ACCUMU_PLANT_TEMP` rows AND zero `RESULTS_ACCUMU_SILVIC_TEMP` rows | 107 | "Planting stock must be submitted with a silviculture activity." (ERR L321) | Fatal | AV 1452-1465 → prod 1466-1479 |
| PS-2 | Total = `SUM(number_planted)` for the ATU, when not NULL. NAR = `SUM(net_area)` of submitted SUs for the opening, else `SUM(STOCKING_STANDARD_UNIT.net_area)`.<br>**PL:** error if total > NAR × **3000** (a NULL NAR means no error; `RA:255-272`).<br>**DS:** error if total > **99999**. | 258 | "Number of Trees Planted is not within the allowed range." + ` Value: Activity ID {id} Number Planted <total>` (ERR L771) | Fatal | AV 1471-1500 → prod 1485-1514 |
| PS-3 | Base NOT IN (PL, DS) and seedlot not NULL. **Unreachable** because the cursor filters to PL/DS. | 99 | "The seedlot number must be blank for activities that are not planting or direct seeding." (ERR L297) | Fatal | AV 1506-1514 → prod 1520-1528 |
| PS-4 | Else, seedlot NULL AND `results_ind='Y'` AND plant stock mandatory (PL; not CG/SE; not BAGS/LAYOT/VEXAR) | 100 | "The seedlot number must be submitted for actual planting or direct seeding activities that are not chemical ground or seeding protection." + ` Value: Activity ID {id} Lot ` (ERR L300) | Fatal | AV 1517-1529 → prod 1531-1543 |
| PS-5 | Seedlot not NULL and not in `SEEDLOT.seedlot_number` or `VEG_LOT.veg_lot_id`. No status filter: unlike `RESULTS_CHECK_LOT_NUMBER`, INC seedlots are accepted. `RESULTS_CHECK_LOT_NUMBER` and `RESULTS_VALID_LOT_SPECIES` are **not called**. | 98 | "The seedlot number submitted does not exist in SPAR." + ` Value: Activity ID {id} Lot <lot>` (ERR L294) | Fatal | AV 1532-1553 → prod 1546-1567 |
| PS-6 | Species not NULL and base NOT IN (PL, DS). Unreachable. | 101 | "The planting species must be blank for activities that are not planting or direct seeding." (ERR L303) | Fatal | AV 1556-1564 → prod 1570-1578 |
| PS-7 | Species not NULL and not in `SILV_TREE_SPECIES_CODE`. No effective-date filter. | 102 | "The planting species submitted is not a valid value." + ` Value: Activity ID {id} Species <sp>` (ERR L306) | Fatal | AV 1566-1581 → prod 1580-1595 |
| PS-8 | Species NULL. Applies to every PL/DS row, **even when plant stock is not mandatory**. | 103 | "The planting species must be submitted for planting or direct seeding activities that are not chemical ground or seeding protection." (ERR L309) | Fatal | AV 1583-1591 → prod 1597-1605 |
| PS-9 | Species and lot both not NULL, and no `SEEDLOT` row (vegetation_code = species, seedlot_number = lot) and no `VEG_LOT` row (vegetation_code = species, veg_lot_id = lot) | 112 | "The species submitted does not match the seedlot submitted." + ` Value: Activity ID {id} Species <sp>` (ERR L336) | Fatal | AV 1594-1617 → prod 1608-1631 |
| PS-10 | Base NOT IN (PL, DS) and number_planted not NULL. Unreachable. | 104 | "The number planted must be blank for activities that are not planting or direct seeding." (ERR L312) | Fatal | AV 1619-1629 → prod 1633-1643 |
| PS-11 | Plant stock mandatory AND `NVL(number_planted,0) <= 0` | 105 | "The number planted must be greater than zero for planting or direct seeding activities that are not chemical ground or seeding protection." + ` Value: Activity ID {id} Number Planted n` (ERR L315) | Fatal | AV 1630-1643 → prod 1644-1657 |

No rules exist for project units or funding project IDs. Rule 321 (funding project mandatory) was removed in 2016 AV 62 → prod 72, and `fia_project_id` is used only in the spatial-only test.

#### E.6 RESULTS_FOR_COVER_VALIDATION.VALIDATE_FOREST_COVER (polygons)

The cursor reads `RESULTS_ACCUMU_POLYGON_TEMP` left-joined to geometry, with `silv_polygon_area = NVL(attribute, get_feature_area(geom,1))` FV 505-528 → prod 517-540.

| # | Rule / condition | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| FC-1 | Polygon temp row count > **300**. Always checked, including spatial-only. | 151 | "A maximum of 300 forest cover records can be submitted for an opening." + ` Value: <n>` (ERR L453) | Fatal | FV 627-635 → prod 639-647 |
| FC-2 | Spatial-only submission and any non-mappable, layer or species temp rows exist | 206 | "Spatial-only Polygon submissions may not contain Layers, Species or Non-mappable areas." (ERR L615) | Fatal | FV 639-653 → prod 651-665 |
| FC-3 | Per polygon: `results_dist_record_count(opening,TRUE) <= 0` (see E.2).<br>**Production:** only if `l_open_category_code LIKE 'FT%'`, with the ordering bug in D3. Emitted **once per polygon**. | 274 | "Forest Cover submissions cannot be made without a Disturbance Activity for the opening" + `Opening Id: <id>` (no leading space) (ERR L819) | Fatal | FV 671-675 → prod 684-688; prod FV 683-689 |
| FC-4 | polygon_no not NULL and more than one temp row with the same opening_id, silv_polygon_no and stocking_standard_unit_id | 182 | "The forest cover submitted must be unique for the opening, polygon strata and stocking standard unit." + ` Value: <poly>` (ERR L543) | Fatal | FV 691-704 → prod 706-719 |
| FC-5 | polygon_no not NULL and more than one temp row with the same opening_id and silv_polygon_no. Fires together with 182. | 114 | "The polygon strata submitted must be unique for the opening." (ERR L342) | Fatal | FV 707-717 → prod 722-732 |
| FC-6 | silv_polygon_no NULL | 153 | "Polygon number must be specified." + ` Value: ` (ERR L459) | Fatal | FV 718-723 → prod 733-738 |
| FC-7 | standards_unit_id not NULL and no SU found (temp SU UNION `STOCKING_STANDARD_UNIT` for the opening) and the accumulator-resolved `stocking_standard_unit_id` is also NULL | 193 | "The standard unit submitted for the polygon does not exist in RESULTS." + ` Value: SU: <su>{poly}` (ERR L576) | Fatal | FV 563-572 → prod 575-584, FV 726-735 → prod 741-750 |
| FC-8 | standards_unit_id NULL AND status IN ('IMM','NSR') AND not reserve AND category plan. `calculate_su` always returns NULL, so this always fires when the condition holds. | 283 | "An SU was not submitted for the Polygon." + ` Value: {poly}` (ERR L846) | Fatal | FV 736-756 → prod 751-771 |
| FC-9 | Area (attribute, else geometry) not NULL and <= 0 | 115 | "The polygon area submitted must be greater than zero." + ` Value: <a>{poly}` (ERR L345) | Fatal | FV 759-763 → prod 774-778 |
| FC-10 | Area NULL (no attribute and no geometry) | 116 | "The polygon area must be included with the submission." (ERR L348) | Fatal | FV 766-770 → prod 781-785 |
| FC-11 | reference_year not NULL and NOT BETWEEN 1901 AND 9998 | 117 | "The reference year submitted must be between 1901 and 9998." (ERR L351) | Fatal | FV 773-777 → prod 788-792 |
| FC-12 | Else, reference_year > current calendar year (from SYSDATE) | 118 | "The reference year submitted must not be greater than the current year." (ERR L354) | Fatal | FV 780-785 → prod 795-800 |
| FC-13 | Reference and re-entry years both not NULL and reference_year >= reentry_year | 302 | "Re-entry Year must be greater than Reference Year." + ` Value: re-entry year(<reentry>) must be greater than reference year(<reentry>)`. The re-entry year is printed twice (bug). (ERR L891) | Fatal | FV 789-798 → prod 804-813 |
| FC-14 | reference_year < an existing `FOREST_COVER.reference_year` for the opening and exact silv_polygon_no | 152 | "The reference year submitted must not be earlier than the current reference year." (ERR L456) | Fatal | FV 801-809 → prod 816-824 |
| FC-15 | reference_year NULL AND reserve. Only reserves need it here; for others it is optional. | 204 | "Reference Year must be specified." (ERR L609) | Fatal | FV 810-816 → prod 825-831 |
| FC-16 | silv_reserve_code not NULL and not in `SILV_RESERVE_CODE` (effective window) | 119 | "The reserve code submitted is not a valid value." (ERR L357) | Fatal | FV 824-837 → prod 839-852 |
| FC-17 | Reserve objective not NULL and not in `SILV_RESERVE_OBJECTIVE_CODE` (effective window) | 120 | "The reserve objective code submitted is not a valid value." (ERR L360) | Fatal | FV 840-853 → prod 855-868 |
| FC-18 | (reserve code NULL OR ≠ 'N') AND exactly one of {valid reserve code count, valid objective count} is non-zero. An invalid code counts as absent. | 324 | "When submitted, both Reserve Type and Reserve Objective must be submitted." + ` Value: {poly}` (ERR L951) | Fatal | FV 857-864 → prod 872-879 |
| FC-19 | status IN ('IMM','MAT','NSR') AND (reserve NULL OR 'N') AND site_index NULL | 121 | "Site Index must be submitted when Stocking Status = IMM, NSR or MAT." (ERR L363) | Fatal | FV 867-873 → prod 882-888 |
| FC-20 | site_index_source_code not NULL and not in `SITE_INDEX_SOURCE_CODE` (effective window) | 123 | "The site index source code submitted is not a valid value." (ERR L369) | Fatal | FV 876-889 → prod 891-904 |
| FC-21 | site_index > 0 AND source NULL | 124 | "The site index source code must not be blank when site index submitted is greater than zero." (ERR L372) | Fatal | FV 892-896 → prod 907-911 |
| FC-22 | Else, (site_index = 0 OR NULL) AND source not NULL | 125 | "The site index source code must be blank when site index submitted is blank or equal to zero." (ERR L375) | Fatal | FV 897-902 → prod 912-917 |
| FC-23 | tree_cover_pattern_code not NULL and not in `TREE_COVER_PATTERN_CODE` (effective window) | 126 | "The tree cover pattern code submitted is not a valid value." (ERR L378) | Fatal | FV 905-918 → prod 920-933 |
| FC-24 | reentry_year not NULL and NOT BETWEEN 1901 AND 9998 | 127 | "The reentry year submitted must be between 1901 and 9998." (ERR L381) | Fatal | FV 921-926 → prod 936-941 |
| FC-25 | stocking_status_code not in `STOCKING_STATUS_CODE` (effective window), including NULL | 128 | "Stocking status code was not submitted or is not a valid value." + ` Value: <code or 'Not submitted'>{poly}` (ERR L384) | Fatal | FV 929-940 → prod 944-955 |
| FC-26 | stocking_type_code not NULL and not in `STOCKING_TYPE_CODE` (effective window) | 130 | "The stocking type code submitted is not a valid value." (ERR L390) | Fatal | FV 943-956 → prod 958-971 |
| FC-27 | No `STOCKING_STATUS_TYPE_XREF` row with type = submitted type AND status = submitted status (plain `=`). A NULL type always fails, so **the stocking type is effectively mandatory**. | 131 | "The stocking type code submitted is not a valid value for the stocking status submitted." (ERR L393) | Fatal | FV 961-971 → prod 976-986 |
| FC-28 | status IN ('IMM','MAT') AND (reserve 'N' or NULL) AND no species temp rows for the forest_cover_id | 158 | "The tree species must be submitted when the stocking status is IMM or MAT and the reserve code is blank or no reserve." (ERR L474) | Fatal | FV 975-988 → prod 990-1003 |
| FC-29 | `NVL(spatial_present_ind,'N')='N'` AND submission date (`TRUNC(NVL(submission_timestamp,SYSDATE))`) > `OPENING_SPATIAL_REQUIREMENT.spatial_required_date`. The category used is the submitted one if present, else the existing opening's; business area is 'OPENING'. A NULL required date means no error (`database/ddl/fnc/results_get_spatial_required_date.fnc`). | 205 | "Spatial information must be provided for this opening category." + ` Value: Category <c> Spatial Required As Of YYYY-MM-DD{poly}` (ERR L612) | Fatal | FV 577-590 → prod 589-602, FV 993-1008 → prod 1008-1023 |
| FC-30 | After the loop (not spatial-only): sum of polygon areas (NULL counts as 0) > opening gross area × **1.25**. Gross area = `NVL(submitted opening_gross_area, submitted opening geometry area)`, else CBOA prime licence; NULL is treated as 0. | 255 | "Total Gross Area (ha) of all submitted Polygons is not within allowed range." + ` Value: <sum>{last poly}` (ERR L762) | Fatal | FV 188-200 → prod 200-212, FV 1014-1029 → prod 1029-1044 |
| FC-31 | Opening action = 'O' (amalgamation) and no polygon processed. Also fires for a spatial-only amalgamation, because the flag is set only in the non-spatial loop. | 232 | "Forest Cover must be submitted with an amalgamation request." (ERR L693) | Fatal | FV 1034-1039 → prod 1049-1054 |

#### E.7 VALIDATE_NONMAP_AREA

Non-mappable rows must join a polygon temp row. `{nmc}` = ` (Polygon: p NMC ID: id)`.

| # | Rule | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| NM-1 | non_mapped_area_id NULL | 202 | "Non-mappable component ID must be specified." + `{nmc}` (ERR L603) | Fatal | FV 1082-1085 → prod 1097-1100 |
| NM-2 | Else, more than one row with the same (forest_cover_id, non_mapped_area_id) | 200 | "The forest cover non mappable component submitted must be unique for the polygon strata." (ERR L597) | Fatal | FV 1087-1097 → prod 1102-1112 |
| NM-3 | `NVL(non_mapped_area,0) <= 0` | 201 | "The non mappable component area must be submitted and must be greater than 0." (ERR L600) | Fatal | FV 1101-1105 → prod 1116-1120 |
| NM-4 | Status invalid or NULL (effective window) **OR** status IN ('MAT','IMM') | 203 | "The stocking status code submitted is not a valid value for a non mappable component." (ERR L606) | Fatal | FV 1109-1119 → prod 1124-1134 |
| NM-5 | Type not NULL and invalid (effective window) | 130 | (ERR L390) | Fatal | FV 1122-1134 → prod 1137-1149 |
| NM-6 | Status and type both not NULL and no `STOCKING_STATUS_TYPE_XREF` row. The type is optional here. | 131 | (ERR L393) + ` Value: status/type{nmc}` | Fatal | FV 1137-1149 → prod 1152-1164 |

The old rule "non-mappable area < 10% of polygon area or 0.25 ha" was removed (PT#24872, FV 29-30 → prod 39-40).

#### E.8 VALIDATE_LAYER

Polygons are processed in `silv_polygon_no` order, and the layers of each polygon in `forest_cover_layer_id` order.

**Counter quirk.** The inner `for_lay_cur` loop runs over all of the polygon's layers once for **each** layer, and the counters are reset only per polygon FV 1251-1264 → prod 1266-1279. As a result:
- 301 and 135 are emitted once per layer, and 301 is repeated N×N times.
- 332 compares a cumulative counter (`v_count_odd_layers` = number of '1'..'4' layers × iteration) with 1. It fires only on the first layer iteration of a polygon that has no I/S layers and **exactly one** plain '1', '2', '3' or '4' layer. For example, '1'+'1S' or '2' alone fire it; '1'+'2' does not.

**Even/odd classification:** the first character is 'S' or 'I' for even layers and '1'-'4' for uneven layers, so '1S' counts as uneven.

| # | Rule | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| LY-1 | Polygon not reserve AND status = 'IMM' AND at least one layer AND `SUM(total_stems_per_ha)` over layers I,1,2,3,4 IS NULL AND `SUM(basal_area)` over layers I,1 IS NULL | 329 | "Total Stems per ha or Basal Area is mandatory for inventory layered stands, having Stocking Status Code IMM." + ` Value: {poly}` (ERR L966) | Fatal | FV 1272-1298 → prod 1287-1313 |
| LY-2 | A layer code is NULL (repeated, see quirk) | 301 | "Layer Type/Code is mandatory." (ERR L888) | Fatal | FV 1309-1313 → prod 1324-1328 |
| LY-3 | Even count > 0 and odd count > 0 | 135 | "Even aged layers and uneven aged layers cannot be submitted for the same polygon." + ` Value: <polygon no>` (ERR L405) | Fatal | FV 1359-1363 → prod 1374-1378 |
| LY-4 | Silviculture layer without its inventory layer: S without I, 1S without 1, 2S without 2, 3S without 3, 4S without 4 | 129 | "A corresponding inventory layer must be submitted for a silviculture layer submitted." + ` Value: <code> Polygon No: <p>` (ERR L387) | Fatal | FV 1366-1373 → prod 1381-1388 |
| LY-5 | Else, even count = 0 and cumulative odd-layer count = 1 (see quirk) | 332 | "You must report at least two layers for a multi-layer forest cover, or convert to a single layer.  Save is not successful." (ERR L974) | Fatal | FV 1374-1379 → prod 1389-1394 |
| LY-6 | No species temp rows for the layer | 159 | "Species Code is a required 4-character alpha-numeric field." + ` Polygon <p> Layer <code>` (ERR L477) | Fatal | FV 1394-1403 → prod 1409-1418 |
| LY-7 | Layer code not NULL and not in `FOREST_COVER_LAYER_CODE` (effective window) | 132 | "The layer code submitted is not a valid value." (ERR L396) | Fatal | FV 1406-1418 → prod 1421-1433 |
| LY-8 | More than one layer with the same code across all polygon temp rows with the same silv_polygon_no | 133 | "The layer code must be unique for the polygon submitted." (ERR L399) | Fatal | FV 1421-1434 → prod 1436-1449 |
| LY-9 | crown_closure_pct > 100 | 136 | "The crown closure submitted must be less than or equal to 100%." (ERR L408) | Fatal | FV 1437-1442 → prod 1452-1457 |
| LY-10 | total_stems not NULL and <= 0, and status = 'NSR': error only if the layer has species and its code is not I/S. If status `<>` 'NSR': always an error. A NULL status gives no error. | 137 | "The total stems submitted must be greater than zero." (ERR L411) | Fatal | FV 1447-1467 → prod 1462-1482 |
| LY-11 | total_stems < well_spaced_stems (both not NULL) | 138 | "The total stems submitted must be greater than the well spaced submitted." (ERR L414) | Fatal | FV 1470-1474 → prod 1485-1489 |
| LY-12 | `NVL(total_stems,0) > 100000` | 252 | "Total Stems/ha is not within the allowed range." (ERR L753) | Fatal | FV 264-275 → prod 276-287, FV 1477-1481 → prod 1492-1496 |
| LY-13 | All of: code NOT IN the exclusion set (ddl: 1,1S,2,2S; **production: 1,1S,2,2S,3,3S,4,4S**); code LIKE '%S' OR there is no matching silviculture layer; well_spaced_stems NULL; NOT status IN ('MAT'); not reserve. A NULL code or NULL status gives no error. | 145 | "The Well Spaced value must be submitted for the layer." + ` Value: <code>{poly}` (ERR L435) | Fatal | FV 1491-1502 → prod 1506-1517; prod FV 1506 |
| LY-14 | wss not NULL AND total > 0 AND wss > total | 147 | "The well spaced submitted must be less than or equal to total stems if the total stems submitted is greater than zero." (ERR L441) | Fatal | FV 1505-1511 → prod 1520-1526 |
| LY-15 | `NVL(wss,0) > 10000` | 265 | "Well Spaced Stems/ha is not within allowed range." (ERR L792) | Fatal | FV 288-299 → prod 300-311, FV 1514-1518 → prod 1529-1533 |
| LY-16 | total > 0 AND total_well_spaced > total | 144 | "The total well spaced submitted must less than or equal to total stems if the total stems submitted is greater than zero." (ERR L432) | Fatal | FV 1521-1526 → prod 1536-1541 |
| LY-17 | `NVL(total_well_spaced,0) > 10000` | 264 | "Total Well Spaced Stems/ha is not within allowed range." (ERR L789) | Fatal | FV 312-323 → prod 324-335, FV 1529-1533 → prod 1544-1548 |
| LY-18 | fg not NULL AND total > 0 AND fg > total | 148 | "The free growing submitted must less than or equal to total stems if the total stems submitted is greater than zero." (ERR L444) | Fatal | FV 1536-1542 → prod 1551-1557 |
| LY-19 | `NVL(free_growing,0) > 10000` | 266 | "Free Growing Stems/ha is not within allowed range." (ERR L795) | Fatal | FV 336-347 → prod 348-359, FV 1545-1549 → prod 1560-1564 |
| LY-20 | Not reserve AND code IN the basal-area set (ddl: 2,2S,3,3S,4,4S; **production: 3,3S,4,4S**) AND basal_area not NULL | 150 | Current text (4.28.0 update): "Basal area must not be submitted for sapling, regen, silviculture 3 or silviculture 4 layers." The original was "…for pole, sapling, regen, silviculture 2, silviculture 3 or silviculture 4 layers." (ERR L450) | Fatal | FV 1554-1560 → prod 1569-1575; prod FV 1570; `scripts/4.28.0/00/dml/RESULTS_ERROR_REFERENCE_UPDATE.sql:1` |
| LY-21 | basal_area not NULL AND (< 1 OR > 200) | 322 | "Basal Area is not within the allowed range, 1 to 200." (ERR L948) | Fatal | FV 1563-1569 → prod 1578-1584 |

#### E.9 VALIDATE_LAYER_SPECIES

Species rows are joined to their polygon and layer. Within each layer they are ordered by `tree_species_pct DESC`, then by age DESC (an age without a height counts as -1), then by `NVL(height,-1) DESC` FV 1601-1619 → prod 1616-1634.

| # | Rule | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| SP-1 | Species code not NULL and not in `TREE_SPECIES_CODE` (effective window) | 154 | "The tree species submitted is not a valid value." (ERR L462) | Fatal | FV 1659-1671 → prod 1674-1686 |
| SP-2 | More than one row with the same code in the layer | 156 | "The tree species submitted must be unique within a layer." (ERR L468) | Fatal | FV 1674-1685 → prod 1689-1700 |
| SP-3 | pct > 0 AND code NULL | 157 | "The tree species must be submitted when the tree species percent is greater than zero." (ERR L471) | Fatal | FV 1688-1693 → prod 1703-1708 |
| SP-4 | Code not NULL AND (pct NULL OR < 1 OR > 100) | 160 | "Species Percent is a numeric field in the range 1 to 100." (ERR L480) | Fatal | FV 1696-1702 → prod 1711-1717 |
| SP-5 | avg_height not NULL and not in [**0.1, 99.9**]. The header says 1-99.9, but the code uses 0.1. | 253 | "Average Height (m) is not within the allowed range." (ERR L756) | Fatal | FV 239-251 → prod 251-263, FV 1705-1709 → prod 1720-1724 |
| SP-6 | avg_age not NULL and not in [**1, 999**] | 254 | "Average Age is not within the allowed range." (ERR L759) | Fatal | FV 213-226 → prod 225-238, FV 1712-1716 → prod 1727-1731 |
| SP-7 | First (leading) row of each layer: code not NULL AND avg_age NULL AND no row in the layer with the same pct that has code, age **and** height all non-NULL. Applies to reserves too; `b_IsReserve` is computed but not used. | 162 | "The average age must be submitted for species order one." (ERR L486) | Fatal | FV 1719-1742 → prod 1734-1757 |
| SP-8 | Same as SP-7, but avg_height NULL | 163 | "The average height must be submitted for species order one." (ERR L489) | Fatal | FV 1746-1764 → prod 1761-1779 |
| SP-9 | Per layer: species count > **10** | 155 | "A maximum of ten tree species can be submitted for a layer." (ERR L465) | Fatal | FV 1781-1791 → prod 1796-1806 |
| SP-10 | Per layer that has species: `SUM(pct) <> 100`. A NULL sum gives no error. | 161 | "The sum of the tree species percent must be equal to 100% for the layer submitted." (ERR L483) | Fatal | FV 1794-1801 → prod 1809-1816 |

#### E.10 VALIDATE_FORHEALTH_RSLT (damage agents)

| # | Rule | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| DA-1 | Agent not NULL and not in `SILV_DAMAGE_AGENT_CODE` (effective window) | 164 | "The damage agent code submitted is not valid" (ERR L492) | Fatal | FV 1851-1864 → prod 1866-1879 |
| DA-2 | More than one row with the same agent in the layer | 165 | "The damage agent submitted must be unique within a layer." (ERR L495) | Fatal | FV 1867-1878 → prod 1882-1893 |
| DA-3 | incidence_pct > 0 AND agent NULL | 166 | "The damage agent must be submitted if the incidence percent is greater than zero." (ERR L498) | Fatal | FV 1881-1886 → prod 1896-1901 |
| DA-4 | Agent not NULL AND (area NULL OR area < 0) AND pct NULL | 167 | "The incidence percent must be submitted if the incidence area is blank or less than zero for the damage agent submitted." (ERR L501) | Fatal | FV 1890-1897 → prod 1905-1912 |
| DA-5 | Agent not NULL AND area NULL AND (pct NULL OR pct < 0) | 168 | "The incidence area must be submitted if the incidence percent is blank or less than zero for the damage agent submitted." (ERR L504) | Fatal | FV 1901-1908 → prod 1916-1923 |
| DA-6 | pct > 100 | 192 | "The incidence percent submitted must be less than or equal to 100%." (ERR L573) | Fatal | FV 1911-1916 → prod 1926-1931 |

#### E.11 VALIDATE_MILESTONE

The cursor reads `RESULTS_ACCUMU_MILESTONE_TEMP` with an outer join to `OPENING` for `opening_status_code`. `{ms}` = ` (Standards Unit: su  Milestone Type: t)`.

| # | Rule | Err | Exact message | Severity | file:line |
|---|---|---|---|---|---|
| MS-1 | (standards_unit_id, opening) not found in temp SUs or `STOCKING_STANDARD_UNIT` | 74 | "The standard unit information submitted does not exists in RESULTS." + ` Value: {ms}` (ERR L222) | Fatal | FV 1995-2002 → prod 2010-2017 |
| MS-2 | Milestone type not NULL and not in `SILV_MILESTONE_TYPE_CODE` (effective window) | 169 | "The milestone type submitted is not a valid value." (ERR L507) | Fatal | FV 2005-2018 → prod 2020-2033 |
| MS-3 | declared_date not NULL AND an existing `STOCKING_MILESTONE` for that opening, SU and type already has a declared_date | 170 | "The milestone submitted for declaration has already been declared." (ERR L510) | Fatal | FV 1971-1978 → prod 1986-1993, FV 2022-2031 → prod 2037-2046 |
| MS-4 | declared_date year not in 1901-2049 | 171 | "The milestone declaration date submitted does not fall within the acceptable date range." (ERR L513) | Fatal | FV 2034-2041 → prod 2049-2056 |
| MS-5 | Opening status NOT IN ('APP','FG') (`RESULTS_MILESTONES.PKS:254-260`). A new opening has a NULL status, so this always fails for it. | 238 | "Milestones may only be declared for Approved and Free Growing Openings." (ERR L711) | Fatal | FV 2044-2048 → prod 2059-2063 |
| MS-6 | Any milestone submitted AND opening action = 'A' AND the opening is a site plan (at least one SU and at least one SU with standards_regime_id; `RESULTS_OPENING.PKS:173-198`) | 239 | "Milestones cannot be declared in an Amalgamation submission." The message wording does not match the rule, which is about site plan amendments. (ERR L714) | Fatal | FV 2052-2060 → prod 2067-2075; `RESULTS_XML_SUBMISSION.PKS:573-581` |

## 9. Persistence: temp tables to real tables (`RESULTS_PROCESS_XML`)

> Note on transaction control: the Java caller **is** in `nr-resultsvc`. `OpeningProcessor` wraps each opening in `RESULTS_TRANSACTION.SAVEPOINT_CREATE`/`SAVEPOINT_ROLLBACK` and rolls back when the returned cursor has any row. The final commit is done by `esf-baseagent` (see §3.2). Where the fragment below says the caller is "not in this repo", read it as "not in `nr-results`".

### C. Posting stage: `RESULTS_PROCESS_XML` (temp tables to real tables)

**Sources and citation convention.** The authoritative source is the Oct 2023 DBP01 production dump `nr-results/scripts/4.33.0/database-prod/pkg/RESULTS_PROCESS_XML.PKS`. In this section `PX:n` means a line in that file. The older `nr-results/database/ddl/pkg/RESULTS_PROCESS_XML.PKS` has the same logic apart from five additions in prod, listed below. Its line numbers are lower by +10 (lines ≤147), +12 (148–1072), +13 (1073–2713), +14 (2714–2915), +16 (2916–3952), +17 (3953–4032) and +18 (≥4033). Other packages are cited as `ddl/<dir>/<file>:line`, relative to `nr-results/database/`. The prod dumps of those packages are the same code with comments removed, except where noted (RESULTS_MILESTONES and RESULTS_PLANTING_RSLT).

**Code that exists only in prod (2023 dump), not in database/ddl:**

| prod line | change |
|---|---|
| PX:1085 | `results_milestones.create_milestones(...)` takes an extra trailing `NULL` (new `p_ext_feas_declared_ind`). Prod `RESULTS_MILESTONES.insert_milestone` writes `stocking_milestone.extent_feasible_declared_ind = NVL(p,'N')` (prod `pkg/RESULTS_MILESTONES.PKS:939-975`). Every milestone the ESF creates therefore gets `'N'`. |
| PX:2727, PX:2930 | `plant_stock_cur` also selects `results_accumu_plant_temp.climate_based_seed_xfer_ind`, and the value is passed through `results_planting_rslt.set_climate_bsd_seed_xfer_ind` into `planting_rslt.climate_based_seed_xfer_ind` (prod `pkg/RESULTS_PLANTING_RSLT.PKS:173,401-406`). |
| PX:3969, PX:4050 | `stocking_milestone_cur` also selects `results_accumu_milestone_temp.extent_feasible_declared_ind`. The declaration UPDATE writes `stocking_milestone.extent_feasible_declared_ind` from it as-is, with no NVL, and only when `declared_date IS NOT NULL`. |

#### C.1 Entry points

| Public procedure | Signature | Purpose |
|---|---|---|
| `get_opening_id` | `(p_opening_id OUT, p_results IN OUT)` PX:143 | Finds the opening id in the temp tables. |
| `process_xml_submission` | `(p_post IN VARCHAR2, p_results OUT ref cursor)` PX:146 | The main posting routine. It is called after validation finds no errors (step 16 in the `ddl/pkg/RESULTS_XML_SUBMISSION.PKS:24` header). |
| `set_mapsheet_info` | `(p_opening_id, p_mapsheet_grid, p_mapsheet_letter, p_mapsheet_square)` PX:149 | Rewrites the mapsheet fields and opening number **in `RESULTS_ACCUMU_OPENING_TEMP`** (C.9). Nothing in the DB repo calls it, so the Java agent must call it before posting. |
| `process_forest_cover` | `(p_results IN OUT)` PX:154 | Public. The online app also calls it (`source/ear/.../ForestCoverStore.java:477`) with temp rows where `results_submission_id IS NULL`, which triggers the 'UPD' audit branch in C.6. |

`p_results` is a `REF CURSOR` over `RESULTS_PRO_XML_SUBS_TEMP.errors` (`ddl/pkg/RESULTS_XML_ERRORS.PKS:20-27`). **The package never raises an exception to its caller.** Every handler writes a text row to `RESULTS_PRO_XML_SUBS_TEMP` and opens the cursor with `return_errors` (`ddl/pkg/RESULTS_XML_ERRORS.PKS:41-60`). The caller decides success by whether that cursor returns rows.

Two details of these error helpers matter for replication:

* `insert_xml_errors`, `insert_xml_pro_errors`, `insert_errors` and `insert_xml_errors2` declare `p_results` as **OUT** (`RESULTS_XML_ERRORS.PKS:35-49`). Calling one of them without a following `return_errors` therefore resets the caller's cursor variable to NULL. That happens with error 319 at PX:497 and PX:556. The "IF p_results IS NULL" checkpoints in C.2 can then see "no error" even though an error row was written.
* Message formats:
  * `insert_xml_pro_errors(n, str, …)` stores `'%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_'||n||'.htm:['||n||']% '||error_out_string||str` (`RESULTS_XML_ERRORS.PKS:135-160,199-232`).
  * `insert_errors(msg, pkg)` looks up `error_in_string` = text before the first `:` in `msg`. It then builds `formatted || ' ' || <rest of msg with ', ' replacing ','> || ' ' || pkg`. If the lookup fails, it stores the literal `'NO_DATA_FOUND for Error Number:'||key` (`RESULTS_XML_ERRORS.PKS:165-185,312-357`).

**No COMMIT, ROLLBACK or SAVEPOINT** appears in RESULTS_PROCESS_XML, RESULTS_XML_SUBMISSION or RESULTS_XML_ERRORS (grep). Transaction control belongs to the Java caller, which is not in this repo. Because errors never propagate, **any rows written before an error stay in the session**. Whether they are kept depends on the caller rolling back when the cursor is not empty. A rewrite must make that choice explicitly. The legacy-faithful behaviour is presumably: roll back if any error row exists.

#### C.2 `process_xml_submission` control flow (PX:4190-4395)

1. Reset the package flags `v_process_fc`, `v_process_milestone` and `v_process_silv_or_distrubance` to FALSE (PX:4233-4235).
2. **`IF p_post = 'Y'`** (PX:4237). Every posting step is inside this block. **When `p_post <> 'Y'` nothing is posted, and the method still always returns error 316.** The reason: `v_action_code` stays NULL and all three flags stay FALSE, so the empty-submission check in step 5 fires (`PX:4375-4378`). `p_post` is therefore effectively "post"; no working validate-only path exists here. Validation-only belongs to the earlier `RESULTS_XML_SUBMISSION` stage.
   1. `v_action_code` = first row of `SELECT action_code FROM results_accumu_opening_temp` (PX:4240-4242).
   2. `get_opening_id` (PX:4247, body PX:173-317) takes the first non-null of the following, each a `SELECT … INTO` that must return 0 or 1 row:
      * a. `results_accumu_opening_temp.opening_id` (PX:188-190);
      * b. `DISTINCT opening_id FROM results_accumu_silvic_temp WHERE silv_base_code='DN' AND silv_ind='N'` (disturbances, PX:214-218);
      * c. `DISTINCT opening_id FROM results_accumu_silvic_temp` (all activities, PX:241-243);
      * d. `DISTINCT opening_id FROM results_accumu_polygon_temp` (PX:266-268);
      * e. `DISTINCT opening_id FROM results_accumu_milestone_temp` (PX:291-293).
      
      If none is found the result is **0** (PX:311-313). TOO_MANY_ROWS produces the errors listed in C.10.
   3. If `results_xml_submission.is_prescription_amendment(opening_id, action_code)` is true, i.e. action `'A'` and the opening is **not** a site plan (`ddl/pkg/RESULTS_XML_SUBMISSION.PKS:594-604`), set `v_opening_status_code := 'SUB'` and `v_opening_update_ind := 'Y'` (PX:4251-4254). "Site plan" means at least one SU exists and at least one SU has a `standards_regime_id` (`ddl/pkg/RESULTS_OPENING.PKS:173-198`).
   4. Read `submitted_by` and `results_submission_id` from `results_xml_submission_temp`. If several rows exist, the last one wins (PX:4256-4260).
   5. `IF p_results IS NULL` and no `results_electronic_submission` row exists for that id, call `process_user_data` (C.3) (PX:4263-4272).
   6. `IF p_results IS NULL` (PX:4274), run the steps below **in this order**. Each runs only when `v_opening_id <> 0`. **The steps run regardless of errors raised by earlier steps in the same block.** There is no `p_results` check between them.
      * `process_opening` (C.4, which also runs tenure/CBOA and `process_standards`, C.5) (PX:4275-4277)
      * `process_disturbance(v_opening_id, v_submitted_by)` (C.6a); sets `v_opening_update_ind='Y'` (PX:4279-4284)
      * `process_silviculture` (C.6b); `'Y'` (PX:4286-4289)
      * `process_forest_cover` (C.7), then `results_standards.recalc_standards_from_geom(opening, user)`; `'Y'` (PX:4291-4296). `recalc_standards_from_geom` (`ddl/pkg/RESULTS_STANDARDS.PKS:312-361`) re-derives `forest_cover.stocking_standard_unit_id` from geometry with `results_spatial_util.calculate_su`. That function is **hard-wired to `RETURN NULL`** (`ddl/pkg/RESULTS_SPATIAL_UTIL.PKS:532-546`), so in practice the step does nothing.
      * `derive_opening_geometry` (C.8); `'Y'` (PX:4298-4301)
      * `process_milestone` (C.8b); `'Y'` (PX:4303-4306)
      * **CBOA mainline loop** (PX:4309-4333). Cursor `opening_cur` (PX:4206-4220) joins `cut_block_open_admin c` (`WHERE c.opening_id = v_opening_id`) to `results_accumu_tenure_temp t` with outer joins on opening_id, forest_file_id, cut_block_id, cutting_permit_id and timber_mark. For each row it calls `results_cut_block_open_admin.mainline(opening, ffid, cut_block_id, cp, timber_mark, opening_gross_area => NULL, change_ind => c.opening_prime_licence_ind || NVL(t.prime_licence_ind, c.opening_prime_licence_ind), user, err)`. The cursor's cp is `DECODE(cut_block_id, NULL, cp, NVL(cp, ' '))`. Mainline (`ddl/pkg/RESULTS_CUT_BLOCK_OPEN_ADMIN.PKS:289-565`):
        * Fills in a missing timber mark from `CUT_BLOCK` and a missing licence/CP from `CUT_BLOCK` by timber mark.
        * Reads the old area and dates from the CBOA row (prime or non-prime per the first character of change_ind).
        * Recomputes the disturbance roll-up from `activity_treatment_unit` (`silv_base_code='DN' AND results_ind='Y'`): `SUM(treatment_amount)`, `MIN(atu_start_date)`, `MAX(atu_completion_date)`. If the new indicator is 'Y', DN rows with no CBOA are included.
        * UPDATEs `cut_block_open_admin` with `opening_gross_area`, `disturbance_gross_area`, `disturbance_start_date`, `disturbance_end_date`, `update_userid`, `update_timestamp` and `revision_count+1`. With one CBOA row for the opening it updates every row for the opening. With several, it matches ffid/cp/block/timber_mark exactly, and `TIMBER_MARK = p_timber_mark` is null-unsafe.
        * Errors come back as a string (`results.web.usr.database.record.toomany:` and similar), which is mapped by `insert_errors` with pkg name `'Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.'`.
      * `results_milestones.update_opening_milestones(opening, user, 'Y', err)` (PX:4337-4347). For **every** SU of the opening it recalculates `due_early_date`/`due_late_date` with `calculate_data` and updates `stocking_milestone`. It then runs `update_cutblock_status` for each SU, which may update `CUT_BLOCK.block_status_st` to HB/LC/S and `block_status_date` (`ddl/pkg/RESULTS_MILESTONES.PKS:1872-1963, 994-1110`). The due-date rule depends on `results_open_ctgry_mlstne_xrf.results_cmplnce_date_rule_id`, which is one of HARVEST, HANDOVER, APPROVE or NON-SU (`:669-810`).
   7. **Amalgamation**: `IF p_results IS NULL AND NVL(v_opening_id,'0') <> 0` then `process_amalg` (C.4b) (PX:4351-4355). Unlike step 6, this step **is** skipped when earlier errors left the cursor open.
3. **Opening touch** (PX:4361-4371). If `v_opening_update_ind='Y' AND v_opening_id <> 0 AND v_error_message IS NULL`, run `UPDATE opening SET opening_status_code = NVL(v_opening_status_code, opening_status_code)` (i.e. 'SUB' for a silv-prescription amendment), `update_timestamp=SYSDATE`, `update_userid=submitter`, `revision_count=revision_count+1`. `v_error_message` here is only the local variable, which only the CBOA and milestone calls set. Errors from sub-procedures do **not** stop this update. Any submission with an opening id gets `v_opening_update_ind='Y'` from the disturbance step, so the opening row is always bumped.
4. **Empty-submission check** (PX:4375-4378). If no disturbance or silviculture row was processed (spatial-only rows don't count), no non-spatial-only forest cover was processed, no milestone row was processed, **and** `v_action_code IS NULL`, the procedure adds error **316** with string `' Action code is required'`. `return_errors(p_results)` is then called **unconditionally**, so the cursor is always returned open.
5. `results_globals.reset_all` and `set_auditing_enabled_ind('N')` (PX:4381-4382).
6. Handlers: NO_DATA_FOUND and OTHERS, written to the error table (C.10).

The flags are set at these points: `v_process_silv_or_distrubance` at PX:2393 (non-spatial-only disturbance) and PX:2739 (any silviculture row, even spatial-only); `v_process_fc` at PX:3559 (only inside the not-spatial-only branch); `v_process_milestone` at PX:4000.

#### C.3 `process_user_data` (PX:326-428)

`RESULTS_XML_SUBMISSION_TEMP` must hold exactly one row. Zero rows raises NO_DATA_FOUND and more than one raises TOO_MANY_ROWS (PX:357-366).

| `results_xml_submission_temp` | `results_electronic_submission` |
|---|---|
| results_submission_id | results_submission_id |
| submission_timestamp | submission_timestamp |
| submitted_by | submitted_by, entry_userid, update_userid |
| admin_district_no | org_unit_no |
| client_number | client_number |
| client_locn_code | client_locn_code |
| user_filename | user_filename |
| — | entry_timestamp = update_timestamp = SYSDATE, revision_count = 1 |

INSERT only (PX:382-405). It is skipped if the row already exists (PX:4264-4271). No sequence is used, because the id comes from the temp table.

#### C.4 `process_opening` (PX:1712-2220)

Cursor `opening_cur` (PX:1739-1782) reads `results_accumu_opening_temp t` **inner-joined to `org_unit o ON t.admin_district_no = o.org_unit_no`**, so a temp row with an unknown district is silently skipped. It is outer-joined to `results_xml_geometry_temp geom ON geom.opening_id` and to `opening_geometry`. Derived columns:

* `opening_gross_area = NVL(t.opening_gross_area, results_spatial_util.get_feature_area(geom.geometry, 1))` (PX:1751). **The attribute area wins; the spatial area is only a fallback.** It is rounded to 1 decimal place, in hectares: `sdo_geom.sdo_area(geom, MOF_SPATIAL_VALIDATION.C_BCALBERS_SDO_TOLERANCE)/10000`, rounded to 4 then to n. NULL if the geometry is invalid or null (`ddl/pkg/RESULTS_SPATIAL_UTIL.PKS:384-417`).
* `feature_area = get_feature_area(geom)` (4 dp, ha) and `feature_perimeter = get_feature_perimeter(geom)` (`sdo_length`, 4 dp, metres) (PX:1768-1769).

For each opening row:

1. `b_new_opening := action_code IN ('I','O')` (insert or amalgamation) (PX:1832). Action constants (`ddl/pkg/RESULTS_CONSTANTS.PKS:41-53`): I=insert, O=amalgamation, U=update, C=correction, V=variation, A=major amendment, M=minor amendment. Disturbance and silviculture actions are I and U.
2. Audit event `'ES'` with description `'Opening ID <id> created'` or `'… updated'`, `email_sent_ind='Y'`, `xml_submission_id`, `update_userid=submitter` (PX:1835-1845). For a new opening, auditing of details is then disabled (PX:1846-1849).
3. **Skip attributes if spatial-only** (`results_opening_validation.opening_spatial_only`, `ddl/pkg/RESULTS_OPENING_VALIDATION.PKS:1507-1570`). Spatial-only means all of the following:
   * action `'U'`;
   * every opening attribute is NULL and `sp_exempt_ind` is NVL 'N';
   * `spatial_present_ind='Y'`;
   * the opening exists;
   * no tenure temp rows;
   * the SU submission is spatial-only (if any SUs were submitted).

**INSERT into `opening`** (action I or O) (PX:1854-1920):

| target column | value |
|---|---|
| opening_id | t.opening_id (pre-generated during accumulation, no sequence here) |
| geo_district_no, admin_district_no, org_unit_no | t.admin_district_no (all three) |
| opening_number | t.opening_number (as rewritten by set_mapsheet_info) |
| opening_locn_name | t.opening_locn_name |
| open_category_code | `NVL(t.open_category_code,'FTML')` |
| licensee_opening_id | t.licensee_opening_id |
| opening_status_code | `'APP'` |
| max_allow_permnt_access_pct | `NVL(t.…, results_constants.c_default_max_perm_access)` = **7** (`RESULTS_CONSTANTS.PKS:63`) |
| prev_age_class_code, prev_site_index, prev_site_index_source_code, prev_height_class_code, prev_stocking_class_code, prev_stocking_status_code | same-name temp columns |
| prev_tree_spp1_code | `NVL(spp1, spp2)` (shifts spp2 up if spp1 is missing) |
| prev_tree_spp2_code | `NVL2(spp1, spp2, NULL)` |
| results_submission_id | t.results_submission_id |
| mapsheet_grid/letter/square/quad/sub_quad | temp columns |
| approve_date, entry_timestamp, update_timestamp | SYSDATE |
| entry_userid, update_userid | t.submitted_by |
| revision_count | 1 |

`t.sp_exempt_ind`, `t.opening_gross_area` and `t.mapsheet_*` fields other than those listed are not stored on OPENING. Gross area goes to CBOA. After the insert, auditing is set back to `'Y'` (PX:1920); the comment there says the opposite of what the code does.

**UPDATE `opening`** (action U, A, V or M; **'C' and other codes are not handled, so no opening attribute update happens for them**) (PX:1922-1967):

* First it reads the current `opening_status_code` (PX:1928-1931).
* It sets every attribute to `NVL(temp, current)`, i.e. only submitted values overwrite: open_category_code, opening_locn_name, opening_number, licensee_opening_id, results_submission_id, max_allow_permnt_access_pct (FY2017_Q2: no default on update), prev_* (no spp shift on update), mapsheet_* .
* It also sets `amendment_ind='Y'` unconditionally, `update_userid`, `update_timestamp=SYSDATE` and `revision_count+1`.
* **Optimistic lock**: `WHERE opening_id=… AND revision_count = t.revision_count`. Zero rows updated raises `modified_record` (PX:1962-1967).
* If the gross area (attribute or spatial fallback) is not null: `UPDATE cut_block_open_admin SET opening_gross_area = NVL(area,0), update_userid, update_timestamp, revision_count+1 WHERE opening_id = …`, for **all** CBOA rows of the opening (PX:1969-1978).

**Silviculture-prescription amendment** (action A, not a site plan) (PX:1981-2021):

* If the status is `'APP'`, call `results_opening.create_amendment(opening, user, OUT amend_no, p_esf_submission => TRUE)` (`ddl/pkg/RESULTS_OPENING.PKS:816-1060`). It does the following:
  * amend_no = `MAX(opening_amendment_number)+1`;
  * audit events `'AMD'` ("Opening Amended.", status APP) and, for ESF, `'SUB'` ("Opening is submitted(esf) for review.");
  * INSERT `opening_amendment_history`;
  * copy every SU into `stocking_standard_unit_amd`, deriving regen/FG/NR offsets from milestones;
  * copy `stocking_ecology` to `stocking_ecology_amd`, `stocking_layer` to `stocking_layer_amd` and `stocking_layer_species` to `stocking_layer_species_amd`;
  * `UPDATE opening SET opening_status_code='AMD'`.
  
  Auditing is then reset and disabled (PX:2000-2001).
* Otherwise, `amend_no := results_get_amendment_number(opening)`, the MAX amendment number when the status is AMD or SUB (`ddl/fnc/RESULTS_GET_AMENDMENT_NUMBER.fnc`).
* `UPDATE opening_amendment_history SET submitted_by_userid=submitter, submitted_date=TRUNC(SYSDATE), update_userid, update_timestamp=SYSDATE, revision_count+1 WHERE opening_id AND opening_amendment_number` (PX:2010-2019). After that, `process_xml_submission` moves the opening to **'SUB'** (C.2 step 3).

**OPENING_GEOMETRY** (PX:2027-2053), only when `t.spatial_present_ind='Y'`. This runs even for a spatial-only submission. `results_opening_geometry.init(id)` loads any existing row, then the package does add or change (`ddl/pkg/RESULTS_OPENING_GEOMETRY.PKS:486-600`, table `OPENING_GEOMETRY`, column `geometry MDSYS.SDO_GEOMETRY`):

| column | value |
|---|---|
| opening_id | opening id |
| geometry | `results_xml_geometry_temp.geometry` |
| feature_area / feature_perimeter | computed as above |
| capture_method_code, data_source_code, observation_date, data_quality_comment | temp |
| feature_class_skey | constant **2409** (`RESULTS_SPATIAL_UTIL.PKS:19`); the temp `feature_class_skey` is ignored |
| update_userid/timestamp | submitter / SYSDATE |
| on insert | entry_userid, entry_timestamp, revision_count = 1 |
| on update | `change` (revision handled in the package) |

A BEFORE IUD trigger `RESULTS_OG_AR_IUD_TRG` writes `RESULTS_AUDIT_DETAIL` plus `RESULTS_AUDIT_GEOMETRY` when auditing is 'Y' (`ddl/trg/RESULTS_OG_AR_IUD_TRG.trg`).

**Tenure / CUT_BLOCK_OPEN_ADMIN** (PX:2059-2184). Skipped if spatial-only. For each `results_accumu_tenure_temp` row (ordered by ffid, cp, timber_mark, cut_block_id):

* `v_cutting_permit_id := NVL(cp, ' ')` (a single space).
* A missing timber mark is resolved from `harvesting_authority ha JOIN harvesting_hauling_xref hax ON hva_skey WHERE ha.forest_file_id, ha.cutting_permit_id` (last row wins). If still missing, it comes from `private_mark_certificate WHERE forest_file_id` (last row wins).
* If ffid or cp is missing, both come from `cut_block WHERE timber_mark AND cut_block_id` (PX:2069-2091).
* `v_tenure_count` = number of CBOA rows for the opening. If 0, it is instead the number of CBOA rows matching (ffid, NVL(cp,' '), NVL(tm,' '), cut_block_id) (PX:2094-2108).
* If the count is > 0 **and** (`prime_licence_ind` is not null **or** the opening gross area is not null): `UPDATE cut_block_open_admin SET opening_id = tenure.opening_id, opening_gross_area = NVL(area, existing), opening_prime_licence_ind = tenure.prime_licence_ind, update_userid, update_timestamp, revision_count+1` keyed on ffid/cp/tm/block. Zero rows updated raises `modified_record` (PX:2110-2132). This is how a pre-existing FTA CBOA row is **claimed** by the opening.
* **No CBOA insert happens for submitted tenure that is not in CBOA.** Validation is expected to have rejected it.

After the loop, if the opening has no CBOA rows **and** (its `open_category_code` is not in `OPEN_CATEGORY_SITE_PLAN_CODE` **or** the action is 'O'), INSERT an "empty" CBOA row (PX:2137-2181):

* `cut_block_open_admin_id = CUT_BLOCK_OPEN_ADMIN_SEQ.NEXTVAL`;
* opening_id;
* ffid/cp/tm/block = the **last values left in the loop variables** (NULL if no tenure was submitted);
* `opening_gross_area = NVL(area,0)`;
* `opening_prime_licence_ind='Y'` (Alert 114896);
* entry and update fields;
* revision_count 1.

Finally `process_standards(opening_id, action_code, submission admin_district_no, submission client_number)` runs (PX:2186-2190), **inside the opening loop**. SUs are therefore posted only when an opening definition was submitted.

##### C.4b `process_amalg` (PX:2229-2307)

* `SELECT action_code … WHERE action_code='O'`. NO_DATA_FOUND silently skips the procedure.
* INSERT `opening_amalgamation(opening_amalgamation_id = OAMALG_SEQ.NEXTVAL, opening_id = new opening, xml_submission_ind='Y', submitted_by_userid, submitted_date=SYSDATE, entry/update fields, revision_count 1)`.
* INSERT `amalgamated_opening(opening_amalgamation_id = OAMALG_SEQ.CURRVAL, opening_id, primary_opening_ind, …)` from `results_accumu_amalg_temp`.
* `UPDATE opening SET opening_status_code='AMG'` for the source openings (no revision bump and no audit columns), then for the new opening (with update fields and revision bump) (PX:2286-2296).
* Note that the new opening ends in status **AMG**, not APP.

#### C.5 `process_standards` (PX:731-1615)

**Sources:** `RESULTS_ACCUMU_STANDARDS_TEMP`, `RESULTS_ACCUMU_STOCK_LAYER`, `RESULTS_ACCUMU_STOCK_LYR_SPP` and `RESULTS_XML_GEOMETRY_TEMP` (by stocking_standard_unit_id). Cursor `cur_standards` (PX:768-837, ordered by standards_unit_id) outer-joins the existing `stocking_standard_unit`, `stocking_standard_unit_amd`, `standards_regime` and the RG `stocking_milestone`. Derived values:

* `new_rec` / `new_amd_rec` = Y if no existing SSU / SSU_AMD row.
* `old_regen_obligation_ind` = 'Y' if an RG milestone exists, 'N' if the SU exists, else NULL.
* FG offsets = early/late when `regen_obligation_ind='Y'`; NR offsets = early/late when `'N'`.
* Regime default offsets.
* SU `feature_area` / `feature_perimeter` from the geometry. **SU net area is never derived from spatial data** (CR#027, PX:89-91).

**Submission classification** (PX:892-948):

* `v_true_opening_action := results_xml_submission.true_action_code(...)` (`ddl/pkg/RESULTS_XML_SUBMISSION.PKS:615-640`):
  * 'U' on a site plan becomes **'V'**;
  * 'U' on a silv prescription becomes **'M'** if `intention_is_update_only`, else **'C'**;
  * other codes are unchanged.
* `intention_is_update_only` (`RESULTS_XML_SUBMISSION.PKS:446-517`) is TRUE when all three hold:
  * no temp SU has any of max_allow_soil_disturbance_pct, standards_regime_id, regen_delay_offset_yrs, regen_obligation_ind, early/late_offset_yrs or amendment_rationale_comment;
  * no layer rows were submitted;
  * no new SUs (NAR/BEC/spatial only).
* Audit code `v_audit_action_code`:

  | condition | audit code |
  |---|---|
  | silv-prescription amendment (A, not site plan) | `'AMD'` (status 'AMD', amend no from `results_get_amendment_number`) |
  | site-plan amendment (A on site plan) | `'SPA'`, and `results_opening.create_amendment_history(opening, user, 'SPA', OUT amend_no)` runs. That procedure reuses an amendment-history row created in the last 24h with no later non-SPA stocking event, else INSERTs `opening_amendment_history` with the next number (`RESULTS_OPENING.PKS:738-806`). Status stays APP. |
  | M | `'MIN'` |
  | V | `'VAR'` |
  | U on site plan | `'UPD'` (CR 2016_12; the true action is still 'V') |
  | U on silv prescription, update-only | `'MIN'` |
  | U on silv prescription, otherwise | `'COR'` |
  | I / O | NULL (no stocking audit event) |

* `b_spatial_only := results_opening_validation.standard_spatial_only(opening)` (`RESULTS_OPENING_VALIDATION.PKS:1428-1500`). All three must hold:
  * the number of temp SUs > 0 and equals the number of existing SUs;
  * every temp SU has all attributes null and `spatial_present_ind='Y'`;
  * every temp SU matches an existing SU on both id and standards_unit_id.

**Deletion of SUs that were not resubmitted** (PX:950-962). Only when not spatial-only:

* If silv-prescription amendment: `delete_standards_amd` (PX:510-562). For each `stocking_standard_unit_amd` of the opening whose `standards_unit_id` is not in the temp table: if **no FG milestone in the whole opening** has `declare_ind='Y'` (`results_isanyfgdeclaredamd`), delete in this order:
  1. `stocking_layer_species_amd` (remove_su)
  2. `stocking_layer_amd` (remove_su)
  3. `stocking_ecology_amd`
  4. `stocking_standard_amd_geometry`
  5. `stocking_standard_unit_amd` (by id + revision_count)
  
  Otherwise add error **319** (non-fatal, row continues).
* Else if `b_replacing_all` = NOT update-only AND true action not in (V, M): `delete_standards` (PX:436-502). Same test with `results_isanyfgdeclared`, which is opening-wide: if **any** SU of the opening has FG declared, **no** omitted SU can be deleted. Deletions, in order:
  1. `forest_cover.stocking_standard_unit_id := NULL` for linked polygons
  2. `stocking_layer_species` (remove_su)
  3. `stocking_layer` (remove_su)
  4. `stocking_milestone_cmt_link` and `stocking_milestone` (`results_milestones.remove_su`, `RESULTS_MILESTONES.PKS:1965-1974`)
  5. `stocking_ecology`
  6. `stocking_comment_link`
  7. `stocking_standard_geometry`
  8. `stocking_standard_unit` (`WHERE id AND revision_count`, `RESULTS_STANDARDS.PKS:2815-2825`; a revision mismatch silently deletes 0 rows)
  
  Otherwise error **319**.
* So: V and M (including U treated as M) and update-only submissions **never delete** omitted SUs. I, O, A on a site plan, and U treated as C **do**.

**Per-SU loop** (PX:964-1569):

1. `b_election197 := results_is_election197(new regime) AND NOT results_is_election197(old regime)`. A regime is election-197 if it is linked through `fsp_standards_regime_xref` to a `forest_stewardship_plan` with `FRPA197_ELECTION_IND='Y'`.
2. When the audit code is not null, insert an audit event (description `'Stocking information modified.'`, email 'Y', xml_submission_id, amend no). The code is **'197'** when b_election197 and (code='MIN', or code='SPA' and the old regime has no FSP), else the computed code (PX:974-1010). Events with codes UPD, VAR, MIN, COR, MIL, SPA or 197 are deduplicated to one per opening per day. AMD is reused while an amendment is open (`ddl/pkg/RESULTS_AUDIT.PKS:130-300`).
3. `results_standards.edit_ssid(regime, ssu_id, district, client, 'Y', 'U' if action not in (I,O) else 'I', …)` (PX:1013-1029, `RESULTS_STANDARDS.PKS:490-695`). This re-checks the regime for existence (82), APP status (109), expiry (110), client (172) and district (174). **It writes its errors through `insert_xml_errors2` into `RESULTS_VAL_XML_SUBS_TEMP`, not `RESULTS_PRO_XML_SUBS_TEMP`**, and posting continues.

**Non-amendment branch** (everything except action A on a silv prescription), when not spatial-only:

`STOCKING_STANDARD_UNIT` (PX:1037-1092):

| target | rule |
|---|---|
| stocking_standard_unit_id, opening_id, standards_unit_id | temp |
| net_area | update-only or M: set only if submitted. Otherwise always set, even NULL. |
| standards_regime_id, max_allow_soil_disturbance_pct | update-only or M: set only if b_election197. Otherwise always set. For M on an **existing** SU, max soil disturbance is forced back to the existing value (PX:1064-1066, Alert 115705). |
| variance_ind | new SU: 'N'. Existing SU: 'Y' unless the audit code is 'COR' (then not set). |
| update_userid / update_timestamp / revision_count | submitter / SYSDATE / temp revision_count (optimistic lock in `change`) |
| entry_userid / entry_timestamp | new SU only |

Row-package details (`ddl/pkg/RESULTS_STOCKING_STANDARD_UNIT.PKS:404-500`):

* `add`: `id = NVL(temp id, SSU_SEQ.NEXTVAL)`.
* `add` and `change` both compute max soil disturbance as: if regime is NULL then the value as given, else `NVL(value, C_DEFAULT_MAX_SOIL_DISTURB=5)`.
* `change` **always writes `max_allow_soil_disturbance_pct`**, even when no setter was called. In update-only mode, without b_election197 and not M, that sets it to **NULL**. Replicate with care.
* A revision mismatch in `change` only sets the package `g_error_message`, which process_standards **never checks**.

Milestones (STOCKING_MILESTONE):

* New SU: `results_milestones.create_milestones(opening, ssu, regime, regen_obligation_ind, regen_delay, early, late, user [, NULL in prod])` (`RESULTS_MILESTONES.PKS:1727-1870`).
  * If regen_obligation_ind was submitted, create PH plus (RG+FG if 'Y', NR if 'N') from the submitted offsets.
  * Else if there is no regime, create PH, RG and FG with null offsets.
  * Else create from `standards_regime` offsets.
  * Due dates come from `calculate_data` (offset years after the HARVEST, HANDOVER, APPROVE or NON-SU base date; RG has no early date; PH has no dates).
  * Prod sets `extent_feasible_declared_ind='N'`.
* Existing SU and NOT update-only and (true action <> M, or (code='MIN' and b_election197)): `update_su_milestones` (PX:1094-1140, `RESULTS_MILESTONES.PKS:1430-1612`).
  * Arguments: obligation = NVL(submitted, regime), old obligation, RG offset, FG offsets, NR offsets. Each offset is NVL(submitted, regime). If RG is already declared, the RG offset is the existing RG late offset (`results_get_lateregen_offset`).
  * If the obligation changes N to Y: delete the NR milestone and its comment links, insert RG and FG.
  * If it changes Y to N: delete RG and FG, insert NR.
  * Otherwise update the offsets and due dates. PH is always recalculated.
  * A non-null error string raises `e_unexpected`.

Other steps for existing or new SUs:

* **Regime change audit** (not update-only, not M), PX:1143-1155: `results_audit.audit_regime_change(..., 'ES', submission id, 'Y', user, FALSE)`. If the regime changed, it creates audit event 'ES' "Standard was changed" plus a `RESULTS_AUDIT_DETAIL` row (STOCKING_STANDARD_UNIT.STANDARDS_REGIME_ID old to new) (`RESULTS_AUDIT.PKS:477-527`).
* **Rationale comment** (PX:1158-1176): when `amendment_rationale_comment` is not null and **its length is > 2000**, raise `e_rational_comments_overlimit`, which gives error 303 and **aborts the rest of process_standards**. Otherwise `results_upsert_rationale_cmt(ssu, text, comment_id => NULL, NULL, user)` always **adds** a new `SILVICULTURE_COMMENT` (`silv_comment_source_code='SU'`, `silv_comment_type_code='STOCKING'`, `comment_date=SYSDATE`, id from `SILVC_SEQ`) via `results_silviculture_comment` (`ddl/prc/RESULTS_UPSERT_RATIONALE_CMT.prc`). It is not stored on the SSU itself in this branch.
* For I or O, auditing is disabled (PX:1178-1181).

**STOCKING_ECOLOGY** (PX:1184-1209) when NOT update-only or `bgc_zone_code` was submitted:

* Columns: stocking_ecology_id, opening_id, ssu_id, bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral.
* New SU: add (`id = NVL(temp, SE_SEQ.NEXTVAL)`), revision 1. Otherwise change using `eco_revision_count`.

**STOCKING_LAYER and STOCKING_LAYER_SPECIES** (PX:1214-1336). Processed only if `b_replacing_all` OR the true action is 'V' OR (code 'MIN' and the new regime is election-197):

* `delete_layers(ssu)`: deletes `stocking_layer` rows (and all of their species) whose `stocking_layer_code` is not in the temp layers for that SU (PX:648-680).
* Then upsert each temp layer, ordered by `stocking_layer_code`:
  * columns stocking_layer_id, ssu_id, opening_id, stocking_layer_code, target_stocking, residual_basal_area, min_horizontal_distance, min_pref_stocking_standard, min_post_spacing, min_stocking_standard, max_post_spacing, max_conifer, hght_relative_to_comp, tree_size_unit_code, audit fields;
  * new rows use `id = NVL(temp, SL_SEQ.NEXTVAL)`.
* Per layer, `delete_species(layer, 'Y')` and `delete_species(layer, 'N')` remove species not resubmitted for that preferred_ind (PX:570-601). The submitted species are then upserted separately for preferred 'Y' and 'N'. `species_order` is renumbered **1..n in cursor order**. The cursor has **no ORDER BY** (PX:867-888), so the order is effectively insertion order. Columns: silv_tree_species_code, preferred_ind, species_order, min_height.
* If no layers were submitted and (new SU or a regime was submitted):
  * remove all layers and species for the SU;
  * if a regime was given, `create_layer_spp_for_regime` copies `standards_regime_layer` and `standards_regime_layer_species` (`RESULTS_STANDARDS.PKS:2583-2672`);
  * else `create_layer_spp_no_regime` creates one empty layer `'I'` (`:2674-2696`).

**STOCKING_STANDARD_GEOMETRY** (PX:1341-1366): when `spatial_present_ind='Y'`, upsert by SU id. Columns: geometry, feature_area, feature_perimeter, capture_method_code, data_source_code, `feature_class_skey=2408`, observation_date, data_quality_comment, audit fields. The table is `STOCKING_STANDARD_GEOMETRY.geometry SDO_GEOMETRY` (`ddl/pkg/RESULTS_STOCKING_STANDARD_GEOM.PKS:489-600`). This step **runs even for a spatial-only submission**.

**Amendment branch** (action A on a silv prescription, PX:1371-1567). It runs **even if spatial-only** and writes the `_AMD` tables only. The live tables are untouched until the amendment is approved in the Inbox.

* `STOCKING_STANDARD_UNIT_AMD`:
  * ssu id, opening, standards_unit_id, regime, max soil disturbance, net_area;
  * FG, NR and RG offsets as `NVL(submitted, regime)`;
  * `regen_obligation_ind = COALESCE(submitted, regime, 'N')`;
  * `amendment_rationale_comment = SUBSTR(TRIM(comment), 1, 2000)` (**silently truncated here, no 303 error**);
  * variance_ind 'N' for new, 'Y' for existing;
  * new rows use `SSU_SEQ` if the id is null.
* `STOCKING_ECOLOGY_AMD` (same columns as STOCKING_ECOLOGY).
* `STOCKING_STANDARD_AMD_GEOMETRY` (if spatial).
* `delete_layers_amd`, then upsert of `STOCKING_LAYER_AMD` and `STOCKING_LAYER_SPECIES_AMD` (with `delete_species_amd`), using the same logic as the live tables.
* If there are no layers: `create_layer_spp_regime_amd` or `create_layer_spp_no_regime_amd`.
* No milestones are touched.

**After the loop** (PX:1572-1595): disable auditing. Unless the code is 'AMD', run `results_stocking_standard_unit.archive_stocking_standard(opening, '197' if any 197 event else NVL(code,'ES'), amend_no, submission id, submitter)` (`RESULTS_STOCKING_STANDARD_UNIT.PKS:523-610`):

1. Create a `STOCKING_EVENT_HISTORY` row (`SEH_SEQ`) when the last event had a different action code or the frequency threshold was exceeded (`results_stocking_event_history.is_frequency_exceeded`). Otherwise update the last event and delete its archive rows.
2. Snapshot the opening's current SUs into `STOCKING_STANDARD_UNIT_ARCHIVE`, `STOCKING_STANDARD_GEOM_ARCHIVE`, `STOCKING_ECOLOGY_ARCHIVE`, `STOCKING_LAYER_ARCHIVE` and `STOCKING_LAYER_SPECIES_ARCHIVE`.

`archive_stocking_standard` runs even when no SU was submitted, because it is called for every opening row.

#### C.6 Activities

##### C.6a `process_disturbance(opening, submitter)` (PX:2325-2631)

The source is `RESULTS_ACCUMU_SILVIC_TEMP` rows with `silv_ind='N' AND silv_base_code='DN'`, outer-joined to `results_xml_geometry_temp` and to the existing `activity_treatment_unit` (for its revision_count) (PX:2343-2382). `disturbance_gross_area = NVL(s.treatment_amount, get_feature_area(geom,1))` (**attribute area first**).

The non-spatial part is skipped when `results_activity_validation.disturbance_spatial_only(atu)` is true (`ddl/pkg/RESULTS_ACTIVITY_VALIDATION.PKS:227-266`). That requires all of these:

* objectives, fund source and FIA project null;
* ffid, cp, block, disturbance_code, variant, cut phase and start date null;
* `spatial_present_ind='Y'`;
* the ATU already exists as DN.

`v_results_ind := NVL(TRIM(results_ind),'Y')`, so it is 'Y' when not supplied (PX:2397-2403).

**Action 'I'** (PX:2405-2509):

* Audit event 'ES' `'Creating Disturbance Activity: Activity Id = <id>'`.
* `activity_tu_seq_no = NVL(MAX(activity_tu_seq_no+1),1)` for the opening (no sequence object).
* `silv_activity_measurement_code` from `SELECT DISTINCT … FROM silv_activity_xref WHERE silv_base_code='DN' AND silv_technique_code='HV'` and silv_method_code matching `silv_system_code` (or null). **NO_DATA_FOUND or TOO_MANY_ROWS here is fatal for the procedure.**
* The completion date goes to `atu_completion_date` if results_ind='Y', else to `planned_date`.
* cp = `NVL(cp,' ')` when ffid is present.
* `cut_block_open_admin_id = results_get_cboa_id(opening, ffid, cp, block)`. Exact match on ffid, block, cp (NVL ' ') and opening; NULL when not found or ambiguous (`ddl/fnc/RESULTS_GET_CBOA_ID.fnc`).

INSERT `activity_treatment_unit` (direct SQL, not results_atu):

| target | source |
|---|---|
| activity_treatment_unit_id | temp id (pre-generated) |
| activity_licensee_id | temp |
| activity_tu_seq_no | computed |
| treatment_amount | `NVL(disturbance_gross_area,0)` |
| opening_id | temp |
| org_unit_no | temp admin_district_no |
| planned_date / atu_start_date / atu_completion_date | as above / temp / as above |
| results_ind | v_results_ind |
| silv_base_code, silv_system_code, silv_technique_code, disturbance_code, disturbance_completed_ind, silv_cut_phase_code, silv_system_variant_code | temp |
| silv_activity_measurement_code | xref lookup |
| cut_block_open_admin_id | lookup |
| results_submission_id | temp |
| entry/update userid and timestamp, revision_count | submitter, SYSDATE, 1 |

**Action 'U'** (PX:2511-2563):

* Audit event 'ES' `'Updating Disturbance Activity: …'`.
* UPDATE with NVL(temp, existing) for results_submission_id, silv_system_code, atu_completion_date, activity_licensee_id, treatment_amount, disturbance_code, disturbance_completed_ind, silv_cut_phase_code and silv_system_variant_code.
* `results_ind = NVL2(completion_date,'Y',results_ind)`.
* **`atu_start_date` = temp value even if NULL** (no NVL).
* **`cut_block_open_admin_id` = lookup result even if NULL**.
* Optimistic lock on revision_count; zero rows updated raises `modified_record`.

Other cases and follow-up:

* Other action codes are ignored.
* **Geometry** (`spatial_present_ind='Y'`, even when spatial-only): upsert `ACTIVITY_TREATMENT_GEOMETRY` (via `results_activity_tu_geometry`, `ddl/pkg/RESULTS_ACTIVITY_TU_GEOMETRY.PKS:486-600`) with `feature_class_skey=2411` (PX:2569-2593).
* If at least one non-spatial-only disturbance was processed: `results_cut_block_open_admin.reconcile(opening, NULL, submitter, err)` (`RESULTS_CUT_BLOCK_OPEN_ADMIN.PKS:573-660`). For each CBOA row it sets `disturbance_gross_area = SUM(DN treatment_amount)`, `disturbance_start_date = MIN(start)` and `disturbance_end_date = MAX(completion)`. DN rows without a CBOA are added to the prime row. Each row is keyed on its revision_count. **`err` is ignored by the caller** (PX:2598-2603).

##### C.6b `process_silviculture` (PX:2649-3008)

The source is `RESULTS_ACCUMU_SILVIC_TEMP` rows with `silv_ind='Y'`, outer-joined to geometry, the existing ATU and `silv_activity_xref` (PX:2664-2708). `treatment_amount` = `NVL(temp, get_feature_area(geom,1))` **only when the xref unit is 'HA'**, else the temp value.

Spatial-only test: `silv_activity_spatial_only(atu)` (`RESULTS_ACTIVITY_VALIDATION.PKS:185-220`). Objectives, fund source and FIA project are null, `spatial_present_ind='Y'` and the ATU exists.

Steps when not spatial-only:

1. Audit event 'ES': `'Inserting Activity: Activity Id = <id>, Activity Base = '<base>''` for I, `'Updating Activity: …'` for U. For any other action the description stays NULL (or the previous row's value). For I, auditing is then disabled (PX:2747-2770).
2. Compact the objectives: non-null objective codes 1–3 are shifted left so there are no gaps (PX:2774-2806).
3. Write through the `results_atu` row package (PX:2810-2863):
   * always set: opening_id, `org_unit_no = admin_district_no`, results_ind (temp value **as-is, no default**), silv_base_code;
   * set only if not null: activity_licensee_id, fia_project_id, treatment_amount, completion_date, technique, method, fund source, objectives 1–3, planned_treatment_cost, results_submission_id;
   * update_userid and timestamp.
   
   `results_atu` sends the "pa" (planned/actual) values to the **actual** columns (`silv_technique_code`, `silv_method_code`, `silv_objective_code_1..3`, `silv_fund_srce_code`, `treatment_amount`, `actual_treatment_cost`, `atu_completion_date`) when `results_ind='Y'` or a completion date is present. Otherwise they go to the **planned** columns (`plan_silv_technique_code`, `plan_silv_method_code`, `plan_silv_objective_code_1..3`, `plan_silv_fund_srce_code`, `planned_treatment_amount`, `planned_treatment_cost`, `planned_date`) (`ddl/pkg/RESULTS_ATU.PKS:1698-1800`).
4. **I** → `add(atu_id)`, which keeps the temp id. `ATU_SEQ` is used only if the id is null (`RESULTS_ATU.PKS:2637-2760`). `activity_tu_seq_no = MAX+1` for the opening. The measurement code is derived from the base, technique and method, and a planned cost is defaulted for planned rows.
5. **U** → `change` with the temp revision_count.
6. `results_atu.error_raised` → `e_abort_processing` (fatal for the procedure; message = the results_atu error string).
7. **Geometry**: same as for disturbances (ACTIVITY_TREATMENT_GEOMETRY, skey 2411), applied even when spatial-only.

**Planting** (PX:2904-2965) is delete/insert (PT#24419). The cursor `planting_cur` covers DISTINCT activities (silv_ind='Y') that have `RESULTS_ACCUMU_PLANT_TEMP` rows. When not spatial-only:

* Action **'U'**: `results_planting_rslt.remove_plant_stock_for_atu(atu, results_ind, user, err)` deletes `PLANTING_RSLT` rows for the ATU with the same `results_ind` (planned and actual rows are kept apart; if results_ind is NULL, all rows are deleted). It then recomputes the ATU actual planted number. A non-null error string aborts.
* Then INSERT each plant-stock row, ordered by ATU:

| target column | value |
|---|---|
| activity_treatment_unit_id | temp |
| results_ind | activity results_ind |
| plant_rslt_seq_no | `NVL(MAX(plant_rslt_seq_no),0)+1` per (atu, results_ind), computed in `add` |
| number_planted | temp |
| silv_tree_species_code | temp |
| planted_no_beyond_xfer_limit | temp |
| seedlot_number / veg_lot_id | if `seedlot_number` starts with **'V'**, it goes to veg_lot_id and seedlot is NULL; otherwise seedlot_number and veg_lot is NULL |
| climate_based_seed_xfer_ind | **prod only** (PX:2930) |
| entry/update userid and timestamp, revision_count | submitter, SYSDATE, 1 |

Planting checks:

* `validate_planted_no_beyond_lmt`: beyond-limit > number_planted gives "beyond_limit" (fatal).
* `validate_trees_tolerance`: for an actual PL activity, the total is checked against `results_activity.is_trees_planted_in_tolerance(SUM(SU net_area), total)`. For DS the limit is total > 99999. Failure gives "not_in_tolerance" (fatal).
* The tolerance cursor's predicate `pr.atu_id != g_atu AND a.atu_id = g_atu AND a.atu_id = pr.atu_id` can never be true. **The "total" is therefore only the current row's number_planted** (`ddl/pkg/RESULTS_PLANTING_RSLT.pks:491-546`).
* `add` calls `post_update_processing`, which sets `activity_treatment_unit.act_planted_no` for actual ATUs (`:906-960`).

#### C.7 `process_forest_cover` (PX:3414-3931): full replace

Spatial-only test: `results_for_cover_validation.is_spatial_only` (`ddl/pkg/RESULTS_FOR_COVER_VALIDATION.PKS:356-410`). It is true when **every** temp polygon has null attributes, `spatial_present_ind='Y'`, and an existing `forest_cover` row with the same opening and `TRIM(silv_polygon_no)`. In that case only the geometry step at the end runs.

The polygon cursor reads `RESULTS_ACCUMU_POLYGON_TEMP p`, outer-joined to `results_xml_geometry_temp g` and to the sum of `RESULTS_ACCUMU_NONMAP_TEMP.non_mapped_area` per polygon (PX:3433-3461):

* `silv_polygon_area = NVL(p.silv_polygon_area, get_feature_area(g.geometry,1))` (**attribute first**);
* `silv_polygon_net_area = NVL(that,0) - NVL(SUM(non_mapped_area),0)`.

Steps when not spatial-only:

1. First pass (PX:3557-3576): set `v_process_fc`, `v_opening_id` (from the last row), `v_latest_update = TRUNC(MAX(forest_cover.update_timestamp))` for the opening, and `v_submission_date = TRUNC(results_xml_submission_temp.submission_timestamp)`.
2. If the opening exists (PX:3581-3598):
   * **Archive** only when `v_submission_date <> v_latest_update`. A NULL on either side means no archive, and so does a same-day re-submission. `archive_forest_cover` (PX:3019-3337) copies, with `archive_date = TRUNC(SYSDATE)`:
     * `forest_cover` to `FOREST_COVER_ARCHIVE` (all columns plus archive_date);
     * `forest_cover_non_mapped_area` to `FOREST_COVER_NON_MAPPED_ARC`;
     * `forest_cover_layer` to `FOREST_COVER_LAYER_ARCHIVE`;
     * `forest_cover_layer_species` to `FOREST_COVER_LAYER_SPECIES_ARC`;
     * `forhealth_rslt` to `FORHEALTH_RSLT_ARCHIVE` (`forest_cover_archive_date = TRUNC(SYSDATE)`);
     * geometry to `FOREST_COVER_ARCHIVE_GEOMETRY` via `results_forest_cover_arc_geom.archive_current_forest_cover`.
   * **Delete** (always): `delete_forest_cover` (PX:3346-3401). For each polygon of the opening, delete `forhealth_rslt`, `forest_cover_layer_species`, `forest_cover_layer`, `forest_cover_non_mapped_area`, `forest_cover_geometry` (via the row package) and `forest_cover`. Then delete `forhealth_rslt` by opening_id.
3. **Insert** each polygon (PX:3603-3702):
   * Audit event: `'Forest Cover Polygon No. <no> (Id=<id>)'` with code **'ES'** and email 'Y' when `results_submission_id` is not null. When it is null (online use) the code is **'UPD'**, email 'N' and `force_event_create=TRUE`. This runs once per row in `results_xml_submission_temp`.
   * If the SU is null and the stocking status is in (NSR, IMM, MAT), try `calculate_su`. It always returns NULL, so the SU stays NULL.
   * INSERT `forest_cover`:
     * forest_cover_id (temp, pre-generated), opening_id, stocking_standard_unit_id, silv_polygon_no, silv_polygon_area, silv_polygon_net_area;
     * stocking_status_code, stocking_type_code, site_index_source_code, tree_cover_pattern_code, silv_reserve_code, reentry_year, silv_reserve_objective_code, reference_year, tree_species_code, site_index, results_submission_id;
     * entry_userid = submitter;
     * **`entry_timestamp = NVL(MAX(opening_land_status.opening_land_status_date), TRUNC(SYSDATE))`** (PX:3653-3698);
     * update_userid = submitter, update_timestamp = SYSDATE, revision_count 1.
4. `FOREST_COVER_NON_MAPPED_AREA`: forest_cover_id, non_mapped_area_id, non_mapped_area, stocking_status_code, stocking_type_code, revision_count 1 (no audit columns) (PX:3706-3721).
5. `FOREST_COVER_LAYER`: forest_cover_id, forest_cover_layer_id, forest_cover_layer_code (may be NULL), total_stems_per_ha, total_well_spaced_stems_per_ha, free_growing_stems_per_ha, well_spaced_stems_per_ha, crown_closure_pct, basal_area, audit fields (PX:3725-3756).
6. `FOREST_COVER_LAYER_SPECIES` (PX:3761-3795):
   * `species_order` is renumbered 1..n per layer, ordered by `forest_cover_layer_id, tree_species_pct DESC, DECODE(avg_age, NULL, -1, DECODE(avg_height, NULL, -1, avg_age)) DESC, NVL(avg_height,-1) DESC` (PX:3510, PT#39926/Alert 114897).
   * Columns: tree_species_code, tree_species_pct, avg_age, avg_height, audit fields.
   * The counter resets when `forest_cover_layer_id` changes. It starts at `v_layer_id := 0`, so a layer id of 0 would not reset it.
7. `FORHEALTH_RSLT` from `RESULTS_ACCUMU_DAMAGE_TEMP` (PX:3799-3828): forhealth_rslt_id (temp), opening_id, incidence_area, incidence_pct, **`observation_date = SYSDATE`**, silv_damage_agent_code, forest_cover_id, forest_cover_layer_id, audit fields.
8. **Derive `forest_cover.tree_species_code`** when it was not submitted (PX:3833-3856):
   * Take species_order 1 of the first layer in the order `forest_cover_layer_code DESC` among ('I','1','2','3','4'). 'I' sorts above '4' in ASCII, so the effective order is I, then 4, 3, 2, 1. This update also sets update_userid, update_timestamp and revision_count+1.
   * Then, if still null, set it from `opening.prev_tree_spp1_code`. That update does not touch the audit columns.
9. `results_land_status.create_land_status(opening, submitter, err)` for each distinct (opening, submitted_by) in the polygon temp (PX:3861-3877), which writes `OPENING_LAND_STATUS`. Errors are reported through `insert_errors`.

**Geometry** (PX:3882-3908) runs **always**, including spatial-only. Upsert `FOREST_COVER_GEOMETRY` (`ddl/pkg/RESULTS_FOREST_COVER_GEOMETRY.PKS:487-600`) for each temp polygon that has a temp geometry. Columns: forest_cover_id, geometry, feature_area and feature_perimeter (computed), capture_method_code, data_source_code, `feature_class_skey=2067`, observation_date, data_quality_comment, audit fields. In the non-spatial case the geometry was just deleted, so this is an insert, and **polygons submitted without geometry lose their geometry**.

Triggers: `RSLT_VRIMS_EVENT_FC_TRG`, `_FCL_`, `_FCLS_` and `_FCG_` on FOREST_COVER, FOREST_COVER_LAYER, FOREST_COVER_LAYER_SPECIES and FOREST_COVER_GEOMETRY call `RESULTS_VRIMS_EVENT_GEN.generate_vrims_event(opening_id)`. On the first touch per opening per session it enqueues an XML message `<ResultsVrimsEvent><OpeningId>…</OpeningId><TimeStamp>YYYY-MM-DD HH24:MI:SS</TimeStamp>` to `mof_queues.RESULTS_VRIMS_Q` and records the opening in `RESULTS_VRIMS_OID_TEMP` (`ddl/pkg/RESULTS_VRIMS_EVENT_GEN.PKS`). The triggers swallow all exceptions. `RSLT_VRIMS_EVENT_O_TRG` fires the same event when OPENING changes status to 'FG' and FC geometry exists.

#### C.8 `derive_opening_geometry` (PX:1632-1699) and `process_milestone`

**Opening geometry:** if the opening has no `opening_geometry` **and** the submission's `spatial_present_ind='N'`, generate the opening geometry as `sdo_aggr_union` of the opening's `forest_cover_geometry`, with gaps removed by `clean_gaps` (`RESULTS_SPATIAL_UTIL.PKS:484-530`). Invalid FC geometries raise -20xxx 'GENERATE_OPENING : Invalid Geometry(s)', which is caught by the OTHERS handler of `process_xml_submission`. The cursor inner-joins `forest_cover` and `forest_cover_geometry`, so this does nothing without FC geometry or without an opening temp row. The insert uses area and perimeter from the derived geometry, null capture method, data source and comment, `observation_date = MIN(fcg.observation_date)` and skey 2409.

##### C.8b `process_milestone` (PX:3940-4181)

The source is `RESULTS_ACCUMU_MILESTONE_TEMP` (standards_unit_id, silv_milestone_type_code, opening_id, declared_date, comment_text, results_submission_id, submitted_by, revision_count, prod `extent_feasible_declared_ind`), with `declare_ind = DECODE(declared_date, NULL, 'N', 'Y')`.

1. Before the first row: preserve the audit globals, enable auditing, and insert **one** audit event `'MIL'` "Milestone was modified" (email 'Y') (PX:4008-4022).
2. The SSU id comes from the temp standards with the same standards_unit_id, else from `stocking_standard_unit` (PX:4025-4033).
3. If `declared_date` is not null:
   * `declared_date > SYSDATE` gives **future_milestone** (fatal).
   * Otherwise `UPDATE stocking_milestone SET results_submission_id, declared_date, declare_ind, declared_userid=submitter, revision_count+1, update_*, declaration_submitted_date = SYSDATE on first declaration (else unchanged) [, extent_feasible_declared_ind (prod)] WHERE ssu AND type`. **There is no revision_count check.** (PX:4042-4060)
   * The undeclare branch at PX:4063-4094 (audit 'MIL' "Milestone was undeclared. SU:… SSUID:… SMTC:…" plus comment `'UNDECLARE: '||text`) is unreachable in practice, because this code only runs when declared_date is non-null, so declare_ind='Y'. Its SELECT also resets `SQL%ROWCOUNT`, so the following `modified_record` test (PX:4097) checks the SELECT, not the UPDATE. A missing milestone row therefore raises NO_DATA_FOUND from the SELECT ("No Records Found on table STOCKING_MILESTONE…").
   * For type **FG**: `results_milestones.declare_su_fg` recomputes the current land status. If no FG milestone in the opening is still undeclared and the opening status is APP, it does `UPDATE opening SET opening_status_code='FG'` (`RESULTS_MILESTONES.PKS:311-363`). Then if `declared_date < FG due_early_date` (NVL 0001-01-01), the procedure raises **FG_declared_due** (fatal). **The status change has already happened at that point** (PX:4101-4116).
4. If `comment_text` is not null: `results_milestones.insert_comment` INSERTs `SILVICULTURE_COMMENT` (`SILVC_SEQ`, comment_date SYSDATE, source 'SU', type **'MILSTONE'**) and `STOCKING_MILESTONE_CMT_LINK` (`RESULTS_MILESTONES.PKS:1242-1290`) (PX:4121-4138).
5. At the end: disable auditing and recover the previous settings.

#### C.9 `set_mapsheet_info` and opening-number generation (PX:4408-4589)

This procedure works on `RESULTS_ACCUMU_OPENING_TEMP` only.

1. Normalise (PX:4502-4512):
   * submitted `opening_number` = `LPAD(n,4)` (space padded);
   * grid = `LPAD(LTRIM(TRIM(grid),'0'),3)` ('083' becomes ' 83');
   * square = `LPAD(TRIM(sq),3,'0')`;
   * the same is applied to the derived p_grid and p_square;
   * quad and sub_quad are fixed to '0'.
2. `v_opted_in := NVL(results_district_profile.gen_opening_number_ind,'N')` for the temp `admin_district_no`. A missing or duplicate profile row means 'N' (PX:4516-4524).
3. **Mapsheet submitted** (non-blank grid): if it equals the derived mapsheet (grid, letter and square), keep the submitted number. Otherwise set the number to NULL (PX:4535-4546).
4. **Not submitted and opted in** (PX:4550-4571):
   * next = `NVL(MAX(TO_NUMBER(TRIM(opening_number)))+1, 1)` over numeric (`results_isnumeric`) opening numbers on the same mapsheet, taken from **both** `OPENING` and the temp table. The cursor filters on `p_mapsheet_square` **raw, not normalised** (PX:4437-4469).
   * If next > **9999**, use the first gap: `MIN(row_number)` where `TO_NUMBER(opening_number) != ROW_NUMBER() OVER (ORDER BY number)`, over numeric, non-'0000' `OPENING` numbers on the mapsheet (the temp table is not checked) (PX:4471-4493). With no gap the result is NULL.
   * A non-null result is `LPAD(n,4)`. The `IF v_opening_number IS NULL THEN 1` branch is dead code, because the cursor never returns NULL.
5. **Not submitted and not opted in**: the number is NULL.
6. `UPDATE results_accumu_opening_temp SET mapsheet_grid = derived, mapsheet_letter = TRIM(p_letter), mapsheet_square = TRIM(derived square), mapsheet_quad = '0', mapsheet_sub_quad = '0', opening_number = v WHERE opening_id` (PX:4580-4587). This overwrites any submitted quad and sub_quad.
7. There is no duplicate or uniqueness check ("TODO - check for duplicates", PX:4540). CR750 (duplicate numbers) was addressed only by including the temp table in the MAX.

#### C.10 Errors produced by RESULTS_PROCESS_XML

"Fatal" here means the error aborts the **current procedure** (the exception reaches its handler). Except for amalgamation, the later steps of `process_xml_submission` still run. "Non-fatal" means processing continues. Nothing is ever raised to the caller. `<T>` is the value of `l_table_name` at the time of the error. Numbered errors are prefixed with the helpURL format from C.1.

| condition | error no. | exact message (text written to RESULTS_PRO_XML_SUBS_TEMP) | fatal? | location |
|---|---|---|---|---|
| >1 row in results_accumu_opening_temp | — | `There can only be one Opening Definition per Opening block in the submission.` | non-fatal (opening id stays NULL, lookup continues) | PX:196-199 |
| other error reading the opening temp | — | `An <SQLCODE>,<SQLERRM> error has occurred in RESULTS_PROCESS_XML.GET_OPENING_ID function` (no space after the comma) | non-fatal | PX:201-204 |
| disturbances span >1 opening | — | `Conflicting Opening Id. All disturbances must be for the same Opening.` | non-fatal | PX:224-227 |
| activities span >1 opening | — | `Conflicting Opening ID. All silviculture activities must be for the same Opening.` | non-fatal | PX:249-252 |
| polygons span >1 opening | — | `Conflicting OPENING ID. All forest cover polygons must be for the same OPENING.` | non-fatal | PX:274-277 |
| milestones span >1 opening | — | `Conflicting Opening ID. All declarations must be for the same Opening.` | non-fatal | PX:299-302 |
| other error in the lookups b–e | — | `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.GET_OPENING_ID function` | non-fatal | PX:229-232, PX:254-257, PX:279-282, PX:304-307 |
| submission temp has 0 rows | — | `No Records Found on table RESULTS_XML_SUBMISSION_TEMP in RESULTS_PROCESS_XML.PROCESS_USER_DATA procedure` | fatal (proc) | PX:364-365, PX:410-414 |
| submission temp has >1 row | — | `Multiple records were found in table RESULTS_XML_SUBMISSION_TEMP when expecting an exact fetch by RESULTS_PROCESS_XML.PROCESS_USER_DATA package/procedure.` | fatal | PX:361-362, PX:416-420 |
| other (e.g. duplicate key) | — | `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.PROCESS_USER_DATA procedure` | fatal | PX:422-426 |
| omitted SU, but some SU in the opening has FG declared (live or AMD) | 319 | formatted 319 text `Cannot delete SUs that have FG declared.` **with the same string appended again** (`…FG declared.Cannot delete SUs that have FG declared.`) | non-fatal; also nulls `p_results` | PX:497, PX:556 |
| error string from update_su_milestones or upsert_rationale_cmt | — | `An error has occurred in RESULTS_PROCESS_XML.PROCESS_STANDARDS package/procedure. Error string=<raw string>` | fatal (rest of SUs skipped) | PX:1137-1139, PX:1173-1175, PX:1599-1603 |
| rationale comment > 2000 chars (non-amendment branch) | 303 | formatted 303: `Your amendment comment is over the allowed limit of 2000 characters. Please edit and re-submit.` | fatal (proc) | PX:1159-1161, PX:1605-1608 |
| other error in process_standards | — | `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.PROCESS_STANDARDS package/procedure` | fatal | PX:1610-1613 |
| regime invalid, not APP, expired, wrong client or wrong district (from edit_ssid) | 82 / 109 / 110 / 172 / 174 | formatted text plus `' SU: <ssu_id> Regime: <regime_id>'`, e.g. 82 `The standard regime submitted does not exist in RESULTS.`, 109 `The standard submitted for the opening must have an approved standard regime.`, 110 `The standard regime submitted has expired. `, 172 `The standard regime is not valid for the submitting client.`, 174 `The standard regime is not valid for the submitting district.` (`database/dml/RESULTS_ADD_ERROR_REFERENCE.sql:246,327,330,516,519`) | non-fatal; **written to RESULTS_VAL_XML_SUBS_TEMP, not returned by this cursor** | PX:1022-1029; `RESULTS_STANDARDS.PKS:363-380,598-690` |
| opening UPDATE revision mismatch, or tenure CBOA UPDATE matched 0 rows | — | `The record in table OPENING has been previously modified by another user.` (or `CUT_BLOCK_OPEN_ADMIN`) | fatal (proc, including process_standards) | PX:1965-1967, PX:2129-2131, PX:2195-2198 |
| TOO_MANY_ROWS / DUP_VAL_ON_INDEX / NO_DATA_FOUND / OTHERS in process_opening | — | `Multiple records were found in table <T> when expecting an exact fetch by RESULTS_PROCESS_XML.PROCESS_OPENING package/procedure.` / `A duplicate key has been detected on table <T> in RESULTS_PROCESS_XML.PROCESS_OPENING package/procedure` / `No Records Found on table <T> in RESULTS_PROCESS_XML.PROCESS_OPENING package/procedure` / `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.PROCESS_OPENING package/procedure` | fatal | PX:2200-2218 |
| any error in process_amalg (action not 'O' gives NO_DATA_FOUND and is silently skipped) | — | `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.PROCESS_AMALG package/procedure` | fatal | PX:2299-2305 |
| disturbance U matched 0 rows (revision) | — | `The record in table ACTIVITY_TREATMENT_UNIT has been previously modified by another user.` | fatal | PX:2561-2563, PX:2606-2609 |
| TMR / DUP / NDF / OTHERS in process_disturbance (e.g. silv_activity_xref lookup returns 0 or >1 rows, so <T>=SILV_ACTIVITY_XREF) | — | the four messages above with `PROCESS_DISTURBANCE` | fatal | PX:2611-2629 |
| silviculture: beyond-transfer-limit > number planted | — | `The Beyond Transfer Limit can not be greater than the Numbers of Trees Planted.` | fatal | PX:2948-2951, PX:2974-2977 |
| silviculture: trees not within density tolerance | — | `Total trees reported exceeds density tolerance limit.` | fatal | PX:2954-2957, PX:2969-2972 |
| results_atu error or remove_plant_stock error | — | the raw error string from the package (e.g. `results.web.usr.database.record.modified2;`), with no mapping | fatal | PX:2865-2868, PX:2917-2919, PX:2979-2981 |
| modified / TMR / DUP / NDF / OTHERS in process_silviculture | — | `The record in table <T> has been previously modified by another user.` and the four standard messages with `PROCESS_SILVICULTURE` (`modified_record` is declared but never raised) | fatal | PX:2983-3006 |
| archive_forest_cover NDF / OTHERS (e.g. archive PK clash) | — | `No Records Found on table <T> in RESULTS_PROCESS_XML.ARCHIVE_FOREST_COVER package/procedure` / `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.ARCHIVE_FOREST_COVER package/procedure` | fatal (archive only; delete and insert continue) | PX:3326-3335 |
| delete_forest_cover OTHERS (e.g. FK) | — | `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.DELETE_FOREST_COVER package/procedure` | fatal (delete only; the later inserts may then fail on duplicate keys) | PX:3395-3399 |
| create_land_status returned an error string | — | `insert_errors(err,'Called Package RESULTS_PROCESS_XML.PROCESS_FOREST_COVER.')` | non-fatal | PX:3868-3876 |
| TMR / DUP / NDF / OTHERS in process_forest_cover (e.g. temp polygon id clashes with an id kept in another opening) | — | four standard messages with `PROCESS_FOREST_COVER` | fatal | PX:3910-3929 |
| declared_date > SYSDATE | — | `Declared Date must be less than or equal to Today's Date` | fatal | PX:4039-4041, PX:4151-4154 |
| FG declared_date < FG due_early_date | — | `Free Growing Milestone declaration date cannot be earlier than due date` | fatal (opening FG status may already be set) | PX:4113-4115, PX:4146-4149 |
| milestone comment insert error | — | `insert_errors(err,'Called Package RESULTS_PROCESS_XML.PROCESS_MILESTONE.')` | non-fatal | PX:4130-4137 |
| modified / TMR / DUP / NDF / OTHERS in process_milestone (e.g. milestone row missing gives NDF on STOCKING_MILESTONE) | — | the five standard messages with `PROCESS_MILESTONE` | fatal | PX:4156-4179 |
| CBOA mainline or update_opening_milestones returned an error string | — | `insert_errors(err,'Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.')` | non-fatal; it does block the final opening touch | PX:4324-4332, PX:4343-4347 |
| nothing processed and no opening action code (also **always** when `p_post<>'Y'`) | 316 | formatted 316 `The action code can not be empty` followed by ` Action code is required` | non-fatal (end of run) | PX:4375-4378 |
| NDF / OTHERS in process_xml_submission (e.g. generate_opening invalid geometry, recalc_standards_from_geom -20200 `Forest Cover data modified in recalc_standards_from_su_geom()`) | — | `No Records Found on table <T> in RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION package/procedure` / `An <SQLCODE>, <SQLERRM> error has occurred in RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION package/procedure` | fatal (whole run ends; amalgamation, opening touch and the 316 check are skipped) | PX:4385-4393 |

Error-number texts are taken from `database/dml/RESULTS_ADD_ERROR_REFERENCE.sql:246,327,330,516,519,894,933,942`. The newer DML files `scripts/4.27.0/00/dml/RESULTS_ERROR_REFERENCE.{INSERT,UPDATE}.sql` and `scripts/4.28.0/00/dml/RESULTS_ERROR_REFERENCE_UPDATE.sql` contain no rows for ids 82, 109, 110, 172, 174, 303, 316 or 319 (grep).

#### C.11 Sequences and audit codes (summary)

* **Sequences used directly in this package:** `CUT_BLOCK_OPEN_ADMIN_SEQ` (PX:2168) and `OAMALG_SEQ` (NEXTVAL PX:2255, CURRVAL PX:2275).
* **Sequences used by the row packages it calls** (only when the temp id is null, unless noted):
  * `SSU_SEQ` (SSU and SSU_AMD)
  * `SE_SEQ` (ecology and ecology_amd)
  * `SL_SEQ` (layers, live and amd)
  * `ATU_SEQ`
  * `SILVC_SEQ` (rationale and milestone comments)
  * `RAE_SEQ` (RESULTS_AUDIT_EVENT)
  * `RAD_SEQ` (RESULTS_AUDIT_DETAIL)
  * `SEH_SEQ` (STOCKING_EVENT_HISTORY)
* **Keys computed with MAX+1, not sequences:** `activity_tu_seq_no`, `plant_rslt_seq_no`, `opening_amendment_number`, `opening_number`.
* **Pre-generated keys:** opening_id, ATU, polygon, layer and forhealth ids come from the temp tables, assigned during the accumulate stage.
* **Audit action codes written:** ES, AMD, SUB (ESF amendment), SPA, MIN, VAR, UPD, COR, 197, MIL.
* **How detail rows are produced:** while `results_globals.auditing_enabled_ind='Y'` and the opening status is one of APP, AMD, SUB, AMG or FG, the `RESULTS_*_AR_IUD_TRG` row triggers on OPENING, CUT_BLOCK_OPEN_ADMIN, STOCKING_* (live and amd), STOCKING_MILESTONE, ACTIVITY_TREATMENT_UNIT, PLANTING_RSLT and the geometry tables write column-level `RESULTS_AUDIT_DETAIL` rows (plus `RESULTS_AUDIT_GEOMETRY` for geometry) under the current `RESULTS_AUDIT_EVENT` (e.g. `ddl/trg/RESULTS_O_AR_IUD_TRG.TRG:24-40`). The package switches auditing off for new openings and for inserted activities, so that initial values are not logged as detail.

## 10. Fatal vs warning: summary

**There is no warning tier anywhere in the ESF path.** Each of the four stages fails the opening as described below.

| Stage | How a problem is signalled | Effect |
|---|---|---|
| GML parse, reprojection and Java coercion | `gmlValidatorErrors` | Opening skipped. With `validationIndicator=true`, the DB stages still run so that more errors are collected |
| Spatial validate-and-fix | validation error | Opening rolled back |
| `RESULTS_XML_SUBMISSION.VALID_OPENING` / `ACCUMULATE_*` | Non-null error OUT string (the concatenation of `RESULTS_PRO_XML_SUBS_TEMP` rows) causes Java to throw `DAOException`, non-recoverable | Opening rolled back. Processing of that opening stops at the **first** procedure that returns an error, so later elements are never checked |
| `*_VALIDATION.*_VALIDATION` | Any row in the returned cursor | Opening rolled back. All three packages run before the decision is made, so the user sees every validation error together |
| `RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION` | Any row in the returned cursor | Opening rolled back |
| Any `SQLException` (ORA- error) | recoverable | **Whole file** rolled back and retried by AQ; status `SUB`; admin notified |

Stages run in a fixed order within one opening: accumulate, then validate, then process. A later stage runs only if the earlier one produced nothing. A user therefore fixes errors in "waves": accumulate errors appear first, then validation errors, then processing errors.

Some legacy "rules" are really database constraint violations: check constraints, foreign keys to code tables, and column lengths. They surface as `An <SQLCODE>, <SQLERRM> error has occurred in ...` text from the accumulate procedures' `WHEN OTHERS` handlers. When that happens inside PL/SQL they are fatal but **non-recoverable**, because the handler converts the exception to a string. Only exceptions that escape to JDBC are treated as recoverable.

**Known consequence for validation-only submissions**

With `validationIndicator=true`, Java calls `PROCESS_XML_SUBMISSION('N')`. Because every posting step is inside `IF p_post='Y'`, the procedure **always** returns error 316 ("The action code can not be empty Action code is required"; PX:4237, 4375-4378, verified). OpeningProcessor treats this as a processing failure (`OpeningProcessor.java:181-189`). Per the code, a validation-only run therefore:

- always reports the opening with message key `opening-processing-failure-nonrecoverable` and error 316;
- ends in status `REJ` or `PTL` instead of `ACC`.

This needs confirming against production ESF history before the behaviour is either replicated or fixed. The new app should almost certainly treat "validation errors empty" as validation success.

## 11. Downstream outputs: map rendering, S3, slope/aspect/elevation

### 11.1 Which openings trigger rendering

After a successful post (not validation-only), `ModelConverter.convert` (`SVC:.../model/convert/ModelConverter.java`) builds one agent message per spatial unit:

| Source | Messages produced | `FORMTYPE` |
|---|---|---|
| Opening definition | 1 | `FORMTYPE_OPENING` |
| Each silviculture activity or disturbance with geometry | 1 each | `FORMTYPE_ACTIVITY` (one ATU) |
| Forest cover polygons | 1 | `FORMTYPE_FORESTCOVER` |

For each message, `OpeningProcessor.initializeImageRecords` (`OpeningProcessor.java:321-354`) first creates or resets an image row with `spatial_load_ind='P'` and `xml_render_complete_ind='P'`. These are `RES:database/ddl/pkg/RESULTS_MAP_IMAGE.PKS:149-358`:

| Form type | Procedure | Table | Key | Sequence |
|---|---|---|---|---|
| Activity | `RESULTS_MAP_IMAGE.InitializeATUImage` | `ACTIVITY_TU_MAP_IMAGE` | ATU | `AMI_SEQ`, `SILV_IMAGE_TYPE_CODE='MAP'` |
| Opening | `InitializeOpeningImage` | `OPENING_MAP_IMAGE` | opening | |
| Forest cover | `InitializeFCImage` | `FOREST_COVER_MAP_IMAGE` (+ `FOREST_COVER_MAP_IMAGE_CONTENT`) | opening + land status date | |

The land status date comes from `RESULTS_LAND_STATUS.GET_LAND_STATUS_DATE`. Then it sends the same `ObjectMessage` to `RESULTS_RENDERING_Q` and to `RESULTS_SEA_Q` (`OpeningProcessor.java:361-421`). If the enqueue fails, the error is "Unable to send message to rendering agent." and the opening still commits.

### 11.2 RenderAgent: map images to S3

`SVC:.../agents/renderagent/RenderAgent.java`, `ImageRender.java`, `RenderImageRequest.java`.

- Builds an ArcGIS Server JSON map export (`JsonMap(arcGisServer, mapService)`) at the configured size, dpi and scale, with acetate layers for:
  - opening and SU boundaries (`openingBoundWidth`, `ssuBoundWidth`);
  - activities and forest cover (layer ids from the `render` preference set).
- Downloads the resulting JPG.
- Image types: `ImageUtils.OPENING_CODE`, `ACTIVITY_CODE`, `FORESTCOVER_CODE`.
- **Crystal Reports jars are declared in `pom.xml` but no code imports them.** No Crystal report is produced per submission.
- The opening summary reports (`RSLTRPT_*_JR` procedures, JasperServer in `RES:source/jasper-server`) are run on demand from the web app, not by submission processing.

Saving (`RenderAgent.saveImage`, `RenderAgent.java:257-338`):

- **Object key:** `UUID.randomUUID()` with dashes removed, upper-cased (`ObjectStorageHandler.generateGuid`).
- **Upload:** MinIO `putObject` to the bucket from the system properties `object-storage-end-point`, `object-storage-access-id`, `object-storage-bucket` and `VAULT_S3_SECRET`. Content type is `image/jpg`.
  - Headers: `x-amz-meta-filetype: jpg`, plus one of `x-amz-meta-atu_map_guid`, `x-amz-meta-opening_map_guid` or `x-amz-meta-fc_map_guid` equal to the key.
- **Endpoint:** `nrs.objectstore.gov.bc.ca`, reached through the NRS forward proxy (`SVC:playbooks/vars/custom/all.yaml`).
- **DB update:** `RESULTS_MAP_IMAGE.ActivityImageUpdate`, `OpeningImageUpdate` or `FCImageUpdate` with `(id, guid, maxX, maxY, minX, minY, user)`. This sets the `*_MAP_IMAGE_GUID` column (RAW(16)) and the image extent.
  - The S3-aware versions of these procedures exist **only** in `RES:scripts/4_36_00/00/ddl/pkg/RESULTS_MAP_IMAGE.pks:465-720`. The `database/ddl` copy is pre-S3, with no guid parameter.
  - The GUID columns were added in `RES:scripts/4.33.0/00/ddl/tbl/ALTER_*_MAPIMAGE*.sql` and `ALTER_OPENING_MAPI*.sql`. The FC column is `DEFAULT sys_guid() NOT NULL` with unique index `FCMAPI_GUID_UK`.
  - Commit 5486c47 "images only go to s3 now": images are no longer written to the `map_image` BLOB. The init procedures still insert `EMPTY_BLOB()`.
- **Upload failure is not fatal:** if the S3 upload fails, the DB row is **still updated** with the guid. The logs say "image will NOT be present in S3 even though the DB record is updated".
- **Completion flag:** `RESULTS_MAP_IMAGE.Update{ATUMI,OMI,FCMI}RenderCompleteInd` sets `xml_render_complete_ind` to Y or N.
- **ESF audit:** an audit message (`AGENT_PROCESSED_MESSAGE_SUCCESS` or `_FAILURE`) goes to ESF. Recoverable errors leave the message on the queue.
- **Retrieval:** the web app (`RES:.../fileHandler/ObjectStorageHandler.java`) reads images by GUID. Downloads and 2-hour presigned GET URLs use the same bucket.

Existing S3 usage for other objects, as context for the new app's storage design:

- `RESULTS_FRPA_ATTACHMENT_GUID`, opening attachments and standards-regime attachments: `RES:scripts/4.33.0/00/ddl/tbl/ALTER_*ATTACH*.sql`.
- **Uploaded ESF XML files are not stored in S3 today.** They live in ESF.

**Security finding:** `SVC:source/ear/src/main/java/ca/bc/gov/mof/results/fileHandler/ObjectStorageHandler.java`, method `doesObjectExistTestMethod`, contains a **hard-coded object-store access id and secret key**. It is in git history. Rotate that key, and do not copy the method.

### 11.3 SEAAgent: slope, aspect, elevation

`SVC:.../agents/seaagent/SEAAgent.java`, `SEAServiceCaller.java`, `dao/SeaDAO.java`.

1. Reloads the opening geometry (`RESULTS_SEA.get_opening_geometry`).
2. POSTs `aoi=<GML>` to the SEA web service. The base URL is the preference `sea_base_url`, `http://apps.gov.bc.ca/gov/sea/` in `SVC:source/oracle/scripts/preferences.PROD.sql`.
3. Parses `SlopeElevationAspectResponse/SlopeElevationAspectResult` (slope, aspect, elevation, and the splits `high_medium_split`=10, `medium_low_split`=50).
4. Upserts `OPENING_SLOPE_ASPECT_ELEVATION` through `RESULTS_SEA.sea_exists`, then `sea_update` or `sea_insert` (`RES:database/ddl/pkg/RESULTS_SEA.PKS:91,121`).

The new app needs an equivalent asynchronous job after commit, or must document dropping it.

### 11.4 SDESynchronizer

`SVC:.../agents/sde/SDESynchronizer.java` is only referenced from `util/DBUtil.java`. It is not wired as a task in `tasks.xml.j2`. Geometry now lives in Oracle Spatial tables (`OPENING_GEOMETRY`, `STOCKING_STANDARD_GEOMETRY`, `ACTIVITY_TREATMENT_GEOMETRY`, `FOREST_COVER_GEOMETRY`; CR#128 "geometry relocation to MOF tables"), so there is nothing to replicate.

## 12. Roles and authorization: who may submit for which client

Authorization is layered as follows.

### 12.1 Identity

- ESF supplies `submittedBy` as `DIRECTORY\ACCOUNT`, e.g. `BCEID\JSMITH` or `IDIR\JSMITH`.
- The agent loads the user's WebADE permissions for application `RESULTSVC` (`ResultsAgent.getWebAdePermissions`). Failure gives `error-user`, which is fatal.

### 12.2 Roles

- Configured by the WebADE preferences `submitter-role`, `declarer-role` and `admin-role`. Each is a comma-separated list. The values are not in the repo; read them from the `PREFERENCE` table.
- RESULTS web roles that exist (`RES:database/dml/webade/*.sql`): `RESULTS_UPDATE`, `RESULTS_DECLARATION`, `RESULTS_APPROVAL`, `RESULTS_VIEW_ONLY`, `RESULTS_SYSTEM_ADMIN`, `RESULTS_PREVIEW`, `RESULTS_REPORTING`, `RESULTS_PROJECT_UPDATE`, `RESULTS_PROJECT_VIEW`.
- It is likely, but unconfirmed, that submitter maps to `RESULTS_UPDATE`, declarer to `RESULTS_DECLARATION`, and admin to `RESULTS_SYSTEM_ADMIN`.
- **If the opening contains any `MilestoneDeclaration`, the declarer roles are required instead of the submitter roles** (`ResultsSecurityManager.checkSecurity(opening, orgUnit)`, `ResultsSecurityManager.java:225-239`).

### 12.3 Pre-parse check

The user must hold at least one submitter role in any organisation. Otherwise `error-security-roles` is raised and the whole file fails (`ResultsSecurityManager.java:59-66`).

### 12.4 Client identity used for the submission

`handleClient`, `ResultsSecurityManager.java:375-420`:

- Among the user's WebADE organisations of type `ForestClient`:
  - If one equals `SubmissionMetadata/clientCode` (case-insensitive), use it with the submitted `clientLocationCode`.
  - **Otherwise, silently use the user's first client with location `00`.**
- A user with no clients (typically IDIR) gets no client.
- The submitted `clientCode` is **not** rejected when it does not belong to the user. Ownership is enforced later by the DB checks below, using the user's client rather than the submitted one; see `CHECK_LICENSEE` in §7.
- Users' default org unit:
  - exactly one WebADE OrgUnit: that one;
  - several: `SIL_99_USER_ORG_DEFAULT.MAINLINE`, falling back to the first;
  - none: `INVALID_ORG_UNIT`, passed to the DB as NULL. NULL means "licensee".

### 12.5 Per-opening check

Runs after `VALID_OPENING` has resolved the opening id (`ResultsSecurityManager.checkSecurity`, `ResultsSecurityManager.java:72-223`). The first matching rule grants `isOk`:

1. The user has an **admin** role (no org needed). This also grants update.
2. The role (submitter or declarer, per §12.2) is held for org `HIS` (headquarters). This also grants update.
3. The role is held for the submission's district (`SubmissionMetadata/districtCode`).
4. The role is held for that district's region (`SIL_GET_REGION_NO`, then `SIL_GET_ORG_UNIT_CODE`).
5. The role is held for the opening's BCTS (TSO) org unit. That is `RESULTS_GET_TSO_CODE(opening_id)`: `harvest_sale.bcts_org_unit` via the CBOA prime licence. This also grants update.
6. The role is held for the submitted `clientCode` organisation.
7. Special case: the opening's category is `P87` (submitted, or `RESULTS_OPENING.IS_P87`) and the user holds the role for **any** OrgUnit-type organisation. This grants update for any district user.

Then, if `isOk` holds but update has not been granted:

- `actionCode = I`: update is allowed.
- Otherwise, `RESULTS_OPENING.USER_CAN_UPDATE_OPENING(opening_id, ministryInd, userOrgUnit, clientId, clientLocn)` must be true (`RES:database/ddl/pkg/RESULTS_OPENING.PKS:344-461`):

| Condition (checked in order) | Result |
|---|---|
| The opening's category/status is viewable per `OPEN_VIEWABLE_CATEGORY` (`viewable_ind='Y'` for that status, or for a null status) | anyone may update |
| BCTS user: ministry user **and** client present | allowed if the client is a file client of type `A` on any CBOA `forest_file_id`, or a cut-block client of type `O`/`R` on any CBOA `cb_skey`. Otherwise, allowed if the user's org unit equals `RESULTS_GET_BCTS_ORG_UNIT_NO(opening)` |
| Ministry user | allowed if `admin_district_no` equals the user's org unit, or the user's org is HQ (`org_level_code='H'`), or the user's org is the region the district rolls up to |
| Client user | allowed if the client is file client `A`, or cut-block client `O`/`R`, on the opening's CBOA |

Here `ministryInd = 'Y'` only if step 5 or 6 matched **and** the WebADE user type is GOVERNMENT.

Failure messages:

| Failure | Message key | Effect |
|---|---|---|
| `isOk` false | `error-security-roles` | rollback this opening |
| Update not allowed | `error-security-milestones` (the key name is historical; it is used for any update denial) | rollback this opening |

### 12.6 DB-side checks

These sit on top of the Java checks:

- `RESULTS_OPENING_VALIDATION.CHECK_LICENSEE`, for I and O actions.
- `validate_amalg` reuses `user_can_update_opening` for each amalgamation candidate (error 227).
- Standards-regime ownership by client (error 172), in `RESULTS_STANDARDS`.

All are detailed in §7.

### 12.7 For the new app

- Reproduce the WebADE role × organisation model: client orgs, OrgUnit orgs, HQ `HIS`, region roll-up, and BCTS TSO.
- Reproduce `user_can_update_opening` exactly.
- The silent "first client, location 00" fallback is a behaviour to decide on explicitly. Matching it exactly is safest for parity, but rejecting a mismatched `clientCode` is safer for security.

## 13. Notifications and emails

| What | Who sends | To | Source |
|---|---|---|---|
| Submission outcome (ACC/PTL/REJ text from §3.5) | **ESF** | `esf:emailAddress` (and the ESF user) | RESULTS sends a status message with `NOTIFY_NOW` or `NOTIFY_ADMIN`. ESF composes and sends the email. The template is not in these repos |
| Admin alert on recoverable errors | ESF (`NOTIFY_ADMIN`) plus an audit message | ESF admins | `ResultsStatusAgent.java:59-71,96-128` |
| District inbox notifications: submitted amendments, amalgamations and relief applications overdue >60 days; audit events with `RESULTS_AUDIT_EVENT.email_sent_ind <> 'Y'` | RESULTS batch `RES:source/ear/src/main/java/ca/bc/gov/mof/results/batch/BatchMain.java`, `EmailByDistrict.java` | `RESULTS_DISTRICT_PROFILE.INBOX_NOTIFIER_EMAIL_ADDRESS` (district and region) | `RES:database/ddl/pkg/RESULTS_601_BATCH_SCRIPT.pks` (`MAINLINE`, `GET_SUBMITTED_AMENDMENTS`, `set_email_sent_ind`). Rows created by ESF processing (amendment history, audit events) feed this batch, so the new app must create the same rows |
| Forest Practices notification | RESULTS web, `biz/EmailNotification.sendEmailToFPR` | district inbox notifier | web workflow, not ESF |
| Exception email from the SVC admin UI | `SVC:.../ui/struts/MailAction.java` | `mail-error-to` preference | ops only |


## 14. Riskiest parts to replicate, and open questions

### 14.1 Behaviour that is surprising but live in production (decide: replicate or fix)

1. **Production discards the submitted opening category.**
   - In prod `accumulate_opening`, the category block is commented out (`RES:scripts/4.33.0/database-prod/pkg/RESULTS_XML_SUBMISSION.PKS:1266-1283`). The temp row therefore gets `UPPER(NULL)`.
   - `process_opening` then inserts `NVL(open_category_code,'FTML')` (`RESULTS_PROCESS_XML.PKS:1892`).
   - So, as the code reads, **every ESF-created opening is `FTML`**, the category checks (e.g. error 57) never fire, and several category-dependent rules (§8 D1/D2/D3) are neutralised.
   - Verified by reading the prod dump. **Confirm with a query on recent ESF-created openings before deciding.**
2. **Validation-only always fails with error 316** (§10).
3. **Errors stop at the first failing accumulate procedure, then validation runs all three packages.** Reproducing the exact set of messages a user sees requires the same staging order (§10).
4. **Partial acceptance per opening, all-or-nothing on infrastructure errors** (§3.2). Openings succeed independently within one transaction. An ORA- exception that escapes to JDBC rolls back the whole file and retries it.
5. **Silent data fixes**, which the new app must reproduce:
   - geometry fix (`MOF_SPATIAL_VALIDATION.VALIDATE_AND_FIX`, external, tolerance unknown);
   - CBST defaulting to `Y` when absent;
   - UPPER-casing of many codes;
   - seedlot zero-padding and truncation to 5 characters;
   - mapsheet-grid leading-zero strip;
   - an all-digit activity `licenseeID` being treated as an ATU id;
   - silent dropping of unknown elements and unparseable numbers;
   - `polygonStrata` used as an alias for `licenseeID`.
6. **Forest cover is a full replace.** The existing forest cover is archived (unless it was archived the same day) and then deleted and reinserted. Polygons sent without geometry lose their geometry (§9 C.7).
7. **Standards-unit deletion.** Omitted SUs are deleted only for some action types, and none are deleted if any SU has free growing (FG) declared (§9 C.5).
8. **Action-code semantics are derived, not literal.** `U` becomes V (site plan), M (update-only) or C (correction) via `true_action_code`. `A` is a prescription amendment unless the opening is a site plan. Silviculture treats anything other than `U` as an insert (§5, §6).
9. **Authorization quirks** (§12, §7 D.2):
   - a silent "first client, location 00" fallback;
   - ministry users can reach any opening through the tombstone;
   - P87 openings are open to any district user;
   - `CHECK_LICENSEE` checks only the last tenure row, and uses the user's client rather than the submitted one.
10. **Opening-number generation** (`set_mapsheet_info`, §9 C.9):
    - a BCGS 20K lookup in the warehouse, choosing the largest-intersection tile;
    - MAX+1 within the mapsheet;
    - first gap when the next number would exceed 9999;
    - **no duplicate guard** (see CR750 "Duplicate Opening Numbers being assigned").
    Concurrent submissions in the new app need a lock or sequence strategy.
11. **Dead or always-null logic** that looks meaningful but is not, so do not "fix" it accidentally:
    - `calculate_su` returns NULL;
    - `su_has_polygon` reduces to a standards-unit id check;
    - several unreachable errors (59, 60, 65, 75, 99, 101, 104, 175, 318);
    - the planting tolerance cursor only counts the current row;
    - regime errors written to the wrong temp table become invisible;
    - variables carry over between loop rows (64, 66, 43).
12. **Downstream asynchronous work.** Map rendering via ArcGIS goes to S3 plus `*_MAP_IMAGE` rows. SEA goes to `OPENING_SLOPE_ASPECT_ELEVATION`. Image rows are initialised to `P` inside the submission transaction. Something must complete them, or screens will show "rendering pending" forever.

### 14.2 Gaps: information not in either repo

- ESF internals: XSD validation messages, status and email templates, `ESF_*` table schema, retry and dead-letter behaviour.
- WebADE preference values (`RESULTSVC`):
  - role lists (`submitter-role`, `declarer-role`, `admin-role`);
  - `messages` texts;
  - `schema-name` and `schema-versions`;
  - `destination-csr` and `precision-model`;
  - `spatial-validation-flag`;
  - `help-url`;
  - render and warehouse settings.
- Library and package source: `MOF_SPATIAL_VALIDATION` (tolerance, fix algorithm), `esf-baseagent`, `vixb` (`ProjectionPrecisionValidationDriver`), `results-agent-model`, `Sil_Get_Sb_Fund_Ind`, `sil_is_silv_tree_species`.
- Production drift after Oct 2023: diff every package listed here against live `THE` before go-live.

### 14.3 Defects found while reading (do not port)

- `SubmissionDAO.accumulateAmalgs` throws a NullPointerException for candidates that have only an `openingID`.
- `StandardsLayerSpeciesExtractor` throws a NullPointerException when `preferredSpeciesInd` is absent.
- A shared `cutBlock` field means a tenure cut block can overwrite the timber-mark cut block.
- An `srsName` in URL form is rejected.
- A geometry with an SRID other than 42102 after reprojection is silently dropped.
- An S3 upload failure still records the GUID.
- A hard-coded object-store credential is in `ObjectStorageHandler.doesObjectExistTestMethod` (§11.2). **Rotate it.**

## Appendix A. `RESULTS_ERROR_REFERENCE` catalogue (current text)

Built from `RES:database/dml/RESULTS_ADD_ERROR_REFERENCE.sql`, then `RES:scripts/4.27.0/00/dml/RESULTS_ERROR_REFERENCE.INSERT.sql`, then `...UPDATE.sql`, then `RES:scripts/4.28.0/00/dml/RESULTS_ERROR_REFERENCE_UPDATE.sql`. ESF messages are rendered as `[ID] <message><suffix>` with a help link to `errormessage_<ID>.htm`. Many entries are used only by the online screens; the ESF-relevant ones are those cited in §5–§9. Verify against the live table before go-live.

| ID | error_in_string (key) | error_out_string (message) |
|---:|---|---|
| 1 | results.web.usr.database.unexpected | An unexpected error has occurred in the package/procedure. |
| 2 | results.web.usr.database.no.preferred.species | At least one Preferred Species must exist before approval. |
| 3 | results.web.usr.database.species.exists | That species already exists for that layer in the list of species. |
| 4 | results.web.usr.database.record.unexpected | An unexpected error has occurred in package/procedure |
| 5 | results.web.usr.database.record.toomany | Multiple records were found in table when expecting an exact fetch by package/procedure. |
| 6 | results.web.usr.database.record.tenureExists | Tenure already exists. |
| 7 | results.web.usr.database.record.modified | The record has been previously modified by a called package/procedure. |
| 8 | results.web.usr.database.record.regChange | Standards Regime ID has changed and has been overwritten. |
| 9 | results.web.usr.database.record.noRecord | No records found. |
| 10 | results.web.usr.database.record.noOverWrite | Cannot overwrite, record is mandatory. |
| 11 | results.web.usr.database.record.noDelete | Cannot delete, record is mandatory. |
| 12 | results.web.usr.database.record.deletePrimary | Cannot delete primary record. |
| 13 | results.web.usr.database.record.tenureExists | The tenure submitted already exists in RESULTS. |
| 14 | results.web.usr.database.record.invalid | No Records Found on table from a package/procedure. |
| 15 | results.web.usr.database.record.duplicate.combo | This Base, Technique and Method combination already exists. |
| 16 | results.web.usr.database.record.duplicate | A duplicate key has been detected from a package/procedure. |
| 17 | results.web.usr.database.record.activities.exist | Deletion is not permitted until all attached activities are deleted. |
| 18 | results.web.usr.database.open.category.code | Tenure information must be associated to the opening to change the Opening Category to the value identified. |
| 19 | results.web.usr.database.no.records.found | Opening not found in RESULTS. |
| 20 | results.web.usr.database.missing | A required value for the table is missing. |
| 21 | results.web.usr.database.mandatory.criteria | No search criteria have been entered or changed since last submission. |
| 22 | results.web.usr.database.invalid.function | Unknown database action |
| 23 | results.web.usr.database.invalid.date_format | INVALID DATE: is not in the format YYYY-MM-DD in package/procedure. |
| 24 | results.web.database.recordExists | Record Already Exists. |
| 25 | results.web.usr.database.mandatory.criteria | Mandatory criteria is missing. |
| 26 | — | Each disturbance submission must include spatial information. |
| 27 | results.web.usr.database.record.DistTenure | The tenure information submitted with the disturbance does not exist for the opening submitted. |
| 28 | — | The disturbance submitted for update does not exist in RESULTS. |
| 29 | — | The opening submitted with the disturbance does not exist in RESULTS. |
| 30 | results.web.usr.database.record.LicenceNotFound | The licence number submitted does not exist in RESULTS. |
| 31 | results.web.usr.database.record.CPNoMark | The licence number and cutting permit must be associated with a timber mark. |
| 32 | — | The district submitted does not exist in RESULTS for the timber mark submitted. |
| 33 | results.web.usr.database.record.DistCode | The disturbance code submitted is not a valid value. |
| 34 | results.web.usr.database.record.SilvSystemCode | The silviculture system code submitted is not a valid value. |
| 35 | results.web.usr.database.record.SilvSystemVariantCode | The silviculture system variant code submitted is not a valid value. |
| 36 | results.web.usr.database.record.SilvSystemCutPhaseCode | The silviculture system cut phase code submitted is not a valid value. |
| 37 | results.web.usr.database.record.SilvSystemVariantPhase | The combination of silviculture system, silviculture variant and silviculture cut phase code is not valid or has not been supplied. |
| 38 | — | The disturbance start date entered does not fall within the acceptable date range. |
| 39 | — | The disturbance complete date entered does not fall within the acceptable date range. |
| 40 | results.web.usr.database.record.DistGrossArea | The gross area for the disturbance must be greater than zero. |
| 41 | — | The submitting client does not match the opening submitted. |
| 42 | results.web.usr.database.record.opening | The opening submitted for insert already exists in Results. |
| 43 | results.web.usr.database.record.open.updt_sts | To update an opening the status of the opening must be Approved or Free Growing. |
| 44 | — | The opening keys submitted do not exist in RESULTS. |
| 45 | — | The mapsheet grid number submitted is not valid. |
| 46 | — | The mapsheet letter submitted is not valid. |
| 47 | — | The mapsheet quad and mapsheet sub quad submitted already exists in RESULTS. |
| 48 | — | The previous stocking status code submitted is not a valid value. |
| 49 | — | The first previous tree species code submitted is not a valid value. |
| 50 | — | The second previous tree species code submitted is not a valid value. |
| 51 | — | The previous age class code submitted is not a valid value. |
| 52 | — | The previous height class code submitted is not a valid value. |
| 53 | — | The previous stocking class code submitted is not a valid value. |
| 54 | — | The previous site index source code submitted is not a valid value. |
| 55 | — | The previous site index source code is mandatory when site index submitted. |
| 56 | — | The previous site index source code must be blank when site index is not submitted. |
| 57 | — | The open category code submitted is not a valid value. |
| 58 | — | Tenure information must be submitted for this category of Opening. |
| 59 | — | Tenure information must be submitted for this category of Opening. |
| 60 | — | Tenure information must be submitted for this category of Opening. |
| 61 | — | Tenure information must be submitted for this category of Opening. |
| 62 | — | The licensee opening id submitted already exists in RESULTS. |
| 63 | — | The licensee opening id submitted already exists in RESULTS. |
| 64 | results.web.usr.database.record.LicenceNotFound | The licence number submitted does not exist in RESULTS. |
| 65 | results.web.usr.database.record.LicenceCPNotFound | The licence number and cutting permit does not exist in RESULTS. |
| 66 | results.web.usr.database.record.MarkDistrict | The district submitted does not exist in RESULTS for the timber mark submitted. |
| 67 | results.web.usr.database.record.invalidTenure | The tenure information submitted does not exist in FTA. |
| 68 | results.web.usr.database.record.DistTenure | The tenure information submitted does not exist in RESULTS. |
| 69 | — | Your submission would have resulted in more than one prime licence for the opening. |
| 70 | — | There must be one prime licence for the tenure information submitted. |
| 71 | — | The standard for the opening that was not submitted contains forest cover data and cannot be deleted. |
| 72 | — | The standard unit information submitted already exists in RESULTS. |
| 74 | — | The standard unit information submitted does not exists in RESULTS. |
| 75 | — | The SU cannot be amended to a different Standards Regime Id once the SU has milestone declarations. |
| 76 | — | The net area for the standard must be greater than or equal to zero. |
| 77 | — | The net area for the standard must not be greater than the opening gross area. |
| 78 | — | The combination of zone, subzone, phase and variant are not a valid Biogeoclimatic Ecosystem Classification. |
| 79 | — | When a bgc sub zone is submitted a bgc zone must also be submitted. |
| 80 | — | The maximum allowable soil disturbance percent cannot be greater than 100%. |
| 81 | — | The standard regime must be submitted for an opening that is not site plan exempt. |
| 82 | — | The standard regime submitted does not exist in RESULTS. |
| 83 | — | The activity base submitted is not a valid value. |
| 84 | — | The activity base submitted cannot be denudation. |
| 85 | — | The activity base cannot be changed once added. |
| 86 | — | The activity technique submitted is not a valid value. |
| 87 | — | The activity method submitted is not a valid value. |
| 88 | — | The activity base/technique/method code combination is not valid. |
| 89 | — | The first objective submitted is not a valid value. |
| 90 | — | The second objective submitted is not a valid value. |
| 91 | — | The third objective submitted is not a valid value. |
| 92 | — | The first and second objectives cannot be the same value. |
| 93 | — | The second and third objectives cannot be the same value. |
| 94 | — | The first and third objectives cannot be the same value. |
| 95 | — | The funding source submitted is not a valid value. |
| 96 | — | The activity date submitted does not fall within the acceptable date range. |
| 97 | — | The net area treated submitted must be greater than zero. |
| 98 | — | The seedlot number submitted does not exist in SPAR. |
| 99 | — | The seedlot number must be blank for activities that are not planting or direct seeding. |
| 100 | — | The seedlot number must be submitted for actual planting or direct seeding activities that are not chemical ground or seeding protection. |
| 101 | — | The planting species must be blank for activities that are not planting or direct seeding. |
| 102 | — | The planting species submitted is not a valid value. |
| 103 | — | The planting species must be submitted for planting or direct seeding activities that are not chemical ground or seeding protection. |
| 104 | — | The number planted must be blank for activities that are not planting or direct seeding. |
| 105 | — | The number planted must be greater than zero for planting or direct seeding activities that are not chemical ground or seeding protection. |
| 106 | — | When submitting an inventory layer without the corresponding silviculture layer both total stems and total well-spaced stems must be submitted unless the layer is 1 or 2 and the Basal Area exists. |
| 107 | — | Planting stock must be submitted with a silviculture activity. |
| 108 | — | The activity licensee id submitted has already been used. |
| 109 | — | The standard submitted for the opening must have an approved standard regime. |
| 110 | — | The standard regime submitted has expired. |
| 111 | — | Planting results must be submitted when the activity base is planting or direct seeding. |
| 112 | — | The species submitted does not match the seedlot submitted. |
| 113 | — | The bgc zone and subzone are mandatory for openings that are not site plan exempt. |
| 114 | — | The polygon strata submitted must be unique for the opening. |
| 115 | — | The polygon area submitted must be greater than zero. |
| 116 | — | The polygon area must be included with the submission. |
| 117 | — | The reference year submitted must be between 1901 and 9998. |
| 118 | — | The reference year submitted must not be greater than the current year. |
| 119 | — | The reserve code submitted is not a valid value. |
| 120 | — | The reserve objective code submitted is not a valid value. |
| 121 | — | Site Index must be submitted when Stocking Status = IMM, NSR or MAT. |
| 122 | — | The site index is mandatory when submitting species for a polygon not satisfactorily restocked. |
| 123 | — | The site index source code submitted is not a valid value. |
| 124 | — | The site index source code must not be blank when site index submitted is greater than zero. |
| 125 | — | The site index source code must be blank when site index submitted is blank or equal to zero. |
| 126 | — | The tree cover pattern code submitted is not a valid value. |
| 127 | — | The reentry year submitted must be between 1901 and 9998. |
| 128 | — | Stocking status code was not submitted or is not a valid value. |
| 129 | — | A corresponding inventory layer must be submitted for a silviculture layer submitted. |
| 130 | — | The stocking type code submitted is not a valid value. |
| 131 | — | The stocking type code submitted is not a valid value for the stocking status submitted. |
| 132 | — | The layer code submitted is not a valid value. |
| 133 | — | The layer code must be unique for the polygon submitted. |
| 134 | — | The bgc site series submitted is not valid for the zone/subzone/variant/phase submitted. |
| 135 | — | Even aged layers and uneven aged layers cannot be submitted for the same polygon. |
| 136 | — | The crown closure submitted must be less than or equal to 100%. |
| 137 | — | The total stems submitted must be greater than zero. |
| 138 | — | The total stems submitted must be greater than the well spaced submitted. |
| 139 | — | The total stems must be submitted for inventory layered stands where the stocking status is immature. |
| 140 | — | The total well spaced must be submitted for the inventory layer in a layered stand where the stocking status is immature. |
| 141 | — | The total well spaced must be submitted for even aged stands where the stocking status is immature. |
| 142 | — | The opening keys submitted already exists in RESULTS. |
| 143 | — | The total stems must be submitted for even aged stands where the stocking status is immature. |
| 144 | — | The total well spaced submitted must less than or equal to total stems if the total stems submitted is greater than zero. |
| 145 | — | The Well Spaced value must be submitted for the layer. |
| 146 | — | Total stems mandatory for Inventory Layer for Even Aged, having Stocking Status Code IMM. |
| 147 | — | The well spaced submitted must be less than or equal to total stems if the total stems submitted is greater than zero. |
| 148 | — | The free growing submitted must less than or equal to total stems if the total stems submitted is greater than zero. |
| 149 | — | Basal area must be submitted for a mature layer. |
| 150 | — | Basal area must not be submitted for sapling, regen, silviculture 3 or silviculture 4 layers. |
| 151 | — | A maximum of 300 forest cover records can be submitted for an opening. |
| 152 | — | The reference year submitted must not be earlier than the current reference year. |
| 153 | — | Polygon number must be specified. |
| 154 | — | The tree species submitted is not a valid value. |
| 155 | — | A maximum of ten tree species can be submitted for a layer. |
| 156 | — | The tree species submitted must be unique within a layer. |
| 157 | — | The tree species must be submitted when the tree species percent is greater than zero. |
| 158 | — | The tree species must be submitted when the stocking status is IMM or MAT and the reserve code is blank or no reserve. |
| 159 | — | Species Code is a required 4-character alpha-numeric field. |
| 160 | — | Species Percent is a numeric field in the range 1 to 100. |
| 161 | — | The sum of the tree species percent must be equal to 100% for the layer submitted. |
| 162 | — | The average age must be submitted for species order one. |
| 163 | — | The average height must be submitted for species order one. |
| 164 | — | The damage agent code submitted is not valid |
| 165 | — | The damage agent submitted must be unique within a layer. |
| 166 | — | The damage agent must be submitted if the incidence percent is greater than zero. |
| 167 | — | The incidence percent must be submitted if the incidence area is blank or less than zero for the damage agent submitted. |
| 168 | — | The incidence area must be submitted if the incidence percent is blank or less than zero for the damage agent submitted. |
| 169 | — | The milestone type submitted is not a valid value. |
| 170 | — | The milestone submitted for declaration has already been declared. |
| 171 | — | The milestone declaration date submitted does not fall within the acceptable date range. |
| 172 | — | The standard regime is not valid for the submitting client. |
| 174 | — | The standard regime is not valid for the submitting district. |
| 175 | — | The opening submitted for update must include any tenure that exists for that opening. |
| 176 | — | The last standard for the opening cannot be deleted if the opening is not site plan exempt. |
| 177 | results.web.usr.database.record.cutblockid | The cut block submitted with the timber mark does not match the cutblock submitted with the tenure. |
| 178 | results.web.tombstone.minimum.criteria | An opening could not be found for the submission based on the criteria supplied. |
| 179 | results.error.opening.licensee | You do not have the authority to view the selected opening.  It belongs to another licensee. |
| 180 | results.web.tombstone.toomany | Multiple openings were found for the submission based on the criteria supplied. |
| 181 | — | Tenure must be submitted with this category of opening. |
| 182 | — | The forest cover submitted must be unique for the opening, polygon strata and stocking standard unit. |
| 183 | results.web.usr.database.record.DupActivity | The activity submitted for the opening must be unique to that opening. |
| 184 | — | Planting results must not be submitted when the activity base is not planting or direct seeding. |
| 185 | — | The maximum number of activities allowed for an opening is 100. |
| 186 | — | The licensee opening id submitted has already been used. |
| 187 | — | The mapsheet quad submitted is not valid. |
| 188 | — | The mapsheet sub quad submitted is not valid. |
| 189 | — | The activity base/third objective combination is not a valid value. |
| 190 | — | The activity base/second objective combination is not a valid value. |
| 191 | — | The activity base/first objective combination is not a valid value. |
| 192 | — | The incidence percent submitted must be less than or equal to 100%. |
| 193 | — | The standard unit submitted for the polygon does not exist in RESULTS. |
| 194 | — | The activity completion date submitted cannot be in the future. |
| 195 | results.web.usr.database.record.DistCompleteDate | The disturbance completion date submitted cannot be in the future. |
| 196 | results.web.usr.database.gross.area | Total of all Net Areas for this Opening exceeds the Opening Gross Area. |
| 197 | results.web.usr.database.approve.date | The Standards Regime may not be amended when the Approved date of the opening is less than Dec. 17, 2002. |
| 198 | results.web.usr.database.regen.date | The current Regen Due Date has passed.  This Stocking Standard ID may not be modified. |
| 199 | results.web.usr.database.max.soil.disturbance | The Max Allowable Soil Disturbance Pct can not be updated. Use either the amendment or approved variation process. |
| 200 | — | The forest cover non mappable component submitted must be unique for the polygon strata. |
| 201 | — | The non mappable component area must be submitted and must be greater than 0. |
| 202 | — | Non-mappable component ID must be specified. |
| 203 | — | The stocking status code submitted is not a valid value for a non mappable component. |
| 204 | — | Reference Year must be specified. |
| 205 | results.web.usr.database.spatial.required | Spatial information must be provided for this opening category. |
| 206 | — | Spatial-only Polygon submissions may not contain Layers, Species or Non-mappable areas. |
| 207 | — | The Silviculture Activity submitted for update could not be located in RESULTS. |
| 208 | — | The Disturbance submitted for update could not be located in RESULTS. |
| 209 | — | The Silviculture Activity submitted for update could not be uniquely identified in RESULTS.  Please resubmit with more information. |
| 210 | — | The Disturbance submitted for update could not uniquely be identified in RESULTS.  Please resubmit with more information. |
| 211 | — | The Stocking Standard could not be found for the Milestone Declaration submitted. |
| 212 | results.web.usr.database.record.DistTechnique | The Technique specified is not valid for a Disturbance. |
| 213 | results.web.usr.database.record.badMark | The Timber Mark submitted does not exist. |
| 214 | — | The same Preferred Species has been submitted more than once. |
| 215 | — | The same Acceptable Species has been submitted more than once. |
| 216 | — | The Preferred Species was also submitted as an Acceptable Species. |
| 217 | — | The Acceptable Species was also submitted as a Preferred Species. |
| 218 | — | The stocking layer code submitted is not a valid value. |
| 219 | — | Height Relative to Competition and Height Relative To Comp Code must be entered together if either is entered. |
| 220 | — | Height Relative To Comp Code is not a valid value. |
| 221 | — | Max Post Spacing Density must be greater than or equal to Min Post Spacing Density. |
| 222 | — | Stocking Layer may only be submitted once per Stocking Standard Unit. |
| 223 | — | Cannot mix even and uneven-aged Layers. |
| 224 | — | Early Offset Years cannot be greater than Late Offset Years. |
| 225 | — | Regen Delay Offset Years may not be specified when there is no Regen Obligation (i.e. Regen Obligation Ind = N). |
| 226 | — | Could not find opening to be amalgamated.  Submit either an Opening ID or Licence/Cutting Permit/Block. |
| 227 | — | You do not have authority to amalgamate this opening. |
| 228 | — | Opening Status must be Approved or Free Growing in order to amalgamate. |
| 229 | — | Action must be 'A' if amalgamating Openings. |
| 230 | — | You must include at least two Openings to amalgamate. |
| 231 | — | All openings submitted for amalgamation must be from the same district. |
| 232 | — | Forest Cover must be submitted with an amalgamation request. |
| 233 | — | To amend an opening the status of the opening must be approved or amended. |
| 234 | — | Cannot add Stocking Standard that exists in a current Amendment. |
| 235 | — | Cannot add amended Stocking Standard that already exists for the Opening. |
| 236 | — | At least one Stocking Standard must be submitted. |
| 237 | — | Cannot submit spatial-only when Action is 'A' - Amendment. |
| 238 | — | Milestones may only be declared for Approved and Free Growing Openings. |
| 239 | — | Milestones cannot be declared in an Amalgamation submission. |
| 240 | — | Milestones declared - cannot update Regen Obligation. |
| 241 | results.web.usr.database.record.deleteSUChildFC | An existing Stocking Standard was not included in your submission and was therefore flagged for deletion but cannot be deleted as Forest Cover exists for the Stocking Standard. |
| 242 | — | Only one Opening in an Amalgamation may be the Primary Opening. |
| 243 | — | Opening was submitted for Amalgamation more than once. |
| 244 | — | Tenure information may not be submitted with an Amalgamation request. |
| 245 | — | Org Unit specified does not match Opening Org Unit. |
| 246 | results.web.usr.database.record.FGDeclDue | Free Growing Milestone declaration date cannot be earlier than due date -- amendment required. |
| 247 | — | Stocking Standards will be completely replaced with the submitted data.  Please submit complete Stocking Standard information for the Opening. |
| 248 | — | The Disturbance Start Date must be less than or equal to the Disturbance Completion Date. |
| 249 | — | The Silviculture Activity Start Date must be less than or equal to the Silviculture Activity Completion Date. |
| 250 | — | Disturbance Code must be submitted for the Disturbance. |
| 251 | results.web.usr.database.gross.area.tolerance | Opening Gross Area is not within allowed range. |
| 252 | — | Total Stems/ha is not within the allowed range. |
| 253 | — | Average Height (m) is not within the allowed range. |
| 254 | — | Average Age is not within the allowed range. |
| 255 | — | Total Gross Area (ha) of all submitted Polygons is not within allowed range. |
| 256 | — | Disturbance Area (ha) is not within the allowed range. |
| 257 | — | Activity Treated Area is not within the allowed range. |
| 258 | — | Number of Trees Planted is not within the allowed range. |
| 259 | — | Minimum Height (m) is required for Regen Layer (Stocking Layer Code=4). |
| 260 | — | Minimum Height (m) is required for Even Aged Stocking Standards. |
| 261 | — | For a Minor Amendment new SU may not be added. |
| 262 | results.web.usr.database.record.SUUpdateRegime.Var | Standards Regime may not be changed in an Approved Variation. |
| 263 | — | Approved Variation submission is only allowed for Site Plans. |
| 264 | — | Total Well Spaced Stems/ha is not within allowed range. |
| 265 | — | Well Spaced Stems/ha is not within allowed range. |
| 266 | — | Free Growing Stems/ha is not within allowed range. |
| 267 | results.web.usr.database.record.SPRegimeMand | Standards Regime is mandatory for Site Plans. |
| 268 | — | No Regen is declared on this Stocking Standard -- offset value cannot be modified. |
| 269 | — | Regen is declared on this Stocking Standard - early/late offsets cannot be modified. |
| 270 | — | Free Growing is declared on this Stocking Standard - early/late offsets cannot be modified. |
| 271 | — | Cannot add or delete SU's in a Site Plan Update or Approved Variation.  Must be submitted as a Site Plan Amendment. |
| 272 | — | Cannot add or delete SU's in a Silviculture Prescription Update. |
| 273 | — | Can not set declare date for an SU that has no Forest Cover. |
| 274 | — | Forest Cover submissions cannot be made without a Disturbance Activity for the opening |
| 275 | — | Cannot delete the last Disturbance Activity if Forest Cover exists. |
| 276 | — | The Silviculture Activity Completion Date must be specified. |
| 277 | — | The Opening is multi-tenure; Cut Block must be specified for the Disturbance. |
| 278 | — | Valid Action Codes are I (insert) and U (update). |
| 279 | — | The following Previous Stand information must be provided: Stand Type, First Species and Site Index. |
| 280 | — | Funding Source is mandatory for a Completed Activity. |
| 281 | — | An Activity cannot be modified from Completed to Planned. |
| 282 | — | The Start Date must be submitted for the Disturbance. |
| 283 | — | An SU was not submitted for the Polygon. |
| 284 | — | The Silviculture Activity Planned Completion Date must be specified. |
| 285 | — | The Funding Source submitted is not valid for the Activity Base submitted. |
| 286 | — | BEC attributes must be provided for an approved variation |
| 287 | results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeRequired | Silviculture system must be entered when Disturbance Code equals L - Logged or S - Salvage. |
| 288 | results.web.error.distEndDateMandCompleteInd | Cannot leave Disturbance End Date blank if Disturbance has been completed |
| 289 | — | Previous Stand Type can not be updated to a blank value if value already exists |
| 290 | — | Species 1 can not be updated to a blank value if value already exists |
| 291 | — | Age Class can not be updated to a blank value if value already exists |
| 292 | — | Height Class can not be updated to a blank value if value already exists |
| 293 | — | Stocking Class can not be updated to a blank value if value already exists |
| 294 | — | Site Index can not be updated to a blank value if value already exists |
| 295 | — | Site Index Source can not be updated to a blank value if value already exists |
| 300 | — | The spatial data submitted is not valid. |
| 301 | — | Layer Type/Code is mandatory. |
| 302 | — | Re-entry Year must be greater than Reference Year. |
| 303 | results.web.error.rationalCommentsOverlimit | Your amendment comment is over the allowed limit of 2000 characters. Please edit and re-submit. |
| 304 | results.web.error.invalid.length | The length of rationale comments can not exceed 2000. |
| 305 | — | Activity Base is mandatory |
| 306 | results.web.error.bgc.zone.mandatory | BGC Zone is mandatory |
| 307 | results.web.error.bgc.subzone.mandatory | BGC Subzone is mandatory |
| 308 | results.web.error.fc.delete | Not possible to add SS IDs with action code = U, should be A. |
| 309 | results.esf.error.tenure.duplicated | ESF submission has duplicated tenures |
| 310 | results.web.error.maximumsoildisturbance.mandatory | Maximum Soil Disturbance is mandatory for new standards |
| 311 | results.web.error.maximumsoildisturbance.notblank | You can not set blank to Maximum Soil Disturbance if there is existing value in database |
| 312 | results.web.error.maximumsoildisturbance.nominoramendment | You can not update SU through Minor Amendment action |
| 313 | results.web.usr.database.record.PlanningStatus | Can not create opening, the cut block status is still Pending |
| 314 | results.web.error.obligation.delay.mandatory | You must supply values for the Regen and Late fields when the Regen Obligations button is set |
| 315 | results.web.error.obligation.lateday.mandatory | You must supply values for the Regen and Late fields when the Regen Obligations button is set |
| 316 | results.web.usr.database.record.actioncode | The action code can not be empty |
| 317 | results.web.error.activity.silvbase.mandatory | Activity base is mandatory field. |
| 318 | results.web.usr.database.record.regimeNotValidForFRPA197 | Standards ID is not valid for FRPA 197 Rollover. |
| 319 | results.web.usr.database.record.cannot.deleteSU.milestone.FG | Cannot delete SUs that have FG declared. |
| 320 | results.web.usr.database.record.cannot.amendSU.milestone.FG | Cannot amend SUs that have FG declared. |
| 322 | — | Basal Area is not within the allowed range, 1 to 200. |
| 324 | — | When submitted, both Reserve Type and Reserve Objective must be submitted. |
| 325 | — | At least one Preferred Species must be provided. |
| 326 | results.web.usr.database.record.sparRequest.exist | Deletion is failed due to the presence of SPAR_REQUEST entries. |
| 327 | — | Actual Cost is mandatory for completed activities with a Funding Source of FRP, FTL, FTM or GFS. |
| 328 | — | Minor Amendment action is not allowed on a Site Plan. Please re-submit with the correct action code. |
| 329 | — | Total Stems per ha or Basal Area is mandatory for inventory layered stands, having Stocking Status Code IMM. |
| 330 | results.esf.error.opening.retired | Not able to update retired opening through electronic submission.  Only able to view Online. |
| 331 | results.esf.error.opening.amalgmated | Unable to update any Openings undergoing amalgamation. |
| 332 | — | You must report at least two layers for a multi-layer forest cover, or convert to a single layer.  Save is not successful. |
| 333 | results.web.warning.delete.fc | Unable to delete forest cover record that is associated with a s.108 application |
