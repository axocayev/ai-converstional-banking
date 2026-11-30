/* Optional real-browser OIDC test. Requires playwright-core and a local Chromium executable.
 * Credentials are read only from private .env; tokens and passwords are never printed.
 */
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { chromium } = require('playwright-core');

const root = path.resolve(__dirname, '..');
const local = Object.fromEntries(fs.readFileSync(path.join(root, '.env'), 'utf8').split('\n')
  .filter(line => line && !line.startsWith('#')).map(line => { const i = line.indexOf('='); return [line.slice(0, i), line.slice(i + 1)]; }));
const env = { ...local, ...process.env };
const base = env.BROWSER_BASE_URL ?? 'http://localhost:3000';

(async () => {
  const args = ['--no-sandbox', '--disable-dev-shm-usage'];
  if (env.BROWSER_HOST_RULES) args.push(`--host-resolver-rules=${env.BROWSER_HOST_RULES}`);
  const browser = await chromium.launch({ executablePath: env.CHROME_PATH ?? '/usr/bin/chromium', headless: true, args });
  try {
    const page = await browser.newPage();
    let sawPkce = false;
    page.on('request', req => {
      const url = new URL(req.url());
      if (url.pathname.endsWith('/protocol/openid-connect/auth')) {
        assert.equal(url.searchParams.get('response_type'), 'code');
        assert.equal(url.searchParams.get('code_challenge_method'), 'S256');
        assert.ok(url.searchParams.get('code_challenge'));
        sawPkce = true;
      }
    });
    async function login(username, passwordKey, workspace) {
      await page.getByRole('button', { name: 'Sign in', exact: true }).click();
      await page.locator('#username').fill(username);
      await page.locator('#password').fill(env[passwordKey]);
      await page.locator('#kc-login').click();
      await page.waitForURL(`${base}/${workspace}`, { timeout: 30_000 });
      await page.getByRole('button', { name: 'Sign out', exact: true }).waitFor();
    }
    async function assertNoStoredTokens() {
      const stored = await page.evaluate(() => [localStorage, sessionStorage].flatMap(store =>
        Object.keys(store).map(key => [key, store.getItem(key)])));
      assert.ok(stored.every(([key, value]) => !/access_token|refresh_token/i.test(key)
        && !/eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/.test(value ?? '')), 'Tokens must not be persisted in browser storage');
    }
    async function logout() {
      await page.getByRole('button', { name: 'Sign out', exact: true }).click();
      await page.getByRole('button', { name: 'Sign in', exact: true }).waitFor({ timeout: 30_000 });
    }
    await page.goto(base);
    await login('demo', 'DEMO_USER_PASSWORD', 'banking');
    assert.ok(sawPkce);
    await page.getByRole('heading', { name: 'My profile', exact: true }).waitFor();
    await page.getByText('Customer number', { exact: true }).waitFor();
    await page.getByRole('button', { name: 'Save profile', exact: true }).click();
    await page.getByText('Your profile has been saved.', { exact: true }).waitFor();
    await assertNoStoredTokens();
    await page.getByRole('menuitem', { name: 'Accounts', exact: true }).click();
    const firstHistory = page.waitForResponse(response => response.url().includes('/transactions?page=0&size=10') && response.status() === 200);
    await page.getByRole('button', { name: 'View history', exact: true }).first().click();
    const history = await (await firstHistory).json();
    assert.ok(Array.isArray(history.items));
    if (history.items.length) assert.equal(typeof history.items[0].amount, 'string');
    if (history.totalElements > 10) {
      const historyPage = page.waitForResponse(response => response.url().includes('/transactions?page=1&size=10') && response.status() === 200);
      await page.getByRole('dialog').getByTitle('Next Page', { exact: true }).click();
      await historyPage;
    }
    await page.getByRole('dialog').getByLabel('Close', { exact: true }).click();
    console.log('PASS browser: account balances and live transaction history with server-side paging');
    const catalogResponse = page.waitForResponse(response => response.url().includes('/loans/products?size=100') && response.status() === 200);
    await page.getByRole('menuitem', { name: 'Loans', exact: true }).click();
    const catalog = await (await catalogResponse).json();
    assert.ok(catalog.items.some(product => product.name === 'Personal Loan' && typeof product.annualInterestRate === 'string'));
    await page.getByText('Personal Loan', { exact: true }).first().waitFor();
    await page.getByText('Application history', { exact: true }).waitFor();
    await page.getByText('Your loans', { exact: true }).waitFor();
    console.log('PASS browser: loan products, application form/history and loan balances');
    await page.goto(base + '/operator');
    await page.getByText('Access denied', { exact: true }).waitFor();
    await page.getByRole('button', { name: 'Return to workspace' }).click();
    await page.waitForURL(base + '/banking');
    console.log('PASS browser: PKCE customer login, current user, memory-only tokens, role-protected route');

    // Advance only this page's clock and deny refresh, without changing realm lifetimes or issuing tokens.
    await page.route('**/protocol/openid-connect/token', route => {
      if (new URLSearchParams(route.request().postData() ?? '').get('grant_type') === 'refresh_token') {
        return route.fulfill({ status: 400, contentType: 'application/json', body: '{"error":"invalid_grant"}' });
      }
      return route.continue();
    });
    await page.evaluate(() => {
      const NativeDate = Date;
      globalThis.Date = class extends NativeDate {
        constructor(...args) { super(...(args.length ? args : [NativeDate.now() + 280_000])); }
        static now() { return NativeDate.now() + 280_000; }
      };
    });
    await page.getByText('Your session has expired', { exact: true }).waitFor({ timeout: 35_000 });
    await assertNoStoredTokens();
    await page.getByRole('button', { name: 'Sign in again', exact: true }).click();
    await page.waitForURL(base + '/banking', { timeout: 30_000 });
    await logout();
    console.log('PASS browser: denied refresh shows expired session, sign-in recovery and Keycloak logout');

    await login('operator', 'DEMO_OPERATOR_PASSWORD', 'operator');
    await page.getByRole('heading', { name: 'Loan applications', exact: true }).waitFor();
    await assertNoStoredTokens();
    await logout();
    await login('demo-admin', 'DEMO_ADMIN_PASSWORD', 'admin');
    await page.getByRole('heading', { name: 'Administration access', exact: true }).waitFor();
    await page.getByText(/products:manage/).waitFor();
    await assertNoStoredTokens();
    await logout();
    console.log('PASS browser: operator and admin workspaces, scoped permissions and logout');
    if (env.DEMO_BLOCKED_CUSTOMER_PASSWORD) {
      await login('demo-blocked', 'DEMO_BLOCKED_CUSTOMER_PASSWORD', 'banking');
      await page.getByText('Your profile is blocked. Contact the bank to request a review.', { exact: true }).waitFor();
      assert.ok(await page.getByRole('button', { name: 'Save profile', exact: true }).isDisabled());
      await logout();
      console.log('PASS browser: blocked customer can read their profile but cannot edit it');
    }
  } finally {
    await browser.close();
  }
})().catch(error => { console.error(error.message); process.exitCode = 1; });
