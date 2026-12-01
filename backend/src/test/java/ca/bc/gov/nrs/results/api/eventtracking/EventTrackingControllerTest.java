package ca.bc.gov.nrs.results.api.eventtracking;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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

/**
 * RESULTS610EVENTTRACKHISTACTION, RESULTS610EVENTTRACKHISTDESCRACTION and
 * RESULTS615EVENTTRACKDETACTION: VIEW, RPT, UPD, DECL, APPR, ADMIN.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class EventTrackingControllerTest {

  private static final String BASE = "/api/v1/results/event-tracking";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Evt610Service history;

  @MockitoBean
  Evt615Service details;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", ""));
    Evt610Row row = new Evt610Row("1", "2020-01-02 01:30PM", "IDIR\\A", "Opening Amended", "d", false, "", "No",
        "", 5L, null);
    when(history.opening(anyLong(), any())).thenReturn(
        new Evt610History("O", Evt610OpeningHeader.empty(42L), null, List.of(row)));
    when(history.standards(anyLong())).thenReturn(
        new Evt610History("S", null, new Evt610StandardsHeader("9", "N", "O"), List.of(row)));
    when(history.openingDescription(anyLong(), any(), any(), any())).thenReturn(new Evt610Description("full"));
    when(history.standardsDescription(anyLong(), anyLong())).thenReturn(new Evt610Description("full"));
    when(details.opening(anyLong(), anyLong(), any())).thenReturn(
        new Evt615Detail("O", Evt610OpeningHeader.empty(42L), null, "d", "e", "1", List.of()));
    when(details.standards(anyLong(), anyLong())).thenReturn(
        new Evt615Detail("S", null, new Evt610StandardsHeader("9", "N", "O"), "d", "e", "", List.of()));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private static final String[] PATHS = {
      BASE + "/openings/42/events",
      BASE + "/openings/42/events/description?auditEventId=5",
      BASE + "/openings/42/events/5",
      BASE + "/standards/9/events",
      BASE + "/standards/9/events/description?auditEventId=5",
      BASE + "/standards/9/events/5"};

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
      "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"})
  void everyResultsRoleMayUseEventTracking(String role) throws Exception {
    mvc.perform(get(PATHS[0]).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.type").value("O"))
        .andExpect(jsonPath("$.rows[0].auditEventId").value(5));
    mvc.perform(get(PATHS[1]).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.description").value("full"));
    mvc.perform(get(PATHS[2]).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.amendmentNumber").value("1"));
    mvc.perform(get(PATHS[3]).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.standards.standardsId").value("9"));
    mvc.perform(get(PATHS[4]).with(roles(role))).andExpect(status().isOk());
    mvc.perform(get(PATHS[5]).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.type").value("S"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE", "RESULTS_PROJECT_VIEW"})
  void otherRolesMayNot(String role) throws Exception {
    for (String path : PATHS) {
      mvc.perform(get(path).with(roles(role))).andExpect(status().isForbidden());
    }
  }

  @Test
  void theStockingEventIdOfTheDescriptionIsPassedThrough() throws Exception {
    mvc.perform(get(BASE + "/openings/42/events/description?stockingEventHistoryId=7").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk());
    verify(history).openingDescription(eq(42L), isNull(), eq(7L), any());
  }
}
