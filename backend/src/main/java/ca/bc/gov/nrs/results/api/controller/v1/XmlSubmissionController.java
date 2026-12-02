package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.security.ResultsAuthorities;
import ca.bc.gov.nrs.results.api.xml.XmlSubmissionQueryService;
import ca.bc.gov.nrs.results.api.xml.XmlSubmissionUploadService;
import ca.bc.gov.nrs.results.api.xml.XmlSubmissionViews;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.core.io.InputStreamResource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * XML submission (ESF replacement, docs/xml-submission.md): upload, list, detail with the per-opening outcome, and
 * the original file. Legacy had no WebADE action for these (ESF gated them); the gate is the data-entry role
 * (RESULTS_UPDATE and above), as the {@code /submission/xml} menu entry. Processing is asynchronous: the upload
 * answers 202 with the new submission in status SUB.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/xml-submissions")
@Tag(name = "XML submissions", description = "ESF replacement: RESULTS XML/GML uploads")
public class XmlSubmissionController {

  private final XmlSubmissionUploadService uploads;
  private final XmlSubmissionQueryService queries;

  public XmlSubmissionController(XmlSubmissionUploadService uploads, XmlSubmissionQueryService queries) {
    this.uploads = uploads;
    this.queries = queries;
  }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize(ResultsAuthorities.UPDATE)
  @Operation(summary = "Upload an XML submission (100 MB, virus-scanned, XSD-validated); processed in the background")
  public ResponseEntity<XmlSubmissionViews.Summary> upload(
      @RequestPart(name = "file", required = false) MultipartFile file,
      @RequestParam(name = "validationOnly", defaultValue = "false") boolean validationOnly) {
    var who = uploads.currentSubmitter();
    return ResponseEntity.status(HttpStatus.ACCEPTED)
        .body(XmlSubmissionViews.Summary.of(uploads.upload(file, validationOnly, who)));
  }

  @GetMapping
  @PreAuthorize(ResultsAuthorities.UPDATE)
  @Operation(summary = "My submissions (all for ministry administrators), newest first")
  public XmlSubmissionViews.ListView list(
      @RequestParam(name = "status", required = false) String status,
      @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
      @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
    return queries.list(status, from, to, uploads.currentSubmitter());
  }

  @GetMapping("/{submissionId}")
  @PreAuthorize(ResultsAuthorities.UPDATE)
  @Operation(summary = "A submission with its outcome (per-opening result and messages)")
  public XmlSubmissionViews.Detail detail(@PathVariable long submissionId) {
    return queries.detail(submissionId, uploads.currentSubmitter());
  }

  @GetMapping("/{submissionId}/file")
  @PreAuthorize(ResultsAuthorities.UPDATE)
  @Operation(summary = "The original uploaded file (attachment download)")
  public ResponseEntity<InputStreamResource> file(@PathVariable long submissionId) {
    XmlSubmissionQueryService.Download d = queries.original(submissionId, uploads.currentSubmitter());
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(d.fileName(), StandardCharsets.UTF_8).build().toString())
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .body(new InputStreamResource(d.content()));
  }
}
