package com.minibank.ai.tools;
import java.util.*;
import com.minibank.security.AccessPolicy;
import com.minibank.ai.BankingContracts.*;
public final class ToolAuthorizationPolicy {
 public enum Method {
  ACCOUNTS("ai:accounts:read","account-service","accounts:read",false),TRANSACTIONS("ai:accounts:read","account-service","accounts:read",false),
  LOANS("ai:loans:read","loan-service","loans:apply",false),DEPOSITS("ai:deposits:read","deposit-service","deposits:open",false),
  TRANSFERS("ai:transfers:create","transfer-service","transfers:create",false),
  TRANSFER_PREVIEW("ai:transfers:preview","account-service","transfers:create",false),
  CREATE_TRANSFER("ai:transfers:create","transfer-service","transfers:create",true),APPLY_LOAN("ai:loans:apply","loan-service","loans:apply",true),OPEN_DEPOSIT("ai:deposits:open","deposit-service","deposits:open",true);
  public final String scope,target,permission;public final boolean mutation;
  Method(String scope,String target,String permission,boolean mutation){this.scope=scope;this.target=target;this.permission=permission;this.mutation=mutation;}
 }
 private final boolean mutations;
 public ToolAuthorizationPolicy(boolean mutations){this.mutations=mutations;}
 public <T> Result<T> authorize(CustomerContext context,Method method){
  if(context==null||!AccessPolicy.permit(context.user(),"CUSTOMER",method.permission))return new Result<>(Status.DENIED,"CUSTOMER_PERMISSION_DENIED",null);
  if(method.mutation&&!mutations)return new Result<>(Status.DENIED,"MUTATIONS_DISABLED",null);
  return null;
 }
 public static final Set<String> READ_ONLY_TOOL_METHODS=Set.of("sumTransactions","getMyAccounts","getAccountBalance","getRecentTransactions","getAccountDetails","getMyLoans","getLoanProducts","getLoanDetails","calculateLoan","getMyDeposits","getDepositDetails","calculateDeposit","getDepositProducts","transferPreview","getRecentTransfers");
 public static final Set<String> MUTATION_TOOL_METHODS=Set.of(); // Explicit Java operations only; never registered with an LLM in AI-03.
}
