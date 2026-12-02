package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS205 Standards Proposal entered from RESULTS501 (callingScreen {@code /results501StdsSrchAction};
 * docs/legacy/screens.md "RESULTS205 Standards Proposal"): the read-only regime with Add New, Edit, Copy and Save of
 * the Effective / Expiry dates. The inbox entry (Approve / Pre-Approve / Not Approve) is {@link Std205Service}.
 */
@Service
public class Std205ReviewService {

  private final StandardsRegimeReader reader;
  private final Std505Service std505;

  public Std205ReviewService(StandardsRegimeReader reader, Std505Service std505) {
    this.reader = reader;
    this.std505 = std505;
  }

  /**
   * The screen. Each button needs its RESULTS205 grant (the JSP rendered them; WebADE refused the action without it)
   * and its {@code StandardsButtonManager} rule.
   *
   * @param copyEnabled  {@code get205CopyEnabled}
   * @param saveEnabled  {@code get205SaveEnabled}
   * @param editEnabled  {@code getEditEnabled} (sysadmin)
   * @param addNew       Add New (only from RESULTS501)
   */
  public record Buttons(boolean copyEnabled, boolean saveEnabled, boolean editEnabled, boolean addNew) {
  }

  public record Screen(StandardsRegimeView regime, Buttons buttons) {
  }

  public record Result(List<String> messages, Screen screen) {

    public Result {
      messages = messages == null ? List.of() : List.copyOf(messages);
    }
  }

  @Transactional(readOnly = true)
  public Screen screen(long regimeId, String layerCode, Caller caller) {
    StandardsRegimeView view = reader.read(regimeId, layerCode,
        caller.canPerform().test(Std505Service.FSP_AMD_NUM_ACTION));
    StandardsRegimeButtons b = new StandardsRegimeButtons(Std205Service.SCREEN, caller,
        StandardsRegimeButtons.Regime.of(view));
    String a = Std205Service.SCREEN + "/";
    return new Screen(view, new Buttons(caller.canPerform().test(a + "Copy") && b.copy205Enabled(),
        caller.canPerform().test(a + "Save") && b.save205Enabled(),
        caller.canPerform().test(a + "Edit") && b.editEnabled(), caller.canPerform().test(a + "Add New")));
  }

  /** Save: the dates ({@link Std505Service#saveDates}), "Save successful." and the screen re-read. */
  @Transactional
  public Result save(long regimeId, Std505Requests.Dates req, Caller caller) {
    std505.saveDates(regimeId, req, caller);
    return new Result(std505.texts(List.of(Std505Service.SAVE_SUCCESS)), screen(regimeId, null, caller));
  }

  /** Copy: the new regime, shown on RESULTS505 (legacy forwarded there with the copy's id). */
  @Transactional
  public Std505Requests.CopyResult copy(long regimeId, Caller caller) {
    return std505.copyFromReview(regimeId, caller);
  }
}
