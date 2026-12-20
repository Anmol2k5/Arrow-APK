package dev.arrow.apk;

/** Fixed, data-minimizing protocol; never forwards free-form text from the separate app. */
final class CooperativeReceipt {
    final String outcome;
    final int steps;
    private CooperativeReceipt(String outcome,int steps){this.outcome=outcome;this.steps=steps;}
    static CooperativeReceipt accept(String mode,String currentNonce,String returnedNonce,boolean signerMatched,
                                     String result,int count){
        if(currentNonce==null || !currentNonce.equals(returnedNonce) || !signerMatched ||
           (!"guide".equals(mode) && !"agent".equals(mode))) return new CooperativeReceipt("failed",0);
        if("agent".equals(mode) && "verified".equals(result) && count==2)return new CooperativeReceipt("verified",2);
        if("guide".equals(mode) && "guided".equals(result) && count==0)return new CooperativeReceipt("guided",0);
        if("cancelled".equals(result) && count>=0 && count<=2)return new CooperativeReceipt("cancelled",0);
        return new CooperativeReceipt("failed",0);
    }
}
