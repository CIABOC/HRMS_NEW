import { useQuery } from '@tanstack/react-query';
import { api, type AppraisalStatus, type Criterion, type Kpi, type KpiSet, type Measure, type Period, type PolicyVersion } from '../../api';
import { Badge } from '../../ui';

/** Full precision is kept on the server; two decimals on screen. */
export const n2 = (v: number | null | undefined) => (v === null || v === undefined ? '–' : v.toLocaleString('en-LK', { minimumFractionDigits: 2, maximumFractionDigits: 2 }));
export const n0 = (v: number | null | undefined) => (v === null || v === undefined ? '–' : v.toLocaleString('en-LK', { maximumFractionDigits: 2 }));
export const rs = (v: number | null | undefined) => (v === null || v === undefined ? '–' : 'Rs. ' + v.toLocaleString('en-LK', { minimumFractionDigits: 2, maximumFractionDigits: 2 }));

export const statusLabel: Record<AppraisalStatus, string> = {
  PLANNING: 'Planning goals', IN_PROGRESS: 'In progress', SUPERVISOR_REVIEW: 'With supervisor', REVIEW: 'With reviewing officer',
  APPROVED: 'Approved, awaiting employee', APPEALED: 'Under appeal', FINAL: 'Final',
};
const statusTone: Record<AppraisalStatus, 'grey' | 'blue' | 'amber' | 'green' | 'gold' | 'red'> = {
  PLANNING: 'grey', IN_PROGRESS: 'blue', SUPERVISOR_REVIEW: 'amber', REVIEW: 'amber', APPROVED: 'gold', APPEALED: 'red', FINAL: 'green',
};
export const AppraisalBadge = ({ status }: { status: AppraisalStatus }) => <Badge tone={statusTone[status]}>{statusLabel[status]}</Badge>;

export const measureLabel: Record<Measure, string> = {
  NUMBER: 'Number', PERCENTAGE: 'Percentage', TIMELINESS: 'Timeliness', MILESTONE: 'Milestones', QUALITY: 'Quality / compliance',
};

export const usePeriods = () => useQuery({ queryKey: ['perf', 'periods'], queryFn: () => api.get<Period[]>('/performance/periods') });
export const useKpis = () => useQuery({ queryKey: ['perf', 'kpis'], queryFn: () => api.get<Kpi[]>('/performance/kpis') });
export const useCriteria = () => useQuery({ queryKey: ['perf', 'criteria'], queryFn: () => api.get<Criterion[]>('/performance/criteria') });
export const useKpiSets = () => useQuery({ queryKey: ['perf', 'sets'], queryFn: () => api.get<KpiSet[]>('/performance/kpi-sets') });
export const usePolicies = () => useQuery({ queryKey: ['perf', 'policies'], queryFn: () => api.get<PolicyVersion[]>('/performance/policies') });

/** A number input that keeps an empty box as null. */
export const num = (v: string) => (v.trim() === '' ? null : Number(v));
export const str = (v: number | null | undefined) => (v === null || v === undefined ? '' : String(v));
