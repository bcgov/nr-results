package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.maps.Map335Service;
import ca.bc.gov.nrs.results.api.maps.Map336Service;
import ca.bc.gov.nrs.results.api.maps.Map337Service;
import ca.bc.gov.nrs.results.api.maps.Map342Service;
import ca.bc.gov.nrs.results.api.maps.MapGeoView;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS335 / 336 / 337 / 342 map screens as live web maps (USER DECISION Q12; docs/maps.md).
 * Read-only; each map keeps its legacy entry action (VIEW, RPT, UPD, DECL, APPR, ADMIN).
 */
@RestController
@RequestMapping(URL.BASE_URL + "/maps")
@Tag(name = "Maps", description = "RESULTS335 / 336 / 337 / 342 live opening maps (GeoJSON in WGS84)")
public class MapGeoController {

  private final Map335Service sitePlan;
  private final Map336Service forestCover;
  private final Map337Service activity;
  private final Map342Service overlay;
  private final UserContextService users;

  public MapGeoController(Map335Service sitePlan, Map336Service forestCover, Map337Service activity,
      Map342Service overlay, UserContextService users) {
    this.sitePlan = sitePlan;
    this.forestCover = forestCover;
    this.activity = activity;
    this.overlay = overlay;
    this.users = users;
  }

  @GetMapping("/site-plan/{openingId}")
  @PreAuthorize("@webade.can('" + Map335Service.SCREEN + "')")
  @Operation(summary = "RESULTS335 Site Plan Map: header, standards units, opening and SU geometry")
  public MapGeoView sitePlan(@PathVariable long openingId) {
    return sitePlan.get(openingId, users.current());
  }

  @GetMapping("/forest-cover/{openingId}")
  @PreAuthorize("@webade.can('" + Map336Service.SCREEN + "')")
  @Operation(summary = "RESULTS336 Forest Cover Map: current, or the land status day's (archived) forest cover")
  public MapGeoView forestCover(@PathVariable long openingId,
      @RequestParam(required = false) String landStatusDate) {
    return forestCover.get(openingId, landStatusDate, users.current());
  }

  @GetMapping("/activity/{openingId}/{atuId}")
  @PreAuthorize("@webade.can('" + Map337Service.SCREEN + "')")
  @Operation(summary = "RESULTS337 Activity Map: header and the activity treatment unit's geometry")
  public MapGeoView activity(@PathVariable long openingId, @PathVariable long atuId) {
    return activity.get(openingId, atuId, users.current());
  }

  @GetMapping("/overlay/{openingId}")
  @PreAuthorize("@webade.can('" + Map342Service.SCREEN + "')")
  @Operation(summary = "RESULTS342 Site Plan And Forest Cover Overlay: the site plan over the current forest cover")
  public MapGeoView overlay(@PathVariable long openingId) {
    return overlay.get(openingId, users.current());
  }
}
