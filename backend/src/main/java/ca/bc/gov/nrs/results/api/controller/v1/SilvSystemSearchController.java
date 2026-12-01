package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.silvsystem.SilvSystemSearchRow;
import ca.bc.gov.nrs.results.api.search.silvsystem.SilvSystemSearchService;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** SIL35 Silviculture System Search (menu screen and RESULTS316 searchSystem lookup). Legacy action SIL35SILVSYSSRCHACTION. */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Silviculture system search", description = "SIL35 Silviculture System Search")
public class SilvSystemSearchController {

  private final SilvSystemSearchService service;

  public SilvSystemSearchController(SilvSystemSearchService service) {
    this.service = service;
  }

  @GetMapping("/silviculture-system-search")
  @PreAuthorize("@webade.can('SIL35SILVSYSSRCHACTION')")
  @Operation(summary = "List silviculture system / variant / cut phase combinations; 50 per page")
  public PagedResult<SilvSystemSearchRow> search(@RequestParam(defaultValue = "0") int page) {
    return service.search(page);
  }
}
