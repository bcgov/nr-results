package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningInquiry;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningInquirySaveRequest;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningInquiryService;
import ca.bc.gov.nrs.results.api.opening.inquiry.RetireRequest;
import ca.bc.gov.nrs.results.api.report.ReportCaller;
import ca.bc.gov.nrs.results.api.report.ReportService;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS301 Opening Inquiry (tab "inquiry"). Each endpoint is gated by the
 * legacy WebADE action of its button ({@code RESULTS301OPENINGINQUIRYACTION/<Button>});
 * writes then run the opening write template (key changed, USER_CAN_UPDATE_OPENING,
 * status locks). Delete is {@code RESULTS_DELETE_OPENING}, served elsewhere.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening inquiry", description = "RESULTS301 Opening Inquiry")
public class OpeningInquiryController {

  private final OpeningInquiryService service;
  private final UserContextService users;
  private final ReportService reports;

  /** The Opening Details report legacy's "Summary Report" opened (JCRS {@code opening_summary_4}). */
  public static final String SUMMARY_REPORT_ID = "opening_summary_4";

  public OpeningInquiryController(OpeningInquiryService service, UserContextService users, ReportService reports) {
    this.service = service;
    this.users = users;
    this.reports = reports;
  }

  @GetMapping("/openings/{openingId}/inquiry")
  @PreAuthorize("@webade.can('RESULTS301OPENINGINQUIRYACTION')")
  @Operation(summary = "Opening Inquiry data (RESULTS_301_OPENING_INQUIRY GET)")
  public OpeningInquiry get(@PathVariable long openingId) {
    return service.get(openingId, users.current());
  }

  @PutMapping("/openings/{openingId}/inquiry")
  @PreAuthorize("@webade.can('RESULTS301OPENINGINQUIRYACTION/Save')")
  @Operation(summary = "Save the opening header (RESULTS_301_OPENING_INQUIRY SAVE/CHANGE)")
  public OpeningInquiry save(@PathVariable long openingId, @RequestBody OpeningInquirySaveRequest request) {
    return service.save(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/retire")
  @PreAuthorize("@webade.can('RESULTS301OPENINGINQUIRYACTION/Retire')")
  @Operation(summary = "Retire the opening (RESULTS_301_OPENING_INQUIRY CHANGE_STATUS to RET)")
  public OpeningInquiry retire(@PathVariable long openingId, @RequestBody RetireRequest request) {
    return service.retire(openingId, request, users.current());
  }

  /**
   * "Summary Report": the Opening Details report (in-process {@code opening_summary_4},
   * docs/reports.md) for this opening as PDF, with the prompts legacy put on the JCRS URL
   * ({@code p_opening_id}, {@code p_dist_num}); the report's other prompts take their defaults.
   * 404 until that report is in the catalog (the screen hides the button until then).
   */
  @GetMapping("/openings/{openingId}/summary-report")
  @PreAuthorize("@webade.can('RESULTS301OPENINGINQUIRYACTION/Summary Report')")
  @Operation(summary = "The Opening Details (summary) report of the opening, as PDF")
  public ResponseEntity<byte[]> summaryReport(@PathVariable long openingId) {
    var params = service.summaryReportParameters(openingId, users.current());
    return ReportController.download(reports.run(SUMMARY_REPORT_ID, "PDF", params, ReportCaller.current()));
  }
}
