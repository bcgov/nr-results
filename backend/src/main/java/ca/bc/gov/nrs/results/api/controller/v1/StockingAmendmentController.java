package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.CopyLayersRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.DiscardRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.LayerRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.LayerSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.RationaleSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.RegimeDefaults;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Screen;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SpeciesDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SpeciesSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.WriteResult;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Service;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS312 Stocking Standard Amendment Request (legacy
 * {@code /results312SsAmendRqstAction}): the opening's major amendment
 * ({@code *_AMD} tables) while it is AMD/SUB. Each endpoint is gated by the
 * legacy WebADE action of its button. Add_Su, Update/Cancel Preferred and
 * Acceptable, Cancel Layer, Back and History never changed data and are UI
 * only (gated there). Tab and pager clicks re-read with {@link #get}, gated by
 * the screen action (legacy also checked {@code TabLayerN} / paging, which
 * VIEW_ONLY lacks; the UI applies them).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening stocking amendment", description = "RESULTS312: stocking standard amendment request")
public class StockingAmendmentController {

  static final String SCREEN = "RESULTS312SSAMENDRQSTACTION";

  private final Amd312Service service;
  private final UserContextService users;

  public StockingAmendmentController(Amd312Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/stocking-amendment")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION')")
  @Operation(summary = "The amendment (RESULTS_312_SS_AMEND_RQST GET + layer/species GETs + approved values)")
  public Screen get(@PathVariable long openingId, @RequestParam(required = false) Long suId,
      @RequestParam(required = false) String layer) {
    return service.get(openingId, suId, layer, users.current());
  }

  @GetMapping("/openings/{openingId}/stocking-amendment/regime-defaults/{regimeId}")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/searchStandards')")
  @Operation(summary = "Regime obligation, offsets and additional standards copied when a Standards ID is picked")
  public RegimeDefaults regimeDefaults(@PathVariable long openingId, @PathVariable long regimeId) {
    return service.regimeDefaults(openingId, regimeId, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/su")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Save_Su')")
  @Operation(summary = "Save an amended SU (MAINLINE SAVE_SU); no id adds one")
  public WriteResult saveSu(@PathVariable long openingId, @RequestBody SuSaveRequest request) {
    return service.saveSu(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/su/delete")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Delete_Su')")
  @Operation(summary = "Remove an SU from the amendment (MAINLINE REMOVE_SU)")
  public WriteResult deleteSu(@PathVariable long openingId, @RequestBody SuDeleteRequest request) {
    return service.deleteSu(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/rationale")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Save')")
  @Operation(summary = "Save the amendment rationale (MAINLINE SAVE)")
  public WriteResult saveRationale(@PathVariable long openingId, @RequestBody RationaleSaveRequest request) {
    return service.saveRationale(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/layer")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Save Layer')")
  @Operation(summary = "Save an amended layer (RESULTS_312_SUB_LAYERS_AMD SAVE)")
  public WriteResult saveLayer(@PathVariable long openingId, @RequestBody LayerSaveRequest request) {
    return service.saveLayer(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/layer/delete")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Delete Layer')")
  @Operation(summary = "Blank an amended layer (RESULTS_312_SUB_LAYERS_AMD REMOVE)")
  public WriteResult deleteLayer(@PathVariable long openingId, @RequestBody LayerRequest request) {
    return service.deleteLayer(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/layer/convert-to-multi")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Convert To Multi')")
  @Operation(summary = "Convert To Multi Layer (RESULTS_STOCKING_LAYER_AMD.CONVERT_LAYERS)")
  public WriteResult convertToMulti(@PathVariable long openingId, @RequestBody LayerRequest request) {
    return service.convertLayers(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/layer/convert-to-single")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Convert To Single')")
  @Operation(summary = "Convert To Single Layer (RESULTS_STOCKING_LAYER_AMD.CONVERT_LAYERS)")
  public WriteResult convertToSingle(@PathVariable long openingId, @RequestBody LayerRequest request) {
    return service.convertLayers(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/layer/copy")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Copy Layers')")
  @Operation(summary = "Copy the shown layer into other layers (RESULTS_COPY_STND_LAYER 'RESULTS312')")
  public WriteResult copyLayers(@PathVariable long openingId, @RequestBody CopyLayersRequest request) {
    return service.copyLayers(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/species/preferred")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Save Preferred')")
  @Operation(summary = "Save a preferred species (RESULTS_312_SUB_SPECIES_AMD SAVE, 'Y')")
  public WriteResult savePreferred(@PathVariable long openingId, @RequestBody SpeciesSaveRequest request) {
    return service.saveSpecies(openingId, true, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/species/acceptable")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Save Acceptable')")
  @Operation(summary = "Save an acceptable species (RESULTS_312_SUB_SPECIES_AMD SAVE, 'N')")
  public WriteResult saveAcceptable(@PathVariable long openingId, @RequestBody SpeciesSaveRequest request) {
    return service.saveSpecies(openingId, false, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/species/preferred/delete")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Delete Preferred')")
  @Operation(summary = "Delete a preferred species (RESULTS_312_SUB_SPECIES_AMD REMOVE)")
  public WriteResult deletePreferred(@PathVariable long openingId, @RequestBody SpeciesDeleteRequest request) {
    return service.deleteSpecies(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/species/acceptable/delete")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Delete Acceptable')")
  @Operation(summary = "Delete an acceptable species (RESULTS_312_SUB_SPECIES_AMD REMOVE)")
  public WriteResult deleteAcceptable(@PathVariable long openingId, @RequestBody SpeciesDeleteRequest request) {
    return service.deleteSpecies(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-amendment/discard")
  @PreAuthorize("@webade.can('RESULTS312SSAMENDRQSTACTION/Delete Amendment')")
  @Operation(summary = "Delete Amendment Request: discard the *_AMD copy and return the opening to APP (MAINLINE REMOVE)")
  public WriteResult discard(@PathVariable long openingId, @RequestBody DiscardRequest request) {
    return service.discard(openingId, request, users.current());
  }
}
