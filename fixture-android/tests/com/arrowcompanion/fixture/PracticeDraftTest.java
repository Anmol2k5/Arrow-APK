package com.arrowcompanion.fixture;
public final class PracticeDraftTest {
    private static void prepare(PracticeDraft d){d.recipientAt(0);d.messageAt(0);assert d.preview();}
    public static void main(String[] args) {
        PracticeDraft d=new PracticeDraft();assert !d.preview();assert !d.simulate(d.revision());
        prepare(d);int stale=d.revision();d.discard();assert !d.confirmRecipient(stale);
        assert !d.simulate(stale);assert d.recipient()==null && d.message()==null && d.outboxSize()==0;
        PracticeDraft reviewed=new PracticeDraft();prepare(reviewed);assert reviewed.confirmRecipient(reviewed.revision());
        int confirmed=reviewed.revision();reviewed.discard();assert !reviewed.simulate(confirmed);assert reviewed.outboxSize()==0;
        PracticeDraft positive=new PracticeDraft();prepare(positive);assert positive.confirmRecipient(positive.revision());
        int current=positive.revision();assert positive.simulate(current);assert !positive.simulate(current);assert positive.outboxSize()==1;
        System.out.println("Practice draft discard, recipient-confirmation and simulated outbox controls passed.");
    }
}
