package ca.bc.gov.nrs.results.api.opening.comment;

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

/** RESULTS130/131/132 role gates (legacy ACTION_LNK grants) and the legacy messages. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class OpeningCommentControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  CommentService service;

  @MockitoBean
  UserContextService users;

  private static final CommentHeader H = CommentService.emptyHeader();
  private static final CommentViews.Detail D =
      new CommentViews.Detail(H, "OPEN", "GENERAL", "General", null, 5L, "2024-01-02", "IDIR\\X", "x", 1L, false);
  private static final String BODY = "{\"source\":\"OPEN\",\"type\":\"GENERAL\",\"commentText\":\"hi\"}";

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", ""));
    when(service.summary(anyLong(), any())).thenReturn(new CommentViews.Summary(H, List.of()));
    when(service.list(anyLong(), any(), any(), any()))
        .thenReturn(new CommentViews.ListView(H, "OPEN", null, false, List.of()));
    when(service.get(anyLong(), any(), any(), anyLong(), any())).thenReturn(D);
    when(service.newComment(anyLong(), any(), any(), any())).thenReturn(D);
    when(service.save(anyLong(), any(), any(), any())).thenReturn(D);
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewAndReportingRolesMayReadComments() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(get("/api/v1/results/openings/42/comments/summary").with(roles(role))).andExpect(status().isOk());
      mvc.perform(get("/api/v1/results/openings/42/comments?type=GENERAL").with(roles(role)))
          .andExpect(status().isOk());
      mvc.perform(get("/api/v1/results/openings/42/comments/5?type=GENERAL").with(roles(role)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.commentId").value(5));
    }
  }

  @Test
  void viewRolesMayNotAddSaveOrDelete() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(get("/api/v1/results/openings/42/comments/new?type=GENERAL").with(roles(role)))
          .andExpect(status().isForbidden());
      mvc.perform(post("/api/v1/results/openings/42/comments").with(roles(role))
          .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
      mvc.perform(put("/api/v1/results/openings/42/comments/5").with(roles(role))
          .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
      mvc.perform(delete("/api/v1/results/openings/42/comments/5?type=GENERAL").with(roles(role)))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void projectAndPreviewRolesHaveNoAccess() throws Exception {
    for (String role : List.of("RESULTS_PREVIEW", "RESULTS_PROJECT_VIEW")) {
      mvc.perform(get("/api/v1/results/openings/42/comments/summary").with(roles(role)))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void updateMaySaveAndPostIsAlwaysAnAdd() throws Exception {
    mvc.perform(post("/api/v1/results/openings/42/comments").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"source\":\"OPEN\",\"type\":\"GENERAL\",\"revisionCount\":3,\"commentText\":\"hi\"}"))
        .andExpect(status().isOk());
    verify(service).save(eq(42L), isNull(), eq(new CommentViews.SaveRequest("OPEN", "GENERAL", null, null, null,
        null, "hi")), any());
    mvc.perform(get("/api/v1/results/openings/42/comments/new?type=GENERAL").with(roles("RESULTS_DECLARATION")))
        .andExpect(status().isOk());
    mvc.perform(delete("/api/v1/results/openings/42/comments/5?type=GENERAL").with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isNoContent());
  }

  @Test
  void ruleFailuresAreTheLegacyTextAs422() throws Exception {
    when(service.save(anyLong(), any(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.fieldError("commentText", "results.web.error.invalid.length", "Comment", "2000")));
    mvc.perform(post("/api/v1/results/openings/42/comments").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content(BODY))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message").value("Comment may not exceed 2000 characters."))
        .andExpect(jsonPath("$.subErrors[0].field").value("commentText"));
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/comments/summary")).andExpect(status().isUnauthorized());
  }
}
