package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.search.bgc.BgcSearchRow;
import ca.bc.gov.nrs.results.api.search.bgc.BgcSearchService;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * SIL52 BGC Zone/Sub Zone Search (menu screen and the {@code searchBgc} lookup
 * of 110/311/312/501/505/530). Legacy WebADE action SIL52BGCSEARCHACTION.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "BGC search", description = "SIL52 BGC Zone/Sub Zone Search")
public class BgcSearchController {

  private final BgcSearchService service;

  public BgcSearchController(BgcSearchService service) {
    this.service = service;
  }

  @PostMapping("/bgc-search")
  @PreAuthorize("@webade.can('SIL52BGCSEARCHACTION')")
  @Operation(summary = "Search current BGC zones / site series; 50 per page")
  public PagedResult<BgcSearchRow> search(@RequestBody BecFields request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page);
  }
}
