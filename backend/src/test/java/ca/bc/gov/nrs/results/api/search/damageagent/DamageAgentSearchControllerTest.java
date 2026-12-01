package ca.bc.gov.nrs.results.api.search.damageagent;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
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
import org.springframework.test.web.servlet.RequestBuilder;

/** Entry follows the legacy WebADE grants: the six standard roles, not PREV/PVIEW/PUPD. */
@SpringBootTest
@AutoConfigureMockMvc
class DamageAgentSearchControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  DamageAgentSearchService service;

  private static RequestBuilder request(String role) {
    return post("/api/v1/results/damage-agent-search").contentType(MediaType.APPLICATION_JSON).content("{}")
        .with(jwt().jwt(j -> j.claim("client_roles", List.of(role))));
  }

  @Test
  void viewOnlyMayEnter() throws Exception {
    mvc.perform(request("RESULTS_VIEW_ONLY")).andExpect(status().isOk());
  }

  @Test
  void previewAloneMayNot() throws Exception {
    mvc.perform(request("RESULTS_PREVIEW")).andExpect(status().isForbidden());
  }
}
