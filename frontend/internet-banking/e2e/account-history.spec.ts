import { test, expect } from '@playwright/test';
test.use({ trace: 'off', screenshot: 'off', video: 'off' });
test('transaction history overrides a transfer draft and account cards preserve the history request', async ({ page }) => {
  test.skip(process.env.E2E_AI_KNOWLEDGE_ENABLED !== 'true' || !process.env.E2E_CUSTOMER_PASSWORD, 'Enable the optional AI stack and provide private customer credentials');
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
  async function send(message: string) {
    const response = page.waitForResponse(r => new URL(r.url()).pathname === '/api/v1/ai/chat' && r.request().method() === 'POST');
    await assistant.getByRole('textbox', { name: 'Message the AI assistant' }).fill(message); await assistant.getByRole('button', { name: 'Send', exact: true }).click();
    const result = await response; expect(result.status()).toBe(200); return result.json();
  }
  const draft = await send('I want to transfer'); expect(draft.transferAction).toBeFalsy();
  const selection = await send('Last 5 transactions');
  expect(selection.accountData.status).toBe('SELECTION_REQUIRED'); expect(selection.verification).toBeFalsy(); expect(selection.transferAction).toBeFalsy(); expect(selection.answer).not.toContain('sender');
  const response = page.waitForResponse(r => new URL(r.url()).pathname === '/api/v1/ai/chat' && r.request().method() === 'POST');
  await assistant.getByRole('button', { name: /^Select account for account-1 / }).last().click();
  const read = await response; expect(read.request().postDataJSON().message).toBe('account-1'); expect(read.status()).toBe(200);
  const history = await read.json(); expect(history.accountData.status).toBe('OK'); expect(history.accountData.transactions.length).toBeLessThanOrEqual(5); expect(history.accountData.accounts[0].accountRef).toBe('account-1');
  expect(history.verification).toBeFalsy(); expect(history.transferAction).toBeFalsy(); expect(financialPosts).toBe(0);
});
