package ca.bc.gov.nrs.results.api.report;

/** A produced report: its bytes, download file name, media type and page count. */
public record ReportFile(byte[] content, String filename, String mediaType, int pages) {}
