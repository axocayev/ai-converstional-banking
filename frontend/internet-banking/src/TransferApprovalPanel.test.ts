import { expect, it, vi } from 'vitest';
vi.mock('./api', () => ({ request:vi.fn(), ApiError:class extends Error {} }));
import { request } from './api';
import { transferApprovals } from './TransferApprovalPanel';

it('uses an explicit authenticated confirmation endpoint and never sends transfer payload fields', async () => {
 vi.mocked(request).mockResolvedValue({status:'PROCESSING'});
 await transferApprovals.confirm('opaque-action');
 expect(request).toHaveBeenLastCalledWith('ai/transfers/opaque-action/confirm',{confirmed:true},'POST');
});
it('status checks and restored sessions only read actions', async () => {
 await transferApprovals.get('action');
 expect(request).toHaveBeenLastCalledWith('ai/transfers/action');
 await transferApprovals.list('session');
 expect(request).toHaveBeenLastCalledWith('ai/sessions/session/transfers');
});
it('cancellation uses its own endpoint and never calls confirmation', async () => {
 await transferApprovals.cancel('action');
 expect(request).toHaveBeenLastCalledWith('ai/transfers/action/cancel',{},'POST');
});

it('Check status reconciles the selected action before reloading every saved transfer in the conversation', async () => {
 vi.mocked(request).mockReset();
 const rows=[{actionId:'selected',status:'COMPLETED'},{actionId:'other',status:'PROCESSING'}];
 vi.mocked(request).mockResolvedValueOnce(rows[0]).mockResolvedValueOnce(rows);
 await expect(transferApprovals.refresh('selected','session')).resolves.toEqual(rows);
 expect(request).toHaveBeenNthCalledWith(1,'ai/transfers/selected');
 expect(request).toHaveBeenNthCalledWith(2,'ai/sessions/session/transfers');
 expect(request).toHaveBeenCalledTimes(2);
});
