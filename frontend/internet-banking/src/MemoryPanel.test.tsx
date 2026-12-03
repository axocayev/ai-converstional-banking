import { expect, it, vi } from 'vitest';
import { renderToStaticMarkup } from 'react-dom/server';
vi.mock('./api', () => ({ request: vi.fn() }));
import { MemoryContent, type Memory } from './MemoryPanel';
const render = (memory: Memory) => renderToStaticMarkup(<MemoryContent memory={memory} pending={false} onToggle={vi.fn()} onForget={vi.fn()} onClear={vi.fn()} />);
it('shows the saved state of all four memory types', () => {
  const html = render({ options: { shortTerm: true, longTerm: false, semantic: true, episodic: false }, facts: [], episodes: [], preferredAccountSaved: false });
  const state = (name: string) => html.match(new RegExp(`<button[^>]*aria-label="${name} memory"[^>]*>`))?.[0].includes('aria-checked="true"');
  expect(['Short-term', 'Long-term', 'Semantic', 'Episodic'].map(state)).toEqual([true, false, true, false]);
});
it('lists facts with their own delete button and readable topics', () => {
  const html = render({ options: { shortTerm: true, longTerm: true, semantic: true, episodic: true }, facts: [{ id: '1', text: 'I am saving for a car' }], episodes: [{ sessionId: 's', topics: ['ACCOUNT', 'LOAN'], updatedAt: '2026-01-02T00:00:00Z' }], preferredAccountSaved: true });
  expect(html).toContain('aria-label="Delete: I am saving for a car"'); expect(html).toContain('Accounts, Loans');
});
