package ca.bc.gov.nrs.results.api.opening.stocking.history;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS313STDSHISTORYACTION / RESULTS314STDSHISTORYDETAILACTION: VIEW, RPT, UPD, DECL, APPR, ADMIN. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class StockingHistoryControllerTest {

  private static final String BASE = "/api/v1/results/openings/42/stocking-history";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  StdsHistoryService service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", ""));
    when(service.list(anyLong(), any())).thenReturn(List.of(new StdsHistory313Row(20L, "2", "2020-01-02 01:30 PM",
        "Opening Amended", "3", "12.5", "", "IDIR\\A", "IDIR\\B", "2020-01-05")));
    when(service.detail(anyLong(), anyLong(), any(), any())).thenReturn(
        new StdsHistory314Detail(List.of("100"), null, null, null, null));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
      "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"})
  void everyOpeningRoleMayViewTheHistory(String role) throws Exception {
    mvc.perform(get(BASE).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].stockingEventHistoryId").value(20));
    mvc.perform(get(BASE + "/20").with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.suIds[0]").value("100"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE", "RESULTS_PROJECT_VIEW"})
  void otherRolesMayNot(String role) throws Exception {
    mvc.perform(get(BASE).with(roles(role))).andExpect(status().isForbidden());
    mvc.perform(get(BASE + "/20").with(roles(role))).andExpect(status().isForbidden());
  }

  @Test
  void theSuOfThePagerIsPassedThrough() throws Exception {
    mvc.perform(get(BASE + "/20?stockingStandardUnitId=101").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk());
    verify(service).detail(eq(42L), eq(20L), eq(101L), any());
  }
}
