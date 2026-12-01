import {
  Button,
  Checkbox,
  InlineNotification,
  Select,
  SelectItem,
  TextInput,
  Tile,
} from '@carbon/react';
import { useEffect, useRef, useState, type FC } from 'react';

import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';

import {
  A515,
  getDistrictOptions,
  getDistrictOptionsContext,
  saveDistrictOptions,
  type DistrictOptions,
  type DistrictOptionsContext,
} from './districtOptionsApi';
import './districtOptions.scss';

export const GO = `${A515}/Go`;
export const SAVE = `${A515}/Save`;

/** Legacy text, verbatim. */
export const SAVE_SUCCESS = 'Save successful.';

/** RESULTS_DISTRICT_PROFILE.INBOX_NOTIFIER_EMAIL_ADDRESS is VARCHAR2(100) (the legacy field allowed 128). */
export const EMAIL_MAX = 100;

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

/**
 * RESULTS515 District Options (legacy results515DistrictOptions.jsp, docs/legacy/screens.md AD515): whether a
 * district autogenerates opening numbers for XML submissions, and the address notified of new district inbox
 * items. The user's own district loads on entry; only a System Admin may pick another district.
 */
const DistrictOptionsPage: FC = () => {
  const { can } = useMe();
  const [ctx, setCtx] = useState<DistrictOptionsContext | null>(null);
  const [search, setSearch] = useState('');
  const [options, setOptions] = useState<DistrictOptions | null>(null);
  const [generate, setGenerate] = useState(false);
  const [email, setEmail] = useState('');
  const [failure, setFailure] = useState<Error | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const startedRef = useRef(false);

  const show = (o: DistrictOptions) => {
    setOptions(o);
    setGenerate(o.openingNoGenerate.toUpperCase() === 'Y');
    setEmail(o.inboxNotifierEmail);
  };

  const load = async (org: string) => {
    setFailure(null);
    setMessage(null);
    try {
      show(await getDistrictOptions(org === '' ? null : Number(org)));
    } catch (e) {
      setFailure(toError(e));
    }
  };

  // Entry (legacy setDefaults + execute with no action): the user's org unit is selected and loaded at once.
  useEffect(() => {
    if (startedRef.current) return;
    startedRef.current = true;
    getDistrictOptionsContext()
      .then((c) => {
        setCtx(c);
        if (c.defaultOrgUnitNo !== null) {
          const org = String(c.defaultOrgUnitNo);
          setSearch(org);
          return getDistrictOptions(c.defaultOrgUnitNo).then(show);
        }
        return undefined;
      })
      .catch((e: unknown) => setFailure(toError(e)));
  }, []);

  const save = async () => {
    setFailure(null);
    setMessage(null);
    try {
      show(
        await saveDistrictOptions({
          searchOrgUnitNo: search === '' ? null : Number(search),
          orgUnitNo: options?.orgUnitNo ?? null,
          openingNoGenerate: generate ? 'Y' : 'N',
          inboxNotifierEmail: email,
          revisionCount: options?.revisionCount ?? null,
        }),
      );
      setMessage(SAVE_SUCCESS);
    } catch (e) {
      setFailure(toError(e));
    }
  };

  const orgUnits = ctx?.orgUnits ?? [];
  const searchKnown = search === '' || orgUnits.some((o) => o.code === search);

  return (
    <div className="results-search-page district-options">
      <div className="results-search__header">
        <div>
          <h1>District Options</h1>
          <p className="results-search__subtitle">
            Opening number generation and the district inbox e-mail address.
          </p>
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {message && <InlineNotification kind="success" lowContrast hideCloseButton title={message} />}

      <Tile className="results-criteria">
        <form
          className="results-criteria"
          aria-label="District selection"
          onSubmit={(e) => {
            e.preventDefault();
            void load(search);
          }}
        >
          <div className="results-form-grid">
            <Select
              id="do515-district"
              labelText="District"
              value={search}
              disabled={!ctx?.canSelectDistrict}
              onChange={(e) => setSearch(e.target.value)}
              invalid={!!fieldError(failure, 'searchOrgUnitNo')}
              invalidText={fieldError(failure, 'searchOrgUnitNo')}
            >
              <SelectItem value="" text="" />
              {!searchKnown && (
                <SelectItem
                  value={search}
                  text={
                    options?.orgUnitNo === Number(search)
                      ? `${options.orgUnitCode} - ${options.orgUnitName}`
                      : search
                  }
                />
              )}
              {orgUnits.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>
          </div>
          <div className="results-form-actions">
            <Button type="submit" size="md" disabled={!can(GO)}>
              Go
            </Button>
          </div>
        </form>
      </Tile>

      <section className="results-section" aria-labelledby="do515-options-title">
        <div className="results-section__header">
          <h2 className="results-section__title" id="do515-options-title">
            District Options
          </h2>
        </div>
        <form
          className="results-criteria"
          aria-label="District options"
          onSubmit={(e) => {
            e.preventDefault();
            void save();
          }}
        >
          <div className="results-form-grid">
            <Checkbox
              id="do515-generate"
              className="results-form-grid__full"
              labelText="Autogenerate Opening Numbers"
              checked={generate}
              onChange={(_, { checked }) => setGenerate(checked)}
            />
            <TextInput
              id="do515-email"
              className="results-form-grid__wide results-form-grid__row-start"
              labelText="District Inbox Email"
              helperText="Notified of new district inbox items."
              maxLength={EMAIL_MAX}
              value={email}
              invalid={!!fieldError(failure, 'inboxNotifierEmail')}
              invalidText={fieldError(failure, 'inboxNotifierEmail')}
              onChange={(e) => setEmail(e.target.value)}
            />
          </div>
          <div className="results-form-actions">
            <Button type="submit" size="md" disabled={!(can(SAVE) && !!options?.canSave)}>
              Save
            </Button>
          </div>
        </form>
      </section>
    </div>
  );
};

export default DistrictOptionsPage;
