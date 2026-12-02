package ca.bc.gov.nrs.results.api.projects;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.comment.CommentHeader;
import ca.bc.gov.nrs.results.api.opening.comment.CommentViews;
import ca.bc.gov.nrs.results.api.opening.comment.SilvProjectCommentService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * RESULTS520 / 521 / 525 and project comment gates: each endpoint's legacy button action and, for the package
 * calls, the WebADE DB action (security/webade-action-grants.csv).
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class ProjectsControllerTest {

  private static final String B = "/api/v1/results";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Proj520Service search;

  @MockitoBean
  Proj521Service opening;

  @MockitoBean
  Proj525Service maintain;

  @MockitoBean
  SilvProjectCommentService comments;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", null, true, 10L, "D", "", "");
  private static final Proj525Views.Screen SCREEN = new Proj525Views.Screen(null, List.of(), true, false, List.of());
  private static final CommentHeader H = new CommentHeader("", "", "", "", "", "", "", "", "", "", "", "", "", "P");

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(search.search(any())).thenReturn(new PagedResult<>(List.of(), 0, 1, 0, List.of()));
    when(search.defaults(any())).thenReturn(new Proj520Defaults("10", "PLN"));
    when(opening.list(anyLong(), any())).thenReturn(List.of());
    when(maintain.blank(any())).thenReturn(SCREEN);
    when(maintain.get(anyLong(), any())).thenReturn(SCREEN);
    when(maintain.lookup(any(), any())).thenReturn(SCREEN);
    when(maintain.save(any(), any(), any())).thenReturn(SCREEN);
    when(maintain.delete(anyLong(), any(), any())).thenReturn(SCREEN);
    when(maintain.saveUnit(anyLong(), anyLong(), any(), any())).thenReturn(SCREEN);
    when(maintain.removeUnit(anyLong(), anyLong(), any(), any())).thenReturn(SCREEN);
    when(maintain.assign(anyLong(), any(), any())).thenReturn(SCREEN);
    when(comments.list(anyLong(), any(), any())).thenReturn(new CommentViews.ListView(H, "PROJ", null, false,
        List.of()));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private ResultActions postJson(String url, String role) throws Exception {
    return mvc.perform(post(B + url).with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"));
  }

  private ResultActions putJson(String url, String role) throws Exception {
    return mvc.perform(put(B + url).with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"));
  }

  @Test
  void projectViewMaySearchListAndReadButNotWrite() throws Exception {
    String v = "RESULTS_PROJECT_VIEW";
    postJson("/projects/search", v).andExpect(status().isOk());
    mvc.perform(get(B + "/projects/search/defaults").with(roles(v))).andExpect(status().isOk())
        .andExpect(jsonPath("$.projectStatusCode").value("PLN"));
    mvc.perform(get(B + "/openings/42/projects").with(roles(v))).andExpect(status().isOk());
    mvc.perform(get(B + "/projects/new").with(roles(v))).andExpect(status().isOk());
    mvc.perform(get(B + "/projects/5").with(roles(v))).andExpect(status().isOk());
    mvc.perform(get(B + "/projects/lookup?projectId=PL2004DCR0001").with(roles(v))).andExpect(status().isOk());
    postJson("/projects", v).andExpect(status().isForbidden());
    putJson("/projects/5", v).andExpect(status().isForbidden());
    postJson("/projects/5/delete", v).andExpect(status().isForbidden());
    putJson("/projects/5/units/7", v).andExpect(status().isForbidden());
    postJson("/projects/5/units/7/remove", v).andExpect(status().isForbidden());
    postJson("/projects/5/units", v).andExpect(status().isForbidden());
  }

  @Test
  void projectUpdateMayMaintainButHasNoActivitySearchSelect() throws Exception {
    String u = "RESULTS_PROJECT_UPDATE";
    postJson("/projects", u).andExpect(status().isOk());
    putJson("/projects/5", u).andExpect(status().isOk());
    postJson("/projects/5/delete", u).andExpect(status().isOk());
    putJson("/projects/5/units/7", u).andExpect(status().isOk());
    postJson("/projects/5/units/7/remove", u).andExpect(status().isOk());
    // Add Activity went through RESULTS105, which legacy never granted to the project roles.
    postJson("/projects/5/units", u).andExpect(status().isForbidden());
    verify(maintain).save(eq(5L), any(), any());
    verify(maintain).delete(eq(5L), any(), any());
  }

  @Test
  void systemAdminMayAddActivities() throws Exception {
    postJson("/projects/5/units", "RESULTS_SYSTEM_ADMIN").andExpect(status().isOk());
    verify(maintain).assign(eq(5L), any(), any());
  }

  @Test
  void mainRolesCannotEnterTheProjectScreens() throws Exception {
    for (String r : List.of("RESULTS_UPDATE", "RESULTS_VIEW_ONLY", "RESULTS_APPROVAL")) {
      postJson("/projects/search", r).andExpect(status().isForbidden());
      mvc.perform(get(B + "/openings/42/projects").with(roles(r))).andExpect(status().isForbidden());
      mvc.perform(get(B + "/projects/5").with(roles(r))).andExpect(status().isForbidden());
    }
  }

  @Test
  void ruleFailuresAre422() throws Exception {
    when(maintain.lookup(any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.no.records.found", "Project ID")));
    mvc.perform(get(B + "/projects/lookup?projectId=PL2004DCR9999").with(roles("RESULTS_PROJECT_VIEW")))
        .andExpect(status().isUnprocessableEntity());
  }

  @Test
  void projectCommentsUseTheCommentScreenGates() throws Exception {
    mvc.perform(get(B + "/projects/5/comments").with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
    // The project roles held no RESULTS131/132 grant in legacy.
    mvc.perform(get(B + "/projects/5/comments").with(roles("RESULTS_PROJECT_UPDATE")))
        .andExpect(status().isForbidden());
    mvc.perform(delete(B + "/projects/5/comments/9").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isForbidden());
    postJson("/projects/5/comments", "RESULTS_SYSTEM_ADMIN").andExpect(status().isOk());
    verify(comments).save(eq(5L), eq(null), any(), any());
    verify(comments).list(eq(5L), eq(null), any());
  }
}
