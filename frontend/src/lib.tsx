import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { createContext, useContext } from 'react';
import { api, ApiError, query, type Me, type Permission, type Ref, type Snapshot } from './api';
import { useToast } from './ui';

export const MeContext = createContext<Me | null>(null);
export const useMe = () => useContext(MeContext)!;
export const useCan = () => {
  const me = useMe();
  return (p: Permission) => me.permissions.includes(p);
};

export type RefKind = 'locations' | 'cost-centres' | 'grades' | 'designations' | 'unit-types';
export const useRefs = (kind: RefKind) =>
  useQuery({ queryKey: ['master', kind], queryFn: () => api.get<Ref[]>('/master/' + kind) });

export const useSnapshot = (asOf: string | null, changeSetId: number | null = null) =>
  useQuery({
    queryKey: ['snapshot', asOf, changeSetId],
    queryFn: () => api.get<Snapshot>('/org/snapshot' + query({ asOf, changeSetId })),
    placeholderData: (previous) => previous,
  });

/** A write. On success everything on screen is refreshed; on failure the server's reasons are shown. */
export function useSave<A, R>(fn: (arg: A) => Promise<R>, done?: string | null, after?: (result: R, arg: A) => void) {
  const client = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: fn,
    onSuccess: (result, arg) => {
      void client.invalidateQueries();
      if (done) toast.ok(done);
      after?.(result, arg);
    },
    onError: (e) => toast.error(e instanceof ApiError ? e.messages : ['Something went wrong. Try again.']),
  });
}

/** Today in Sri Lanka, as YYYY-MM-DD; the server uses the same zone. */
export const today = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Colombo' }).format(new Date());

// Dates are shown as YYYY/MM/DD everywhere.
const stamp = new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: 'Asia/Colombo' });
export const showDate = (d: string | null | undefined) => (d ? d.slice(0, 10).replaceAll('-', '/') : '');
export const showTime = (d: string | null | undefined) => {
  if (!d) return '';
  const p = Object.fromEntries(stamp.formatToParts(new Date(d)).map((x) => [x.type, x.value]));
  return `${p.year}/${p.month}/${p.day} ${p.hour}:${p.minute}`;
};

/** "END_OF_CONTRACT" to "End of contract" */
export const words = (code: string) => {
  const s = code.replaceAll('_', ' ').toLowerCase();
  return s.charAt(0).toUpperCase() + s.slice(1);
};

export const byId = <T extends { id: number }>(list: T[] | undefined) => new Map((list ?? []).map((x) => [x.id, x]));

/** The unit and everything below it. */
export function subtree(units: { id: number; parentId: number | null }[], root: number) {
  const ids = new Set([root]);
  for (let grew = true; grew; ) {
    grew = false;
    for (const u of units) if (u.parentId !== null && ids.has(u.parentId) && !ids.has(u.id)) grew = !!ids.add(u.id);
  }
  return ids;
}
