package ca.bc.gov.nrs.results.api.search.opening;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Entry to SIL56 follows the legacy WebADE grants. */
@SpringBootTest
@AutoConfigureMockMvc
class OpeningSearchControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  OpeningSearchService service;

  @Test
  void viewOnlyMayEnter() throws Exception {
    mvc.perform(get("/api/v1/results/opening-search/defaults")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_VIEW_ONLY")))))
        .andExpect(status().isOk());
  }

  @Test
  void previewAloneMayNot() throws Exception {
    mvc.perform(get("/api/v1/results/opening-search/defaults")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_PREVIEW")))))
        .andExpect(status().isForbidden());
  }

  @Test
  void searchAcceptsCustomPageSizeAndSortParams() throws Exception {
    when(service.search(any(), eq(1), eq(20), any()))
        .thenReturn(new OpeningSearchResponse(List.of(), 1, 20, 0L, "", List.of()));

    mvc.perform(post("/api/v1/results/opening-search?page=1&size=20")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_VIEW_ONLY"))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"openingId":"42","sortField":"openingId","sortDir":"DESC"}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.size").value(20));

    ArgumentCaptor<OpeningSearchRequest> req = ArgumentCaptor.forClass(OpeningSearchRequest.class);
    verify(service).search(req.capture(), eq(1), eq(20), any());
    org.assertj.core.api.Assertions.assertThat(req.getValue().sortField()).isEqualTo("openingId");
    org.assertj.core.api.Assertions.assertThat(req.getValue().sortDir()).isEqualTo("DESC");
  }

  @Test
  void searchDefaultsSizeToFiftyWhenOmitted() throws Exception {
    when(service.search(any(), eq(0), eq(50), any()))
        .thenReturn(new OpeningSearchResponse(List.of(), 0, 50, 0L, "", List.of()));

    mvc.perform(post("/api/v1/results/opening-search")
            .with(jwt().jwt(j -> j.claim("client_roles", List.of("RESULTS_VIEW_ONLY"))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"openingId":"42"}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(50));
  }
}
