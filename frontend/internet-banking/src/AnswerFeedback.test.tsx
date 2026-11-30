import { expect, it, vi } from 'vitest';
import { renderToStaticMarkup } from 'react-dom/server';
vi.mock('./api', () => ({ request: vi.fn() }));
import AnswerFeedback from './AnswerFeedback';
it('labels only verified answers as checked and restores a saved negative vote', () => {
  const html = renderToStaticMarkup(<AnswerFeedback messageId="synthetic" verification={{ status: 'VERIFIED', code: 'VERIFIED', attempts: 2 }} initialHelpful={false} />);
  expect(html).toContain('Checked against source'); expect(html).toContain('aria-pressed="true"'); expect(html).toContain('Not helpful'); expect(html).toContain('Feedback saved');
});
it('never displays a checked badge for an unverified answer', () => {
  const html = renderToStaticMarkup(<AnswerFeedback messageId="synthetic" verification={{ status: 'NEEDS_CLARIFICATION', code: 'NO_MATCH', attempts: 2 }} />);
  expect(html).not.toContain('Checked against source'); expect(html).not.toContain('Feedback saved');
});
