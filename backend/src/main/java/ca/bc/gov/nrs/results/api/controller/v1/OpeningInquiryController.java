package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningInquiry;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningInquirySaveRequest;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningInquiryService;
import ca.bc.gov.nrs.results.api.opening.inquiry.RetireRequest;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.HashMap;
import java.util.Map;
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

  public OpeningInquiryController(OpeningInquiryService service, UserContextService users) {
    this.service = service;
    this.users = users;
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

  @GetMapping("/openings/{openingId}/summary-report")
  @PreAuthorize("@webade.can('RESULTS301OPENINGINQUIRYACTION/Summary Report')")
  @Operation(summary = "URL of the JCRS Opening Summary report (null when not configured)")
  public Map<String, String> summaryReport(@PathVariable long openingId) {
    Map<String, String> body = new HashMap<>();
    body.put("url", service.summaryReportUrl(openingId, users.current()));
    return body;
  }
}
