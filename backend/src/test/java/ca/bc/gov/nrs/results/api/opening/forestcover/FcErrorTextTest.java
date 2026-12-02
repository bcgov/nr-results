package ca.bc.gov.nrs.results.api.opening.forestcover;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

/** get_formatted_esf_message + ForestCoverStore.parseMessage + results.web.usr.xml-submission.error. */
class FcErrorTextTest {

  private final ResourceBundleMessageSource source = new ResourceBundleMessageSource();
  private final FcErrorText text;

  FcErrorTextTest() {
    source.setBasenames("messages/legacy", "messages/results");
    source.setDefaultEncoding("UTF-8");
    source.setFallbackToSystemLocale(false);
    text = new FcErrorText(source);
  }

  @Test
  void esfFormHasTheHelpPrefix() {
    assertThat(text.esf(FcError.of(116, " Value:  (Polygon: 1)"))).isEqualTo(
        "%helpURL:/Index.htm#RESULTS\\Electronic_Submissions_Tech_Specs\\Error_Messages\\errormessage_116.htm:[116]% "
            + "The polygon area must be included with the submission. Value:  (Polygon: 1)");
  }

  @Test
  void onlineMessageIsTheParsedTextWithAFullStop() {
    RuleViolation v = text.online(FcError.of(274, "Opening Id: 42"));
    assertThat(v.key()).isEqualTo("results.web.usr.xml-submission.error");
    assertThat(v.args()).containsExactly(
        " Forest Cover submissions cannot be made without a Disturbance Activity for the openingOpening Id: 42");
    assertThat(source.getMessage(v.key(), v.args().toArray(), Locale.CANADA)).endsWith("Opening Id: 42.");
  }

  @Test
  void missingReferenceAndLiterals() {
    assertThat(text.esf(FcError.of(9999, null))).isEqualTo("NO_DATA_FOUND for Error Number:9999");
    assertThat(text.online(FcError.literal("An -1,x error")).args()).containsExactly("An -1,x error");
    assertThat(text.referenceText(332)).contains("single layer.  Save is not successful.");
    assertThat(text.referenceText(301)).isEqualTo("Layer Type/Code is mandatory.");
  }
}
