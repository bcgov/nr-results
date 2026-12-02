package ca.bc.gov.nrs.results.api.opening.add;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.inquiry.ExhibitAGeometry;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningMapsheet;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureValidation;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureValues;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS302 Add New Opening: {@code Results302AddOpeningForm} formats/validators, then
 * {@code RESULTS_302_ADD_OPENING.MAINLINE('SAVE')} re-implemented on the tables:
 * duplicate opening, EDIT_TENURE ({@code RESULTS_TENURE_VALIDATION} + "already on an
 * opening"), gross-area tolerance, planning status (all reported together); then
 * {@code O_SEQ}, the UPD event, the OPENING insert, {@code ASSIGN_TENURE} (prime) and
 * the optional Exhibit A geometry, in one transaction.
 *
 * <p>Not ported: the trailing {@code RESULTS_TOMBSTONE.MAINLINE('GET')} re-read (it only
 * rewrote the temp table and could append the undefined key
 * {@code results.web.usr.database.invalid.client} on not-found/too-many, which cannot
 * happen for the opening just inserted). The frontend opens the new opening's
 * inquiry tab, which runs the tombstone with the user's security.
 */
@Service
public class AddOpeningService {

  static final String DUP_OPENING = "results.web.usr.database.record.DupOpening";
  static final String TENURE_OPENING = "results.web.usr.database.record.tenureOpening";
  static final String TOLERANCE = "results.web.usr.database.gross.area.tolerance";
  static final String PLANNING = "results.web.usr.database.record.PlanningStatus";
  static final String UPD_DESCRIPTION = "Opening/Tenure Online Entry";

  private final AddOpeningDao dao;
  private final TenureValidation tenureValidation;
  private final CboaMaintenance cboa;
  private final ExhibitAGeometry exhibitA;
  private final AuditService audit;
  private final CodeListService codes;
  private final MessageSource messages;
  private final Clock clock;

  @Autowired
  public AddOpeningService(AddOpeningDao dao, TenureValidation tenureValidation, CboaMaintenance cboa,
      ExhibitAGeometry exhibitA, AuditService audit, CodeListService codes, MessageSource messages) {
    this(dao, tenureValidation, cboa, exhibitA, audit, codes, messages, Clock.systemDefaultZone());
  }

  AddOpeningService(AddOpeningDao dao, TenureValidation tenureValidation, CboaMaintenance cboa,
      ExhibitAGeometry exhibitA, AuditService audit, CodeListService codes, MessageSource messages, Clock clock) {
    this.dao = dao;
    this.tenureValidation = tenureValidation;
    this.cboa = cboa;
    this.exhibitA = exhibitA;
    this.audit = audit;
    this.codes = codes;
    this.messages = messages;
    this.clock = clock;
  }

  @Transactional
  public AddOpeningResult save(AddOpeningRequest typed, UserContext user) {
    AddOpeningRequest r = AddOpeningForm.forceFormats(typed);
    LocalDate today = LocalDate.now(clock);
    AddOpeningForm.validate(r, codes::list, today).throwIfAny();

    // SAVE step 0: a max perm access of only blanks also becomes RESULTS_CONSTANTS.C_DEFAULT_MAX_PERM_ACCESS (7).
    String maxPct = r.maxAllowPermntAccessPct().trim().isEmpty() ? "7" : r.maxAllowPermntAccessPct();
    Long district = number(r.adminDistrictNo()).longValueExact();
    TenureValues raw = new TenureValues(nul(r.forestFileId()), nul(r.cuttingPermitId()), nul(r.cutBlockId()), null);

    List<RuleViolation> errors = new ArrayList<>();
    OpeningMapsheet.Parsed mapsheet = OpeningMapsheet.parse(r.openingNumber1(), r.openingNumber2(),
        r.openingNumber3(), r.openingNumber4());
    if (mapsheet.complete() && dao.openingIdFromMapsheet(mapsheet) != null) {
      errors.add(RuleViolation.error(DUP_OPENING));
    }

    // EDIT_TENURE: validation (resolves only without its own errors), then "tenure on another opening".
    TenureValidation.Result tv = tenureValidation.validate(district, nul(r.openCategoryCode()), raw);
    errors.addAll(tv.errors());
    TenureValues checked = tv.tenure();
    if (tenureValidation.tenureOnAnyOpening(checked)) errors.add(RuleViolation.error(TENURE_OPENING));
    // The resolved values reach SAVE only when the whole message is still empty.
    TenureValues tenure = errors.isEmpty() ? checked : raw;

    BigDecimal gross = number(r.openingGrossArea());
    if (!OpeningMapsheet.grossAreaInTolerance(gross, dao.plannedGrossBlockArea(tenure))) {
      errors.add(RuleViolation.error(TOLERANCE));
    }
    if (raw.cutBlockId() != null && raw.forestFileId() != null
        && dao.blockInPlanning(raw.forestFileId(), raw.cuttingPermitId(), raw.cutBlockId())) {
      errors.add(RuleViolation.error(PLANNING));
    }
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);

    long openingId = dao.nextOpeningId();
    // Executed before the OPENING row exists, with the status passed explicitly.
    audit.startEvent(AuditEventRequest.forOpening(openingId, "UPD", UPD_DESCRIPTION, user.userId())
        .withOpeningStatus("APP"));
    dao.insertOpening(new AddOpeningDao.NewOpening(openingId, district, mapsheet, nul(r.openingLocnName()),
        nul(r.openCategoryCode()), number(maxPct), nul(r.prevStandTypeCode()), nul(r.prevTreeSpp1Code()),
        nul(r.prevTreeSpp2Code()), nul(r.ageClassCode()), nul(r.prevHeightClassCode()),
        nul(r.prevStockingClassCode()), number(r.prevSiteIndex()), nul(r.prevSiteIndexSourceCode()),
        LocalDate.parse(r.approveDate().trim())), user);
    audit.record("OPENING", "I", null, dao.openingRow(openingId));
    cboa.assignTenure(openingId, tenure, gross, "Y", user);
    if ("Y".equals(r.includeExhibitAInd())) {
      exhibitA.createOpeningGeometry(openingId, user);
    }

    List<UiMessage> msgs = new ArrayList<>();
    msgs.add(UiMessage.info(text("results.web.warning.save.success")));
    // Legacy also showed "No map rendered until standard unit map has been generated." (no.exhibit.included) with
    // Exhibit A; the maps are live now (RESULTS335, phase 10), so it is not shown.
    return new AddOpeningResult(openingId, msgs);
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  /** Oracle TO_NUMBER of a validated value ("" is NULL); an unconvertible value is a 400. */
  static BigDecimal number(String s) {
    if (s == null || s.trim().isEmpty()) return null;
    try {
      return new BigDecimal(s.trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Invalid number: " + s);
    }
  }

  private static String nul(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
