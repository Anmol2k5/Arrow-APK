package dev.arrow.apk;
public final class CooperativeReceiptTest {
    public static void main(String[]ignored){
        int cases=0;
        String id="synthetic nonce";
        for(String mode:new String[]{"agent","guide",null,"other"})
        for(String nonce:new String[]{id,"stale",null})
        for(boolean match:new boolean[]{true,false})
        for(String result:new String[]{"verified","guided","cancelled","running","failed","apply arbitrary text",null})
        for(int count:new int[]{-1,0,1,2,3,100}){
            CooperativeReceipt r=CooperativeReceipt.accept(mode,id,nonce,match,result,count);cases++;
            boolean bound=match && id.equals(nonce);
            boolean verified=bound && "agent".equals(mode) && count==2 && "verified".equals(result);
            boolean guided=bound && "guide".equals(mode) && count==0 && "guided".equals(result);
            boolean canceled=bound && ("guide".equals(mode)||"agent".equals(mode)) && "cancelled".equals(result) && count>=0 && count<=2;
            String want=verified?"verified":guided?"guided":canceled?"cancelled":"failed";
            if(!want.equals(r.outcome) || r.steps!=(verified?2:0))throw new AssertionError(r.outcome);
        }
        if(!CooperativeReceipt.accept("agent",null,null,true,"verified",2).outcome.equals("failed"))throw new AssertionError();
        System.out.println("Cooperative receipt: "+cases+" mode, nonce, signer, result and count combinations passed.");
    }
}
