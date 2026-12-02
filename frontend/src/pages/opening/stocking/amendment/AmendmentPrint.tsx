import { InlineNotification, SkeletonText } from '@carbon/react';
import { Fragment, useEffect, useState, type FC } from 'react';

import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useOpening } from '@/context/opening/useOpening';

import { getAmendment, type AmendmentScreen as Screen } from './amendmentApi';
import { LAYER_TABS, TEXT, printerParagraphs } from './amendmentRules';
import SpeciesSection from './SpeciesSection';
import './Amendment.scss';

/**
 * RESULTS312 printer mode (`results312SsAmendRqstAction.do?mode=printer`):
 * the shown SU and layer as text, no tabs or buttons, the rationale with its
 * line breaks as paragraph breaks (convertCommentText), and "Click to Print
 * This Page".
 */
const AmendmentPrint: FC<{ openingId: number; suId: number | null; layer: string | null }> = ({
  openingId,
  suId,
  layer,
}) => {
  const { tombstone } = useOpening();
  const [data, setData] = useState<Screen | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);

  useEffect(() => {
    let live = true;
    getAmendment(openingId, suId, layer)
      .then((d) => {
        if (live) setData(d);
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      });
    return () => {
      live = false;
    };
  }, [openingId, suId, layer]);

  if (failure) return <RuleErrorNotification failure={failure} />;
  if (!data) return <SkeletonText paragraph lineCount={8} />;
  const su = data.suIndex >= 0 ? data.sus[data.suIndex] : null;
  const k = tombstone?.keys;
  const l = data.layer;
  const row = (label: string, value: string | undefined) => (
    <Fragment key={label}>
      <dt>{label}</dt>
      <dd>{value ?? ''}</dd>
    </Fragment>
  );

  return (
    <div className="amd312 amd312--print">
      <p className="amd312__print-link">
        <button type="button" className="amd312__link-button" onClick={() => window.print()}>
          {TEXT.printLink}
        </button>
      </p>
      <dl className="amd312__print-grid">
        {row('Org Unit:', k?.orgUnitNo)}
        {row('Client Number:', k?.clientNumber)}
        {row('Locn:', k?.clientLocnCode)}
        {row('Name:', tombstone?.clientName)}
        {row(
          'Opening',
          [k?.openingNumber1, k?.openingNumber2, k?.openingNumber3, k?.openingNumber4].join(' '),
        )}
        {row('Opening ID:', String(data.openingId))}
        {row('Licensee Opening ID:', k?.licenseeOpeningId)}
      </dl>
      <p>
        {data.suIndex + 1} of {data.sus.length}
      </p>
      {!su ? (
        <InlineNotification kind="info" lowContrast hideCloseButton title={TEXT.noRecords} />
      ) : (
        <>
          <dl className="amd312__print-grid">
            {row('SU:', su.standardsUnitId)}
            {row('Net Area To Be Reforested (ha):', su.netArea)}
            {row('Expiry Date:', su.expiryDate)}
            {row('Max Soil Disturbance:', `${su.maxAllowSoilDistPct}%`)}
            {row('Comment:', su.commentYn)}
            {row(
              'BGC Zone/Sub/Var/Phase:',
              [su.bec.bgcZoneCode, su.bec.bgcSubzoneCode, su.bec.bgcVariant, su.bec.bgcPhase].join(
                ' ',
              ),
            )}
            {row(
              'Site Series/Site Phase/Seral:',
              [su.bec.becSiteSeriesCd, su.bec.becSiteSeriesPhaseCd, su.bec.becSeral].join(' '),
            )}
            {row('Standards ID:', su.standardsRegimeId)}
            {row('Standards Name:', su.standardsRegimeName)}
            {row('Amended:', su.varianceInd || 'N')}
            {row('Objective:', su.standardsObjective)}
            {row('Geographic:', su.geographicDescription)}
            {row('Regen Obligations:', su.regenObligationInd === 'Y' ? '(selected)' : '')}
            {row('Regen Delay:', su.regenDelayOffsetYrs)}
            {row('Free Growing Early:', su.freeGrowEarlyOffsetYrs)}
            {row('Free Growing Late:', su.freeGrowLateOffsetYrs)}
            {row('No Regen Obligations:', su.regenObligationInd === 'Y' ? '' : '(selected)')}
            {row('No Regen Early:', su.noRegenEarlyOffsetYrs)}
            {row('No Regen Late:', su.noRegenLateOffsetYrs)}
            {row('Additional Standards:', su.additionalStandards)}
          </dl>
          <h3 className="amd312__print-layer">
            {LAYER_TABS.find(([c]) => c === data.layerCode)?.[1] ?? ''}
          </h3>
          <dl className="amd312__print-grid">
            {row('Target:', l?.targetStocking)}
            {row('Min Horiz (m):', l?.minHorizontalDistance)}
            {row('Min Pref:', l?.minPrefStockingStandard)}
            {row('Min:', l?.minStockingStandard)}
            {row('Residual Basal Area (m2/ha):', l?.residualBasalArea)}
            {row('Post Spacing Density (st/ha) Min:', l?.minPostSpacing)}
            {row('Post Spacing Density (st/ha) Max:', l?.maxPostSpacing)}
            {row('Max Coniferous (st/ha):', l?.maxConifer)}
            {row(
              'Height Relative to Comp(cm/%):',
              `${l?.hghtRelativeToComp ?? ''} ${l?.treeSizeUnitCode ?? ''}`.trim(),
            )}
          </dl>
          {(['Preferred', 'Acceptable'] as const).map((list) => (
            <SpeciesSection
              key={list}
              printer
              list={list}
              rows={list === 'Preferred' ? data.preferred : data.acceptable}
              approved={
                list === 'Preferred'
                  ? (data.approved?.preferred ?? [])
                  : (data.approved?.acceptable ?? [])
              }
              codes={[]}
              entry={{ code: '', codeOld: '', minHeight: '', revisionCount: null }}
              onEntry={() => undefined}
              dropDownEnabled={false}
              saveEnabled={false}
              cancelEnabled={false}
              updateEnabled={false}
              deleteEnabled={false}
              onSave={() => undefined}
              onCancel={() => undefined}
              onDelete={() => undefined}
              failure={null}
            />
          ))}
          <h3>Amendment Rationale:</h3>
          <div className="amd312__print-rationale">
            {printerParagraphs(su.amendmentRationaleComment).map((p, i) => (
              // Paragraphs of one static text: the position is the identity.
              // eslint-disable-next-line @eslint-react/no-array-index-key
              <p key={i}>{p}</p>
            ))}
          </div>
        </>
      )}
      <dl className="amd312__print-grid">
        {row('Submitted By:', data.submittedByUserid)}
        {row('Submitted Date:', data.submittedDate)}
      </dl>
    </div>
  );
};

export default AmendmentPrint;
