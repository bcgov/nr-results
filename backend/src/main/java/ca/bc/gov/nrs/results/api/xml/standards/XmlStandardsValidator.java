package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.val;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * {@code RESULTS_OPENING_VALIDATION.VALIDATE_STANDARDS} (docs/legacy/esf-submissions.md §7 D.7; PROD ROV
 * 1625-1890): the per-SU orchestration of the D.9 / D.10 edits. Only with an {@code OpeningDefinition} (legacy read
 * the opening temp row; without one nothing is validated). An unexpected database error ends the procedure with
 * the generic error-0 row, as its WHEN OTHERS did.
 */
@Component
public class XmlStandardsValidator {

  private final XmlStandardsDao dao;
  private final XmlStandardsRules rules;
  private final XmlStandardsEdits edits;
  private final XmlStandardsLayerEdits layerEdits;
  private final XmlGeometryReader geometry;

  public XmlStandardsValidator(XmlStandardsDao dao, XmlStandardsRules rules, XmlStandardsEdits edits,
      XmlStandardsLayerEdits layerEdits, XmlGeometryReader geometry) {
    this.dao = dao;
    this.rules = rules;
    this.edits = edits;
    this.layerEdits = layerEdits;
    this.geometry = geometry;
  }

  void validate(XmlOpeningWork w, XmlStandardsState s) {
    Element definition = XmlStandardsDom.definition(w.opening());
    if (definition == null || w.openingId == null) return;
    try {
      validateStandards(w, s, definition);
    } catch (RuntimeException ex) {
      if (!XmlStandardsMessages.handled(ex)) throw ex;
      w.add(XmlStandardsMessages.valLiteral("An " + XmlStandardsMessages.sqlErrm(ex)
          + " error has occurred in RESULTS_OPENING_VALIDATION.VALIDATE_STANDARDS package/procedure"));
    }
  }

  private void validateStandards(XmlOpeningWork w, XmlStandardsState s, Element definition) {
    long openingId = w.openingId;
    String action = w.actionCode;
    XmlStandardsEdits.Context c = context(w, s, definition);

    // cur_appr: the opening's approve date when the opening exists (even NULL), else TRUNC(submission timestamp).
    Optional<Optional<LocalDate>> appr = dao.openingApproveDate(openingId);
    LocalDate approved = appr.isPresent() ? appr.get().orElse(null)
        : w.submission().submissionTimestamp() == null ? null : w.submission().submissionTimestamp().toLocalDate();

    // G1 261: a Minor Amendment may not add an SU (labels MINUS the stored labels).
    if (XmlStandardsRules.MINOR.equals(action)) {
      List<String> stored = dao.existingSus(openingId).stream().map(XmlStandardsDao.ExistingSuRow::standardsUnitId)
          .toList();
      boolean added = s.sus(openingId).stream().anyMatch(x -> !stored.contains(x.standardsUnitId()));
      if (added) w.add(val(261, null));
    }

    List<SuRow> sus = new ArrayList<>(s.sus(openingId));
    sus.sort(Comparator.comparing(SuRow::standardsUnitId, Comparator.nullsLast(Comparator.<String>naturalOrder())));
    for (SuRow su : sus) {
      if (!rules.standardSpatialOnly(openingId, s)) {
        Long callOpening = XmlStandardsRules.adding(action) ? null : su.openingId();
        if (rules.isPrescriptionAmendment(openingId, action)) {
          Long callSsu = dao.amdSuExists(su.ssuId()) ? su.ssuId() : null;
          addAll(w, edits.editStandardAmd(c, su, callOpening, callSsu));
          addAll(w, layerEdits.validateLayers(s, su.openingId(), su.ssuId(), approved, true));
        } else {
          boolean liveExists = dao.liveSuExists(su.ssuId());
          addAll(w, edits.editStandard(c, su, liveExists ? su.ssuId() : null));
          if (XmlStandardsRules.ne(rules.trueActionCode(openingId, action, s), XmlStandardsRules.MINOR)) {
            addAll(w, edits.editStandardObligation(su));
            String newObligation = liveExists && dao.hasMilestone(su.ssuId(), "RG") ? "Y" : null;
            addAll(w, edits.regenNoRegenEdit(su, newObligation));
            addAll(w, layerEdits.validateLayers(s, su.openingId(), su.ssuId(), approved, false));
          }
        }
      } else if (rules.isPrescriptionAmendment(su.openingId(), action)) {
        w.add(val(237, " Value: Spatial-only Stocking Standard Submission"));
      }
    }
    // G6 236: a Form A (action given) needs an SU unless the whole opening submission is spatial-only.
    if (sus.isEmpty() && action != null && !w.openingSpatialOnly) {
      w.add(val(236, null));
    }
    // G7 325 (no preferred species): commented out in PROD since 2013-06-14, not enforced.
  }

  /**
   * The temp opening values the edits read: the district and category the opening area accumulated, the
   * site-plan-exempt indicator ({@code NVL(UPPER(submitted), 'N')}) and the gross area
   * ({@code NVL(submitted, get_feature_area(opening geometry, 1))}).
   */
  XmlStandardsEdits.Context context(XmlOpeningWork w, XmlStandardsState s, Element definition) {
    String sp = XmlStandardsDom.text(definition, "sitePlanExemption");
    BigDecimal gross = XmlStandardsDom.decimal(definition, "openingGrossArea");
    if (gross == null) {
      // Read again on a scratch work: the opening area reports the opening's GML errors.
      XmlOpeningWork scratch = new XmlOpeningWork(w.submission(), w.opening());
      XmlGeometryValue g = geometry.read(definition, "Opening", scratch).orElse(null);
      gross = g == null ? null : dao.featureArea1(g);
    }
    Long district = w.adminDistrictNo != null ? w.adminDistrictNo : w.submission().adminDistrictNo();
    return new XmlStandardsEdits.Context(w.openingId, w.actionCode, district, w.openCategoryCode,
        sp == null ? "N" : sp.toUpperCase(Locale.ROOT), gross, w.submission().clientNumber(),
        w.submission().submissionTimestamp(), w.submission().submissionId(), w.submission().submittedBy(), s);
  }

  private static void addAll(XmlOpeningWork w, List<ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage> m) {
    m.forEach(w::add);
  }
}
