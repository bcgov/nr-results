package ca.bc.gov.nrs.results.api.maps;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.util.List;
import java.util.Map;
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
 * RESULTS335SPMAPACTION / RESULTS336MAPACTION / RESULTS337ACTIVITYMAPACTION /
 * RESULTS342SPFCOVERLAYMAPACTION: VIEW, RPT, UPD, DECL, APPR, ADMIN.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class MapGeoControllerTest {

  private static final String BASE = "/api/v1/results/maps";
  private static final List<String> PATHS = List.of("/site-plan/42", "/forest-cover/42", "/activity/42/7",
      "/overlay/42");

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Map335Service sitePlan;

  @MockitoBean
  Map336Service forestCover;

  @MockitoBean
  Map337Service activity;

  @MockitoBean
  Map342Service overlay;

  @MockitoBean
  UserContextService users;

  private static MapGeoView view(String screen) {
    MapGeoHeader h = new MapGeoHeader("", "", "", "", "", "42", "", "", "", "", "", "", "");
    MapGeoFeature f = MapGeoFeature.of("{\"type\":\"Point\",\"coordinates\":[-123.1,49.2]}", Map.of("openingId", "42"));
    MapGeoLayer l = new MapGeoLayer(MapGeoLayer.OPENING, "Silviculture Opening",
        MapGeoLayer.FeatureCollection.of(List.of(f)), null, null);
    return MapGeoView.of(screen, screen, h, List.of(l));
  }

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", ""));
    when(sitePlan.get(anyLong(), any())).thenReturn(view("RESULTS335"));
    when(forestCover.get(anyLong(), any(), any())).thenReturn(view("RESULTS336"));
    when(activity.get(anyLong(), anyLong(), any())).thenReturn(view("RESULTS337"));
    when(overlay.get(anyLong(), any())).thenReturn(view("RESULTS342"));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
      "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"})
  void everyOpeningRoleMayViewEachMap(String role) throws Exception {
    for (String p : PATHS) {
      mvc.perform(get(BASE + p).with(roles(role))).andExpect(status().isOk())
          .andExpect(jsonPath("$.layers[0].featureCollection.type").value("FeatureCollection"))
          .andExpect(jsonPath("$.layers[0].featureCollection.features[0].geometry.type").value("Point"));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE", "RESULTS_PROJECT_VIEW"})
  void otherRolesMayNot(String role) throws Exception {
    for (String p : PATHS) {
      mvc.perform(get(BASE + p).with(roles(role))).andExpect(status().isForbidden());
    }
  }

  @Test
  void forestCoverPassesTheLandStatusDate() throws Exception {
    mvc.perform(get(BASE + "/forest-cover/42?landStatusDate=2019-01-02").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk());
    verify(forestCover).get(eq(42L), eq("2019-01-02"), any());
    mvc.perform(get(BASE + "/activity/42/7").with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
    verify(activity).get(eq(42L), eq(7L), any());
  }

  @Test
  void aMissingHeaderIsTheLegacyMessage() throws Exception {
    when(sitePlan.get(anyLong(), any()))
        .thenThrow(new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.noRecord")));
    mvc.perform(get(BASE + "/site-plan/42").with(roles("RESULTS_UPDATE"))).andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message").value("No records found."));
  }
}
