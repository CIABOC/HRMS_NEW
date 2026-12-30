/** Talks to the HRMS API. The session is an HttpOnly cookie; the CSRF token is echoed in a header. */

export class ApiError extends Error {
  constructor(public status: number, public messages: string[]) {
    super(messages.join(' '));
  }
}

const cookie = (name: string) =>
  document.cookie.split('; ').find((c) => c.startsWith(name + '='))?.slice(name.length + 1);

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (method !== 'GET') headers['X-XSRF-TOKEN'] = decodeURIComponent(cookie('XSRF-TOKEN') ?? '');
  let payload: BodyInit | undefined;
  if (body instanceof FormData) payload = body;
  else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  let res: Response;
  try {
    res = await fetch('/api' + path, { method, headers, body: payload });
  } catch {
    throw new ApiError(0, ['The server cannot be reached. Check the connection and try again.']);
  }
  if (!res.ok) {
    if (res.status === 401 && path !== '/auth/me') window.dispatchEvent(new Event('hrms:signed-out'));
    const problem = await res.json().catch(() => null);
    const fallback = res.status === 403 ? 'You do not have permission to do this.' : 'Something went wrong on the server. Try again.';
    throw new ApiError(res.status, problem?.errors ?? [problem?.detail ?? fallback]);
  }
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export const api = {
  get: <T>(path: string) => call<T>('GET', path),
  post: <T = void>(path: string, body: unknown = {}) => call<T>('POST', path, body),
  put: <T = void>(path: string, body: unknown) => call<T>('PUT', path, body),
  del: <T = void>(path: string) => call<T>('DELETE', path),
};

export const query = (params: Record<string, string | number | null | undefined>) => {
  const q = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => v !== null && v !== undefined && v !== '' && q.set(k, String(v)));
  const s = q.toString();
  return s ? '?' + s : '';
};

// ---- types ------------------------------------------------------------------------------------------------------

export type Permission =
  | 'ORG_VIEW' | 'ORG_EDIT' | 'ORG_APPROVE' | 'MASTER_EDIT' | 'ESTABLISHMENT_EDIT' | 'ESTABLISHMENT_EXCEPTION'
  | 'CADRE_EDIT' | 'CADRE_APPROVE' | 'CADRE_EXCEPTION_APPROVE' | 'EXPORT' | 'AUDIT_VIEW' | 'USER_ADMIN'
  | 'PERSON_VIEW' | 'PERSON_EDIT' | 'PERSON_RESTRICTED' | 'PERSON_FORM_ADMIN' | 'PERFORMANCE_CONFIGURE' | 'PERFORMANCE_MANAGE' | 'PERFORMANCE_DECIDE'
  | 'WORKFLOW_ADMIN' | 'RECRUITMENT_MANAGE' | 'RECRUITMENT_APPROVE' | 'VACANCY_CONFIGURE';

/**
 * scopes: for each permission, the units it is limited to; an empty list means the whole Commission.
 * roleName: the person's role, as the SSO gave it. ssoUrl: the SSO, where people manage their own account.
 */
export interface Me {
  username: string; displayName: string; roleName: string | null; permissions: Permission[]; scopes: Record<string, number[]>; ssoUrl: string;
}

export interface Named { id: number; code: string; nameEn: string; nameSi: string | null; nameTa: string | null }

export interface Ref extends Named { sortOrder: number; active: boolean; rank: number | null; allowsNesting: boolean | null }

export interface Unit extends Named {
  typeId: number; parentId: number | null; locationId: number | null; costCentreId: number | null; active: boolean;
  change: 'NEW' | 'UPDATED' | 'MOVED' | 'CLOSED' | null;
  /** Left-to-right place among the units beside it. */
  sortOrder: number;
}
export interface Category extends Named { parentId: number | null; closed: boolean; changed: boolean }
export interface DesignationNode extends Named { active: boolean; categoryId: number | null; changed: boolean }

export type Movement = 'APPOINTMENT' | 'TRANSFER' | 'PROMOTION' | 'ACTING' | 'ATTACHMENT' | 'TEMPORARY_COVER';
export type Basis = 'PERMANENT' | 'ACTING' | 'TEMPORARY';
export type PostStatus = 'ACTIVE' | 'FROZEN' | 'ABOLISHED';
export type Coverage = Basis | 'VACANT' | 'FROZEN' | 'ABOLISHED';

export interface Holder {
  occupancyId: number; employeeId: number; employeeNo: string; name: string; movement: Movement; basis: Basis; from: string; lastDay: string | null;
}
export interface Post {
  id: number; postNo: string; designationId: number; gradeId: number; unitId: number; reportsToId: number | null; status: PostStatus;
  coverage: Coverage; holders: Holder[]; change: 'MOVED' | 'REPORTING' | null;
}
export interface Snapshot { asOf: string; units: Unit[]; categories: Category[]; designations: DesignationNode[]; posts: Post[] }

export type ChangeType =
  | 'CREATE_UNIT' | 'UPDATE_UNIT' | 'MOVE_UNIT' | 'CLOSE_UNIT' | 'MOVE_POST' | 'SET_REPORTING' | 'CATEGORIZE_DESIGNATION' | 'MOVE_CATEGORY';
export interface UnitData {
  code: string | null; nameEn: string; nameSi: string | null; nameTa: string | null; typeId: number | null; parentId: number | null;
  locationId: number | null; costCentreId: number | null;
}
export interface ItemInput { type: ChangeType; targetId?: number; toId?: number | null; unit?: UnitData }
export type RequestStatus = 'DRAFT' | 'SUBMITTED' | 'RETURNED' | 'APPROVED' | 'REJECTED' | 'DISCARDED';
export interface Attachment { id: number; fileName: string; contentType: string; sizeBytes: number; uploadedBy: string; uploadedAt: string }
interface Progress {
  status: RequestStatus; createdBy: string; createdAt: string; submittedBy: string | null; submittedAt: string | null;
  decidedBy: string | null; decidedAt: string | null;
}
export interface ChangeSetSummary extends Progress { id: number; changeNo: string; title: string; effectiveDate: string; itemCount: number }
export interface ChangeSet extends Progress {
  id: number; changeNo: string; title: string; effectiveDate: string; reason: string | null; referenceNo: string | null; decisionRemarks: string | null;
  items: { id: number; type: ChangeType; targetId: number; target: string; fromId: number | null; from: string | null; toId: number | null; to: string | null; unit: UnitData | null }[];
  issues: string[]; attachments: Attachment[];
}

export interface CadreRow {
  designationId: number | null; gradeId: number | null; unitId: number | null; designation: string | null; grade: string | null; unit: string | null;
  approved: number; filled: number; vacant: number; acting: number; temporary: number; frozen: number; excess: number;
}
export interface CadreHistoryRow {
  designation: string; grade: string; unit: string; previous: number; approved: number; from: string; lastDay: string | null; replacedSameDay: boolean;
  sourceNo: string; approvingAuthority: string | null; referenceNo: string | null; exceptionReason: string | null; approvedBy: string;
}
export interface CadreRequest extends Progress {
  id: number; requestNo: string; designationId: number; gradeId: number; unitId: number; line: string; oldCount: number; newCount: number;
  effectiveDate: string; approvingAuthority: string; referenceNo: string; reason: string | null; reductionAction: 'FROZEN' | 'ABOLISHED';
  exceptionReason: string | null; decisionRemarks: string | null; filled: number; issues: string[]; attachments: Attachment[];
}
export interface Baseline { approved: number; filled: number; activePosts: number; frozenPosts: number; laterChange: string | null }

export type EndReason = 'RETIREMENT' | 'RESIGNATION' | 'END_OF_CONTRACT' | 'END_OF_SECONDMENT' | 'TERMINATION' | 'DEATH' | 'TRANSFER' | 'PROMOTION' | 'END_OF_COVER' | 'OTHER';
export interface Occupancy {
  id: number; postId: number; postNo: string; employeeId: number; employeeNo: string; employeeName: string; movement: Movement; basis: Basis; from: string;
  lastDay: string | null; endReason: EndReason | null; authority: string; referenceNo: string | null; remarks: string | null; exceptionReason: string | null;
  recordedBy: string; current: boolean; canEnd: boolean;
}
export interface PostDetail {
  id: number; postNo: string; designationId: number; gradeId: number; occupancies: Occupancy[];
  versions: { from: string; lastDay: string | null; replacedSameDay: boolean; unitId: number; reportsToId: number | null; reportsTo: string | null; status: PostStatus; source: string; recordedBy: string }[];
}
export interface Employee { id: number; employeeNo: string; fullName: string; nameWithInitials: string; active: boolean; currentPostNo: string | null; personId: number | null }
/** A person who has signed in. Role and permissions are as the SSO gave them at the last sign-in. */
export interface UserRow {
  id: number; username: string; displayName: string; active: boolean; linkedToSso: boolean; lastLoginAt: string | null; accessCheckedAt: string | null;
  roleCode: string | null; roleName: string | null; permissions: Permission[]; limitedTo: number[]; employeeId: number | null; email: string | null;
}
export interface LimitRow {
  id: number; unitId: number; from: string; lastDay: string | null; current: boolean; ended: boolean; reason: string; assignedBy: string; assignedAt: string;
  endedBy: string | null; endedAt: string | null; endReason: string | null;
}
export interface LoginRow { at: string; action: string; summary: string; ipAddress: string | null }
/** code: the permission's code in the SSO, such as org.view. */
export interface PermissionInfo { name: Permission; code: string; module: string; action: string; description: string; unitScoped: boolean }
export interface SsoInfo { url: string; clientId: string; permissions: PermissionInfo[] }
export interface AuditRow {
  id: number; occurredAt: string; username: string; action: string; entityType: string; entityId: number | null; summary: string; reason: string | null;
  details: Record<string, unknown> | null; ipAddress: string | null;
}

// ---- personal files -----------------------------------------------------------------------------------------------

export type FieldType = 'TEXT' | 'TEXTAREA' | 'NUMBER' | 'DATE' | 'CHOICE' | 'YES_NO' | 'EMAIL' | 'PHONE';
export type CoreField = 'TITLE' | 'LAST_NAME' | 'INITIALS' | 'NAMES_BY_INITIALS' | 'GENDER' | 'DATE_OF_BIRTH' | 'NIC_NO' | 'PASSPORT_NO'
  | 'PERSON_NAME' | 'PERSON_DOB' | 'RELATIONSHIP';
export interface FormField {
  id: number; sectionId: number; code: string; labelEn: string; labelSi: string | null; labelTa: string | null; fieldType: FieldType;
  options: string[]; required: boolean; core: CoreField | null; scanLabels: string[]; help: string | null; sortOrder: number; active: boolean;
  /** Shown only when the answer to this question (in a table, in the same row) is one of showIfValues. */
  showIfField: string | null; showIfValues: string[];
}
export interface FormSection {
  id: number; code: string; titleEn: string; titleSi: string | null; titleTa: string | null; kind: 'FIELDS' | 'TABLE'; linksPersons: boolean;
  relationship: string | null; help: string | null; sortOrder: number; active: boolean; fields: FormField[];
}
export interface DocumentType {
  id: number; code: string; nameEn: string; nameSi: string | null; nameTa: string | null; parentId: number | null; required: boolean;
  help: string | null; sortOrder: number; active: boolean;
  /** PDF: scanned images are turned into a PDF when uploaded. PDF_OR_IMAGE: images are kept as they are. */
  fileFormat: 'PDF' | 'PDF_OR_IMAGE';
  /** Medical, disciplinary and similar documents: only users with PERSON_RESTRICTED see their details and pages. */
  restricted: boolean;
}

/** The answers on a data sheet, keyed by field code. */
export interface FileData { fields: Record<string, string>; tables: Record<string, Record<string, string>[]> }
export type PersonRole = 'CANDIDATE' | 'EMPLOYEE' | 'FORMER_EMPLOYEE' | 'DEPENDANT';
export type FileSource = 'MANUAL' | 'SCAN' | 'SYSTEM';
export interface PersonSummary {
  id: number; personNo: string; nameWithInitials: string; fullName: string; nicNo: string | null; dateOfBirth: string | null; gender: string | null;
  roles: PersonRole[]; employeeId: number | null; employeeNo: string | null; candidateStatus: string | null; versionNo: number; updatedAt: string;
}
export interface FileVersion { id: number; versionNo: number; data: FileData; source: FileSource; note: string | null; createdBy: string; createdAt: string }
export interface PersonDetail {
  person: PersonSummary; appliedFor: string | null;
  relations: { personId: number; personNo: string; name: string; relationship: string; namedHere: boolean }[];
  file: FileVersion | null;
}
export interface VersionInfo { id: number; versionNo: number; source: FileSource; note: string | null; createdBy: string; createdAt: string }
export interface PersonDocument {
  id: number; documentTypeId: number; documentDate: string | null; referenceNo: string | null; remarks: string | null; createdBy: string; createdAt: string;
  files: Attachment[];
  restricted: boolean;
  /** A restricted document seen without the permission: its reference, remarks and pages are not sent. */
  withheld: boolean;
  /** Documents are never deleted; one filed by mistake is voided with a reason. */
  voidedBy: string | null; voidedAt: string | null; voidReason: string | null;
}

// ---- performance --------------------------------------------------------------------------------------------------

export type Measure = 'NUMBER' | 'PERCENTAGE' | 'TIMELINESS' | 'MILESTONE' | 'QUALITY';
export type Direction = 'HIGHER' | 'LOWER';
export type Component = 'BEHAVIOUR' | 'DEVELOPMENT';
export interface Kpi {
  id: number; code: string; name: string; description: string | null; jobFamily: string | null; measure: Measure; direction: Direction;
  unitLabel: string | null; defaultTarget: number | null; cap: number | null; active: boolean; updatedBy: string; updatedAt: string;
}
export interface Criterion { id: number; code: string; name: string; description: string | null; component: Component; active: boolean }
export interface KpiSetItem { id: number; kpiId: number | null; criterionId: number | null; weight: number; target: number | null; sortOrder: number }
export interface KpiSet { id: number; name: string; jobFamily: string | null; designationId: number | null; active: boolean; items: KpiSetItem[] }
export interface PolicyConfig {
  workWeight: number; behaviourWeight: number; developmentWeight: number; scoreCap: number; demeritCap: number;
  severities: { code: string; name: string; points: number }[]; ratingScale: { label: string; score: number }[];
  bands: { min: number; category: string; recommendation: string }[];
  incrementMinNepi: number; cpiWeights: number[]; cpiMinYearNepi: number;
  priWeights: { career: number; qualifications: number; experience: number; merit: number };
}
export interface PolicyVersion {
  id: number; versionNo: number; status: 'DRAFT' | 'PUBLISHED'; effectiveFrom: string | null; config: PolicyConfig; note: string | null;
  createdBy: string; createdAt: string; publishedBy: string | null; publishedAt: string | null;
}
export type PeriodStatus = 'PLANNING' | 'OPEN' | 'CLOSED';
export interface Period { id: number; code: string; name: string; startDate: string; endDate: string; status: PeriodStatus; policyVersionId: number }
export interface Objective { id: number; periodId: number; unitId: number | null; parentId: number | null; title: string; description: string | null; sortOrder: number }

export type AppraisalStatus = 'PLANNING' | 'IN_PROGRESS' | 'SUPERVISOR_REVIEW' | 'REVIEW' | 'APPROVED' | 'APPEALED' | 'FINAL';
export type Part = 'EMPLOYEE' | 'SUPERVISOR' | 'REVIEWER' | 'HR' | 'DECIDER';
export interface AppraisalSummary {
  id: number; periodId: number; period: string; employeeId: number; employeeNo: string; employeeName: string; supervisor: string; reviewer: string;
  status: AppraisalStatus; nepi: number | null; category: string | null; parts: Part[]; actionNeeded: boolean;
}
export interface Line {
  id: number; kpiId: number | null; objectiveId: number | null; title: string; measure: Measure; direction: Direction; unitLabel: string | null;
  target: number; weight: number; cap: number | null; selfActual: number | null; actual: number | null; selfNote: string | null;
  supervisorNote: string | null; excludedReason: string | null; sortOrder: number;
}
export interface Rating { id: number; criterionId: number; name: string; component: Component; weight: number; selfScore: number | null; score: number | null; note: string | null }
export interface Demerit {
  id: number; eventDate: string; description: string; severity: string; points: number; status: 'PROPOSED' | 'APPROVED' | 'OVERTURNED';
  employeeResponse: string | null; proposedBy: string; proposedAt: string; decidedBy: string | null; decidedAt: string | null; decisionNote: string | null;
}
export interface ScoreResult {
  lines: { id: number; title: string; target: number; actual: number | null; weight: number; effectiveWeight: number; score: number | null; points: number | null; excluded: boolean }[];
  behaviour: { id: number; name: string; weight: number; effectiveWeight: number; score: number | null; points: number | null }[];
  development: { id: number; name: string; weight: number; effectiveWeight: number; score: number | null; points: number | null }[];
  components: { name: string; policyWeight: number; effectiveWeight: number; score: number | null; contribution: number | null }[];
  gepi: number | null; demeritsApproved: number; demeritCap: number; dmi: number; nepi: number | null; category: string | null;
  recommendation: string | null; complete: boolean; missing: string[];
}
export interface AppraisalEvent { id: number; occurredAt: string; username: string; action: string; fromStatus: string | null; toStatus: string | null; remarks: string | null }
export type IncrementDecision = 'PENDING' | 'APPROVED' | 'WITHHELD' | 'DEFERRED';
export interface Increment {
  id: number; appraisalId: number; performanceOk: boolean; efficiencyBarOk: boolean | null; serviceOk: boolean | null; currentBasic: number | null;
  incrementAmount: number | null; decision: IncrementDecision; decisionReason: string | null; authorityRef: string | null; preparedBy: string;
  preparedAt: string; decidedBy: string | null; decidedAt: string | null;
}
export interface AppraisalView {
  id: number; period: Period; employeeId: number; employeeNo: string; employeeName: string; employeeHasAccount: boolean; supervisor: string; reviewer: string;
  status: AppraisalStatus; statusLabel: string; employeeAgreed: boolean; supervisorAgreed: boolean; employeeComment: string | null;
  supervisorComment: string | null; reviewerComment: string | null; appealReason: string | null; appealOutcome: 'UPHELD' | 'REVISED' | null;
  appealDecision: string | null; appealDecidedBy: string | null; acknowledgedAt: string | null; approvedBy: string | null; approvedAt: string | null;
  policyVersionId: number; policy: PolicyConfig; lines: Line[]; ratings: Rating[]; demerits: Demerit[]; result: ScoreResult; selfResult: ScoreResult;
  frozenResult: ScoreResult | null; nepi: number | null; category: string | null; planProblems: string[]; parts: Part[]; actions: string[];
  evidence: Attachment[]; lineEvidence: Record<string, Attachment[]>; history: AppraisalEvent[]; increment: Increment | null; version: number;
}
export interface Officer { username: string; displayName: string; employeeId: number | null }
export interface IncrementRow {
  appraisalId: number; employeeId: number; employeeNo: string; employeeName: string; nepi: number; category: string; recommendation: string;
  performanceOk: boolean; increment: Increment | null; newBasic: number | null; eligible: boolean;
}
export interface Cpi {
  periods: { period: string; nepi: number; weight: number; contribution: number; belowMinimum: boolean }[];
  cpi: number | null; simpleAverage: number | null; periodsExpected: number; allYearsSatisfactory: boolean; minimum: number;
}
export interface Pri { parts: { name: string; weight: number; score: number; contribution: number }[]; pri: number }
export interface Career {
  employeeId: number; employeeNo: string; employeeName: string; cpi: Cpi; priWeights: PolicyConfig['priWeights'];
  assessments: { id: number; scheme: string; cpi: number; pri: number; notes: string | null; assessedBy: string; assessedAt: string }[];
}
export interface PerformanceReport {
  period: string; byStatus: Record<string, number>; byCategory: Record<string, number>; averageNepi: number | null;
  rows: { appraisalId: number; employeeNo: string; employeeName: string; status: AppraisalStatus; nepi: number | null; category: string | null; supervisor: string; reviewer: string }[];
}

// ---- approval workflow and notifications -------------------------------------------------------------------------

export type TaskStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'RETURNED' | 'FORWARDED' | 'CANCELLED';
export type RoundStatus = 'ACTIVE' | 'APPROVED' | 'REJECTED' | 'RETURNED' | 'WITHDRAWN';
export interface WorkflowTask {
  id: number; stageNo: number; step: string; approver: string; assignedUser: string | null; status: TaskStatus; decidedBy: string | null;
  actingFor: string | null; decidedAt: string | null; remarks: string | null; waitingFor: string[];
}
export interface WorkflowStage { stageNo: number; steps: string[]; state: 'DONE' | 'CURRENT' | 'UPCOMING' | 'SKIPPED' | 'NOT_REACHED' }
export interface WorkflowRound {
  id: number; versionNo: number; status: RoundStatus; currentStage: number | null; startedBy: string; startedAt: string; finishedAt: string | null;
  stages: WorkflowStage[]; tasks: WorkflowTask[];
}
/** canAct: the signed-in user can decide now; actingFor: whose delegated authority they would use. */
export interface WorkflowStatus { canAct: boolean; taskId: number | null; actingFor: string | null; canForward: boolean; note: string | null; rounds: WorkflowRound[] }
export interface InboxItem {
  taskId: number; instanceId: number; process: string; processName: string; link: string; subjectId: number; subjectRef: string; title: string;
  stageNo: number; step: string; startedBy: string; startedAt: string; waitingSince: string; actingFor: string | null;
}
export interface ActiveItem {
  instanceId: number; processName: string; link: string; subjectRef: string; title: string; startedBy: string; startedAt: string;
  currentStage: number | null; waiting: WorkflowTask[];
}
export type ApproverType = 'PERMISSION' | 'ROLE' | 'DESIGNATION' | 'USER';
export type UnitRule = 'ANY' | 'SUBJECT_UNIT';
export interface WorkflowVersionInfo {
  id: number; versionNo: number; status: 'DRAFT' | 'PUBLISHED'; effectiveFrom: string | null; note: string | null; createdBy: string; createdAt: string;
  publishedBy: string | null; publishedAt: string | null; inForce: boolean;
}
export interface WorkflowProcessView {
  code: string; name: string; category: string | null; attributes: { name: string; description: string }[]; versions: WorkflowVersionInfo[];
}
export interface WorkflowStepView {
  id?: number; stageNo: number; name: string; approverType: ApproverType; approverValue: string; unitRule: UnitRule;
  conditionAttr: string | null; conditionOp: string | null; conditionValue: string | null; description?: string;
}
export interface WorkflowVersionView { version: WorkflowVersionInfo; processCode: string; steps: WorkflowStepView[] }
export interface Choice { value: string; label: string }
export interface WorkflowOptions { permissions: Choice[]; roles: Choice[]; designations: Choice[]; users: Choice[]; processes: Choice[] }
export interface Delegation {
  id: number; delegator: string; delegate: string; processCode: string | null; validFrom: string; lastDay: string; reason: string;
  createdBy: string; createdAt: string; revokedBy: string | null; revokedAt: string | null; inForce: boolean;
}
export interface NotificationItem { id: number; title: string; link: string | null; createdAt: string; read: boolean }
export interface NotificationInbox { unread: number; items: NotificationItem[] }

// ---- recruitment ------------------------------------------------------------------------------------------------

export type AdvertStatus = 'DRAFT' | 'SUBMITTED' | 'RETURNED' | 'REJECTED' | 'APPROVED' | 'PUBLISHED' | 'CLOSED' | 'WITHDRAWN';
export type ApplicationStatus = 'RECEIVED' | 'SHORTLISTED' | 'NOT_SHORTLISTED' | 'SELECTED' | 'NOT_SELECTED';

export interface AdvertSummary {
  id: number; advertNo: string; title: string; designationId: number; designation: string; posts: number; closingDate: string;
  status: AdvertStatus; acceptingApplications: boolean; applications: number; newApplications: number; createdBy: string; createdAt: string;
}
export interface AdvertPost { id: number; postNo: string; unitId: number | null; unit: string | null; coverage: string }
export interface Advert {
  id: number; advertNo: string; title: string; designationId: number; designation: string; gradeId: number | null; grade: string | null;
  posts: AdvertPost[]; description: string; requirements: string; selectionMethod: string | null; salaryScale: string | null; closingDate: string;
  status: AdvertStatus; acceptingApplications: boolean; applications: number; createdBy: string; createdAt: string;
  submittedBy: string | null; submittedAt: string | null; decidedBy: string | null; decidedAt: string | null; decisionRemarks: string | null;
  publishedBy: string | null; publishedAt: string | null; closedBy: string | null; closedAt: string | null; closeReason: string | null;
  version: number; issues: string[]; sorId: number | null; sorNo: string | null; sorTitle: string | null;
  vacancies: { id: number; vacancyNo: string; postId: number; status: VacancyStatus }[];
}
export interface JobApplication {
  id: number; applicationNo: string; advertId: number; fullName: string; nic: string; dateOfBirth: string; gender: string | null;
  email: string; phone: string; address: string; qualifications: string; experience: string | null; submittedAt: string;
  status: ApplicationStatus; statusNote: string | null; statusBy: string | null; statusAt: string | null;
  cv: { id: number; fileName: string; sizeBytes: number }[]; version: number;
}
/** What the public careers page shows. */
export interface PublicVacancy {
  advertNo: string; title: string; designationEn: string; designationSi: string | null; designationTa: string | null; grade: string | null;
  posts: number; description: string; requirements: string; selectionMethod: string | null; salaryScale: string | null; closingDate: string; publishedAt: string;
}
export interface ApplicationReceipt { applicationNo: string; advertNo: string; title: string }

// ---- vacancies and schemes of recruitment ----------------------------------------------------------------------------

export type VacancyStatus = 'FORECAST' | 'OPEN' | 'ADVERTISED' | 'FILLED' | 'FROZEN' | 'CANCELLED';
export type VacancyCause = 'RETIREMENT' | 'RESIGNATION' | 'END_OF_CONTRACT' | 'END_OF_SECONDMENT' | 'END_OF_SERVICE_PERIOD' | 'TERMINATION'
  | 'DEATH' | 'TRANSFER' | 'PROMOTION' | 'CADRE_INCREASE' | 'NEW_POST' | 'OTHER';
export interface Vacancy {
  id: number; vacancyNo: string; postId: number; postNo: string; unitId: number | null; unit: string | null; designationId: number | null;
  designation: string | null; gradeId: number | null; grade: string | null; cause: VacancyCause; leavingEmployeeId: number | null;
  leavingEmployee: string | null; expectedDate: string; daysToGo: number; projected: boolean; status: VacancyStatus; sorId: number | null;
  sorNo: string | null; sorTitle: string | null; advertId: number | null; advertNo: string | null; advertStatus: AdvertStatus | null;
  applications: number; filledOn: string | null; filledBy: string | null; closedReason: string | null; createdAt: string; updatedAt: string;
  alerts: number; lastAlertAt: string | null;
}
export type DeliveryStatus = 'PENDING' | 'SENT' | 'FAILED' | 'NO_ADDRESS' | 'NOT_CONFIGURED' | 'CANCELLED';
export interface AlertDelivery {
  id: number; username: string; channel: 'IN_APP' | 'EMAIL'; address: string | null; status: DeliveryStatus; attempts: number;
  lastError: string | null; sentAt: string | null; readAt: string | null;
}
export interface VacancyAlert { id: number; leadDays: number; expectedDate: string; title: string; raisedAt: string; deliveries: AlertDelivery[] }
export interface VacancyDetail { vacancy: Vacancy; alerts: VacancyAlert[] }
export interface VacancySettings {
  leadDays: number[]; retirementAge: number; horizonDays: number; emailEnabled: boolean; mailServerReady: boolean;
  recipients: { id: number; kind: 'ROLE' | 'USER'; value: string; label: string;
    users: { username: string; displayName: string; hasEmail: boolean; canOpenVacancies: boolean }[] }[];
  updatedBy: string; updatedAt: string; roleChoices: Choice[]; userChoices: Choice[];
}
export interface SyncResult { created: number; changed: number; filled: number; cancelled: number; alerts: number }
export type SchemeStatus = 'DRAFT' | 'SUBMITTED' | 'RETURNED' | 'REJECTED' | 'APPROVED' | 'SUPERSEDED' | 'WITHDRAWN';
export interface Scheme {
  id: number; sorNo: string; title: string; designationId: number; designation: string; gradeId: number | null; grade: string | null;
  referenceNo: string; approvingBody: string; effectiveFrom: string; summary: string; status: SchemeStatus; createdBy: string; createdAt: string;
  submittedBy: string | null; submittedAt: string | null; decidedBy: string | null; decidedAt: string | null; decisionRemarks: string | null;
  supersededByNo: string | null; supersededAt: string | null;
  documents: { id: number; fileName: string; sizeBytes: number; uploadedBy: string; uploadedAt: string }[]; version: number; issues: string[];
}
