import type { Fc328Polygon } from './fc328Api';
import {
  ADD_LAYER,
  TO_MULTI,
  TO_SINGLE,
  addLayer,
  addPolygon,
  addSilviculture,
  addSpecies,
  applyToggle,
  blankPolygon,
  deleteDamage,
  deletePolygon,
  deleteStratum,
  exhibitAEnabled,
  layerPlan,
  pagerEnabled,
  pagerLabel,
  parseXref,
  statusOptions,
  toggleLabel,
  typeAfterStatusChange,
  typeOptions,
  updateDamage,
  addDamage,
} from './fc328Rules';

/** A single-layer polygon: row 0 inventory added (as after "Add Layer"). */
const single = (): Fc328Polygon => applyToggle(blankPolygon());

describe('RESULTS328 layer matrix rules', () => {
  it('a blank polygon offers Add Layer and shows no layer', () => {
    const p = blankPolygon();
    expect(toggleLabel(p)).toBe(ADD_LAYER);
    expect(layerPlan(p)).toEqual([]);
  });

  it('Add Layer gives the inventory layer of row 0 with Add Silviculture Layer', () => {
    const p = single();
    expect(toggleLabel(p)).toBe(TO_MULTI);
    const plan = layerPlan(p);
    expect(plan).toHaveLength(1);
    expect(plan[0]).toMatchObject({
      row: 0,
      addSilviculture: true,
      addSilvicultureDisabled: false,
    });
    expect(plan[0].items).toEqual([{ kind: 'stratum', stratum: 0, label: 'I  Inventory Layer' }]);
  });

  it('Add Silviculture Layer shows the S layer and disables the button', () => {
    const p = addSilviculture(single(), 0);
    const plan = layerPlan(p);
    expect(plan[0].items.map((i) => i.label)).toEqual([
      'I  Inventory Layer',
      'S  Silviculture Layer - even aged',
    ]);
    expect(plan[0].addSilvicultureDisabled).toBe(true);
  });

  it('a deleted silviculture layer can be added again (legacy could not)', () => {
    let p = addSilviculture(single(), 0);
    p = deleteStratum(p, 0, 1);
    expect(layerPlan(p)[0].addSilvicultureDisabled).toBe(false);
    p = addSilviculture(p, 0);
    expect(layerPlan(p)[0].items).toHaveLength(2);
  });

  it('Convert to Multi-layer moves row 0 to Regen and adds layers 1-3', () => {
    const before = addSpecies(single(), 0, 0);
    const p = applyToggle(before);
    expect(toggleLabel(p)).toBe(TO_SINGLE);
    expect(p.layers[4].strata.map((s) => s.layerCode)).toEqual(['4', '4S', 'V']);
    expect(p.layers[4].strata[0].species).toHaveLength(1);
    const plan = layerPlan(p);
    expect(plan.map((r) => r.row)).toEqual([1, 2, 3, 4]);
    expect(plan.every((r) => r.addSilviculture)).toBe(true);
    expect(plan[0].items[0]).toMatchObject({ kind: 'stratum', label: '1  Mature' });
  });

  it('a deleted multi-layer row offers Add Layer, which restores only its inventory', () => {
    let p = applyToggle(single());
    p = addSilviculture(p, 2);
    p = deleteStratum(p, 2, 0);
    const row2 = layerPlan(p).find((r) => r.row === 2);
    expect(row2?.items[0]).toEqual({ kind: 'addLayer', label: '2  Pole' });
    expect(row2?.addSilvicultureDisabled).toBe(true);
    p = addLayer(p, 2);
    const again = layerPlan(p).find((r) => r.row === 2);
    expect(again?.items.map((i) => i.kind)).toEqual(['stratum', 'stratum']);
  });

  it('Convert to Single Layer keeps the least developed non-empty row as I', () => {
    let p = applyToggle(addSpecies(single(), 0, 0));
    p = applyToggle(p);
    expect(toggleLabel(p)).toBe(TO_MULTI);
    expect(p.layers[0].strata.map((s) => s.layerCode)).toEqual(['I', 'S', 'V']);
    expect(p.layers[0].strata[0].species).toHaveLength(1);
    expect(p.layers.slice(1).every((r) => !r.added)).toBe(true);
  });

  it('deleting the only layer goes back to Add Layer', () => {
    const p = deleteStratum(single(), 0, 0);
    expect(toggleLabel(p)).toBe(ADD_LAYER);
  });

  it('Delete Damage removes the clicked row (legacy removed the wrong one)', () => {
    let p = addDamage(addDamage(single(), 0, 0), 0, 0);
    p = updateDamage(p, 0, 0, 0, { damageAgentCode: 'A' });
    p = updateDamage(p, 0, 0, 1, { damageAgentCode: 'B' });
    p = deleteDamage(p, 0, 0, 1);
    expect(p.layers[0].strata[0].damageAgents.map((d) => d.damageAgentCode)).toEqual(['A']);
  });
});

describe('RESULTS328 polygons and fields', () => {
  it('adds and deletes polygons as legacy', () => {
    const one = [blankPolygon()];
    const two = addPolygon(one);
    expect(two.index).toBe(1);
    expect(deletePolygon(two.polygons, 1)).toMatchObject({ index: 0 });
    const empty = deletePolygon(one, 0);
    expect(empty.polygons).toHaveLength(1);
    expect(empty.index).toBe(0);
  });

  it('pager label and buttons', () => {
    expect(pagerLabel(0, 1)).toBe('1 of 1 polygon');
    expect(pagerLabel(1, 3)).toBe('2 of 3 polygons');
    expect(pagerEnabled(0, 1)).toEqual({ back: false, forward: false });
    expect(pagerEnabled(1, 3)).toEqual({ back: true, forward: true });
    expect(pagerEnabled(2, 3)).toEqual({ back: true, forward: false });
  });

  it('Exhibit A is disabled with more than one polygon', () => {
    expect(exhibitAEnabled(1)).toBe(true);
    expect(exhibitAEnabled(2)).toBe(false);
  });

  it('filters stocking types by status', () => {
    const xref = parseXref([
      {
        code: 'NP;UNN',
        description: 'NP - Non productive;UNN - Unnatural',
        effectiveDate: null,
        expiryDate: null,
      },
      {
        code: 'NP;NAT',
        description: 'NP - Non productive;NAT - Natural',
        effectiveDate: null,
        expiryDate: null,
      },
      {
        code: 'IMM;PL',
        description: 'IMM - Immature;PL - Planted',
        effectiveDate: null,
        expiryDate: null,
      },
    ]);
    expect(statusOptions(xref).map((o) => o.code)).toEqual(['NP', 'IMM']);
    expect(typeOptions(xref, 'NP').map((o) => o.code)).toEqual(['NAT', 'UNN']);
    expect(typeOptions(xref, '')).toEqual([]);
    expect(typeAfterStatusChange(xref, 'IMM', 'NAT')).toBe('');
    expect(typeAfterStatusChange(xref, 'NP', 'NAT')).toBe('NAT');
  });
});
