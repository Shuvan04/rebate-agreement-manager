package com.rebates.agreements;

public enum Status {
    DRAFT, SUBMITTED, APPROVED, REJECTED;

    /** The only allowed moves. Approved agreements never change, because rebates are owed on them. */
    public enum Action {
        SUBMIT(DRAFT, SUBMITTED), APPROVE(SUBMITTED, APPROVED), REJECT(SUBMITTED, REJECTED), REOPEN(REJECTED, DRAFT);

        public final Status from;
        public final Status to;

        Action(Status from, Status to) {
            this.from = from;
            this.to = to;
        }
    }
}
