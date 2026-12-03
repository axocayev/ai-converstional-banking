package com.minibank.ai.orchestrator.transfer;

import java.util.*;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.ai.TransferAction;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.*;
import com.minibank.ai.orchestrator.graph.*;
import com.minibank.foundation.ApiProblem;
import com.minibank.security.AccessPolicy;

/** Preparation tools have no reference to the executor. The graph receives only this request-bound capability. */
@Service
@ConditionalOnProperty(name="AI_BANKING_TOOLS_ENABLED",havingValue="true")
public class TransferPreparationService {
    private final PendingTransferStore store;private final BankingApiClient api;private final TransferAgent extractor;
    public TransferPreparationService(PendingTransferStore store,BankingApiClient api,TransferAgent extractor){this.store=store;this.api=api;this.extractor=extractor;}
    public java.util.function.Function<BankingAgentState,Map<String,Object>> bind(Jwt user,String trace){
        return state->{
            if(!AccessPolicy.permit(user,"CUSTOMER","transfers:create"))return result(state,state.transferContext(),"Transfer access denied.",null,"DENIED");
            var context=new CustomerContextResolver(api).resolve(user,trace);
            if(!user.getSubject().equals(state.identity().authenticatedSubject())||!context.customerId().equals(state.identity().customerId()))throw new SecurityException("Transfer context mismatch");
            var extraction=extractor.extract(state.userMessage(),state.transferContext(),state.language());
            try{return prepareConversation(state,new PreparationTools(state.identity().sessionId(),user.getSubject(),context),extraction);}
            catch(ApiProblem problem){return result(state,extraction.context(),problem.getMessage(),null,"INVALID");}
            catch(BankingCallException problem){
                String message=switch(problem.status()){
                    case DENIED -> "Your banking permissions do not allow this transfer. No transfer was executed.";
                    case NOT_FOUND -> "An account was not found or is not available for this transfer. Check the account details.";
                    default -> "Bank validation is temporarily unavailable. Please try again. No transfer was executed.";
                };
                return result(state,extraction.context(),message,null,problem.status()==Status.DENIED?"DENIED":problem.status()==Status.NOT_FOUND?"NOT_FOUND":"UNAVAILABLE");
            }
        };
    }
    private Map<String,Object> prepareConversation(BankingAgentState state,PreparationTools tools,TransferAgent.Extraction extraction){
        var draft=extraction.context();boolean az=draft.language().equals("az");
        if(!extraction.clarification().isEmpty())return result(state,draft,extraction.clarification(),null,"CLARIFICATION");
        var sources=tools.getEligibleSourceAccounts().stream().sorted(Comparator.comparing(a->a.accountId().toString())).toList();
        if(sources.isEmpty())return result(state,draft,az?"Köçürmə üçün uyğun AZN hesabınız yoxdur.":"No eligible AZN sender accounts are available.",null,"EMPTY");
        Balance source=null;
        for(int i=0;i<sources.size();i++)if(sources.get(i).accountId().toString().equalsIgnoreCase(draft.source())||("account-"+(i+1)).equalsIgnoreCase(draft.source()))source=sources.get(i);
        // Exact owned account numbers are resolved by the bank, then checked against the owned inventory.
        if(source==null&&draft.source().matches("MB[0-9]{16}")){
            try{
                var resolved=tools.resolveRecipientAccount(draft.source());
                source=sources.stream().filter(account->account.accountId().equals(resolved.accountId())).findFirst().orElse(null);
            }catch(ApiProblem missing){if(missing.status()!=404)throw missing;}
        }
        if(source==null){
            String choices=java.util.stream.IntStream.range(0,sources.size()).mapToObj(i->"account-"+(i+1)+" · "+PendingTransferStore.mask(sources.get(i).maskedAccountNumber())).collect(java.util.stream.Collectors.joining("\n"));
            var next=new TransferAgent.Context("",draft.recipient(),draft.amount(),draft.reference(),TransferAgent.Awaiting.SOURCE,draft.language());
            String text=(az?"Hansı hesabınızdan köçürmək istəyirsiniz?":"Which sender account would you like to use?")+"\n"+choices+"\n"+(az?"Məsələn, account-1 yazın. Öz hesabınızın UUID-si və ya dəqiq hesab nömrəsini də yaza bilərsiniz.":"Reply with account-1, an owned account UUID, or your exact account number.");
            return result(state,next,text,null,"CLARIFICATION");
        }
        draft=new TransferAgent.Context(source.accountId().toString(),draft.recipient(),draft.amount(),draft.reference(),draft.awaiting(),draft.language());
        if(draft.recipient().isBlank())return recipientQuestion(state,draft,"");
        Recipient recipient;
        try{recipient=tools.resolveRecipientAccount(draft.recipient());}
        catch(ApiProblem invalid){if(Set.of("RECIPIENT_NOT_FOUND","INVALID_RECIPIENT").contains(invalid.code()))return recipientQuestion(state,draft,invalid.getMessage());throw invalid;}
        if(source.accountId().equals(recipient.accountId()))return recipientQuestion(state,draft,az?"Alıcı hesabı göndərən hesabdan fərqli olmalıdır.":"The recipient account must differ from your sender account.");
        draft=new TransferAgent.Context(draft.source(),recipient.accountId().toString(),draft.amount(),draft.reference(),draft.awaiting(),draft.language());
        if(draft.amount().isBlank())return amountQuestion(state,draft,"");
        try{tools.validateTransfer(source.accountId(),recipient.accountId(),new BigDecimal(draft.amount()));}
        catch(ApiProblem invalid){if("INSUFFICIENT_FUNDS".equals(invalid.code()))return amountQuestion(state,draft,az?"Seçilmiş hesabda kifayət qədər vəsait yoxdur.":"The selected account has insufficient available funds.");throw invalid;}
        var action=tools.prepareTransfer(source.accountId(),recipient.accountId(),new BigDecimal(draft.amount()),draft.reference(),source.maskedAccountNumber(),recipient.maskedAccountNumber());
        var next=draft.waiting(TransferAgent.Awaiting.REVIEW);
        String text=action.status().equals("PREPARED")?az?"Köçürmə məlumatlarını yoxlayın və təsdiq üçün “Confirm transfer” düyməsini basın. Pul hələ köçürülməyib. Təsdiq müddəti beş dəqiqədir.":"Review the transfer preview and use Confirm transfer to authorize it. No funds have moved. The preview expires in five minutes.":"This request already has a saved transfer action. Its authoritative status is "+action.status()+". Open the action to check its receipt. Use a new conversation for another identical transfer.";
        return result(state,next,text,action,"OK");
    }
    private static Map<String,Object> recipientQuestion(BankingAgentState state,TransferAgent.Context draft,String issue){
        boolean az=draft.language().equals("az");
        var next=new TransferAgent.Context(draft.source(),"",draft.amount(),draft.reference(),TransferAgent.Awaiting.RECIPIENT,draft.language());
        String question=az?"Hansı hesaba köçürmək istəyirsiniz? Alıcının hesab UUID-sini və ya dəqiq hesab nömrəsini yazın.":"Which account would you like to transfer to? Reply with the recipient account UUID or exact account number.";
        return result(state,next,issue.isEmpty()?question:issue+"\n"+question,null,"CLARIFICATION");
    }
    private static Map<String,Object> amountQuestion(BankingAgentState state,TransferAgent.Context draft,String issue){
        boolean az=draft.language().equals("az");
        var next=new TransferAgent.Context(draft.source(),draft.recipient(),"",draft.reference(),TransferAgent.Awaiting.AMOUNT,draft.language());
        String question=az?"Nə qədər köçürmək istəyirsiniz? AZN ilə məbləği yazın, məsələn 77 və ya 77.50.":"How much would you like to transfer? Enter the amount in AZN, for example 77 or 77.50.";
        return result(state,next,issue.isEmpty()?question:issue+"\n"+question,null,"CLARIFICATION");
    }
    private static Map<String,Object> result(BankingAgentState state,TransferAgent.Context context,String text,TransferAction action,String status){
        var results=new ArrayList<>(state.toolResults());results.add(new BankingAgentState.ToolResult("TRANSFER",status,text));
        Map<String,Object> patch=new HashMap<>();patch.put("toolResults",List.copyOf(results));patch.put("transferContext",context);
        if(action!=null)patch.put("transferAction",action);
        if(status.equals("DENIED"))patch.put("error","TOOL_AUTHORIZATION_DENIED");return Map.copyOf(patch);
    }
    final class PreparationTools {
        private final UUID session;private final String subject;private final CustomerContext context;private final TransferBankingChecks checks=new TransferBankingChecks(api);
        PreparationTools(UUID session,String subject,CustomerContext context){this.session=session;this.subject=subject;this.context=context;}
        List<Balance> getEligibleSourceAccounts(){return checks.getEligibleSourceAccounts(context);}
        Recipient resolveRecipientAccount(String identifier){return checks.resolveRecipientAccount(context,identifier);}
        void validateTransfer(UUID source,UUID destination,BigDecimal amount){checks.validateTransfer(context,new TransferInput(source,destination,amount,"AZN"));}
        TransferAction prepareTransfer(UUID source,UUID destination,BigDecimal amount,String reference,String sourceMask,String destinationMask){
            if(reference==null||reference.length()>140||reference.chars().anyMatch(Character::isISOControl))throw new ApiProblem(400,"INVALID_REFERENCE","Invalid transfer reference");
            return store.prepare(session,subject,context.customerId(),new TransferInput(source,destination,amount,"AZN"),reference,sourceMask,destinationMask).view();
        }
    }
}
