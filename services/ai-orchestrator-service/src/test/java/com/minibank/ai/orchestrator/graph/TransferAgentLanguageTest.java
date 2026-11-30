package com.minibank.ai.orchestrator.graph;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TransferAgentLanguageTest {
    static final String DESTINATION="29d0eb40-4e77-47a4-a448-e63ed861f654";
    static final String MESSAGE="mənim account-1 hesabımdan 77 azn "+DESTINATION+"  hesaba köçür";
    final TransferAgent agent=new TransferAgent();
    @Test void extractsExactReportedAzerbaijaniInstruction(){
        var result=agent.extract(MESSAGE,TransferAgent.Context.empty());
        assertEquals("",result.clarification());assertEquals("account-1",result.context().source());
        assertEquals(DESTINATION,result.context().recipient());assertEquals("77.00",result.context().amount());
    }
    @Test void demonstrativeBeforeAccountDoesNotReplaceTheExactRecipientIdentifier(){
        for(String demonstrative:List.of("bu","o","həmin","hemin")){
            var result=agent.extract(MESSAGE.replace("hesaba",demonstrative+" hesaba"),TransferAgent.Context.empty());
            assertEquals("",result.clarification());assertEquals(DESTINATION,result.context().recipient());
        }
    }
    @Test void thisAccountWithoutAnIdentifierRequiresRecipientClarification(){
        var result=agent.extract("account-1 hesabımdan 88 AZN bu hesaba köçür",TransferAgent.Context.empty());
        assertEquals("",result.context().recipient());
    }
    @Test void explicitAzerbaijaniTransferOverridesPreviousAccountTopicAndIncorrectModelRoute(){
        var router=new IntentRouter(message->{fail("Literal transfer must not be misrouted by the model");return "";},1);
        assertEquals(List.of(Intent.TRANSFER),router.route(MESSAGE,"Previous topics: [ACCOUNT]"));
        assertEquals(List.of(Intent.TRANSFER),IntentRouter.fallback(MESSAGE));
    }
    @Test void supportsAsciiSpellingAndRecipientPossessiveSuffix(){
        var result=agent.extract("menim account-1 hesabimdan "+DESTINATION+" hesabina 77 AZN gonder",TransferAgent.Context.empty());
        assertTrue(result.clarification().isEmpty());assertEquals("account-1",result.context().source());assertEquals(DESTINATION,result.context().recipient());
    }
    @Test void newAzerbaijaniInstructionNeverInheritsOldRecipientOrAmount(){
        var result=agent.extract("account-1 hesabımdan köçür",new TransferAgent.Context("old-source",DESTINATION,"5.00","Old note"));
        assertEquals("account-1",result.context().source());assertEquals("",result.context().recipient());assertEquals("",result.context().amount());assertEquals("",result.context().reference());
    }
    @Test void conflictingMixedLanguageIdentifiersRequireClarification(){
        assertFalse(agent.extract("from account-2 "+MESSAGE,TransferAgent.Context.empty()).clarification().isEmpty());
        assertFalse(agent.extract(MESSAGE+" to other-account",TransferAgent.Context.empty()).clarification().isEmpty());
    }
    @Test void azerbaijaniNegationAmbiguityAndChatApprovalCannotPrepare(){
        for(String message:List.of(MESSAGE.replace("köçür","köçürmə"),MESSAGE.replace("77 azn","hamısını"),MESSAGE+" təsdiq et",MESSAGE+" və 88 AZN də göndər"))
            assertFalse(agent.extract(message,TransferAgent.Context.empty()).clarification().isEmpty(),message);
    }
    @Test void bareValuesAreAcceptedOnlyForTheRequestedField(){
        var source=new TransferAgent.Context("","","","",TransferAgent.Awaiting.SOURCE,"en");
        assertEquals("account-1",agent.extract("account-1",source).context().source());
        assertEquals("",agent.extract("77",source).context().amount());
        var recipient=new TransferAgent.Context("source","","","",TransferAgent.Awaiting.RECIPIENT,"en");
        assertEquals(DESTINATION,agent.extract(DESTINATION,recipient).context().recipient());
        var amount=new TransferAgent.Context("source",DESTINATION,"","",TransferAgent.Awaiting.AMOUNT,"az");
        assertEquals("77.00",agent.extract("77",amount).context().amount());assertEquals("az",agent.extract("77",amount).context().language());
        assertEquals("",agent.extract("77",TransferAgent.Context.empty()).context().amount());
        assertFalse(TransferAgent.interactiveReply("what is my balance?",amount));
        assertFalse(TransferAgent.interactiveReply("77",amount.waiting(TransferAgent.Awaiting.REVIEW)));
    }
    @Test void englishCapitalIDoesNotSelectAzerbaijaniLanguage(){
        assertEquals("en",agent.extract("I want to transfer",TransferAgent.Context.empty()).context().language());
    }
}
