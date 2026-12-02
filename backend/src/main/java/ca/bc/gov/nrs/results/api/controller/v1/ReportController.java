package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.report.PromptOption;
import ca.bc.gov.nrs.results.api.report.PromptType;
import ca.bc.gov.nrs.results.api.report.ReportCaller;
import ca.bc.gov.nrs.results.api.report.ReportDefinition;
import ca.bc.gov.nrs.results.api.report.ReportFile;
import ca.bc.gov.nrs.results.api.report.ReportFormat;
import ca.bc.gov.nrs.results.api.report.ReportPrompt;
import ca.bc.gov.nrs.results.api.report.ReportService;
import ca.bc.gov.nrs.results.api.security.ResultsAuthorities;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reports (legacy menu Reports &gt; JCRS Reports, docs/legacy/screens.md "R Reports and printables"),
 * now run in-process (docs/reports.md).
 *
 * <p>Access: any main RESULTS role (VIEW_ONLY and above). Legacy showed the Reports menu to every
 * signed-in user (menuLinks.js {@code Menu8}, no role check) and screens.md lists Reports for
 * VIEW_ONLY and REPORTING; the JCRS folder's own permissions are not in the export. What a licensee
 * sees inside a report is the report query's business (legacy procs scoped by their inputs), using
 * the {@code P_USER_CLIENTS} / {@code P_IS_MINISTRY} engine parameters.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Reports", description = "Legacy JCRS RESULTS reports, run in-process")
public class ReportController {

  private final ReportService reports;

  public ReportController(ReportService reports) {
    this.reports = reports;
  }

  /** One report of the catalog, as the Reports page needs it (no option SQL). */
  public record ReportView(String id, String title, String group, List<ReportFormat> formats,
      String legacyLocation, List<PromptView> prompts) {}

  /** One prompt; LIST and OPERATOR choices come from the options endpoint. */
  public record PromptView(String name, String label, PromptType type, boolean multi, boolean required,
      String defaultValue) {}

  /** A run: {@code format} PDF or CSV (default: the report's first), prompt values by prompt name. */
  public record ReportRunRequest(String format, Map<String, Object> parameters) {}

  @GetMapping(URL.REPORTS)
  @PreAuthorize(ResultsAuthorities.MINISTRY_REPORTS)
  @Operation(summary = "The reports the caller can run, with their prompts")
  public List<ReportView> catalog() {
    return reports.reports().stream().map(ReportController::view).toList();
  }

  @GetMapping(URL.REPORT_PROMPT_OPTIONS)
  @PreAuthorize(ResultsAuthorities.MINISTRY_REPORTS)
  @Operation(summary = "The choices of a LIST or OPERATOR prompt")
  public List<PromptOption> options(@PathVariable String reportId, @PathVariable String promptName) {
    return reports.options(reportId, promptName);
  }

  @PostMapping(URL.REPORT)
  @PreAuthorize(ResultsAuthorities.MINISTRY_REPORTS)
  @Operation(summary = "Run a report and download it (PDF or CSV)")
  public ResponseEntity<byte[]> run(@PathVariable String reportId, @RequestBody ReportRunRequest request) {
    ReportFile file = reports.run(reportId, request == null ? null : request.format(),
        request == null ? Map.of() : request.parameters(), ReportCaller.current());
    return download(file);
  }

  /** The file as an attachment named {@code <id>.<pdf|csv>}. */
  public static ResponseEntity<byte[]> download(ReportFile file) {
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.filename()).build().toString())
        .contentType(MediaType.parseMediaType(file.mediaType()))
        .contentLength(file.content().length)
        .body(file.content());
  }

  static ReportView view(ReportDefinition d) {
    return new ReportView(d.id(), d.title(), d.group(), d.formats(), d.legacyLocation(),
        d.prompts().stream().map(ReportController::view).toList());
  }

  static PromptView view(ReportPrompt p) {
    return new PromptView(p.name(), p.label(), p.type(), p.multi(), p.required(), p.defaultValue());
  }
}
