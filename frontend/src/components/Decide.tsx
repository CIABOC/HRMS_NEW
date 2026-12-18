import { useState } from 'react';
import { api, type Permission } from '../api';
import { useI18n } from '../i18n';
import { useCan, useMe, useSave } from '../lib';
import { AreaField, Button, FormDialog } from '../ui';

const actions = {
  approve: { label: 'Approve', look: 'primary', done: 'Approved. The change is now official from its effective date.' },
  return: { label: 'Return for correction', look: 'plain', done: 'Returned for correction.' },
  reject: { label: 'Reject', look: 'danger', done: 'Rejected.' },
} as const;

/** Approve, return or reject. People never decide on what they prepared themselves; the server enforces it too. */
export function Decide({ base, request, permission, blocked }: { base: string; request: { createdBy: string; submittedBy: string | null }; permission: Permission; blocked?: boolean }) {
  const { t } = useI18n();
  const me = useMe();
  const can = useCan();
  const [action, setAction] = useState<keyof typeof actions | null>(null);
  const [remarks, setRemarks] = useState('');
  const save = useSave((a: keyof typeof actions) => api.post(`${base}/${a}`, { remarks }), action && actions[action].done, () => setAction(null));
  if (!can(permission)) return null;
  if (me.username === request.createdBy || me.username === request.submittedBy) return <span className="self-center text-ink-2">Someone else must decide on this.</span>;
  return (
    <>
      {(['reject', 'return', 'approve'] as const).map((a) => (
        <Button key={a} look={actions[a].look} disabled={a === 'approve' && blocked} onClick={() => setAction(a)}>{t(actions[a].label)}</Button>
      ))}
      {action && (
        <FormDialog title={t(actions[action].label)} onClose={() => setAction(null)} onSubmit={() => save.mutate(action)} busy={save.isPending} action={t(actions[action].label)}>
          <AreaField label={t('Remarks')} required={action !== 'approve'} maxLength={2000} hint={action === 'approve' ? 'Optional' : 'Shown to the officer who prepared it'} value={remarks} onChange={(e) => setRemarks(e.target.value)} />
        </FormDialog>
      )}
    </>
  );
}
