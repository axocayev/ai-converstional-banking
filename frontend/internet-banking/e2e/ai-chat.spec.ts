import { test, expect } from '@playwright/test';

test.use({ trace:'off', screenshot:'off', video:'off' });

test('transfer preview, close, refresh and cancellation stay inside the chat without posting funds',async({page},testInfo)=>{
 test.skip(!process.env.E2E_CUSTOMER_PASSWORD,'Set E2E_CUSTOMER_PASSWORD from private local configuration');
 test.setTimeout(120_000);page.setDefaultTimeout(20_000);
 let forbiddenPosts=0;
 await page.route('**/*',async route=>{
  const request=route.request();const url=new URL(request.url());
  if(request.method()==='POST'&&(/^\/api\/v1\/transfers$/.test(url.pathname)||/^\/api\/v1\/ai\/transfers\/[^/]+\/confirm$/.test(url.pathname))){forbiddenPosts++;await route.abort();return;}
  await route.continue();
 });
 await page.goto('/login');await page.getByRole('button',{name:/sign in/i}).click();
 await page.getByLabel(/username or email/i).fill(process.env.E2E_CUSTOMER_USER??'demo');
 await page.locator('input[type="password"]').fill(process.env.E2E_CUSTOMER_PASSWORD!);
 const inventory=page.waitForResponse(response=>new URL(response.url()).pathname==='/api/v1/accounts'&&response.status()===200);
 await page.getByRole('button',{name:/sign in/i}).click();await expect(page).toHaveURL(/\/banking/);
 const accounts: {id:string;balance:string;status:string;currency:string}[]=await(await inventory).json();
 const eligible=accounts.filter(account=>account.status==='ACTIVE'&&account.currency==='AZN').sort((a,b)=>a.id.localeCompare(b.id));
 const sourceIndex=eligible.findIndex(account=>Number(account.balance)>=1.25);
 expect(sourceIndex).toBeGreaterThanOrEqual(0);expect(eligible.length).toBeGreaterThanOrEqual(2);
 const recipient=eligible.find(account=>account.id!==eligible[sourceIndex].id)!;
 await page.getByRole('menuitem',{name:/Transfers/}).first().click();
 const assistant=page.getByRole('complementary',{name:'AI banking assistant'});
 await assistant.getByRole('button',{name:'New conversation',exact:true}).click();
 const input=assistant.getByRole('textbox',{name:'Message the AI assistant'});
 const log=assistant.getByRole('log',{name:'Conversation'});
 async function send(message:string){await input.fill(message);await assistant.getByRole('button',{name:'Send',exact:true}).click();await expect(input).toBeEnabled();}
 await send('I want to transfer');await expect(log.getByText(/Which sender account/)).toBeVisible();
 await send('account-'+String(sourceIndex+1));await expect(log.getByText(/Which account would you like to transfer to/)).toBeVisible();
 await send(recipient.id);await expect(log.getByText(/How much would you like to transfer/)).toBeVisible();
 await send('1.25');
 const confirmation=log.getByRole('button',{name:'Confirm transfer of 1.25 AZN',exact:true});
 await expect(confirmation).toBeVisible();await expect(confirmation).toBeInViewport();
 await expect(assistant.locator(':scope > [aria-label="Transfer approvals"]')).toHaveCount(0);
 await assistant.screenshot({path:testInfo.outputPath('ai-transfer-chat.png')});
 await log.getByRole('button',{name:'Close transfer preview and receipt',exact:true}).click();
 await expect(confirmation).toBeHidden();await log.getByRole('button',{name:'Show closed transfer cards',exact:true}).click();await expect(confirmation).toBeVisible();
 const receiptRead=page.waitForRequest(request=>request.method()==='GET'&&/^\/api\/v1\/ai\/transfers\/[^/]+$/.test(new URL(request.url()).pathname));
 const historyRead=page.waitForRequest(request=>request.method()==='GET'&&new URL(request.url()).pathname==='/api/v1/transfers');
 const balanceRead=page.waitForResponse(response=>new URL(response.url()).pathname==='/api/v1/accounts'&&response.status()===200);
 await log.getByRole('button',{name:'Check status',exact:true}).click();
 await receiptRead;await historyRead;
 const unchanged=await(await balanceRead).json();
 expect(unchanged.map((account:{id:string;balance:string})=>[account.id,account.balance]).sort()).toEqual(accounts.map(account=>[account.id,account.balance]).sort());
 await expect(log.getByRole('button',{name:'Cancel transfer',exact:true})).toBeEnabled();
 await log.getByRole('button',{name:'Cancel transfer',exact:true}).click();
 await expect(log.getByText('CANCELLED',{exact:true})).toBeVisible();await expect(confirmation).toBeHidden();
 await page.reload();await expect(page.getByRole('log',{name:'Conversation'}).getByText('CANCELLED',{exact:true})).toBeVisible();
 expect(forbiddenPosts).toBe(0);
});
