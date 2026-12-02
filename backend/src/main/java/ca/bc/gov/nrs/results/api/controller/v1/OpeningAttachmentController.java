package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentService;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentViews;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * RESULTS401 Attachments (opening tab "attachments"). Each endpoint is gated
 * by the legacy WebADE action of its button; Save and Delete then run the
 * opening write template (key-changed test, USER_CAN_UPDATE_OPENING, status
 * lock). Uploads are multipart: part {@code request} (JSON
 * {@link AttachmentViews.SaveRequest}) and part {@code file}.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening attachments", description = "RESULTS401 opening attachments")
public class OpeningAttachmentController {

  private final AttachmentService service;
  private final UserContextService users;

  public OpeningAttachmentController(AttachmentService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/attachments")
  @PreAuthorize("@webade.can('RESULTS401ATTACHMENTSACTION')")
  @Operation(summary = "RESULTS401: the opening's attachments with their sizes")
  public AttachmentViews.ListView list(@PathVariable long openingId) {
    return service.list(openingId, users.current());
  }

  @PostMapping(path = "/openings/{openingId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("@webade.can('RESULTS401ATTACHMENTSACTION/Save')")
  @Operation(summary = "RESULTS401 Save of a new attachment (4 MB, not empty, virus-scanned)")
  public AttachmentViews.ListView add(
      @PathVariable long openingId,
      @RequestPart("request") AttachmentViews.SaveRequest request,
      @RequestPart(name = "file", required = false) MultipartFile file) {
    return service.save(openingId, null, request, file, users.current());
  }

  @PostMapping(path = "/openings/{openingId}/attachments/{fileId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("@webade.can('RESULTS401ATTACHMENTSACTION/Save')")
  @Operation(summary = "RESULTS401 Save of an existing attachment (description, optionally a replacement file)")
  public AttachmentViews.ListView update(
      @PathVariable long openingId,
      @PathVariable long fileId,
      @RequestPart("request") AttachmentViews.SaveRequest request,
      @RequestPart(name = "file", required = false) MultipartFile file) {
    return service.save(openingId, fileId, request, file, users.current());
  }

  @DeleteMapping("/openings/{openingId}/attachments/{fileId}")
  @PreAuthorize("@webade.can('RESULTS401ATTACHMENTSACTION/Delete')")
  @Operation(summary = "RESULTS401 Delete")
  public AttachmentViews.ListView delete(@PathVariable long openingId, @PathVariable long fileId,
      @RequestBody AttachmentViews.DeleteRequest request) {
    return service.delete(openingId, fileId, request, users.current());
  }

  @GetMapping("/openings/{openingId}/attachments/{fileId}/content")
  @PreAuthorize("@webade.can('RESULTS401ATTACHMENTSACTION/View')")
  @Operation(summary = "RESULTS401 View: streams the file inline under its attachment name")
  public ResponseEntity<InputStreamResource> view(@PathVariable long openingId, @PathVariable long fileId) {
    AttachmentViews.Content c = service.open(openingId, fileId, users.current());
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(c.fileName()))
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.parseMediaType(c.contentType()))
        .body(new InputStreamResource(c.stream()));
  }

  /**
   * Legacy {@code inline; filename=<name>} (Results401AttachmentsAction.java:416),
   * quoted, with an RFC 5987 UTF-8 name when it isn't plain ASCII.
   */
  public static String contentDisposition(String fileName) {
    String name = fileName == null || fileName.isEmpty() ? "attachment" : fileName;
    return (StandardCharsets.US_ASCII.newEncoder().canEncode(name)
        ? ContentDisposition.inline().filename(name)
        : ContentDisposition.inline().filename(name, StandardCharsets.UTF_8)).build().toString();
  }
}
