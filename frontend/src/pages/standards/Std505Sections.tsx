import {
  Button,
  Checkbox,
  Select,
  SelectItem,
  Tab,
  TabList,
  Tabs,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useState, type FC } from 'react';

import BecFieldsInput from '@/components/search/BecFieldsInput';
import BgcLookup from '@/components/search/BgcLookup';
import { fieldError } from '@/components/search/RuleErrorNotification';
import DragDropFileInput from '@/components/DragDropFileInput';
import { NoRecords } from '@/components/EmptyState/NoResults';
import { useDirtyForm } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import type {
  RegimeAttachment,
  RegimeBgc,
  RegimeSpecies,
  RegimeView,
} from '@/pages/inbox/standards/standardsApi';
import { EMPTY_BEC, type BecFields } from '@/services/bgcSearch';

import type { Std505Buttons } from './std505Api';
import { isSingleLayer, layerForm, sameForm, tabEnabled, type LayerForm } from './std505Model';
import { DESCRIPTION_REQUIRED, LAYER_TABS } from './std505Texts';

/** An action the screen runs (with the in-use and delete confirmations it needs). */
export type Act = (kind: 'save' | 'delete' | 'plain', run: () => Promise<void>) => void;

// ── Section 2: attachments ───────────────────────────────────────────

export const AttachmentsSection: FC<{
  regime: RegimeView;
  buttons: Std505Buttons;
  busy: boolean;
  failure: Error | null;
  act: Act;
  onSave: (
    attachId: number | null,
    description: string,
    rc: number | null,
    file: File | null,
  ) => Promise<void>;
  onDelete: (a: RegimeAttachment) => Promise<void>;
  onView: (a: RegimeAttachment) => void;
}> = ({ regime, buttons, busy, failure, act, onSave, onDelete, onView }) => {
  const [edit, setEdit] = useState<RegimeAttachment | null>(null);
  const [description, setDescription] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [localError, setLocalError] = useState<string | undefined>();
  useDirtyForm('std505-attachment', description !== (edit?.attachmentDescription ?? '') || !!file);

  const cancel = () => {
    setEdit(null);
    setDescription('');
    setFile(null);
    setLocalError(undefined);
  };

  const save = () => {
    // Legacy descriptionMandatoryCheck (browser alert); the server checks it too.
    if (!description) {
      setLocalError(DESCRIPTION_REQUIRED);
      return;
    }
    setLocalError(undefined);
    act('save', async () => {
      await onSave(
        edit?.standardsRegimeAttachId ?? null,
        description,
        edit?.revisionCount ?? null,
        file,
      );
      cancel();
    });
  };

  return (
    <section className="results-section" aria-label="Attachments">
      <div className="results-section__header">
        <h2 className="results-section__title">Attachments</h2>
      </div>
      <div className="results-form-grid">
        <TextInput
          id="std505-attachment-description"
          labelText="Description"
          value={description}
          maxLength={120}
          disabled={!buttons.save}
          invalid={!!localError || !!fieldError(failure, 'attachmentDescription')}
          invalidText={localError ?? fieldError(failure, 'attachmentDescription')}
          onChange={(e) => setDescription(e.target.value)}
        />
        <DragDropFileInput
          label="File"
          file={file}
          disabled={!buttons.save}
          invalid={!!fieldError(failure, 'file')}
          invalidText={fieldError(failure, 'file')}
          onSelect={setFile}
          onRemove={() => setFile(null)}
        />
        <div className="results-form-actions results-form-grid__full">
          <Button size="sm" kind="tertiary" disabled={busy || !buttons.save} onClick={cancel}>
            Cancel
          </Button>
          <Button size="sm" disabled={busy || !buttons.save} onClick={save}>
            Save
          </Button>
        </div>
      </div>
      {regime.attachments.length === 0 ? (
        <NoRecords compact body="No files are attached to this standards regime yet." />
      ) : (
        <Table size="sm" aria-label="Attachment list">
          <TableHead>
            <TableRow>
              <TableHeader>Description</TableHeader>
              <TableHeader>File Name</TableHeader>
              <TableHeader>File Size</TableHeader>
              <TableHeader />
            </TableRow>
          </TableHead>
          <TableBody>
            {regime.attachments.map((a) => (
              <TableRow key={a.standardsRegimeAttachId}>
                <TableCell>{a.attachmentDescription}</TableCell>
                <TableCell>{a.attachmentName}</TableCell>
                <TableCell>{a.fileSize} KB</TableCell>
                <TableCell>
                  <Button
                    kind="ghost"
                    size="sm"
                    disabled={busy || !buttons.save}
                    onClick={() => {
                      setEdit(a);
                      setDescription(a.attachmentDescription);
                      setFile(null);
                    }}
                  >
                    Update
                  </Button>
                  <Button
                    kind="ghost"
                    size="sm"
                    disabled={busy || !buttons.save}
                    onClick={() => act('delete', () => onDelete(a))}
                  >
                    Delete
                  </Button>
                  <Button kind="ghost" size="sm" onClick={() => onView(a)}>
                    View
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
    </section>
  );
};

// ── Section 3: BGC site series ───────────────────────────────────────

const becOf = (b: RegimeBgc): BecFields => ({
  bgcZoneCode: b.bgcZoneCode,
  bgcSubzoneCode: b.bgcSubzoneCode,
  bgcVariant: b.bgcVariant,
  bgcPhase: b.bgcPhase,
  becSiteSeriesCd: b.becSiteSeriesCd,
  becSiteSeriesPhaseCd: b.becSiteSeriesPhaseCd,
  becSeral: b.becSeral,
});

/** RegimeBgc as read has no revision; the GET cursor's REVISION_COUNT is carried when present. */
type BgcRow = RegimeBgc & { revisionCount?: number };

export const BgcSection: FC<{
  regime: RegimeView;
  buttons: Std505Buttons;
  busy: boolean;
  failure: Error | null;
  act: Act;
  onSave: (siteSeriesId: number | null, bec: BecFields, rc: number | null) => Promise<void>;
  onDelete: (row: BgcRow) => Promise<void>;
}> = ({ regime, buttons, busy, failure, act, onSave, onDelete }) => {
  const [edit, setEdit] = useState<BgcRow | null>(null);
  const [bec, setBec] = useState<BecFields>(EMPTY_BEC);
  useDirtyForm('std505-bgc', !sameForm(bec, edit ? becOf(edit) : EMPTY_BEC));
  const cancel = () => {
    setEdit(null);
    setBec(EMPTY_BEC);
  };
  const disabled = busy || !buttons.save;
  return (
    <section className="results-section" aria-label="BGC">
      <div className="results-section__header">
        <h2 className="results-section__title">BGC</h2>
      </div>
      <BecFieldsInput
        idPrefix="std505-bgc"
        value={bec}
        onChange={setBec}
        failure={failure}
        disabled={!buttons.save}
        lookup={<BgcLookup current={bec} onSelect={setBec} disabled={!buttons.save} />}
      />
      <div className="results-form-actions">
        <Button
          size="sm"
          disabled={disabled}
          onClick={() =>
            act('save', async () => {
              await onSave(
                edit?.standardRegimeSiteSeriesId ?? null,
                bec,
                edit?.revisionCount ?? null,
              );
              cancel();
            })
          }
        >
          Save
        </Button>
        <Button size="sm" kind="secondary" disabled={disabled} onClick={cancel}>
          Cancel
        </Button>
      </div>
      {regime.bgcZones.length === 0 ? (
        <NoRecords
          compact
          body="No BGC site series have been added to this standards regime yet."
        />
      ) : (
        <Table size="sm" aria-label="BGC list">
          <TableHead>
            <TableRow>
              {[
                'Zone',
                'Subzone',
                'Variant',
                'Phase',
                'Site Series',
                'Site Phase',
                'Seral',
                '',
              ].map((c) => (
                <TableHeader key={c}>{c}</TableHeader>
              ))}
            </TableRow>
          </TableHead>
          <TableBody>
            {(regime.bgcZones as BgcRow[]).map((b) => (
              <TableRow key={b.standardRegimeSiteSeriesId}>
                <TableCell>{b.bgcZoneCode}</TableCell>
                <TableCell>{b.bgcSubzoneCode}</TableCell>
                <TableCell>{b.bgcVariant}</TableCell>
                <TableCell>{b.bgcPhase}</TableCell>
                <TableCell>{b.becSiteSeriesCd}</TableCell>
                <TableCell>{b.becSiteSeriesPhaseCd}</TableCell>
                <TableCell>{b.becSeral}</TableCell>
                <TableCell>
                  <Button
                    kind="ghost"
                    size="sm"
                    disabled={disabled}
                    onClick={() => {
                      setEdit(b);
                      setBec(becOf(b));
                    }}
                  >
                    Update
                  </Button>
                  <Button
                    kind="ghost"
                    size="sm"
                    disabled={disabled}
                    onClick={() => act('delete', () => onDelete(b))}
                  >
                    Delete
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
    </section>
  );
};

// ── Section 4: layer ─────────────────────────────────────────────────

const LAYER_FIELDS: [keyof LayerForm, string, number][] = [
  ['targetStocking', 'Target (Well Spaced Trees/ha)', 5],
  ['minHorizontalDistance', 'Min Horiz (m)', 4],
  ['minPrefStockingStandard', 'Min Pref (Well Spaced Trees/ha)', 5],
  ['minStockingStandard', 'Min (Well Spaced Trees/ha)', 5],
  ['residualBasalArea', 'Min Residual Basal Area (m2ha)', 5],
  ['minPostSpacing', 'Min Post Spacing Density (st/ha)', 5],
  ['maxPostSpacing', 'Max Post Spacing Density (st/ha)', 5],
  ['maxConifer', 'Max Coniferous (st/ha)', 5],
  ['hghtRelativeToComp', 'Height Relative to Comp (cm/%)', 3],
];

export const LayerSection: FC<{
  regime: RegimeView | null;
  buttons: Std505Buttons;
  busy: boolean;
  failure: Error | null;
  act: Act;
  onTab: (code: string) => void;
  onSave: (code: string, form: LayerForm, rc: number | null) => Promise<void>;
  onDelete: (code: string, rc: number) => Promise<void>;
  onConvert: () => Promise<void>;
  onCopy: (code: string, targets: string[]) => Promise<void>;
}> = ({ regime, buttons, busy, failure, act, onTab, onSave, onDelete, onConvert, onCopy }) => {
  const units = useCodeList('results.lookup.treeSizeUnitCodes');
  const layer = regime?.layer ?? null;
  const code = regime?.layerSelected ?? 'I';
  // The parent keys this section by layer and revision, so a re-read layer re-mounts it with fresh values.
  const [form, setForm] = useState<LayerForm>(() => layerForm(layer));
  const [targets, setTargets] = useState<string[]>([]);
  useDirtyForm('std505-layer', !sameForm(form, layerForm(layer)));

  const single = regime ? isSingleLayer(regime.layers) : true;
  const selectedIndex = Math.max(
    0,
    LAYER_TABS.findIndex((t) => t.code === code),
  );
  const err = (f: string) => fieldError(failure, f);
  const layerId = layer?.standardsRegimeLayerId ?? null;

  return (
    <section className="results-section" aria-label="Layer">
      {!single && (
        <div className="std505__copy-row">
          {['4', '3', '2', '1'].map((c) => (
            <Checkbox
              key={c}
              id={`std505-copy-${c}`}
              labelText={c}
              checked={targets.includes(c)}
              disabled={c === code}
              onChange={(_, { checked }) =>
                setTargets((t) => (checked ? [...t, c] : t.filter((x) => x !== c)))
              }
            />
          ))}
          <Button
            size="sm"
            kind="tertiary"
            disabled={busy || !buttons.copyLayers}
            onClick={() => act('save', () => onCopy(code, targets))}
          >
            Copy Layers
          </Button>
        </div>
      )}
      <Tabs
        selectedIndex={selectedIndex}
        onChange={({ selectedIndex: i }) => {
          const t = LAYER_TABS[i];
          if (t && t.code !== code) onTab(t.code);
        }}
      >
        <TabList aria-label="Layers">
          {LAYER_TABS.map((t) => (
            <Tab key={t.code} disabled={busy || !tabEnabled(regime, t.code)}>
              {t.label}
            </Tab>
          ))}
        </TabList>
      </Tabs>
      <div className="results-form-grid">
        {LAYER_FIELDS.map(([k, label, max]) => (
          <TextInput
            key={k}
            id={`std505-layer-${k}`}
            labelText={label}
            value={form[k]}
            maxLength={max}
            invalid={!!err(k)}
            invalidText={err(k)}
            onChange={(e) => setForm({ ...form, [k]: e.target.value })}
          />
        ))}
        <Select
          id="std505-layer-unit"
          labelText="Height Relative to Comp (Unit)"
          value={form.treeSizeUnitCode}
          onChange={(e) => setForm({ ...form, treeSizeUnitCode: e.target.value })}
        >
          <SelectItem value="" text="" />
          {units.entries.map((u) => (
            <SelectItem key={u.code} value={u.code} text={u.code} />
          ))}
        </Select>
      </div>
      <div className="results-form-actions">
        <Button
          size="sm"
          disabled={busy || !buttons.save}
          onClick={() => act('save', () => onSave(code, form, layer?.revisionCount ?? null))}
        >
          Save
        </Button>
        <Button
          size="sm"
          kind="secondary"
          disabled={busy || !buttons.save}
          onClick={() => setForm(layerForm(layer))}
        >
          Cancel
        </Button>
        <Button
          size="sm"
          kind="danger--tertiary"
          disabled={busy || !buttons.deleteLayer || layerId === null}
          onClick={() => act('delete', () => onDelete(code, layer?.revisionCount ?? 0))}
        >
          Delete
        </Button>
        <Button
          size="sm"
          kind="tertiary"
          disabled={busy || !buttons.save || !regime}
          onClick={() => act('save', onConvert)}
        >
          {single ? 'Convert To Multi-Layer' : 'Convert To Single Layer'}
        </Button>
      </div>
    </section>
  );
};

// ── Section 5: species ───────────────────────────────────────────────

export const SpeciesSection: FC<{
  preferred: boolean;
  rows: RegimeSpecies[];
  layerId: number | null;
  buttons: Std505Buttons;
  busy: boolean;
  failure: Error | null;
  act: Act;
  onSave: (code: string, old: string, minHeight: string, rc: number | null) => Promise<void>;
  onDelete: (row: RegimeSpecies) => Promise<void>;
}> = ({ preferred, rows, layerId, buttons, busy, failure, act, onSave, onDelete }) => {
  const species = useCodeList('results.lookup.silvTreeSpCodes');
  const list = preferred ? 'Preferred' : 'Acceptable';
  const [edit, setEdit] = useState<RegimeSpecies | null>(null);
  const [code, setCode] = useState('');
  const [height, setHeight] = useState('');
  useDirtyForm(
    `std505-${list}`,
    code !== (edit?.silvTreeSpeciesCode ?? '') || height !== (edit?.minHeight ?? ''),
  );
  const cancel = () => {
    setEdit(null);
    setCode('');
    setHeight('');
  };
  const noLayer = layerId === null;
  const enabled = !busy && buttons.layerSpecies;
  const id = `std505-${list.toLowerCase()}`;
  return (
    <section className="results-section" aria-label={`${list} Species`}>
      <div className="results-form-grid">
        <Select
          id={`${id}-species`}
          className="results-form-grid__wide"
          labelText={`${list} Species`}
          value={code}
          disabled={noLayer}
          invalid={!!fieldError(failure, 'silvTreeSpeciesCodeNew')}
          invalidText={fieldError(failure, 'silvTreeSpeciesCodeNew')}
          onChange={(e) => setCode(e.target.value)}
        >
          <SelectItem value="" text="" />
          {species.entries.map((s) => (
            <SelectItem key={s.code} value={s.code} text={`${s.code} - ${s.description}`} />
          ))}
        </Select>
        <TextInput
          id={`${id}-height`}
          labelText="Min Height (m)"
          value={height}
          maxLength={4}
          // Legacy: the preferred field needs getEnableLayerSpecies, the acceptable one only a layer id.
          disabled={preferred ? !buttons.layerSpecies : noLayer}
          invalid={!!fieldError(failure, 'minHeight')}
          invalidText={fieldError(failure, 'minHeight')}
          onChange={(e) => setHeight(e.target.value)}
        />
        <div className="results-form-actions results-form-actions--inline">
          <Button size="sm" kind="tertiary" disabled={!enabled} onClick={cancel}>
            Cancel
          </Button>
          <Button
            size="sm"
            disabled={!enabled}
            onClick={() =>
              act('save', async () => {
                await onSave(
                  code,
                  edit?.silvTreeSpeciesCode ?? '',
                  height,
                  edit?.revisionCount ?? null,
                );
                cancel();
              })
            }
          >
            Save
          </Button>
        </div>
      </div>
      {rows.length === 0 ? (
        <NoRecords
          compact
          body={`No ${list.toLowerCase()} species have been added to this layer yet.`}
        />
      ) : (
        <Table size="sm" aria-label={`${list} Species list`}>
          <TableHead>
            <TableRow>
              <TableHeader>{`${list} Species`}</TableHeader>
              <TableHeader>Min Height</TableHeader>
              <TableHeader />
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.map((s) => (
              <TableRow key={s.silvTreeSpeciesCode}>
                <TableCell>{s.speciesDescription}</TableCell>
                <TableCell>{s.minHeight}</TableCell>
                <TableCell>
                  <Button
                    kind="ghost"
                    size="sm"
                    disabled={!enabled}
                    onClick={() => {
                      setEdit(s);
                      setCode(s.silvTreeSpeciesCode);
                      setHeight(s.minHeight);
                    }}
                  >
                    Update
                  </Button>
                  <Button
                    kind="ghost"
                    size="sm"
                    disabled={!enabled}
                    onClick={() => act('delete', () => onDelete(s))}
                  >
                    Delete
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
    </section>
  );
};
