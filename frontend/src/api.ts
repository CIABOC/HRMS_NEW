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
    if (res.status === 401 && path !== '/auth/me' && path !== '/auth/login') window.dispatchEvent(new Event('hrms:signed-out'));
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
  | 'PERSON_VIEW' | 'PERSON_EDIT' | 'PERSON_FORM_ADMIN' | 'PERFORMANCE_CONFIGURE' | 'PERFORMANCE_MANAGE' | 'PERFORMANCE_DECIDE'
  | 'WORKFLOW_ADMIN';

/** scopes: for each permission, the units it is limited to; an empty list means the whole Commission. */
export interface Me { username: string; displayName: string; permissions: Permission[]; scopes: Record<string, number[]> }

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
export interface UserRow {
  id: number; username: string; displayName: string; active: boolean; locked: boolean; lastLoginAt: string | null; roles: string[];
  currentRoles: string[]; employeeId: number | null;
}
export interface RoleRow { code: string; name: string; permissions: Permission[] }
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
