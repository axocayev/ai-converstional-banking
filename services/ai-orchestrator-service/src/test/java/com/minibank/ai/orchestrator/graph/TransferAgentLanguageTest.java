package com.minibank.ai.orchestrator.graph;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The model reads the language; these tests assume it can be wrong. */
class TransferAgentLanguageTest {
    static final String DESTINATION="29d0eb40-4e77-47a4-a448-e63ed861f654";
    static final TransferAgent.Context EMPTY=TransferAgent.Context.empty(),OLD=new TransferAgent.Context("old-source",DESTINATION,"5.00","Old note");
    static String reading(String action,boolean fresh,String source,String recipient,String amount,String currency,String reference){
        return "{\"action\":\""+action+"\",\"newTransfer\":"+fresh+",\"source\":"+quote(source)+",\"recipient\":"+quote(recipient)+",\"amount\":"+quote(amount)+",\"currency\":"+quote(currency)+",\"reference\":"+quote(reference)+"}";
    }
    static String quote(String value){return value==null?"null":"\""+value+"\"";}
    static TransferAgent.Extraction read(String message,TransferAgent.Context previous,String reading){return new TransferAgent((i,m)->{assertFalse(m.contains(DESTINATION));return reading;}).extract(message,previous,"az");}
    static TransferAgent.Extraction prepare(String message,String source,String recipient,String amount){return read(message,EMPTY,reading("PREPARE",true,source,recipient,amount,"AZN",null));}
    @Test void extractsExactAzerbaijaniInstruction(){
        var result=prepare("mənim account-1 hesabımdan 77 azn "+DESTINATION+"  hesaba köçür","account-1","ID1","77");
        assertEquals("",result.clarification());assertEquals(new TransferAgent.Context("account-1",DESTINATION,"77.00","",TransferAgent.Awaiting.NONE,"az"),result.context());
    }
    @Test void valuesTheCustomerDidNotWriteAreRejected(){
        assertFalse(prepare("Send 1 AZN to "+DESTINATION,"account-1","ID1","1").clarification().isEmpty());
        assertFalse(prepare("Send money to "+DESTINATION,null,"ID1","50").clarification().isEmpty());
        assertFalse(prepare("Send 10 AZN","account-1","ID1","10").clarification().isEmpty());
        assertFalse(prepare("account-1 hesabımdan 10 AZN köçür","account-1",OLD.recipient(),"10").clarification().isEmpty());
        assertFalse(read("Send 10 AZN",EMPTY,reading("PREPARE",true,null,null,"10","AZN","Rent")).clarification().isEmpty());
    }
    @Test void aSecondAmountOrAccountIsNeverIgnored(){
        for(String message:List.of("send 10 AZN from account-1 to "+DESTINATION+" but actually 20","send 10 AZN or 12 AZN from account-1 to "+DESTINATION,"send 10 AZN from account-1 to "+DESTINATION+" or 11111111-1111-4111-8111-111111111111","from account-2 account-1 send 10 AZN to "+DESTINATION))
            assertFalse(prepare(message,"account-1","ID1","10").clarification().isEmpty(),message);
    }
    @Test void invalidAmountsAndCurrenciesKeepTheDraft(){
        var waiting=new TransferAgent.Context("source",DESTINATION,"","",TransferAgent.Awaiting.AMOUNT,"az");
        for(String amount:List.of("-1","0","1.234","77,5","100000000000000000")){
            var result=read(amount,waiting,reading("PREPARE",false,null,null,amount,null,null));assertFalse(result.clarification().isEmpty(),amount);assertEquals(waiting,result.context());
        }
        for(String currency:List.of("USD","OTHER"))assertFalse(read("10 "+currency,waiting,reading("PREPARE",false,null,null,"10",currency,null)).clarification().isEmpty());
    }
    @Test void chatDecisionsAndUnclearInstructionsChangeNothing(){
        for(String action:List.of("DECISION","UNCLEAR")){var result=read("təsdiq et",OLD,reading(action,false,"account-1","ID1","9","AZN",null));assertFalse(result.clarification().isEmpty());assertEquals(OLD.amount(),result.context().amount());assertEquals(OLD.recipient(),result.context().recipient());}
    }
    @Test void newInstructionNeverInheritsOldDetails(){
        var result=read("account-1 hesabımdan köçür",OLD,reading("PREPARE",true,"account-1",null,null,null,null)).context();
        assertEquals("account-1",result.source());assertEquals("",result.recipient()+result.amount()+result.reference());
    }
    @Test void aReplyWithOnlyTheRequestedDetailKeepsTheOthers(){
        var waiting=new TransferAgent.Context("source",DESTINATION,"","",TransferAgent.Awaiting.AMOUNT,"az");
        var result=read("30 manat olsun",waiting,reading("PREPARE",true,null,null,"30","AZN",null)).context();assertEquals("source",result.source());assertEquals("30.00",result.amount());
    }
    @Test void unusableModelOutputFails(){assertThrows(IllegalStateException.class,()->read("send",EMPTY,"{\"action\":\"EXECUTE\"}"));}
}
