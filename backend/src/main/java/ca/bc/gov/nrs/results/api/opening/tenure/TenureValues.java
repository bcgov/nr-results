package ca.bc.gov.nrs.results.api.opening.tenure;

/**
 * A licence / cutting permit / cut block / timber mark combination as the
 * legacy routines passed it: {@code null} is SQL NULL, and a single space is
 * the stored "no cutting permit" (never trimmed here).
 */
public record TenureValues(String forestFileId, String cuttingPermitId, String cutBlockId, String timberMark) {

  public static final TenureValues NONE = new TenureValues(null, null, null, null);
}
