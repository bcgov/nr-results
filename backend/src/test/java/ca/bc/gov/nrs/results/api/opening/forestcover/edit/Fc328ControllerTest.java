package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.ResultsAuthoritiesConverter;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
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

/** RESULTS328 gates: the screen by RESULTS321OPENFORESTCOVEDITACTION, Save by its /Save button action. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Fc328ControllerTest {

  private static final String BASE = "/api/v1/results/openings/42/forest-cover/edit";
  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final Fc328Views.Screen SCREEN = new Fc328Views.Screen(42L, false, "APP", "FTML", false, false,
      List.of(), List.of(Fc328Service.blankPolygon()), 0);

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Fc328Service service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.load(anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.loadNew(anyLong(), any())).thenReturn(SCREEN);
    when(service.save(anyLong(), any(), any()))
        .thenReturn(new Fc328Views.SaveResult(SCREEN, List.of(UiMessage.info("Save successful."))));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r))).authorities(new ResultsAuthoritiesConverter());
  }

  private static final String BODY = "{\"newForestCover\":false,\"polygonIndex\":0,\"polygons\":[]}";

  @Test
  void everyRoleWithTheEntryActionMayOpenTheScreen() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE")) {
      mvc.perform(get(BASE).param("forestCoverId", "77").with(roles(role)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.polygons[0].layers.length()").value(5));
      mvc.perform(get(BASE + "/new").with(roles(role))).andExpect(status().isOk());
    }
    verify(service, org.mockito.Mockito.atLeastOnce()).load(eq(42L), eq(77L), any());
    mvc.perform(get(BASE).with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
    verify(service).load(eq(42L), isNull(), any());
  }

  @Test
  void viewOnlyAndReportingMayNotSave() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY).with(roles(role)))
          .andExpect(status().isForbidden());
    }
    verify(service, never()).save(anyLong(), any(), any());
  }

  @Test
  void updateRolesMaySave() throws Exception {
    for (String role : List.of("RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY).with(roles(role)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.messages[0].text").value("Save successful."));
    }
  }

  @Test
  void ruleFailuresAre422WithTheLegacyTextAndField() throws Exception {
    when(service.save(anyLong(), any(), any())).thenThrow(new BusinessRuleException(List.of(
        RuleViolation.fieldError("polygons[0].reEntryYear", "results.web.error.usr.field.reentry", "7"))));
    mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY).with(roles("RESULTS_UPDATE")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("The Re-Entry Year must be greater than or equal to the Reference Year Polygon 7"))
        .andExpect(jsonPath("$.subErrors[0].field").value("polygons[0].reEntryYear"));
  }
}
