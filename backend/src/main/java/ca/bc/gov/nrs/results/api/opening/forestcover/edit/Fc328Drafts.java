package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverDraft;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Damage;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Nma;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Species;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The validated form as a {@link ForestCoverDraft}: what {@code ForestCoverStore.writePolygons} accumulated
 * (docs/legacy/business-rules-java.md "Forest cover save pipeline", steps 1-2). Every polygon; every non-mapped area
 * (the form checks require their id, so none is empty); every non-empty, not deleted stratum in matrix order, its
 * species in species order, its damage agents as listed. "" is NULL; numbers already passed the form checks.
 */
final class Fc328Drafts {

  private Fc328Drafts() {}

  /**
   * {@code ForestCoverSpecies.speciesOrderComparator} sorted on the typed order as text, so "10" came before "2".
   * Fixed (register: report): orders that are numbers sort as numbers; otherwise text, blank first as legacy.
   */
  static final Comparator<Species> SPECIES_ORDER = (a, b) -> {
    BigDecimal x = number(a.order());
    BigDecimal y = number(b.order());
    if (x != null && y != null) return x.compareTo(y);
    return a.order().compareTo(b.order());
  };

  static ForestCoverDraft draft(long openingId, List<Polygon> polygons) {
    List<ForestCoverDraft.Polygon> out = new ArrayList<>();
    for (Polygon p : polygons) {
      out.add(new ForestCoverDraft.Polygon(
          p.forestCoverId().isEmpty() ? null : Long.valueOf(p.forestCoverId()),
          nullIfEmpty(p.standardsUnitId()),
          nullIfEmpty(p.polygonNo()),
          number(p.polygonArea()),
          number(p.polygonNetArea()),
          integer(p.referenceYear()),
          integer(p.reEntryYear()),
          number(p.siteIndex()),
          nullIfEmpty(p.reserveTypeCode()),
          nullIfEmpty(p.reserveObjectiveCode()),
          nullIfEmpty(p.siteIndexSourceCode()),
          nullIfEmpty(p.treeSpeciesCode()),
          nullIfEmpty(p.treeCoverPatternCode()),
          nullIfEmpty(p.stockingStatusCode()),
          nullIfEmpty(p.stockingTypeCode()),
          p.includeExhibitA(),
          p.nonMappedAreas().stream().map(Fc328Drafts::nma).toList(),
          Fc328Layers.toWrite(p.layers()).stream().map(Fc328Drafts::layer).toList()));
    }
    return new ForestCoverDraft(openingId, out);
  }

  private static ForestCoverDraft.NonMappedArea nma(Nma n) {
    return new ForestCoverDraft.NonMappedArea(nullIfEmpty(n.nonMappedAreaId()), number(n.nonMappedArea()),
        nullIfEmpty(n.stockingStatusCode()), nullIfEmpty(n.stockingTypeCode()));
  }

  private static ForestCoverDraft.Layer layer(Stratum s) {
    List<ForestCoverDraft.Species> species = s.species().stream().sorted(SPECIES_ORDER)
        .map(sp -> new ForestCoverDraft.Species(nullIfEmpty(sp.speciesCode()), number(sp.speciesPercent()),
            number(sp.age()), number(sp.height())))
        .toList();
    List<ForestCoverDraft.DamageAgent> damage = s.damageAgents().stream().map(Fc328Drafts::damage).toList();
    return new ForestCoverDraft.Layer(s.layerCode(), number(s.crownClosure()), number(s.basalArea()),
        number(s.totalStems()), number(s.totalWellSpaced()), number(s.wellSpaced()), number(s.freeGrowingStems()),
        species, damage);
  }

  private static ForestCoverDraft.DamageAgent damage(Damage d) {
    return new ForestCoverDraft.DamageAgent(nullIfEmpty(d.damageAgentCode()), number(d.damagePercent()),
        number(d.area()));
  }

  static String nullIfEmpty(String s) {
    return s == null || s.isBlank() ? null : s.trim();
  }

  static BigDecimal number(String s) {
    if (s == null || s.isBlank()) return null;
    try {
      return new BigDecimal(s.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static Integer integer(String s) {
    BigDecimal n = number(s);
    return n == null ? null : n.intValue();
  }
}
