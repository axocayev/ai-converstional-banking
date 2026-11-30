import { describe, expect, it } from 'vitest';
import { loanPayment, maturityBalance, moneySum, attemptKey } from './banking';
describe('banking calculations and submission identity',()=>{
 it('uses decimal precision for balances and simple deposit interest',()=>{expect(moneySum(['0.10','0.20']).toFixed(2)).toBe('0.30');expect(maturityBalance('1000','10',12).toFixed(2)).toBe('1100.00')});
 it('computes annuity and zero-interest payments',()=>{expect(loanPayment('1200','0',12).toFixed(2)).toBe('100.00');expect(loanPayment('1000','12',12).toFixed(2)).toBe('88.85')});
 it('reuses idempotency key only for the same payload',()=>{const ref:{current:{payload:string;key:string}|null}={current:null};const first=attemptKey(ref,{amount:'1.00'});expect(attemptKey(ref,{amount:'1.00'})).toBe(first);expect(attemptKey(ref,{amount:'2.00'})).not.toBe(first)});
});
