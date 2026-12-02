package ca.bc.gov.nrs.results.api.opening.activity.list;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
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

/** RESULTS315 gates: list / summary by the entry action, Delete by its legacy button action. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class ActivitiesControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Act315Service service;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final Act315List DATA = new Act315List(42L, Act315Sort.COMPLETION_DATE, "No", "", "", 0, "N",
      List.of(new Act315Row("Y", 9L, "DN", "L", "CC", "", "2020-01-01", "2020-02-01", "", "12.5", "", "", "N", "N",
          3L)));

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.list(anyLong(), any(), any())).thenReturn(DATA);
    when(service.summary(anyLong(), anyLong(), any())).thenReturn(new Act315Summary(9L, 42L, "DN", "Y"));
    when(service.remove(anyLong(), anyLong(), any(), any())).thenReturn(DATA);
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyMayListWithASortAndResolve() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/activities?sort=DISTURBANCE_DATE").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rows[0].activityTreatmentUnitId").value(9))
        .andExpect(jsonPath("$.rows[0].revisionCount").value(3));
    verify(service).list(eq(42L), eq(Act315Sort.DISTURBANCE_DATE), eq(USER));
    mvc.perform(get("/api/v1/results/openings/42/activities/9/summary").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.silvBaseCode").value("DN"));
  }

  @Test
  void viewOnlyAndReportingMayNotDelete() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(delete("/api/v1/results/openings/42/activities/9").with(roles(role))
              .contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void projectRolesMayNotList() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/activities").with(roles("RESULTS_PROJECT_UPDATE")))
        .andExpect(status().isForbidden());
  }

  @Test
  void updateRoleMayDelete() throws Exception {
    mvc.perform(delete("/api/v1/results/openings/42/activities/9").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":3}"))
        .andExpect(status().isOk());
    verify(service).remove(eq(42L), eq(9L), eq(new Act315DeleteRequest(null, 3L)), eq(USER));
  }

  @Test
  void ruleFailuresAre422WithTheLegacyText() throws Exception {
    when(service.remove(anyLong(), anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.record.invalidDelete")));
    mvc.perform(delete("/api/v1/results/openings/42/activities/9").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":3}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message")
            .value("Cannot delete a DN activity if it has a Forest Cover and is the only activity."));
  }
}
