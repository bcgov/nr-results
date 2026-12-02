package ca.bc.gov.nrs.results.api.report;

import java.util.List;
import org.springframework.core.io.Resource;

/**
 * One report of the catalog: its {@code reports/results/<id>/report.json} plus the folder it was
 * read from (docs/reports.md "Layout").
 *
 * @param id             folder name and URL id, e.g. {@code RDD001}, {@code opening_summary_4}
 * @param title          legacy JCRS menu title
 * @param group          the heading the Reports page lists it under
 * @param formats        formats it can be run in; the first is the default
 * @param main           main JRXML file name in the folder
 * @param subreports     subreport JRXML file names in the folder (compiled beside the main one)
 * @param legacyLocation the JCRS repository location it replaces
 * @param prompts        prompts in legacy input-control order
 * @param folder         the folder (classpath resource) holding the files; not part of report.json
 */
public record ReportDefinition(
    String id,
    String title,
    String group,
    List<ReportFormat> formats,
    String main,
    List<String> subreports,
    String legacyLocation,
    List<ReportPrompt> prompts,
    Resource folder) {

  public ReportDefinition {
    // unmodifiable copies that keep nulls, so validation can report them
    formats = formats == null ? List.of() : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(formats));
    subreports = subreports == null ? List.of() : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(subreports));
    prompts = prompts == null ? List.of() : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(prompts));
  }

  public ReportPrompt prompt(String name) {
    return prompts.stream().filter(p -> p.name().equals(name)).findFirst().orElse(null);
  }

  public ReportFormat defaultFormat() {
    return formats.isEmpty() ? ReportFormat.PDF : formats.get(0);
  }

  /** {@code <id>.pdf} / {@code <id>.csv}. */
  public String filename(ReportFormat format) {
    return id + "." + format.extension();
  }
}
