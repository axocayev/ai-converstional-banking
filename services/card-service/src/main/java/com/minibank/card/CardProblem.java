package com.minibank.card;

import com.minibank.foundation.ApiProblem;
public class CardProblem extends ApiProblem {
    public CardProblem(int status, String code, String message) { super(status,code,message); }
    static CardProblem missing() { return new CardProblem(404,"CARD_NOT_FOUND","Card not found"); }
    static CardProblem orderMissing() { return new CardProblem(404,"CARD_ORDER_NOT_FOUND","Card order not found"); }
    static CardProblem conflict() { return new CardProblem(409,"IDEMPOTENCY_CONFLICT","Idempotency key was used for a different card order"); }
}
