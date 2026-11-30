package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.math.RoundingMode;
import com.minibank.ai.BankingContracts.*;

/** Financial values are formatted directly from authoritative, owned API rows. */
final class TransferHistoryDisplay {
    private TransferHistoryDisplay() {}
    static String format(Result<List<TransferHistoryItem>> result,int limit,boolean az){
        if(result.status()==Status.DENIED)return az?"Köçürmə tarixçəsinə girişə icazə yoxdur.":"Transfer history access is denied.";
        if(result.status()!=Status.OK||result.data()==null)return unavailable(az);
        var rows=result.data();
        if(rows.stream().anyMatch(row->row==null||row.transferId()==null||row.createdAt()==null||row.amount()==null||!"AZN".equals(row.currency())||row.status()==null||!Set.of("PENDING","COMPLETED","FAILED").contains(row.status())))return unavailable(az);
        if(rows.isEmpty())return az?"Hələ köçürməniz yoxdur.":"You have no transfers yet.";
        var latest=rows.stream().sorted(Comparator.comparing(TransferHistoryItem::createdAt).thenComparing(TransferHistoryItem::transferId).reversed()).limit(limit).toList();
        List<String> lines=new ArrayList<>();lines.add(az?"Son "+latest.size()+" köçürməniz:":"Your latest "+latest.size()+" transfers:");
        try{
            for(int i=0;i<latest.size();i++){
                var row=latest.get(i);
                lines.add((i+1)+". "+row.amount().setScale(2,RoundingMode.UNNECESSARY).toPlainString()+" "+row.currency()+" · "+row.status()+"\n"+
                        (az?"Tarix: ":"Date: ")+row.createdAt()+"\n"+(az?"Alıcı hesab ID-si: ":"Recipient account ID: ")+safeMask(row.maskedDestinationAccountId())+"\n"+
                        (az?"İstinad: ":"Reference: ")+(row.reference()==null?row.transferId():row.reference()));
            }
        }catch(ArithmeticException invalid){return unavailable(az);}
        return String.join("\n\n",lines);
    }
    private static String safeMask(String value){return value!=null&&value.matches("\\*{4}( [A-Za-z0-9]{1,4})?")?value:"****";}
    private static String unavailable(boolean az){return az?"Köçürmə tarixçəsi hazırda əlçatan deyil. Yenidən cəhd edin.":"Transfer history is temporarily unavailable. Please try again.";}
}
