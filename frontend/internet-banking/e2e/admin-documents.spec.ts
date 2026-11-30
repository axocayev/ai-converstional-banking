import { test, expect } from '@playwright/test';

test.use({ trace: 'off', screenshot: 'off', video: 'off' });

test('admin uploads, replaces, reindexes and deletes a synthetic document through the portal', async ({ page }) => {
  test.skip(process.env.E2E_AI_KNOWLEDGE_ENABLED !== 'true', 'Enable the AI knowledge stack and set E2E_AI_KNOWLEDGE_ENABLED=true');
  test.skip(!process.env.E2E_ADMIN_PASSWORD, 'Set E2E_ADMIN_PASSWORD from private local configuration');
  test.setTimeout(240_000); page.setDefaultTimeout(30_000);
  let financialPosts = 0;
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (route.request().method() === 'POST' && (/^\/api\/v1\/transfers$/.test(url.pathname) || /\/ai\/transfers\/[^/]+\/confirm$/.test(url.pathname))) { financialPosts++; await route.abort(); return; }
    await route.continue();
  });
  await page.goto('/login'); await expect(page.getByRole('button', { name: /sign in/i })).toBeVisible({ timeout: 60_000 }); await page.getByRole('button', { name: /sign in/i }).click();
  await page.getByLabel(/username or email/i).fill('demo-admin'); await page.locator('input[type="password"]').fill(process.env.E2E_ADMIN_PASSWORD!);
  await page.getByRole('button', { name: /sign in/i }).click(); await expect(page).toHaveURL(/\/admin/);
  await page.getByRole('tab', { name: 'Bank documents', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Bank documents', exact: true })).toBeVisible();
  const title = `Synthetic browser policy ${Date.now()}`;
  let created = false;
  const row = page.getByRole('row').filter({ has: page.getByText(title, { exact: true }) });
  try {
    await page.getByRole('button', { name: 'Upload document', exact: true }).click();
    let dialog = page.getByRole('dialog', { name: 'Upload bank document', exact: true });
    await dialog.getByLabel('Document title', { exact: true }).fill(title);
    await dialog.getByLabel('Effective date', { exact: true }).fill('2026-01-01');
    await dialog.getByRole('combobox', { name: 'Access classification', exact: true }).press('ArrowDown'); await page.getByText('Public — authenticated readers', { exact: true }).click();
    await dialog.getByLabel('Document file', { exact: true }).setInputFiles({ name: 'invalid.exe', mimeType: 'application/octet-stream', buffer: Buffer.from('Synthetic') });
    await expect(dialog.getByText('Choose a PDF, DOCX, TXT or Markdown file.')).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Upload and publish' })).toBeDisabled();
    // Prove the proxy accepts more than its default 1 MiB, then lets the backend reject invalid content.
    await dialog.getByLabel('Document file', { exact: true }).setInputFiles({ name: 'invalid.pdf', mimeType: 'application/pdf', buffer: Buffer.alloc(1100 * 1024, 120) });
    const rejected = page.waitForResponse(response => new URL(response.url()).pathname === '/api/v1/knowledge/documents' && response.request().method() === 'POST');
    await dialog.getByRole('button', { name: 'Upload and publish' }).click();
    const rejectedResponse = await rejected; expect(rejectedResponse.status()).toBe(422); expect((await rejectedResponse.json()).code).toBe('FILE_SIGNATURE');
    await dialog.getByLabel('Document file', { exact: true }).setInputFiles({ name: 'browser-policy.md', mimeType: 'text/markdown', buffer: Buffer.from('# Synthetic browser policy\nThis is a temporary UI test document.') });
    const uploaded = page.waitForResponse(response => new URL(response.url()).pathname === '/api/v1/knowledge/documents' && response.request().method() === 'POST');
    await dialog.getByRole('button', { name: 'Upload and publish' }).click();
    const response = await uploaded; expect(response.status()).toBe(201); created = true;
    await expect(dialog).toBeHidden(); await expect(row).toContainText('Version 1');
    await row.getByRole('button', { name: 'Replace', exact: true }).click();
    dialog = page.getByRole('dialog', { name: 'Replace bank document', exact: true });
    await expect(dialog.getByLabel('Document title', { exact: true })).toHaveValue(title);
    await dialog.getByLabel('Document file', { exact: true }).setInputFiles({ name: 'browser-policy.md', mimeType: 'text/markdown', buffer: Buffer.from('# Synthetic replacement\nThe temporary document has been replaced.') });
    await dialog.getByRole('button', { name: 'Publish replacement', exact: true }).click();
    await expect(dialog).toBeHidden(); await expect(row).toContainText('Version 2');
    await row.getByRole('button', { name: 'Reindex', exact: true }).click();
    dialog = page.getByRole('dialog', { name: 'Reindex bank document?', exact: true });
    await dialog.getByRole('button', { name: 'Reindex document', exact: true }).click();
    await expect(dialog).toBeHidden(); await expect(row).toContainText('Version 3');
    await row.getByRole('button', { name: 'Versions', exact: true }).click();
    dialog = page.getByRole('dialog', { name: `Document versions — ${title}`, exact: true });
    await expect(dialog.getByRole('row').filter({ hasText: /nomic-embed-text/ })).toHaveCount(3);
    await dialog.getByRole('button', { name: 'Close', exact: true }).last().click();
    await row.getByRole('button', { name: 'Delete', exact: true }).click();
    await page.getByRole('dialog', { name: 'Delete bank document?', exact: true }).getByRole('button', { name: 'Delete document', exact: true }).click();
    await expect(row).toHaveCount(0); created = false;
    await page.getByRole('button', { name: 'Refresh documents', exact: true }).click(); await expect(row).toHaveCount(0);
    expect(financialPosts).toBe(0);
  } finally {
    if (created && await row.count()) {
      await page.keyboard.press('Escape');
      await row.getByRole('button', { name: 'Delete', exact: true }).click();
      await page.getByRole('dialog', { name: 'Delete bank document?', exact: true }).getByRole('button', { name: 'Delete document', exact: true }).click();
      await expect(row).toHaveCount(0);
    }
  }
});

test('operator cannot access the document admin portal', async ({ page }) => {
  test.setTimeout(120_000);
  test.skip(!process.env.E2E_OPERATOR_PASSWORD, 'Set E2E_OPERATOR_PASSWORD from private local configuration');
  await page.goto('/login'); await expect(page.getByRole('button', { name: /sign in/i })).toBeVisible({ timeout: 60_000 }); await page.getByRole('button', { name: /sign in/i }).click();
  await page.getByLabel(/username or email/i).fill('operator'); await page.locator('input[type="password"]').fill(process.env.E2E_OPERATOR_PASSWORD!);
  await page.getByRole('button', { name: /sign in/i }).click(); await expect(page).toHaveURL(/\/operator/);
  await expect(page.getByRole('tab', { name: 'Bank documents', exact: true })).toHaveCount(0);
  await page.goto('/admin'); await expect(page).toHaveURL(/\/403/, { timeout: 60_000 });
});
