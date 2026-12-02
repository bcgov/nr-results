package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.standards.Std205Requests;
import ca.bc.gov.nrs.results.api.standards.Std205Screen;
import ca.bc.gov.nrs.results.api.standards.Std205Service;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.InputStreamResource;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS205 Standards Proposal from the inbox (legacy {@code /results205StdsProposalAction}). Each endpoint needs
 * the screen or button action and the WebADE DB action of the package call legacy made
 * ({@code RESULTS_505_STDS_PROPOSAL.GET / APPROVE / REJECT}; StandardsDataManager used the procedure name as its
 * connection key). Pre-Approve went through RESULTS_INBOX_PREVIEW_PKG on the screen's own connection.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Standards proposal approval", description = "RESULTS205: view, approve, not approve, pre-approve")
public class Std205Controller {

  static final String A205 = "RESULTS205STDSPROPOSALACTION";

  private final Std205Service service;
  private final UserContextService users;

  public Std205Controller(Std205Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/standards-regimes/{regimeId}/proposal")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.GET')")
  @Operation(summary = "RESULTS205 screen (entry, or a layer tab with layer=I|1|2|3|4)")
  public Std205Screen screen(@PathVariable long regimeId, @RequestParam(required = false) String layer) {
    return service.screen(regimeId, layer, service.caller(users.current()));
  }

  @PostMapping("/standards-regimes/{regimeId}/proposal/approve")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION/Approve')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.APPROVE')")
  @Operation(summary = "RESULTS205 Approve (with the screen's effective / expiry dates)")
  public Std205Requests.Result approve(@PathVariable long regimeId, @RequestBody Std205Requests.Decision request) {
    return service.approve(regimeId, request, service.caller(users.current()));
  }

  @PostMapping("/standards-regimes/{regimeId}/proposal/not-approve")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION/Not Approve')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.REJECT')")
  @Operation(summary = "RESULTS205 Not Approve (reject note mandatory)")
  public Std205Requests.Result notApprove(@PathVariable long regimeId,
      @RequestBody Std205Requests.Decision request) {
    return service.notApprove(regimeId, request, service.caller(users.current()));
  }

  @PostMapping("/standards-regimes/{regimeId}/proposal/pre-approve")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION')"
      + " and @webade.can('RESULTS205STDSPROPOSALACTION/Pre-Approve')")
  @Operation(summary = "RESULTS205 Pre-Approve with a comment (RESULTS_PREVIEW)")
  public Std205Requests.Result preApprove(@PathVariable long regimeId,
      @RequestBody(required = false) Std205Requests.PreApprove request) {
    return service.preApprove(regimeId, request, service.caller(users.current()));
  }

  @GetMapping("/standards-regimes/{regimeId}/attachments/{attachId}/content")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION/View')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.GET')")
  @Operation(summary = "RESULTS205 attachment View: downloads the file under its attachment name")
  public ResponseEntity<InputStreamResource> attachment(@PathVariable long regimeId, @PathVariable long attachId) {
    Std205Service.Content c = service.attachment(regimeId, attachId);
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(c.fileName()))
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.parseMediaType(c.contentType()))
        .body(new InputStreamResource(c.stream()));
  }

  /** Legacy {@code attachment; filename="<name>"} (Results505StdsProposalAction.java:1121), RFC 5987 when non-ASCII. */
  static String contentDisposition(String fileName) {
    String name = fileName == null || fileName.isEmpty() ? "attachment" : fileName;
    return (StandardCharsets.US_ASCII.newEncoder().canEncode(name)
        ? ContentDisposition.attachment().filename(name)
        : ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8)).build().toString();
  }
}
