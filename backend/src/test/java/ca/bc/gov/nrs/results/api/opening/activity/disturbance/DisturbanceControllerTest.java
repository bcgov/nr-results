package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS316 gates: reads by the screen action, Save / Delete by their legacy button actions. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class DisturbanceControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Dist316Service service;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final Dist316Screen DATA = new Dist316Screen(9L, "", "DN", "DN - Denudation", "", "", "", "", "",
      "", "", "2020-01-01", "", "12.5", "Y", "B", "N", "N", "N", 5L, 3L, 1, "N", false);

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.get(anyLong(), anyLong(), any())).thenReturn(DATA);
    when(service.newDisturbance(anyLong(), any())).thenReturn(DATA);
    when(service.save(anyLong(), any(), any(), any())).thenReturn(DATA);
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyMayReadBothTheNewAndAnExistingDisturbance() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/disturbances/new").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk());
    verify(service).newDisturbance(42L, USER);
    mvc.perform(get("/api/v1/results/openings/42/disturbances/9").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.revisionCount").value(5));
  }

  @Test
  void viewOnlyAndReportingMayNotSaveOrDelete() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(post("/api/v1/results/openings/42/disturbances").with(roles(role))
              .contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
      mvc.perform(put("/api/v1/results/openings/42/disturbances/9").with(roles(role))
              .contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
      mvc.perform(delete("/api/v1/results/openings/42/disturbances/9").with(roles(role))
              .contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void updateRoleMayAddChangeAndDelete() throws Exception {
    mvc.perform(post("/api/v1/results/openings/42/disturbances").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"disturbanceCode\":\"B\"}"))
        .andExpect(status().isOk());
    verify(service).save(eq(42L), isNull(), any(), eq(USER));
    mvc.perform(put("/api/v1/results/openings/42/disturbances/9").with(roles("RESULTS_APPROVAL"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":5}"))
        .andExpect(status().isOk());
    verify(service).save(eq(42L), eq(9L), any(), eq(USER));
    mvc.perform(delete("/api/v1/results/openings/42/disturbances/9").with(roles("RESULTS_DECLARATION"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":5,\"openingRevisionCount\":3}"))
        .andExpect(status().isNoContent());
    verify(service).remove(eq(42L), eq(9L), eq(new Dist316DeleteRequest(null, 5L, 3L)), eq(USER));
  }

  @Test
  void projectRolesMayNotRead() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/disturbances/9").with(roles("RESULTS_PROJECT_VIEW")))
        .andExpect(status().isForbidden());
  }
}
