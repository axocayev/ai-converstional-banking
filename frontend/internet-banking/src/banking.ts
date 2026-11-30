import Decimal from 'decimal.js';
import { request } from './api';
export type Page<T> = { items:T[]; page:number; size:number; totalElements:number; totalPages:number };
export type Account = { id:string; accountNumber:string; currency:string; balance:string; status:string; createdAt:string };
export type LedgerEntry = { id:string; operationId:string; direction:'DEBIT'|'CREDIT'; amount:string; currency:string; bookingTime:string; description:string };
export type Transfer = { id:string; sourceAccountId:string; destinationAccountId:string; amount:string; currency:string; status:'PENDING'|'COMPLETED'|'FAILED'; reference:string; createdAt:string; completedAt:string|null; failureCode?:string };
export type CardProduct = { id:string; name:string; type:string; currency:string; annualFee:string; active:boolean };
export type CardOrder = { id:string; accountId:string; productId:string; status:string; createdAt:string; rejectionReason?:string };
export type BankCard = { id:string; accountId:string; productId:string; orderId:string; maskedNumber:string; expiry:string; status:string };
export type LoanProduct = { id:string; name:string; annualInterestRate:string; minAmount:string; maxAmount:string; minTermMonths:number; maxTermMonths:number; active:boolean };
export type LoanApplication = { id:string; amount:string; termMonths:number; annualInterestRate:string; monthlyPayment:string; status:string; disbursementStatus:string; createdAt:string; rejectionReason?:string };
export type Loan = { id:string; principal:string; remainingPrincipal:string; annualInterestRate:string; status:string };
export type DepositProduct = { id:string; name:string; annualInterestRate:string; minAmount:string; termMonths:number; active:boolean };
export type DepositApplication = { id:string; amount:string; annualInterestRate:string; termMonths:number; expectedMaturityBalance:string; status:string; createdAt:string; errorCode?:string };
export type Deposit = { id:string; principal:string; annualInterestRate:string; openingDate:string; maturityDate:string; expectedMaturityBalance:string; status:string };
export type Customer = { id:string; customerNumber:string; firstName:string; lastName:string; email:string; phone:string|null; status:string; version:number };
export const bank = {
 accounts:()=>request<Account[]>('accounts'), account:(id:string)=>request<Account>(`accounts/${id}`), history:(id:string,page:number,size=10)=>request<Page<LedgerEntry>>(`accounts/${id}/transactions?page=${page}&size=${size}`), openAccount:()=>request<Account>('accounts',{currency:'AZN'}),
 transfers:()=>request<Transfer[]>('transfers'), transfer:(id:string)=>request<Transfer>(`transfers/${id}`), createTransfer:(body:{sourceAccountId:string;destinationAccountId:string;amount:string;currency:'AZN'},key:string)=>request<Transfer>('transfers',body,'POST',key),
 cardProducts:()=>request<CardProduct[]>('cards/products'), cardOrders:()=>request<CardOrder[]>('cards/orders'), cards:()=>request<BankCard[]>('cards'), orderCard:(body:{accountId:string;productId:string},key:string)=>request<CardOrder>('cards/orders',body,'POST',key), activateCard:(id:string)=>request<BankCard>(`cards/${id}/activate`,{},'POST'),
 loanProducts:()=>request<Page<LoanProduct>>('loans/products?size=100'), loanApplications:(page=0)=>request<Page<LoanApplication>>(`loans/applications?page=${page}&size=10`), loans:(page=0)=>request<Page<Loan>>(`loans?page=${page}&size=10`), applyLoan:(body:{productId:string;disbursementAccountId:string;amount:string;termMonths:number},key:string)=>request<LoanApplication>('loans/applications',body,'POST',key),
 depositProducts:()=>request<DepositProduct[]>('deposits/products'), depositApplications:()=>request<DepositApplication[]>('deposits/applications'), deposits:()=>request<Deposit[]>('deposits'), openDeposit:(body:{productId:string;sourceAccountId:string;amount:string;termMonths:number},key:string)=>request<DepositApplication>('deposits/applications',body,'POST',key),
 customer:()=>request<Customer>('customers/me'), saveCustomer:(body:object,exists:boolean)=>request<Customer>(exists?'customers/me':'customers',body,exists?'PATCH':'POST'),
};
export function money(value:string|number|Decimal|undefined){ const n=new Decimal(value||0); return new Intl.NumberFormat('az-AZ',{style:'currency',currency:'AZN'}).format(n.toNumber()); }
export function moneySum(values:(string|undefined)[]){return values.reduce<Decimal>((sum,value)=>sum.plus(value||0),new Decimal(0));}
export function loanPayment(amount:string,annualRate:string,months:number){ const p=new Decimal(amount), r=new Decimal(annualRate).div(1200); if(!months||p.lte(0))return new Decimal(0); if(r.isZero())return p.div(months).toDecimalPlaces(2); const factor=r.plus(1).pow(months);return p.mul(r).mul(factor).div(factor.minus(1)).toDecimalPlaces(2); }
export function maturityBalance(amount:string,annualRate:string,months:number){return new Decimal(amount).mul(new Decimal(1).plus(new Decimal(annualRate).mul(months).div(1200))).toDecimalPlaces(2);}
export function attemptKey(ref:{current:{payload:string;key:string}|null},payload:object){const value=JSON.stringify(payload);if(ref.current?.payload!==value)ref.current={payload:value,key:crypto.randomUUID()};return ref.current.key;}
