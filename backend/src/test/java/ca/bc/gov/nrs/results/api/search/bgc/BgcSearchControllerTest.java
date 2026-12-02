package ca.bc.gov.nrs.results.api.search.bgc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** SIL52 follows the legacy WebADE grants for SIL52BGCSEARCHACTION. */
@SpringBootTest
@AutoConfigureMockMvc
class BgcSearchControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  BgcSearchService service;

  @Test
  void viewOnlyMaySearch() throws Exception {
    when(service.search(any(), anyInt())).thenReturn(new PagedResult<>(List.of(), 0, 50, 0, List.of()));
    mvc.perform(post("/api/v1/results/bgc-search").with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"bgcZoneCode\":\"IDF\"}")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_VIEW_ONLY")))))
        .andExpect(status().isOk());
  }

  @Test
  void previewAloneMayNot() throws Exception {
    mvc.perform(post("/api/v1/results/bgc-search").with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{}")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_PREVIEW")))))
        .andExpect(status().isForbidden());
  }
}
