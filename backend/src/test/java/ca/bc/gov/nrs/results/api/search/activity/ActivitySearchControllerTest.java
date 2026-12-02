package ca.bc.gov.nrs.results.api.search.activity;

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

/** Entry to RESULTS105 follows the legacy WebADE grants (RESULTS105ACTIVITYSEARCHACTION). */
@SpringBootTest
@AutoConfigureMockMvc
class ActivitySearchControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  ActivitySearchService service;

  @Test
  void viewOnlyMayEnter() throws Exception {
    mvc.perform(get("/api/v1/results/activity-search/defaults")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_VIEW_ONLY")))))
        .andExpect(status().isOk());
  }

  @Test
  void previewAloneMayNot() throws Exception {
    mvc.perform(get("/api/v1/results/activity-search/defaults")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_PREVIEW")))))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/activity-search").contentType(MediaType.APPLICATION_JSON).content("{}")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_PREVIEW")))))
        .andExpect(status().isForbidden());
  }
}
