package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311Requests;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311Service;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311Views;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS311 Stocking Standard - Correction / Approved Variation / Minor Amendment / Site Plan Amendment
 * (legacy {@code /results311AppVarAction}). Each endpoint is gated by the WebADE action of its legacy button.
 * Child edits (layers, species, Delete Layer, Convert) also need {@code Save_Su}, the action legacy's button
 * manager checked for them; Delete_Su (granted to VIEW/RPT in the matrix) also needs the UPDATE authority the
 * button manager required ({@code hasAuthority(update)}).
 */
@RestController
@RequestMapping(URL.BASE_URL + "/openings/{openingId}/stocking-standards")
@Tag(name = "Opening stocking standard edit", description = "RESULTS311: correction, variation, minor and site plan amendment")
public class StockingStandardEditController {

  private static final String A = "RESULTS311APPVARACTION";
  private static final String SAVE_SU = "@webade.can('" + A + "/Save_Su')";

  private final Su311Service service;
  private final UserContextService users;

  public StockingStandardEditController(Su311Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/edit")
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "The 311 screen with the opening's first SU (or none)")
  public Su311Views.Screen screen(@PathVariable long openingId, @RequestParam String mode) {
    return service.screen(openingId, null, mode, users.current());
  }

  @GetMapping("/{suId}/edit")
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "The 311 screen for an SU (mode: correction, variation, minor, siteplan or COR/VAR/MIN/SPA)")
  public Su311Views.Screen screenForSu(@PathVariable long openingId, @PathVariable long suId,
      @RequestParam String mode) {
    return service.screen(openingId, suId, mode, users.current());
  }

  @GetMapping("/edit/regimes/{regimeId}")
  @PreAuthorize("@webade.can('" + A + "/searchStandards')")
  @Operation(summary = "A picked standards regime's obligation and offsets (RESULTS501 return)")
  public Su311Views.Regime regime(@PathVariable long openingId, @PathVariable String regimeId) {
    return service.regime(openingId, regimeId, users.current());
  }

  @PostMapping("/edit/su")
  @PreAuthorize("@webade.can('" + A + "/Add_Su') and " + SAVE_SU)
  @Operation(summary = "Add_Su then Save_Su: a new SU")
  public Su311Views.Screen addSu(@PathVariable long openingId, @RequestBody Su311Requests.SaveSu req) {
    return service.addSu(openingId, req, users.current());
  }

  @PutMapping("/{suId}/su")
  @PreAuthorize(SAVE_SU)
  @Operation(summary = "Save_Su: SU header, BEC, regime and obligations")
  public Su311Views.Screen saveSu(@PathVariable long openingId, @PathVariable long suId,
      @RequestBody Su311Requests.SaveSu req) {
    return service.saveSu(openingId, suId, req, users.current());
  }

  @PostMapping("/{suId}/su/delete")
  @PreAuthorize("@webade.can('" + A + "/Delete_Su') and hasRole('RESULTS_UPDATE')")
  @Operation(summary = "Delete_Su")
  public Su311Views.Screen deleteSu(@PathVariable long openingId, @PathVariable long suId,
      @RequestBody Su311Requests.DeleteSu req) {
    return service.deleteSu(openingId, suId, req, users.current());
  }

  @PutMapping("/{suId}/layers/{layerCode}")
  @PreAuthorize("@webade.can('" + A + "/Save Layer') and " + SAVE_SU)
  @Operation(summary = "Save Layer (I, 1, 2, 3, 4)")
  public Su311Views.Screen saveLayer(@PathVariable long openingId, @PathVariable long suId,
      @PathVariable String layerCode, @RequestBody Su311Requests.SaveLayer req) {
    return service.saveLayer(openingId, suId, layerCode, req, users.current());
  }

  @PostMapping("/{suId}/layers/{layerCode}/delete")
  @PreAuthorize("@webade.can('" + A + "/Delete Layer') and " + SAVE_SU)
  @Operation(summary = "Delete Layer (blanks the layer's values)")
  public Su311Views.Screen deleteLayer(@PathVariable long openingId, @PathVariable long suId,
      @PathVariable String layerCode, @RequestBody Su311Requests.DeleteLayer req) {
    return service.deleteLayer(openingId, suId, layerCode, req, users.current());
  }

  @PostMapping("/{suId}/layers/convert")
  @PreAuthorize("@webade.can('" + A + "/' + (#req.direction() == 'SINGLE' ? 'Convert To Single' : 'Convert To Multi'))"
      + " and " + SAVE_SU)
  @Operation(summary = "Convert To Multi / Convert To Single")
  public Su311Views.Screen convertLayers(@PathVariable long openingId, @PathVariable long suId,
      @RequestBody Su311Requests.ConvertLayers req) {
    return service.convertLayers(openingId, suId, req, users.current());
  }

  @PostMapping("/{suId}/copy-layers")
  @PreAuthorize("@webade.can('" + A + "/Copy Layers')")
  @Operation(summary = "Copy Layers: the shown layer into the checked layers")
  public Su311Views.Screen copyLayers(@PathVariable long openingId, @PathVariable long suId,
      @RequestBody Su311Requests.CopyLayers req) {
    return service.copyLayers(openingId, suId, req, users.current());
  }

  @PutMapping("/{suId}/layers/{layerCode}/species/preferred")
  @PreAuthorize("@webade.can('" + A + "/Save Preferred') and " + SAVE_SU)
  @Operation(summary = "Save Preferred species")
  public Su311Views.Screen savePreferred(@PathVariable long openingId, @PathVariable long suId,
      @PathVariable String layerCode, @RequestBody Su311Requests.SaveSpecies req) {
    return service.saveSpecies(openingId, suId, layerCode, true, req, users.current());
  }

  @PutMapping("/{suId}/layers/{layerCode}/species/acceptable")
  @PreAuthorize("@webade.can('" + A + "/Save Acceptable') and " + SAVE_SU)
  @Operation(summary = "Save Acceptable species")
  public Su311Views.Screen saveAcceptable(@PathVariable long openingId, @PathVariable long suId,
      @PathVariable String layerCode, @RequestBody Su311Requests.SaveSpecies req) {
    return service.saveSpecies(openingId, suId, layerCode, false, req, users.current());
  }

  @PostMapping("/{suId}/layers/{layerCode}/species/preferred/delete")
  @PreAuthorize("@webade.can('" + A + "/Delete Preferred') and " + SAVE_SU)
  @Operation(summary = "Delete Preferred species")
  public Su311Views.Screen deletePreferred(@PathVariable long openingId, @PathVariable long suId,
      @PathVariable String layerCode, @RequestBody Su311Requests.DeleteSpecies req) {
    return service.deleteSpecies(openingId, suId, layerCode, true, req, users.current());
  }

  @PostMapping("/{suId}/layers/{layerCode}/species/acceptable/delete")
  @PreAuthorize("@webade.can('" + A + "/Delete Acceptable') and " + SAVE_SU)
  @Operation(summary = "Delete Acceptable species")
  public Su311Views.Screen deleteAcceptable(@PathVariable long openingId, @PathVariable long suId,
      @PathVariable String layerCode, @RequestBody Su311Requests.DeleteSpecies req) {
    return service.deleteSpecies(openingId, suId, layerCode, false, req, users.current());
  }

  @PutMapping("/{suId}/rationale")
  @PreAuthorize("@webade.can('" + A + "/Save Comment')")
  @Operation(summary = "Save Comment: the mode's rationale comment")
  public Su311Views.Screen saveComment(@PathVariable long openingId, @PathVariable long suId,
      @RequestBody Su311Requests.SaveComment req) {
    return service.saveComment(openingId, suId, req, users.current());
  }
}
