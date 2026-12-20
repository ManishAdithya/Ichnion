import { useMutation, useQuery } from '@tanstack/react-query';
import { FolderOpen } from 'lucide-react';
import { type FormEvent, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { MonitorTable } from '../components/MonitorTable';
import { Button, ButtonLink, Card, Dialog, Empty, ErrorNote, PageHeader, QueryView, TextField } from '../components/ui';
import { api, type Collection, type MonitorItem, type Page } from '../lib/api';
import { formValues } from '../lib/form';
import { toast, toastError, useRefresh } from '../lib/state';

function CollectionForm({ collection, onDone }: { collection?: Collection; onDone: () => void }) {
  const refresh = useRefresh();
  const save = useMutation({
    mutationFn: (body: object) => (collection ? api.put(`/collections/${collection.id}`, body) : api.post('/collections', body)),
    onSuccess: async () => { await refresh(); toast('Collection saved'); onDone(); },
  });
  return (
    <form className="space-y-4" onSubmit={(e: FormEvent<HTMLFormElement>) => save.mutate(formValues(e))}>
      {save.error && <ErrorNote error={save.error} />}
      <TextField label="Name" name="name" required maxLength={80} defaultValue={collection?.name} />
      <TextField label="Description (optional)" name="description" maxLength={300} defaultValue={collection?.description ?? ''} />
      <div className="flex justify-end"><Button type="submit" busy={save.isPending}>Save</Button></div>
    </form>
  );
}

export function Collections() {
  const [creating, setCreating] = useState(false);
  const list = useQuery({ queryKey: ['collections'], queryFn: () => api.get<Collection[]>('/collections') });
  return (
    <>
      <PageHeader title="Collections" description="Group the pages you watch." actions={<Button onClick={() => setCreating(true)}>New collection</Button>} />
      <Card>
        <QueryView query={list}>
          {(items) => items.length ? (
            <ul className="settle divide-y divide-line">
              {items.map((c) => (
                <li key={c.id} className="flex flex-wrap items-center gap-x-6 gap-y-1 px-5 py-4">
                  <div className="min-w-0 flex-1 basis-60">
                    <Link viewTransition to={`/app/collections/${c.id}`} className="font-medium hover:underline">{c.name}</Link>
                    {c.description && <p className="text-sm text-muted">{c.description}</p>}
                  </div>
                  <span className="text-sm text-muted">{c.monitorCount} {c.monitorCount === 1 ? 'monitor' : 'monitors'}, {c.recentChanges} {c.recentChanges === 1 ? 'change' : 'changes'} this week</span>
                </li>
              ))}
            </ul>
          ) : (
            <Empty icon={<FolderOpen className="size-7" />} title="No collections yet" action={<Button onClick={() => setCreating(true)}>New collection</Button>}>
              For example, one for job applications and one for product prices.
            </Empty>
          )}
        </QueryView>
      </Card>
      <Dialog title="New collection" open={creating} onClose={() => setCreating(false)}><CollectionForm onDone={() => setCreating(false)} /></Dialog>
    </>
  );
}

export function CollectionDetail() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const refresh = useRefresh();
  const [dialog, setDialog] = useState<'edit' | 'delete' | null>(null);
  const collection = useQuery({ queryKey: ['collection', id], queryFn: () => api.get<Collection>(`/collections/${id}`) });
  const monitors = useQuery({ queryKey: ['monitors', 'collection', id], queryFn: () => api.get<Page<MonitorItem>>(`/monitors?collection=${id}&size=100`) });
  const remove = useMutation({
    mutationFn: () => api.delete(`/collections/${id}`),
    onSuccess: async () => { await navigate('/app/collections'); await refresh(); toast('Collection deleted'); },
    onError: toastError,
  });
  const close = () => setDialog(null);
  return (
    <QueryView query={collection}>
      {(c) => (
        <>
          <PageHeader title={c.name} description={c.description} actions={
            <>
              <Button variant="secondary" onClick={() => setDialog('edit')}>Edit</Button>
              <Button variant="danger" onClick={() => setDialog('delete')}>Delete</Button>
            </>
          } />
          <Card>
            <QueryView query={monitors}>
              {(page) => page.items.length ? <MonitorTable items={page.items} /> : (
                <Empty title="This collection is empty" action={<ButtonLink to="/app/monitors">Go to monitors</ButtonLink>}>Open a monitor and choose this collection to add it.</Empty>
              )}
            </QueryView>
          </Card>
          <Dialog title="Edit collection" open={dialog === 'edit'} onClose={close}><CollectionForm collection={c} onDone={close} /></Dialog>
          <Dialog title="Delete this collection?" open={dialog === 'delete'} onClose={close}>
            <p className="text-sm text-muted">The monitors in it are kept.</p>
            <div className="mt-6 flex justify-end gap-2">
              <Button variant="secondary" onClick={close}>Keep it</Button>
              <Button variant="danger" busy={remove.isPending} onClick={() => remove.mutate()}>Delete collection</Button>
            </div>
          </Dialog>
        </>
      )}
    </QueryView>
  );
}
