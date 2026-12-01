package ca.bc.gov.nrs.results.api.opening.tenure;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/** RESULTS305 gates: list by the entry action, Save / Delete by their legacy button actions. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class MultiTenureControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  MultiTenureService service;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final MultiTenure DATA = new MultiTenure(42L, List.of(
      new TenureRow(9L, "A12345", "", "B1", "TM1", "12.5", "10.0", "Yes", "42", 3L, "A12345", "", "HB")));

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.get(anyLong(), any())).thenReturn(DATA);
    when(service.save(anyLong(), any(), any())).thenReturn(DATA);
    when(service.remove(anyLong(), anyLong(), any(), any())).thenReturn(DATA);
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyMayListTheTenures() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/tenures").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rows[0].cutBlockOpenAdminId").value(9))
        .andExpect(jsonPath("$.rows[0].openingPrimeLicenceInd").value("Yes"))
        .andExpect(jsonPath("$.rows[0].revisionCount").value(3));
  }

  @Test
  void viewOnlyAndReportingMayNotSaveOrDelete() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(post("/api/v1/results/openings/42/tenures").with(roles(role))
              .contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
      mvc.perform(post("/api/v1/results/openings/42/tenures/9/delete").with(roles(role))
              .contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void projectRolesMayNotEvenList() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/tenures").with(roles("RESULTS_PROJECT_UPDATE")))
        .andExpect(status().isForbidden());
  }

  @Test
  void updateRoleMaySaveAndDelete() throws Exception {
    mvc.perform(post("/api/v1/results/openings/42/tenures").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"forestFileId\":\"A12345\",\"cutBlockId\":\"B1\",\"primeLicenceInd\":\"No\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openingId").value(42));
    mvc.perform(post("/api/v1/results/openings/42/tenures/9/delete").with(roles("RESULTS_DECLARATION"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"revisionCount\":3,\"forestFileId\":\"A12345\",\"primeLicenceInd\":\"No\"}"))
        .andExpect(status().isOk());
    verify(service).remove(eq(42L), eq(9L), any(), eq(USER));
  }

  @Test
  void ruleFailuresComeBackAs422WithTheLegacyText() throws Exception {
    when(service.save(anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.record.tenureOpening")));
    mvc.perform(post("/api/v1/results/openings/42/tenures").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"forestFileId\":\"A1\"}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message").value("Tenure is already associated with another Opening ID."))
        .andExpect(jsonPath("$.subErrors[0].key").value("results.web.usr.database.record.tenureOpening"));
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/tenures")).andExpect(status().isUnauthorized());
  }
}
