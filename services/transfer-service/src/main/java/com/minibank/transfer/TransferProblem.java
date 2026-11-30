package com.minibank.transfer;

import com.minibank.foundation.ApiProblem;
public class TransferProblem extends ApiProblem {
    public TransferProblem(int status,String code,String message) { super(status,code,message); }
    static TransferProblem missing() { return new TransferProblem(404,"TRANSFER_NOT_FOUND","Transfer not found"); }
}
