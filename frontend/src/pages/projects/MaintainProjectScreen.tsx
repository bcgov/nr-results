import {
  Button,
  InlineNotification,
  Select,
  SelectItem,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
  Tile,
} from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useEffect, useMemo, useState, type FC } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import { Modal } from '@/components/Modal';
import ReadOnlyField from '@/components/ReadOnlyField';
import ClientComboBox from '@/components/ClientComboBox';
import ActivityLookup from '@/components/search/ActivityLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useMessageToasts } from '@/context/notification/useErrorToast';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import PageLayout from '@/pages/PageLayout';

import {
  A525,
  assignActivities,
  deleteProject,
  getBlankProject,
  getProject,
  lookupProject,
  maintainProjectPath,
  removeProjectUnit,
  saveProject,
  saveProjectUnit,
  type Project,
  type ProjectSaveRequest,
  type ProjectScreen,
  type ProjectUnit,
} from './projectsApi';
import './projects.scss';

const PROJECT_FORM = 'proj525-project';
const UNIT_FORM = 'proj525-unit';

/** Legacy results525MaintainProject.jsp confirm texts. */
export const CONFIRM_DELETE_PROJECT = 'Do you wish to delete this Project?';
export const CONFIRM_REMOVE_COMPLETED =
  'This Activity has results entered.  Do you still wish to remove it from the Project?';

type Form = Omit<ProjectSaveRequest, 'revisionCount'>;

const EMPTY_FORM: Form = {
  orgUnitNo: '',
  silvBaseCode: '',
  projectSequence: '',
  distAdminZone: '',
  projectLocation: '',
  clientNumber: '',
  projectStatusCode: 'PLN',
  viewDate: '',
  startDate: '',
  coordinatorUserid: '',
  unitBidCode: '',
  crewContractHireCode: '',
  totalOverheadCost: '',
};

/** The form of a loaded project, or the blank form with the defaults (a district user's org unit, Planned). */
function formOf(p: Project | null, defaultOrg: string): Form {
  if (!p) return { ...EMPTY_FORM, orgUnitNo: defaultOrg };
  return {
    orgUnitNo: p.orgUnitNo,
    silvBaseCode: p.silvBaseCode,
    projectSequence: p.projectSequence,
    distAdminZone: p.distAdminZone,
    projectLocation: p.projectLocation,
    clientNumber: p.clientNumber,
    projectStatusCode: p.projectStatusCode,
    viewDate: p.viewDate,
    startDate: p.startDate,
    coordinatorUserid: p.coordinatorUserid,
    unitBidCode: p.unitBidCode,
    crewContractHireCode: p.crewContractHireCode,
    totalOverheadCost: p.totalOverheadCost,
  };
}

interface EditRow {
  unit: ProjectUnit;
  unitBidPrice: string;
}

/**
 * RESULTS525 Maintain Project (legacy results525MaintainProject.jsp; docs/legacy/screens.md "P525"): Project ID +
 * Go, the project form with Save / Add New / Delete, the Project Units with their edit row (unit bid price), Add
 * Activity (RESULTS105 select mode) and the Project Comments link (RESULTS131 for the project).
 * `projectId` null is the blank form (menu entry, Add New). Map View is not ported (see docs/projects.md).
 */
const MaintainProjectScreen: FC<{ projectId: number | null }> = ({ projectId }) => {
  const { can, me } = useMe();
  const navigate = useNavigate();
  const location = useLocation();
  // A message carried over a navigation (Save of a new project, Delete), as legacy showed it on the next page.
  const flash = (location.state as { message?: string } | null)?.message;
  const { confirmDiscard } = useUnsavedChanges();
  const orgUnits = useCodeList('sil.lookup.districtOrgUnitCode');
  const adminZones = useCodeList('results.lookup.allAdminZones');
  const bases = useCodeList('sil.lookup.baseCodes');
  const statuses = useCodeList('results.lookup.projectStatus');
  const unitBidCodes = useCodeList('results.lookup.UnitBidCodes');
  const crewCodes = useCodeList('results.lookup.CrewHire');

  const [screen, setScreen] = useState<{ key: string; data: ProjectScreen | null } | null>(null);
  const [form, setForm] = useState<Form>(EMPTY_FORM);
  const [loaded, setLoaded] = useState<Form>(EMPTY_FORM);
  const [clientName, setClientName] = useState('');
  // Remounts the Contractor box to show the form's client again after a pick is refused.
  const [clientBoxKey, setClientBoxKey] = useState(0);
  const [searchId, setSearchId] = useState('');
  const [failure, setFailure] = useState<Error | null>(null);
  const [edit, setEdit] = useState<EditRow | null>(null);
  const [confirm, setConfirm] = useState<
    { kind: 'delete' } | { kind: 'remove'; unit: ProjectUnit } | null
  >(null);
  const [adding, setAdding] = useState(false);
  const [busy, setBusy] = useState(false);

  const key = projectId == null ? 'new' : String(projectId);
  const defaultOrg = me?.orgLevel === 'D' && me.orgUnitNo != null ? String(me.orgUnitNo) : '';

  const show = (data: ProjectScreen) => {
    const f = formOf(data.project, defaultOrg);
    setScreen({ key, data });
    setForm(f);
    setLoaded(f);
    setClientName(data.project?.clientName ?? '');
    setSearchId(data.project?.projectId ?? '');
    setEdit(null);
  };

  useEffect(() => {
    let live = true;
    (projectId == null ? getBlankProject() : getProject(projectId))
      .then((data) => {
        if (!live) return;
        const f = formOf(data.project, defaultOrg);
        setScreen({ key, data });
        setForm(f);
        setLoaded(f);
        setClientName(data.project?.clientName ?? '');
        setSearchId(data.project?.projectId ?? '');
        setEdit(null);
        setFailure(null);
      })
      .catch((e: unknown) => {
        if (!live) return;
        setScreen({ key, data: null });
        setFailure(e instanceof Error ? e : new Error(String(e)));
      });
    return () => {
      live = false;
    };
  }, [projectId, key, defaultOrg]);

  const data = screen?.key === key ? screen.data : null;
  // ERROR messages go to the snackbar; the confirmations stay inline.
  const messages = useMessageToasts(data?.messages);
  const project = data?.project ?? null;
  const units = data?.units ?? [];
  const saved = project !== null;
  const perm = data?.userPermission ?? false;
  const status = project?.projectStatusCode ?? '';

  const dirty = JSON.stringify(form) !== JSON.stringify(loaded);
  useDirtyForm(PROJECT_FORM, dirty);
  useDirtyForm(UNIT_FORM, edit !== null && edit.unitBidPrice !== edit.unit.unitBidPrice);

  const zones = useMemo(() => {
    const prefix = `${form.orgUnitNo}|`;
    return form.orgUnitNo
      ? adminZones.entries
          .filter((z) => z.code.startsWith(prefix))
          .map((z) => ({ code: z.code.slice(prefix.length), description: z.description }))
      : [];
  }, [adminZones.entries, form.orgUnitNo]);

  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }));

  // MaintainProjectsButtonManager: the button's action and getUserPermission, then the button's own state.
  const on = (button: string) => can(`${A525}/${button}`) && perm;
  const saveOn = on('Save');
  const addNewOn = on('Add New') && !(data?.projectView ?? true);
  const deleteOn =
    on('Delete') && saved && units.length === 0 && status !== 'ACT' && status !== 'COM';
  const addActivityOn = on('Add Activity') && saved && status !== 'CAN';
  const updateOn = on('Update') && status !== '';
  const removeOn = on('Remove');
  const saveUnitOn = on('Save Update') && edit !== null;

  const run = async (action: () => Promise<ProjectScreen>, after?: (d: ProjectScreen) => void) => {
    setBusy(true);
    setFailure(null);
    try {
      const d = await action();
      show(d);
      after?.(d);
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    } finally {
      setBusy(false);
    }
  };

  const go = () =>
    confirmDiscard(() => {
      setFailure(null);
      lookupProject(searchId)
        .then((d) => {
          if (d.project && d.project.silvicultureProjectId !== projectId) {
            navigate(maintainProjectPath(d.project.silvicultureProjectId));
          } else {
            show(d);
          }
        })
        .catch((e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e))));
    });

  const save = () =>
    confirmDiscard(
      () =>
        void run(
          () =>
            saveProject(project?.silvicultureProjectId ?? null, {
              ...form,
              revisionCount: project?.revisionCount ?? null,
            }),
          (d) => {
            if (!saved && d.project) {
              navigate(maintainProjectPath(d.project.silvicultureProjectId), {
                replace: true,
                state: { message: d.messages[0]?.text },
              });
            }
          },
        ),
      PROJECT_FORM,
    );

  const addNew = () => confirmDiscard(() => navigate('/projects/maintain/new'));

  const removeUnit = (u: ProjectUnit) =>
    project &&
    void run(() =>
      removeProjectUnit(
        project.silvicultureProjectId,
        u.activityTreatmentUnitId,
        u.atuRevisionCount,
      ),
    );

  // processClientSearchResults: project-update or ministry users take any client; others only their own.
  const mayPickClient = !!me && (me.ministry || me.roles.includes('RESULTS_PROJECT_UPDATE'));

  const text = (field: keyof Form, label: string, max: number, enabled = true) => (
    <TextInput
      id={`proj525-${field}`}
      labelText={label}
      maxLength={max}
      value={form[field]}
      disabled={!enabled}
      invalid={!!fieldError(failure, field)}
      invalidText={fieldError(failure, field)}
      onChange={(e) => set({ [field]: e.target.value })}
    />
  );

  const select = (
    field: keyof Form,
    label: string,
    options: { code: string; description: string }[],
    enabled = true,
    onChange?: (v: string) => void,
  ) => (
    <Select
      id={`proj525-${field}`}
      labelText={label}
      value={form[field]}
      disabled={!enabled}
      invalid={!!fieldError(failure, field)}
      invalidText={fieldError(failure, field)}
      onChange={(e) => (onChange ? onChange(e.target.value) : set({ [field]: e.target.value }))}
    >
      <SelectItem value="" text="" />
      {options.map((o) => (
        <SelectItem key={o.code} value={o.code} text={`${o.code} - ${o.description}`} />
      ))}
    </Select>
  );

  if (screen?.key !== key)
    return (
      <PageLayout title="Maintain Project">
        <SkeletonText paragraph lineCount={6} />
      </PageLayout>
    );

  return (
    <PageLayout title="Maintain Project">
      <div className="proj525">
        <Tile className="results-criteria">
          <div className="results-form-grid">
            <div className="results-field-with-lookup">
              <TextInput
                id="proj525-searchProjectId"
                labelText="Project ID"
                maxLength={13}
                value={searchId}
                onChange={(e) => setSearchId(e.target.value.toUpperCase())}
                invalid={!!fieldError(failure, 'searchProjectId')}
                invalidText={fieldError(failure, 'searchProjectId')}
              />
              <Button
                kind="ghost"
                size="md"
                hasIconOnly
                iconDescription="Search for a project"
                renderIcon={Search}
                disabled={!can(`${A525}/searchProjectId`)}
                onClick={() => confirmDiscard(() => navigate('/projects/search'))}
              />
              <Button size="md" disabled={!can(`${A525}/Go`)} onClick={go}>
                Go
              </Button>
            </div>
          </div>
        </Tile>

        {flash && !data?.messages.length && (
          <InlineNotification kind="success" lowContrast hideCloseButton title={flash} />
        )}
        {messages.map((m) => (
          <InlineNotification
            key={m.text}
            kind={m.kind === 'ERROR' ? 'error' : 'success'}
            lowContrast
            hideCloseButton
            title={m.text}
          />
        ))}
        <RuleErrorNotification failure={failure} />

        <section className="results-section">
          <div className="results-section__header">
            <h2 className="results-section__title">Project</h2>
          </div>
          <div className="results-form-grid">
            <ReadOnlyField label="Project Id" data-testid="proj525-parse-id">
              {project ? project.projectParseId : form.silvBaseCode}
            </ReadOnlyField>
            {text('projectSequence', 'Sequence', 4)}
            {select(
              'orgUnitNo',
              'Org Unit',
              orgUnits.entries,
              !saved,
              // Legacy "Select ORG": refilters the admin zones.
              (v) => set({ orgUnitNo: v, distAdminZone: '' }),
            )}
            {select('silvBaseCode', 'Project Type', bases.entries, !saved)}
            {select('distAdminZone', 'Admin Zone', zones)}
            {text('projectLocation', 'Location', 30)}
            {/* Contractor: a client number (no location), as one type-ahead (ClientComboBox, as nr-fta /
                nr-fsp-new) in place of legacy's number box and SIL21 magnifier; it shows the client's
                name. Typed digits are the number, as typing into legacy's box was. The magnifier was
                disabled without searchClient; the type-ahead has no lookup dialog to gate. */}
            <ClientComboBox
              key={clientBoxKey}
              id="proj525-clientNumber"
              titleText="Contractor"
              withLocation={false}
              clientNumber={form.clientNumber}
              clientName={clientName}
              invalid={!!fieldError(failure, 'clientNumber')}
              invalidText={fieldError(failure, 'clientNumber')}
              onChange={(next) => {
                const picked = !!next.clientNumber && !!next.clientName;
                // processClientSearchResults: without mayPickClient a pick only names the client
                // already there (typed or saved); another is refused and the saved one shows again.
                if (
                  picked &&
                  !mayPickClient &&
                  next.clientNumber !== form.clientNumber &&
                  next.clientNumber !== loaded.clientNumber
                ) {
                  set({ clientNumber: loaded.clientNumber });
                  setClientName(project?.clientName ?? '');
                  setClientBoxKey((k) => k + 1);
                  return;
                }
                set({ clientNumber: next.clientNumber });
                setClientName(next.clientName);
              }}
            />
            {select('projectStatusCode', 'Project Status', statuses.entries)}
            {text('viewDate', 'Viewing Date (YYYY-MM-DD)', 10)}
            {text('startDate', 'Start Date (YYYY-MM-DD)', 10)}
            {text('coordinatorUserid', 'Contract Coordinator', 30)}
            <ReadOnlyField label="Completion Date">{project?.completionDate ?? ''}</ReadOnlyField>
            {select('unitBidCode', 'Unit Bid Code', unitBidCodes.entries)}
            {select('crewContractHireCode', 'Crew Hire Code', crewCodes.entries)}
            <ReadOnlyField label={project?.avgLabel ?? 'Avg Unit Cost'} data-testid="proj525-avg">
              {project?.avgValue ?? ''}
            </ReadOnlyField>
            <ReadOnlyField
              label={project?.onSiteCostLabel ?? 'Total Planned On-Site Cost'}
              data-testid="proj525-onsite"
            >
              {project?.onSiteCostValue ?? ''}
            </ReadOnlyField>
            <ReadOnlyField label="Completed: Area (ha) / Trees / Plots">
              {`${project?.completedArea ?? ''} / ${project?.completedTrees ?? ''} / ${project?.completedPlots ?? ''}`}
            </ReadOnlyField>
            <ReadOnlyField label="Remaining: Area (ha) / Trees / Plots">
              {`${project?.remainingArea ?? ''} / ${project?.remainingTrees ?? ''} / ${project?.remainingPlots ?? ''}`}
            </ReadOnlyField>
            <ReadOnlyField label="Total Bid Price">{project?.totalBidPrice ?? ''}</ReadOnlyField>
            {text('totalOverheadCost', 'Total Overhead Cost', 10)}
            <ReadOnlyField label="Project Comments">
              {saved && can(`${A525}/Comment`) ? (
                <Button
                  kind="ghost"
                  size="sm"
                  onClick={() => confirmDiscard(() => navigate('comments'))}
                >
                  {project?.projectCommentsInd === 'Y' ? 'Yes' : 'No'}
                </Button>
              ) : project?.projectCommentsInd === 'Y' ? (
                'Yes'
              ) : (
                'No'
              )}
            </ReadOnlyField>
          </div>
          <div className="results-form-actions">
            <Button
              kind="danger--tertiary"
              disabled={!deleteOn || busy}
              onClick={() => setConfirm({ kind: 'delete' })}
            >
              Delete
            </Button>
            <Button kind="secondary" disabled={!addNewOn} onClick={addNew}>
              Add New
            </Button>
            <Button kind="primary" disabled={!saveOn || busy} onClick={save}>
              Save
            </Button>
          </div>
        </section>

        <section className="results-section">
          <div className="results-section__header">
            <h2 className="results-section__title">Project Units</h2>
            <div className="results-section__actions">
              <span className="proj525__count">
                <strong>{units.length}</strong> rows returned
              </span>
              <Button
                kind="tertiary"
                size="md"
                disabled={!addActivityOn || busy}
                onClick={() => setAdding(true)}
              >
                Add Activity
              </Button>
            </div>
          </div>
          {edit && (
            <div className="proj525__edit" data-testid="proj525-edit-row">
              <div className="results-form-grid">
                <ReadOnlyField label="Unit ID">{edit.unit.projectUnitId}</ReadOnlyField>
                <ReadOnlyField label="Opening">{edit.unit.openingMapsheet}</ReadOnlyField>
                <ReadOnlyField label="Activity">
                  {`${edit.unit.activityTreatmentUnitId} ${edit.unit.silvBaseCode} ${edit.unit.silvTechniqueCode} ${edit.unit.silvMethodCode}`}
                </ReadOnlyField>
                <ReadOnlyField label="Admin Zone">{edit.unit.distAdminZone}</ReadOnlyField>
                <ReadOnlyField label="Area">{edit.unit.treatmentAmount}</ReadOnlyField>
                <TextInput
                  id="proj525-unitBidPrice"
                  labelText="Unit Bid Price"
                  maxLength={10}
                  value={edit.unitBidPrice}
                  invalid={!!fieldError(failure, 'unitBidPrice')}
                  invalidText={fieldError(failure, 'unitBidPrice')}
                  onChange={(e) => setEdit({ ...edit, unitBidPrice: e.target.value })}
                />
                <ReadOnlyField label="Completion Date">{edit.unit.completionDate}</ReadOnlyField>
                <ReadOnlyField label="Actual Cost">{edit.unit.actualTreatmentCost}</ReadOnlyField>
              </div>
              <div className="results-form-actions">
                <Button size="sm" kind="secondary" onClick={() => setEdit(null)}>
                  Cancel
                </Button>
                <Button
                  size="sm"
                  disabled={!saveUnitOn || busy}
                  onClick={() =>
                    project &&
                    confirmDiscard(
                      () =>
                        void run(() =>
                          saveProjectUnit(
                            project.silvicultureProjectId,
                            edit.unit.activityTreatmentUnitId,
                            edit.unitBidPrice,
                            edit.unit.atuRevisionCount,
                          ),
                        ),
                      UNIT_FORM,
                    )
                  }
                >
                  Save
                </Button>
              </div>
            </div>
          )}
          {units.length === 0 ? (
            <NoRecords compact body="No activities have been added to this project yet." />
          ) : (
            <Table size="sm" aria-label="Project Units">
              <TableHead>
                <TableRow>
                  {[
                    'Unit ID',
                    'Opening',
                    'ATU',
                    'Base',
                    'Tech',
                    'Method',
                    'Admin Zone',
                    'Area',
                    'Unit Bid Price',
                    'Completion Date',
                    'Actual Cost',
                    '',
                  ].map((h) => (
                    <TableHeader key={h || 'actions'}>{h}</TableHeader>
                  ))}
                </TableRow>
              </TableHead>
              <TableBody>
                {units.map((u) => (
                  <TableRow key={u.activityTreatmentUnitId}>
                    <TableCell>{u.projectUnitId}</TableCell>
                    <TableCell>{u.openingMapsheet}</TableCell>
                    <TableCell>{u.activityTreatmentUnitId}</TableCell>
                    <TableCell>{u.silvBaseCode}</TableCell>
                    <TableCell>{u.silvTechniqueCode}</TableCell>
                    <TableCell>{u.silvMethodCode}</TableCell>
                    <TableCell>{u.distAdminZone}</TableCell>
                    <TableCell>{u.treatmentAmount}</TableCell>
                    <TableCell>{u.unitBidPrice}</TableCell>
                    <TableCell>{u.completionDate}</TableCell>
                    <TableCell>{u.actualTreatmentCost}</TableCell>
                    <TableCell className="proj525__row-actions">
                      <Button
                        kind="ghost"
                        size="sm"
                        disabled={!can(`${A525}/Details`)}
                        onClick={() =>
                          confirmDiscard(() =>
                            navigate(
                              `/openings/${u.openingId}/activities/${u.activityTreatmentUnitId}`,
                            ),
                          )
                        }
                      >
                        Details
                      </Button>
                      <Button
                        kind="ghost"
                        size="sm"
                        disabled={!updateOn}
                        onClick={() => setEdit({ unit: u, unitBidPrice: u.unitBidPrice })}
                      >
                        Update
                      </Button>
                      <Button
                        kind="ghost"
                        size="sm"
                        disabled={!removeOn || busy}
                        onClick={() =>
                          u.completionDate ? setConfirm({ kind: 'remove', unit: u }) : removeUnit(u)
                        }
                      >
                        Remove
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </section>

        <Modal
          open={confirm !== null}
          modalHeading={confirm?.kind === 'delete' ? 'Delete Project' : 'Remove Activity'}
          passiveModal
          className="results-dialog"
          preventCloseOnClickOutside
          onRequestClose={() => setConfirm(null)}
        >
          {confirm && (
            <p className="proj525__confirm">
              {confirm.kind === 'delete' ? CONFIRM_DELETE_PROJECT : CONFIRM_REMOVE_COMPLETED}
            </p>
          )}
          <div className="results-dialog__actions">
            <Button kind="tertiary" onClick={() => setConfirm(null)}>
              Cancel
            </Button>
            <Button
              kind="danger"
              onClick={() => {
                const c = confirm;
                setConfirm(null);
                if (!c || !project) return;
                if (c.kind === 'delete') {
                  void run(
                    () => deleteProject(project.silvicultureProjectId, project.revisionCount),
                    (d) =>
                      navigate('/projects/maintain/new', {
                        replace: true,
                        state: { message: d.messages[0]?.text },
                      }),
                  );
                } else {
                  removeUnit(c.unit);
                }
              }}
            >
              OK
            </Button>
          </div>
        </Modal>

        {project && (
          <ActivityLookup
            open={adding}
            project={{
              silvicultureProjectId: String(project.silvicultureProjectId),
              orgUnit: project.orgUnitNo,
              silvBaseCode: project.silvBaseCode,
            }}
            onClose={() => setAdding(false)}
            onSelect={(rows) => {
              setAdding(false);
              void run(() =>
                assignActivities(
                  project.silvicultureProjectId,
                  rows.map((r) => r.activityTreatmentUnitId),
                  project.revisionCount,
                ),
              );
            }}
          />
        )}
      </div>
    </PageLayout>
  );
};

export default MaintainProjectScreen;
