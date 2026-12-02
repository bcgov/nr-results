package ca.bc.gov.nrs.results.api.search.standards;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Entry to RESULTS501 follows the legacy WebADE grants (RESULTS501STDSSRCHACTION: VIEW, RPT, UPD, DECL, APPR, ADMIN). */
@SpringBootTest
@AutoConfigureMockMvc
class StandardsSearchControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  StandardsSearchService service;

  private static org.springframework.test.web.servlet.request.RequestPostProcessor role(String r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyAndReportingMayEnter() throws Exception {
    mvc.perform(get("/api/v1/results/standards-search/defaults").with(role("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/results/standards-search/defaults").with(role("RESULTS_REPORTING")))
        .andExpect(status().isOk());
  }

  @Test
  void previewAndProjectRolesMayNot() throws Exception {
    for (String r : List.of("RESULTS_PREVIEW", "RESULTS_PROJECT_VIEW", "RESULTS_PROJECT_UPDATE")) {
      mvc.perform(get("/api/v1/results/standards-search/defaults").with(role(r)))
          .andExpect(status().isForbidden());
      mvc.perform(post("/api/v1/results/standards-search").with(role(r))
              .contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void updateMaySearch() throws Exception {
    mvc.perform(post("/api/v1/results/standards-search").with(role("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"standardsRegimeId\":\"1\"}"))
        .andExpect(status().isOk());
  }
}
