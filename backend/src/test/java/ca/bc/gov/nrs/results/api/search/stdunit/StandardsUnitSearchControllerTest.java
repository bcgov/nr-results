package ca.bc.gov.nrs.results.api.search.stdunit;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Entry to RESULTS110 follows the legacy WebADE grants for RESULTS110STDUNITSRCHACTION. */
@SpringBootTest
@AutoConfigureMockMvc
class StandardsUnitSearchControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  StandardsUnitSearchService service;

  @Test
  void viewOnlyMayEnter() throws Exception {
    mvc.perform(get("/api/v1/results/standards-unit-search/defaults")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_VIEW_ONLY")))))
        .andExpect(status().isOk());
  }

  @Test
  void previewAloneMayNot() throws Exception {
    mvc.perform(get("/api/v1/results/standards-unit-search/defaults")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_PREVIEW")))))
        .andExpect(status().isForbidden());
  }
}
