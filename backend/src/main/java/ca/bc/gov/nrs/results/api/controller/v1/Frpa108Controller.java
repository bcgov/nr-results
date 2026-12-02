package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108AttachmentService;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Service;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Views;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneSearchRequest;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * RESULTS108 FRPA s.108 Application. Each endpoint is gated by the legacy WebADE action of its button
 * ({@code RESULTS108FRPAAPPACTION/<label>}, webade-action-grants.csv). The attachment Save / Delete buttons
 * ("Save Attachment", "Delete Attachment") have no grant row; they are gated by the screen action and the
 * server-side button rules (SA / AP / DE, 325 Save, opening security, status), as in legacy's JSP.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/frpa-108")
@Tag(name = "FRPA s.108 application", description = "RESULTS108 silviculture relief application")
public class Frpa108Controller {

  static final String A = "RESULTS108FRPAAPPACTION";

  private final Frpa108Service service;
  private final Frpa108AttachmentService attachments;
  private final UserContextService users;

  public Frpa108Controller(Frpa108Service service, Frpa108AttachmentService attachments, UserContextService users) {
    this.service = service;
    this.attachments = attachments;
    this.users = users;
  }

  @PostMapping("/tombstone-search")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Go')")
  @Operation(summary = "RESULTS108 tombstone Go")
  public Tombstone search(@RequestBody TombstoneSearchRequest request) {
    return service.search(request, users.current());
  }

  @GetMapping("/openings/{openingId}")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION')")
  @Operation(summary = "RESULTS108 GET: the application by id (inbox), by position (paging) or the latest")
  public Frpa108Views.View get(@PathVariable long openingId,
      @RequestParam(required = false) Long applicationId,
      @RequestParam(required = false) Integer record) {
    return service.get(openingId, applicationId, record, users.current());
  }

  @GetMapping("/openings/{openingId}/disturbances/{atuId}")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Select Disturbance')")
  @Operation(summary = "RESULTS108 Select Disturbance (GET DISTURBANCE)")
  public Frpa108Views.Disturbance disturbance(@PathVariable long openingId, @PathVariable long atuId) {
    return service.disturbance(openingId, atuId, users.current());
  }

  @PostMapping("/openings/{openingId}/applications")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Save')")
  @Operation(summary = "RESULTS108 Save (status DFT)")
  public Frpa108Views.View save(@PathVariable long openingId, @RequestBody Frpa108Views.SaveRequest request) {
    return service.save(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/applications/submit")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Submit')")
  @Operation(summary = "RESULTS108 Submit (status SUB, submit e-mails)")
  public Frpa108Views.View submit(@PathVariable long openingId, @RequestBody Frpa108Views.SaveRequest request) {
    return service.submit(openingId, request, users.current());
  }

  @DeleteMapping("/openings/{openingId}/applications/{applicationId}")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Delete')")
  @Operation(summary = "RESULTS108 Delete (hqFrpaDeleteEmail to the district)")
  public Frpa108Views.View delete(@PathVariable long openingId, @PathVariable long applicationId,
      @RequestBody Frpa108Views.DeleteRequest request) {
    return service.delete(openingId, applicationId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/applications/{applicationId}/regimes")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Save Activity')")
  @Operation(summary = "RESULTS108 Save Activity (planned activity regime)")
  public Frpa108Views.View saveRegime(@PathVariable long openingId, @PathVariable long applicationId,
      @RequestBody Frpa108Views.RegimeRequest request) {
    return service.saveRegime(openingId, applicationId, request, users.current());
  }

  @DeleteMapping("/openings/{openingId}/applications/{applicationId}/regimes/{regimeId}")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Delete Activity')")
  @Operation(summary = "RESULTS108 Delete Activity")
  public Frpa108Views.View deleteRegime(@PathVariable long openingId, @PathVariable long applicationId,
      @PathVariable long regimeId, @RequestBody Frpa108Views.DeleteRequest request) {
    return service.deleteRegime(openingId, applicationId, regimeId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/applications/{applicationId}/approve")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Approve')")
  @Operation(summary = "RESULTS108 Approve (planned activities, pending amendment, decision e-mails)")
  public Frpa108Views.View approve(@PathVariable long openingId, @PathVariable long applicationId,
      @RequestBody Frpa108Views.ApproveRequest request) {
    return service.approve(openingId, applicationId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/applications/{applicationId}/not-approve")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Not Approve')")
  @Operation(summary = "RESULTS108 Not Approve (status DFT with the reject comment)")
  public Frpa108Views.View notApprove(@PathVariable long openingId, @PathVariable long applicationId,
      @RequestBody Frpa108Views.RejectRequest request) {
    return service.notApprove(openingId, applicationId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/applications/{applicationId}/pre-approve")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/Pre-Approve')")
  @Operation(summary = "RESULTS108 Pre-Approve (RESULTS_INBOX_PREVIEW)")
  public Frpa108Views.View preApprove(@PathVariable long openingId, @PathVariable long applicationId,
      @RequestBody(required = false) Frpa108Views.PreApproveRequest request) {
    return service.preApprove(openingId, applicationId, request, users.current());
  }

  @PostMapping(path = "/openings/{openingId}/applications/{applicationId}/attachments",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION')")
  @Operation(summary = "RESULTS108 Save Attachment (new; at most 5, virus-scanned)")
  public Frpa108Views.View addAttachment(@PathVariable long openingId, @PathVariable long applicationId,
      @RequestPart("request") Frpa108Views.AttachmentRequest request,
      @RequestPart(name = "file", required = false) MultipartFile file) {
    return attachments.save(openingId, applicationId, null, request, file, users.current());
  }

  @PostMapping(path = "/openings/{openingId}/applications/{applicationId}/attachments/{attachmentId}",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION')")
  @Operation(summary = "RESULTS108 Save Attachment (update; optional replacement file)")
  public Frpa108Views.View updateAttachment(@PathVariable long openingId, @PathVariable long applicationId,
      @PathVariable long attachmentId, @RequestPart("request") Frpa108Views.AttachmentRequest request,
      @RequestPart(name = "file", required = false) MultipartFile file) {
    return attachments.save(openingId, applicationId, attachmentId, request, file, users.current());
  }

  @DeleteMapping("/openings/{openingId}/applications/{applicationId}/attachments/{attachmentId}")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION')")
  @Operation(summary = "RESULTS108 Delete Attachment")
  public Frpa108Views.View deleteAttachment(@PathVariable long openingId, @PathVariable long applicationId,
      @PathVariable long attachmentId, @RequestBody Frpa108Views.DeleteRequest request) {
    return attachments.delete(openingId, applicationId, attachmentId, request, users.current());
  }

  @GetMapping("/openings/{openingId}/applications/{applicationId}/attachments/{attachmentId}/content")
  @PreAuthorize("@webade.can('RESULTS108FRPAAPPACTION/View')")
  @Operation(summary = "RESULTS108 View: streams the attachment under its name")
  public ResponseEntity<InputStreamResource> view(@PathVariable long openingId, @PathVariable long applicationId,
      @PathVariable long attachmentId) {
    Frpa108Views.AttachmentContent c = attachments.open(openingId, applicationId, attachmentId, users.current());
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, OpeningAttachmentController.contentDisposition(c.fileName()))
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.parseMediaType(c.contentType()))
        .body(new InputStreamResource(c.stream()));
  }
}
