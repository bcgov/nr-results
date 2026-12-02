package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt530DeleteRequest;
import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt530List;
import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt530SaveRequest;
import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt530Service;
import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt531CopyService;
import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt531Details;
import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt531Requests;
import ca.bc.gov.nrs.results.api.admin.treatmentregime.Trt531Service;
import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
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
 * RESULTS530 Treatment Regime List and RESULTS531 Treatment Regime Details (legacy
 * {@code /results530TreatmentRegimeAction}, {@code /results531TreatmentRegimeDetailsAction}). Each endpoint needs
 * the legacy button action and the WebADE DB action its package call needed ({@code RESULTS_530_TREATMENT_REGIME.*},
 * {@code RESULTS_531_TRMT_REG_ACT.*}): e.g. RESULTS_REPORTING holds {@code RESULTS530.../Delete} but not
 * {@code RESULTS_530_TREATMENT_REGIME.REMOVE}, so its legacy delete failed on the DB action. Update, Cancel and
 * Details (530) and Update / Cancel (531) only moved data on screen: UI only.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Treatment regimes", description = "RESULTS530/531: treatment regimes and copying one to an opening")
public class TreatmentRegimeController {

  static final String A530 = "RESULTS530TREATMENTREGIMEACTION";
  static final String A531 = "RESULTS531TREATMENTREGIMEDETAILSACTION";

  private final Trt530Service regimes;
  private final Trt531Service details;
  private final Trt531CopyService copies;
  private final UserContextService users;

  public TreatmentRegimeController(Trt530Service regimes, Trt531Service details, Trt531CopyService copies,
      UserContextService users) {
    this.regimes = regimes;
    this.details = details;
    this.copies = copies;
    this.users = users;
  }

  private static boolean systemAdmin() {
    return RequestUtil.getCanonicalRoles().contains(ResultsRoles.SYSTEM_ADMIN);
  }

  @GetMapping("/treatment-regimes")
  @PreAuthorize("@webade.can('RESULTS530TREATMENTREGIMEACTION')"
      + " and @webade.can('RESULTS_530_TREATMENT_REGIME.GET')")
  @Operation(summary = "RESULTS530 list for an org unit (Go, or screen entry with a default org unit)")
  public Trt530List list(@RequestParam(required = false) Long orgUnitNo) {
    return regimes.list(orgUnitNo, users.current(), systemAdmin());
  }

  @PostMapping("/treatment-regimes")
  @PreAuthorize("@webade.can('RESULTS530TREATMENTREGIMEACTION/Save')"
      + " and @webade.can('RESULTS_530_TREATMENT_REGIME.SAVE')")
  @Operation(summary = "RESULTS530 Save: add a regime, or change the one loaded by Update")
  public Trt530List save(@RequestBody Trt530SaveRequest request) {
    return regimes.save(request, users.current(), systemAdmin());
  }

  @PostMapping("/treatment-regimes/{regimeId}/delete")
  @PreAuthorize("@webade.can('RESULTS530TREATMENTREGIMEACTION/Delete')"
      + " and @webade.can('RESULTS_530_TREATMENT_REGIME.REMOVE')")
  @Operation(summary = "RESULTS530 row Delete (refused while the regime has activities); returns the fresh list")
  public Trt530List delete(@PathVariable long regimeId, @RequestBody(required = false) Trt530DeleteRequest request) {
    boolean sa = systemAdmin();
    long org = regimes.delete(regimeId, request, users.current(), sa);
    return regimes.list(org, users.current(), sa);
  }

  @GetMapping("/treatment-regimes/{regimeId}")
  @PreAuthorize("@webade.can('RESULTS531TREATMENTREGIMEDETAILSACTION')"
      + " and @webade.can('RESULTS_531_TRMT_REG_ACT.GET')")
  @Operation(summary = "RESULTS531 header and activities; with openingId (copy mode) the disturbance and planned dates")
  public Trt531Details details(@PathVariable long regimeId, @RequestParam(required = false) Long openingId,
      @RequestParam(required = false) String overrideActivationDate) {
    return details.details(regimeId, openingId, overrideActivationDate, users.current(), systemAdmin());
  }

  @PostMapping("/treatment-regimes/{regimeId}/recalculate")
  @PreAuthorize("@webade.can('RESULTS531TREATMENTREGIMEDETAILSACTION/Date')"
      + " and @webade.can('RESULTS_531_TRMT_REG_ACT.GET')")
  @Operation(summary = "RESULTS531 Recalculate Plan. Date (copy mode)")
  public Trt531Details recalculate(@PathVariable long regimeId, @RequestBody Trt531Requests.Recalculate request) {
    return details.recalculate(regimeId, request, users.current(), systemAdmin());
  }

  @PostMapping("/treatment-regimes/{regimeId}/details-delete")
  @PreAuthorize("@webade.can('RESULTS531TREATMENTREGIMEDETAILSACTION/Delete')"
      + " and @webade.can('RESULTS_530_TREATMENT_REGIME.REMOVE')")
  @Operation(summary = "RESULTS531 header Delete of the regime (legacy forward back to RESULTS530)")
  public Trt530List deleteFromDetails(@PathVariable long regimeId,
      @RequestBody(required = false) Trt530DeleteRequest request) {
    boolean sa = systemAdmin();
    long org = regimes.delete(regimeId, request, users.current(), sa);
    return regimes.list(org, users.current(), sa);
  }

  @PostMapping("/treatment-regimes/{regimeId}/activities")
  @PreAuthorize("@webade.can('RESULTS531TREATMENTREGIMEDETAILSACTION/Save')"
      + " and @webade.can('RESULTS_531_TRMT_REG_ACT.SAVE')")
  @Operation(summary = "RESULTS531 activity Save: add, or change the row loaded by Update")
  public Trt531Details saveActivity(@PathVariable long regimeId,
      @RequestBody Trt531Requests.ActivitySave request) {
    return details.saveActivity(regimeId, request, users.current(), systemAdmin());
  }

  @PostMapping("/treatment-regimes/{regimeId}/activities/{activityId}/delete")
  @PreAuthorize("@webade.can('RESULTS531TREATMENTREGIMEDETAILSACTION/Remove')"
      + " and @webade.can('RESULTS_531_TRMT_REG_ACT.REMOVE_ITEM')")
  @Operation(summary = "RESULTS531 activity row Delete (REMOVE_ITEM)")
  public Trt531Details removeActivity(@PathVariable long regimeId, @PathVariable long activityId,
      @RequestBody(required = false) Trt531Requests.ActivityRemove request) {
    return details.removeActivity(regimeId, activityId, request, users.current(), systemAdmin());
  }

  @PostMapping("/openings/{openingId}/treatment-regime-copy")
  @PreAuthorize("@webade.can('RESULTS531TREATMENTREGIMEDETAILSACTION/Copy')"
      + " and @webade.can('RESULTS_531_TRMT_REG_ACT.COPY')")
  @Operation(summary = "RESULTS531 Copy Regime Activities: the regime's activities become planned activities")
  public Trt531Requests.CopyResult copy(@PathVariable long openingId, @RequestBody Trt531Requests.Copy request) {
    return copies.copy(openingId, request, users.current());
  }
}
