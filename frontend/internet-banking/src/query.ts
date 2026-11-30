import { QueryClient } from '@tanstack/react-query';
import { ApiError } from './api';
export const queryClient = new QueryClient({defaultOptions:{queries:{staleTime:15_000,refetchOnWindowFocus:true,retry:(count,error)=>count<1 && (!(error instanceof ApiError)||error.status>=500)},mutations:{retry:false}}});
export const keys={accounts:['accounts'],transfers:['transfers'],cards:['cards'],cardOrders:['card-orders'],loans:['loans'],loanApplications:['loan-applications'],deposits:['deposits'],depositApplications:['deposit-applications'],customer:['customer']} as const;
