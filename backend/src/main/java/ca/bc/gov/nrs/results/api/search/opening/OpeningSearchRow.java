package ca.bc.gov.nrs.results.api.search.opening;

import java.math.BigDecimal;

/** One SIL56 result row (RESULTS_56_OPEN_TEN_SRCH_V002 cursor). */
public record OpeningSearchRow(
    String forestFileId,
    String cuttingPermitId,
    String timberMark,
    String cutBlockId,
    String opening,
    BigDecimal disturbanceGrossArea,
    String openCategoryCode,
    String openingStatusCode,
    String amendmentInd,
    Long openingId,
    String licenseeOpeningId) {}
