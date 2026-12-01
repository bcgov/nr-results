package ca.bc.gov.nrs.results.api.opening.forestcover;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** DELETE /openings/{id}/forest-cover: the 320 entry action, System Admin only (service flag), 204 / 422. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class ForestCoverDeleteControllerTest {

  private static final String URL = "/api/v1/results/openings/42/forest-cover";
  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_SYSTEM_ADMIN", true, 1L, "D", "", "");

  @Autowired
  MockMvc mvc;

  @MockitoBean
  ForestCoverDeleteService service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void systemAdminDeletes() throws Exception {
    mvc.perform(delete(URL).with(roles("RESULTS_SYSTEM_ADMIN")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"revisionCount\":5}"))
        .andExpect(status().isNoContent());
    verify(service).delete(eq(42L), eq(new ForestCoverDeleteRequest(null, 5L)), eq(USER), eq(true));
  }

  @Test
  void updateRolePassesTheGateButIsNotSystemAdmin() throws Exception {
    doThrow(new AccessDeniedException("x")).when(service).delete(anyLong(), any(), any(), eq(false));
    mvc.perform(delete(URL).with(roles("RESULTS_UPDATE")).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
    verify(service).delete(eq(42L), any(), eq(USER), eq(false));
  }

  @Test
  void rolesWithoutTheScreenAreForbidden() throws Exception {
    for (String role : List.of("RESULTS_PROJECT_UPDATE")) {
      mvc.perform(delete(URL).with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
    }
    verify(service, never()).delete(anyLong(), any(), any(), anyBoolean());
  }

  @Test
  void s108IsA422WithTheLegacyText() throws Exception {
    doThrow(new BusinessRuleException(RuleViolation.error("results.web.warning.delete.fc")))
        .when(service).delete(anyLong(), any(), any(), anyBoolean());
    mvc.perform(delete(URL).with(roles("RESULTS_SYSTEM_ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message")
            .value("Unable to delete forest cover record that is associated with a s.108 application."));
  }
}
