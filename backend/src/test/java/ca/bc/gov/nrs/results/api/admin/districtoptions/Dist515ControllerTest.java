package ca.bc.gov.nrs.results.api.admin.districtoptions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS515 gates: RESULTS515DISTRICTOPTIONSACTION (+ /Go, /Save) for RESULTS_APPROVAL and RESULTS_SYSTEM_ADMIN. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Dist515ControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Dist515Service service;

  @MockitoBean
  UserContextService users;

  static final UserContext USER = new UserContext("IDIR\\A", "RESULTS_APPROVAL", true, 10L, "D", "", "");
  static final Dist515Options OPTIONS = new Dist515Options(10L, "DCK", "Chilliwack", "Y", "a@b.ca", 2L, true);

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.context(any(), anyBoolean())).thenReturn(new Dist515Context(10L, false, List.of()));
    when(service.get(any(), any(), anyBoolean())).thenReturn(OPTIONS);
    when(service.save(any(), any(), anyBoolean())).thenReturn(OPTIONS);
  }

  static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"})
  void approvalAndSystemAdminMayEnterGoAndSave(String role) throws Exception {
    mvc.perform(get("/api/v1/results/admin/district-options/context").with(roles(role)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.defaultOrgUnitNo").value(10));
    mvc.perform(get("/api/v1/results/admin/district-options?orgUnitNo=10").with(roles(role)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.inboxNotifierEmail").value("a@b.ca"));
    mvc.perform(post("/api/v1/results/admin/district-options").with(roles(role))
            .contentType(MediaType.APPLICATION_JSON).content("{\"orgUnitNo\":10,\"searchOrgUnitNo\":10}"))
        .andExpect(status().isOk());
  }

  @Test
  void systemAdminFlagIsPassed() throws Exception {
    mvc.perform(get("/api/v1/results/admin/district-options/context").with(roles("RESULTS_SYSTEM_ADMIN")))
        .andExpect(status().isOk());
    verify(service).context(USER, true);
    mvc.perform(get("/api/v1/results/admin/district-options?orgUnitNo=10").with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isOk());
    verify(service).get(eq(10L), eq(USER), eq(false));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_DECLARATION", "RESULTS_UPDATE", "RESULTS_VIEW_ONLY", "RESULTS_REPORTING",
      "RESULTS_PROJECT_UPDATE"})
  void otherRolesAreRefused(String role) throws Exception {
    mvc.perform(get("/api/v1/results/admin/district-options/context").with(roles(role)))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/results/admin/district-options?orgUnitNo=10").with(roles(role)))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/admin/district-options").with(roles(role))
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
  }
}
