package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.standards.Std205ReviewService;
import ca.bc.gov.nrs.results.api.standards.Std205Service;
import ca.bc.gov.nrs.results.api.standards.Std505Requests;
import ca.bc.gov.nrs.results.api.standards.Std505Screen;
import ca.bc.gov.nrs.results.api.standards.Std505Service;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * RESULTS505 Standards Proposal editor (legacy {@code /results505StdsProposalAction}) and the RESULTS205 entry from
 * RESULTS501 (Copy / Save of the dates). Each endpoint needs the legacy screen or button action and the WebADE DB
 * action of the package call legacy made (StandardsDataManager used the procedure name as its connection key; the
 * MAINLINE packages {@code RESULTS_505_SUB_LAYERS / _SUB_SPECIES / RESULTS_COPY_STND_LAYER} ran on the screen's own
 * connection). The {@code StandardsButtonManager} rules are enforced in {@link Std505Service}. "Save Attachment" has
 * no ACTION_LNK row (as on RESULTS108): it is gated by the screen and {@code SAVE_ATTACHMENT}.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/standards-regimes")
@Tag(name = "Standards proposal", description = "RESULTS505: create and maintain standards regimes; RESULTS205 from "
    + "RESULTS501")
public class Std505Controller {

  static final String A505 = "RESULTS505STDSPROPOSALACTION";

  private final Std505Service service;
  private final Std205ReviewService review;
  private final Std205Service std205;
  private final UserContextService users;

  public Std505Controller(Std505Service service, Std205ReviewService review, Std205Service std205,
      UserContextService users) {
    this.service = service;
    this.review = review;
    this.std205 = std205;
    this.users = users;
  }

  private ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller caller() {
    return service.caller(users.current());
  }

  // ── RESULTS505 ───────────────────────────────────────────────────────

  @GetMapping("/editor/new")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION')")
  @Operation(summary = "RESULTS505 new regime (Add New): defaults and button state")
  public Std505Screen newRegime() {
    return service.newScreen(caller());
  }

  @GetMapping("/{regimeId}/editor")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION') and @webade.can('RESULTS_505_STDS_PROPOSAL.GET')")
  @Operation(summary = "RESULTS505 screen (entry, or a layer tab with layer=I|1|2|3|4)")
  public Std505Screen screen(@PathVariable long regimeId, @RequestParam(required = false) String layer) {
    return service.screen(regimeId, layer, caller());
  }

  @PostMapping("/editor")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Save')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SAVE')")
  @Operation(summary = "RESULTS505 Save of a new regime (ADD, status DFT)")
  public Std505Requests.Result create(@RequestBody Std505Requests.Header request) {
    return service.save(null, request, caller());
  }

  @PutMapping("/{regimeId}/editor")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Save')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SAVE')")
  @Operation(summary = "RESULTS505 Save (CHANGE: header, org units, clients)")
  public Std505Requests.Result save(@PathVariable long regimeId, @RequestBody Std505Requests.Header request) {
    return service.save(regimeId, request, caller());
  }

  @PostMapping("/{regimeId}/editor/copy")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Copy')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.COPY')")
  @Operation(summary = "RESULTS505 Copy: a new DFT regime for the user's org unit and client")
  public Std505Requests.CopyResult copy(@PathVariable long regimeId) {
    return service.copy(regimeId, caller());
  }

  @PostMapping("/{regimeId}/editor/submit")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Submit')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SUBMIT')")
  @Operation(summary = "RESULTS505 Submit (DFT to SUB)")
  public Std505Requests.Result submit(@PathVariable long regimeId,
      @RequestBody Std505Requests.Revision request) {
    return service.submit(regimeId, request, caller());
  }

  @PostMapping("/{regimeId}/editor/delete")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Delete')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.REMOVE')")
  @Operation(summary = "RESULTS505 Delete (DFT regime and all its rows)")
  public Std505Requests.Result delete(@PathVariable long regimeId,
      @RequestBody Std505Requests.Revision request) {
    return service.delete(regimeId, request, caller());
  }

  @PostMapping("/{regimeId}/editor/bgc")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Save Bgc')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM')")
  @Operation(summary = "RESULTS505 Save Bgc (add)")
  public Std505Requests.Result addBgc(@PathVariable long regimeId, @RequestBody Std505Requests.Bgc request) {
    return service.saveBgc(regimeId, null, request, caller());
  }

  @PutMapping("/{regimeId}/editor/bgc/{siteSeriesId}")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Save Bgc')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM')")
  @Operation(summary = "RESULTS505 Save Bgc (update)")
  public Std505Requests.Result updateBgc(@PathVariable long regimeId, @PathVariable long siteSeriesId,
      @RequestBody Std505Requests.Bgc request) {
    return service.saveBgc(regimeId, siteSeriesId, request, caller());
  }

  @PostMapping("/{regimeId}/editor/bgc/{siteSeriesId}/delete")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Delete Bgc')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.REMOVE_BGC_ITEM')")
  @Operation(summary = "RESULTS505 Delete Bgc")
  public Std505Requests.Result deleteBgc(@PathVariable long regimeId, @PathVariable long siteSeriesId,
      @RequestBody Std505Requests.ChildRevision request) {
    return service.deleteBgc(regimeId, siteSeriesId, request, caller());
  }

  @PostMapping(path = "/{regimeId}/editor/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT')")
  @Operation(summary = "RESULTS505 Save Attachment (new; at most 5, virus-scanned)")
  public Std505Requests.Result addAttachment(@PathVariable long regimeId,
      @RequestPart("request") Std505Requests.Attachment request,
      @RequestPart(name = "file", required = false) MultipartFile file) {
    return service.saveAttachment(regimeId, null, request, file, caller());
  }

  @PostMapping(path = "/{regimeId}/editor/attachments/{attachId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT')")
  @Operation(summary = "RESULTS505 Save Attachment (update; optional replacement file)")
  public Std505Requests.Result updateAttachment(@PathVariable long regimeId, @PathVariable long attachId,
      @RequestPart("request") Std505Requests.Attachment request,
      @RequestPart(name = "file", required = false) MultipartFile file) {
    return service.saveAttachment(regimeId, attachId, request, file, caller());
  }

  @PostMapping("/{regimeId}/editor/attachments/{attachId}/delete")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Delete Attachment')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.REMOVE_ATTACHMENT')")
  @Operation(summary = "RESULTS505 Delete Attachment")
  public Std505Requests.Result deleteAttachment(@PathVariable long regimeId, @PathVariable long attachId,
      @RequestBody Std505Requests.ChildRevision request) {
    return service.deleteAttachment(regimeId, attachId, request, caller());
  }

  @GetMapping("/{regimeId}/editor/attachments/{attachId}/content")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/View')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.GET')")
  @Operation(summary = "RESULTS505 attachment View: downloads the file under its attachment name")
  public ResponseEntity<InputStreamResource> attachment(@PathVariable long regimeId, @PathVariable long attachId) {
    Std205Service.Content c = std205.attachment(regimeId, attachId);
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, Std205Controller.contentDisposition(c.fileName()))
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.parseMediaType(c.contentType()))
        .body(new InputStreamResource(c.stream()));
  }

  @PutMapping("/{regimeId}/editor/layers/{code}")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Save Layer')")
  @Operation(summary = "RESULTS505 Save Layer (RESULTS_505_SUB_LAYERS SAVE)")
  public Std505Requests.Result saveLayer(@PathVariable long regimeId, @PathVariable String code,
      @RequestBody Std505Requests.Layer request) {
    return service.saveLayer(regimeId, code, request, caller());
  }

  @PostMapping("/{regimeId}/editor/layers/{code}/delete")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Delete Layer')")
  @Operation(summary = "RESULTS505 Delete Layer (no species may remain)")
  public Std505Requests.Result deleteLayer(@PathVariable long regimeId, @PathVariable String code,
      @RequestBody Std505Requests.ChildRevision request) {
    return service.deleteLayer(regimeId, code, request, caller());
  }

  @PostMapping("/{regimeId}/editor/layers/convert")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Convert To Multi')"
      + " or @webade.can('RESULTS505STDSPROPOSALACTION/Convert To Single')")
  @Operation(summary = "RESULTS505 Convert To Multi-Layer / Convert To Single Layer")
  public Std505Requests.Result convertLayers(@PathVariable long regimeId,
      @RequestBody Std505Requests.Revision request) {
    return service.convertLayers(regimeId, request, caller());
  }

  @PostMapping("/{regimeId}/editor/layers/{code}/copy")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Copy Layers')")
  @Operation(summary = "RESULTS505 Copy Layers: the shown layer into the checked empty layers")
  public Std505Requests.Result copyLayers(@PathVariable long regimeId, @PathVariable String code,
      @RequestBody Std505Requests.CopyLayers request) {
    return service.copyLayers(regimeId, code, request, caller());
  }

  @PutMapping("/{regimeId}/editor/layers/{code}/species/preferred")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Save Preferred')")
  @Operation(summary = "RESULTS505 Save Preferred (add or update)")
  public Std505Requests.Result savePreferred(@PathVariable long regimeId, @PathVariable String code,
      @RequestBody Std505Requests.Species request) {
    return service.saveSpecies(regimeId, code, true, request, caller());
  }

  @PutMapping("/{regimeId}/editor/layers/{code}/species/acceptable")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Save Acceptable')")
  @Operation(summary = "RESULTS505 Save Acceptable (add or update)")
  public Std505Requests.Result saveAcceptable(@PathVariable long regimeId, @PathVariable String code,
      @RequestBody Std505Requests.Species request) {
    return service.saveSpecies(regimeId, code, false, request, caller());
  }

  @PostMapping("/{regimeId}/editor/layers/{code}/species/preferred/{species}/delete")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Delete Preferred')")
  @Operation(summary = "RESULTS505 Delete Preferred")
  public Std505Requests.Result deletePreferred(@PathVariable long regimeId, @PathVariable String code,
      @PathVariable String species, @RequestBody Std505Requests.ChildRevision request) {
    return service.deleteSpecies(regimeId, code, true, species, request, caller());
  }

  @PostMapping("/{regimeId}/editor/layers/{code}/species/acceptable/{species}/delete")
  @PreAuthorize("@webade.can('RESULTS505STDSPROPOSALACTION/Delete Acceptable')")
  @Operation(summary = "RESULTS505 Delete Acceptable")
  public Std505Requests.Result deleteAcceptable(@PathVariable long regimeId, @PathVariable String code,
      @PathVariable String species, @RequestBody Std505Requests.ChildRevision request) {
    return service.deleteSpecies(regimeId, code, false, species, request, caller());
  }

  // ── RESULTS205 from RESULTS501 ───────────────────────────────────────

  @GetMapping("/{regimeId}/review")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION') and @webade.can('RESULTS_505_STDS_PROPOSAL.GET')")
  @Operation(summary = "RESULTS205 from RESULTS501: read-only regime with Add New / Edit / Copy / Save")
  public Std205ReviewService.Screen review(@PathVariable long regimeId,
      @RequestParam(required = false) String layer) {
    return review.screen(regimeId, layer, caller());
  }

  @PutMapping("/{regimeId}/review/dates")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION/Save')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.SAVE')")
  @Operation(summary = "RESULTS205 Save of the Effective / Expiry dates (from RESULTS501)")
  public Std205ReviewService.Result reviewSave(@PathVariable long regimeId,
      @RequestBody Std505Requests.Dates request) {
    return review.save(regimeId, request, caller());
  }

  @PostMapping("/{regimeId}/review/copy")
  @PreAuthorize("@webade.can('RESULTS205STDSPROPOSALACTION/Copy')"
      + " and @webade.can('RESULTS_505_STDS_PROPOSAL.COPY')")
  @Operation(summary = "RESULTS205 Copy (from RESULTS501): the copy opens on RESULTS505")
  public Std505Requests.CopyResult reviewCopy(@PathVariable long regimeId) {
    return review.copy(regimeId, caller());
  }
}
