package ca.bc.gov.nrs.results.api.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcErrorText;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage.Kind;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

/** RESULTS_XML_ERRORS formats, agent message keys, help URLs and the ResultsStatusAgent text (§3.4, §3.5, §5). */
class XmlMessageRenderingTest {

  static final String H = "%helpURL:/Index.htm#RESULTS\\Electronic_Submissions_Tech_Specs\\Error_Messages\\errormessage_";

  XmlErrorReferenceDao dao;
  XmlMessageRenderer renderer;

  static ResourceBundleMessageSource messages() {
    ResourceBundleMessageSource m = new ResourceBundleMessageSource();
    m.setBasenames("messages/legacy", "messages/results");
    m.setDefaultEncoding("UTF-8");
    m.setFallbackToSystemLocale(false);
    return m;
  }

  @BeforeEach
  void setUp() {
    dao = mock(XmlErrorReferenceDao.class);
    when(dao.byId(anyInt())).thenReturn(null);
    when(dao.byKey(anyString())).thenReturn(List.of());
    ResourceBundleMessageSource m = messages();
    renderer = new XmlMessageRenderer(new FcErrorText(m), dao, m);
  }

  @Test
  void aNumberUsesTheCatalogueKeyThenTheTableThenNoDataFound() {
    assertThat(renderer.render(XmlMessage.number(Kind.VALIDATION, 324, " Value: X")))
        .isEqualTo(H + "324.htm:[324]% When submitted, both Reserve Type and Reserve Objective must be submitted."
            + " Value: X");
    when(dao.byId(41)).thenReturn(new XmlErrorReferenceDao.Row(41, null, "The submitting client does not match."));
    assertThat(renderer.render(XmlMessage.number(Kind.PROCESSING, 41, null)))
        .isEqualTo(H + "41.htm:[41]% The submitting client does not match.");
    assertThat(renderer.render(XmlMessage.number(Kind.PROCESSING, 99999, "x")))
        .isEqualTo("NO_DATA_FOUND for Error Number:99999x");
  }

  @Test
  void aKeyIsInsertErrorsWithPackageNameAndCommaSpacing() {
    when(dao.byKey("results.web.usr.database.record.toomany"))
        .thenReturn(List.of(new XmlErrorReferenceDao.Row(500, "results.web.usr.database.record.toomany", "Too,many")));
    assertThat(renderer.render(XmlMessage.key(Kind.PROCESSING, "results.web.usr.database.record.toomany:a,b:",
        "Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.")))
        .isEqualTo(H + "500.htm:[500]% Too, many a, b Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.");
    // Without a package name the rest of the message is dropped.
    assertThat(renderer.render(XmlMessage.key(Kind.PROCESSING, "results.web.usr.database.record.toomany:a,b", null)))
        .isEqualTo(H + "500.htm:[500]% Too,many");
  }

  @Test
  void unknownAndDuplicatedKeysUseTheLegacyFallbackTexts() {
    assertThat(renderer.render(XmlMessage.key(Kind.PROCESSING, "nope:detail", null)))
        .isEqualTo("NO_DATA_FOUND for Error Number:nope");
    when(dao.byKey("dup")).thenReturn(List.of(new XmlErrorReferenceDao.Row(1, "dup", "a"),
        new XmlErrorReferenceDao.Row(2, "dup", "b")));
    assertThat(renderer.render(XmlMessage.key(Kind.PROCESSING, "dup:x", null)))
        .isEqualTo("EXCEPTION for Error Number:dup");
  }

  @Test
  void processingLiteralsThatAreAgentKeysAreLookedUp() {
    assertThat(renderer.render(XmlMessage.literal(Kind.PROCESSING, "error-security-roles")))
        .startsWith("You do not hold a RESULTS role");
    assertThat(renderer.render(XmlMessage.literal(Kind.PROCESSING, "Cannot process security without an Opening Id")))
        .isEqualTo("Cannot process security without an Opening Id");
    // GML and validation literals are never looked up.
    assertThat(renderer.render(XmlMessage.literal(Kind.GML, "error-security-roles"))).isEqualTo("error-security-roles");
  }

  @Test
  void helpUrlReplacementIsExactlyLegacy() {
    XmlHelpUrlProcessor on = new XmlHelpUrlProcessor("https://help.example/", true);
    assertThat(on.process("a " + H + "316.htm:[316]% The action code<BR>"))
        .isEqualTo("a <a target=\"_blank\" href=\"https://help.example//Index.htm#RESULTS\\Electronic_Submissions_"
            + "Tech_Specs\\Error_Messages\\errormessage_316.htm\">[316]</a>  The action code<BR>");
    XmlHelpUrlProcessor off = new XmlHelpUrlProcessor("", false);
    assertThat(off.process(H + "1.htm:[1]% x")).isEqualTo(H + "1.htm:[1]% x");
    assertThat(XmlSubmissionMailer.plain(H + "316.htm:[316]% The action code")).isEqualTo("[316] The action code");
  }

  XmlStatusAgent agent() {
    return new XmlStatusAgent(renderer, new XmlHelpUrlProcessor("", false));
  }

  static XmlStatusAgent.OpeningReport ok(String label) {
    return new XmlStatusAgent.OpeningReport(label, List.of(), List.of(), List.of(), false);
  }

  static XmlStatusAgent.OpeningReport failed(String label, List<String> gml, List<String> val, List<String> app) {
    return new XmlStatusAgent.OpeningReport(label, gml, val, app, false);
  }

  static XmlStatusAgent.Report report(boolean validationOnly, XmlStatusAgent.OpeningReport... o) {
    return new XmlStatusAgent.Report(9, validationOnly, List.of(), List.of(), List.of(o), false);
  }

  @Test
  void statusIsAcceptedPartialRejectedOrSubmitted() {
    XmlStatusAgent a = agent();
    assertThat(a.status(report(false, ok("1"), ok("2")))).isEqualTo(XmlSubmissionStatus.ACC);
    assertThat(a.status(report(false, ok("1"), failed("2", List.of(), List.of("v"), List.of()))))
        .isEqualTo(XmlSubmissionStatus.PTL);
    assertThat(a.status(report(false, failed("1", List.of("g"), List.of(), List.of()))))
        .isEqualTo(XmlSubmissionStatus.REJ);
    assertThat(a.status(report(false))).isEqualTo(XmlSubmissionStatus.ACC);
    assertThat(a.status(new XmlStatusAgent.Report(9, false, List.of(), List.of("district"), List.of(), false)))
        .isEqualTo(XmlSubmissionStatus.REJ);
    assertThat(a.status(new XmlStatusAgent.Report(9, false, List.of("retry"), List.of(), List.of(), true)))
        .isEqualTo(XmlSubmissionStatus.SUB);
    // T1: a clean validation-only run is accepted, not error 316.
    assertThat(a.status(report(true, ok("1")))).isEqualTo(XmlSubmissionStatus.ACC);
  }

  @Test
  void openingMessageKeysFollowSeverity() {
    assertThat(XmlStatusAgent.messageKey(ok("x"), false)).isEqualTo("opening-processing-success");
    assertThat(XmlStatusAgent.messageKey(ok("x"), true)).isEqualTo("opening-validation-success");
    assertThat(XmlStatusAgent.messageKey(failed("x", List.of("g"), List.of("v"), List.of("a")), false))
        .isEqualTo("opening-processing-failure-nonrecoverable");
    assertThat(XmlStatusAgent.messageKey(failed("x", List.of("g"), List.of("v"), List.of()), false))
        .isEqualTo("opening-validation-failure");
    assertThat(XmlStatusAgent.messageKey(failed("x", List.of("g"), List.of(), List.of()), true))
        .isEqualTo("opening-gml-failure");
  }

  @Test
  void statusTextIsBuiltAsResultsStatusAgentDid() {
    XmlStatusAgent a = agent();
    String text = a.text(report(false, ok("Opening ID: 1 / OPN #:  / Lic: CP: Blk: / TM:  Blk:"),
        failed("Opening ID: 2 / x", List.of("g1"), List.of("v1"), List.of("a1"))));
    assertThat(text).isEqualTo("Outcome of submission: 9:\n\n"
        + "Opening ID: 1 / OPN #:  / Lic: CP: Blk: / TM:  Blk:\nThe opening was processed successfully.\n\n"
        + "Opening ID: 2 / x\nThe opening could not be processed.\ng1\nv1\na1\n\n");
    assertThat(a.html("a\nb")).isEqualTo("a<BR>b");
    String top = a.text(new XmlStatusAgent.Report(9, false, List.of("Roles."), List.of(), List.of(), false));
    assertThat(top).isEqualTo("Outcome of submission: 9:Roles.\n");
  }
}
