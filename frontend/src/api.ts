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
  | 'PERSON_VIEW' | 'PERSON_EDIT' | 'PERSON_FORM_ADMIN';

export interface Me { username: string; displayName: string; permissions: Permission[] }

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
export interface UserRow { id: number; username: string; displayName: string; active: boolean; locked: boolean; lastLoginAt: string | null; roles: string[] }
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
