package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.num;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.nz;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.val;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.LayerRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SppRow;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_STOCKING_LAYER(_AMD).validate_submission} and {@code RESULTS_STOCKING_LAYER_SPECIES} /
 * {@code RESULTS_STOCKING_LAYER_SPP_AMD.validate_submission} (docs/legacy/esf-submissions.md §7 D.10). The live
 * and amendment versions are line-for-line identical except the species min-height date test ({@code >=} live,
 * {@code >} amendment). Every rule writes an {@code add_error} row; none stops the others.
 */
@Component
public class XmlStandardsLayerEdits {

  /** {@code RESULTS_CONSTANTS.C_ISIS_PROD_RLS_DATE}. */
  static final LocalDate ISIS_PROD_RLS = LocalDate.of(1994, 4, 1);

  private static final Set<String> TRACKED = Set.of("I", "1", "2", "3", "4");

  private final XmlStandardsDao dao;

  public XmlStandardsLayerEdits(XmlStandardsDao dao) {
    this.dao = dao;
  }

  /**
   * The layers of the SU (temp, no ORDER BY: insertion order), then each layer's species.
   *
   * @param approved {@code cur_appr}: the opening's approve date (may be NULL), else TRUNC(submission timestamp)
   */
  List<XmlMessage> validateLayers(XmlStandardsState s, long openingId, long ssuId, LocalDate approved,
      boolean amendment) {
    List<XmlMessage> out = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (LayerRow l : s.layers(openingId, ssuId)) {
      String code = l.stockingLayerCode();
      String msg = " SU: " + nz(XmlStandardsDom.upper(l.standardsUnitId())) + " Layer: "
          + nz(XmlStandardsDom.upper(code));
      if (!dao.isStockingLayerCode(code)) {
        out.add(val(218, msg));
      } else {
        // Only I, 1, 2, 3 and 4 are tracked for duplicates and the even/uneven mix.
        boolean dup = TRACKED.contains(code) && !seen.add(code);
        if (dup) out.add(val(222, msg));
        if (seen.contains("I") && (seen.contains("1") || seen.contains("2") || seen.contains("3")
            || seen.contains("4"))) {
          out.add(val(223, msg));
        }
      }
      if ((l.hghtRelativeToComp() == null) != (l.treeSizeUnitCode() == null)) {
        out.add(val(219, msg + " Height Relative to Comp " + num(l.hghtRelativeToComp())
            + " Height Relative to Comp Code " + nz(l.treeSizeUnitCode())));
      }
      if (l.treeSizeUnitCode() != null && !dao.isTreeSizeUnitCode(l.treeSizeUnitCode())) {
        out.add(val(220, msg + " Height Relative to Comp Code " + l.treeSizeUnitCode()));
      }
      // The min-spacing text is overwritten before use: only the max is shown (legacy defect, kept).
      if (l.minPostSpacing() != null && l.maxPostSpacing() != null
          && l.minPostSpacing().compareTo(l.maxPostSpacing()) > 0) {
        out.add(val(221, msg + " Max Post Spacing " + num(l.maxPostSpacing())));
      }
      out.addAll(validateSpecies(s, l.openingId(), l.ssuId(), l.stockingLayerId(), approved, amendment));
    }
    return out;
  }

  /** The layer's species {@code ORDER BY preferred_ind DESC, silv_tree_species_code}. */
  List<XmlMessage> validateSpecies(XmlStandardsState s, long openingId, long ssuId, long layerId, LocalDate approved,
      boolean amendment) {
    List<XmlMessage> out = new ArrayList<>();
    List<SppRow> rows = new ArrayList<>(s.species(openingId, ssuId, layerId));
    rows.sort(Comparator.comparing(SppRow::preferredInd, Comparator.nullsFirst(Comparator.<String>reverseOrder()))
        .thenComparing(SppRow::speciesCode, Comparator.nullsLast(Comparator.<String>naturalOrder())));
    for (SppRow sp : rows) {
      boolean preferred = "Y".equals(sp.preferredInd());
      String suffix = "Value: Standard " + nz(sp.standardsUnitId()) + (preferred ? " Preferred" : " Acceptable")
          + " Species " + nz(sp.speciesCode());
      if (!dao.isSilvTreeSpecies(sp.speciesCode())) {
        out.add(val(154, suffix));
      } else {
        long same = rows.stream().filter(o -> Objects.equals(o.speciesCode(), sp.speciesCode())
            && sp.preferredInd() != null && sp.preferredInd().equals(o.preferredInd())).count();
        if (same > 1) out.add(val(preferred ? 214 : 215, suffix));
        long other = rows.stream().filter(o -> Objects.equals(o.speciesCode(), sp.speciesCode())
            && sp.preferredInd() != null && o.preferredInd() != null && !sp.preferredInd().equals(o.preferredInd()))
            .count();
        if (other > 0) out.add(val(preferred ? 216 : 217, suffix));
      }
      boolean noHeight = sp.minHeight() == null || sp.minHeight().signum() == 0;
      boolean dated = approved != null
          && (amendment ? approved.isAfter(ISIS_PROD_RLS) : !approved.isBefore(ISIS_PROD_RLS));
      if (noHeight && dated) {
        String h = " Min. Height " + (sp.minHeight() == null ? "N/A" : num(sp.minHeight()));
        if ("4".equals(sp.stockingLayerCode())) {
          out.add(val(259, suffix + h));
        } else if ("I".equals(sp.stockingLayerCode())) {
          out.add(val(260, suffix + h));
        }
      }
    }
    return out;
  }
}
