package com.minibank.ai.tools;
import java.util.function.Supplier;
import com.minibank.ai.BankingContracts.*;
final class ToolCalls {
 static <T> Result<T> run(CustomerContext context,ToolAuthorizationPolicy policy,ToolAuthorizationPolicy.Method method,Supplier<T> call){
  Result<T> denied=policy.authorize(context,method);if(denied!=null)return denied;
  try{return new Result<>(Status.OK,"OK",call.get());}catch(ToolDenied e){return new Result<>(Status.DENIED,e.code(),null);}catch(BankingCallException e){return new Result<>(e.status(),e.code(),null);}catch(IllegalArgumentException|NullPointerException e){return new Result<>(Status.INVALID,"INVALID_TOOL_ARGUMENTS",null);}catch(RuntimeException e){return new Result<>(Status.UNAVAILABLE,"TOOL_UNAVAILABLE",null);}
 }
 static void page(int page,int size){if(page<0||page>10000||size<1||size>20)throw new IllegalArgumentException("Invalid bounded page");}
 static void amount(java.math.BigDecimal amount){if(amount==null||amount.signum()<=0||amount.scale()>2||amount.precision()-amount.scale()>17)throw new IllegalArgumentException("Invalid money");}
 static void key(String key){if(key==null||!key.matches("[A-Za-z0-9._:-]{1,128}")||key.startsWith("legacy:"))throw new IllegalArgumentException("Stable idempotency key required");}
}
