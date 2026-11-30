import { test, expect } from '@playwright/test';
test.use({ trace: 'off', screenshot: 'off', video: 'off' });
test('document answer verification and owned feedback survive a conversation reload', async ({ page }) => {
  test.skip(process.env.E2E_AI_KNOWLEDGE_ENABLED !== 'true' || !process.env.E2E_CUSTOMER_PASSWORD || !process.env.E2E_KNOWLEDGE_QUESTION, 'Enable knowledge and provide a question with indexed authorized evidence');
  test.setTimeout(180_000); page.setDefaultTimeout(30_000);
  let financialPosts = 0;
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (route.request().method() === 'POST' && (/^\/api\/v1\/transfers$/.test(url.pathname) || /\/ai\/transfers\/[^/]+\/confirm$/.test(url.pathname))) { financialPosts++; await route.abort(); return; }
    await route.continue();
  });
  await page.goto('/login'); await expect(page.getByRole('button', { name: /sign in/i })).toBeVisible({ timeout: 60_000 });
  await page.getByRole('button', { name: /sign in/i }).click();
  await page.getByLabel(/username or email/i).fill(process.env.E2E_CUSTOMER_USER ?? 'demo'); await page.locator('input[type="password"]').fill(process.env.E2E_CUSTOMER_PASSWORD!);
  await page.getByRole('button', { name: /sign in/i }).click(); await expect(page).toHaveURL(/\/banking/);
  const assistant = page.getByRole('complementary', { name: 'AI banking assistant' });
  await assistant.getByRole('button', { name: 'New conversation', exact: true }).click();
  const response = page.waitForResponse(r => new URL(r.url()).pathname === '/api/v1/ai/chat' && r.request().method() === 'POST');
  await assistant.getByRole('textbox', { name: 'Message the AI assistant' }).fill(process.env.E2E_KNOWLEDGE_QUESTION!);
  await assistant.getByRole('button', { name: 'Send', exact: true }).click();
  const reply = await (await response).json(); expect(reply.verification.status).toBe('VERIFIED'); expect(reply.verification.attempts).toBeLessThanOrEqual(2); expect(reply.messageId).toBeTruthy();
  let feedback = assistant.getByLabel('Document answer feedback');
  await expect(feedback.getByText('Checked against source')).toBeVisible();
  let saved = page.waitForResponse(r => r.request().method() === 'PUT' && new URL(r.url()).pathname === `/api/v1/ai/messages/${reply.messageId}/feedback`);
  await feedback.getByRole('button', { name: 'Helpful', exact: true }).click(); expect((await saved).status()).toBe(200);
  await expect(feedback.getByRole('button', { name: 'Helpful', exact: true })).toHaveAttribute('aria-pressed', 'true');
  await feedback.getByRole('button', { name: 'Not helpful', exact: true }).click();
  await feedback.getByRole('combobox', { name: 'Feedback reason', exact: true }).press('ArrowDown');
  await page.getByText('Answer is incomplete', { exact: true }).click();
  saved = page.waitForResponse(r => r.request().method() === 'PUT' && new URL(r.url()).pathname === `/api/v1/ai/messages/${reply.messageId}/feedback`);
  await feedback.getByRole('button', { name: 'Send feedback', exact: true }).click(); expect((await saved).status()).toBe(200);
  await page.reload();
  feedback = page.getByRole('complementary', { name: 'AI banking assistant' }).getByLabel('Document answer feedback');
  await expect(feedback.getByRole('button', { name: 'Not helpful', exact: true })).toHaveAttribute('aria-pressed', 'true', { timeout: 60_000 });
  await expect(feedback.getByText('Feedback saved')).toBeVisible(); expect(financialPosts).toBe(0);
});
