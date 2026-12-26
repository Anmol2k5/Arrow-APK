package dev.arrow.apk.drawing;

public final class UniversalPresentationSelfTest {
    static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    public static void main(String[] args){
        long d=UniversalPresentation.DEADLINE_NS;
        UniversalPresentation p=new UniversalPresentation();
        p.newProducer(true);p.beginWait(1);
        p.textureUpdated();p.accepted(p.nextTag(110),100,1001);
        check(!p.needsLatchCheck()&&p.observe(110)==p.WAIT,"a pre-submit callback cannot credit a later frame");
        p.textureUpdated();
        check(p.observe(0)==p.WAIT&&p.observe(100)==p.WAIT,"zero/unchanged timestamp");
        check(p.observe(110)==p.CURRENT&&!p.inFlight(),"render-thread acquisition after callback, without another notification");
        check(p.observe(110)==p.WAIT,"duplicate callback");
        long distinct=p.nextTag(110);check(distinct==111,"same-vsync uniqueness");
        p.accepted(distinct,110,1002);p.invalidate();p.invalidate();p.textureUpdated();
        check(p.observe(111)==p.OLD&&!p.inFlight(),"camera/focus/scene coalescing cannot relabel an old buffer");
        p.accepted(p.nextTag(5000),111,1003);p.textureUpdated();
        check(p.observe(95)==p.WAIT&&p.observe(112)==p.CURRENT,"exclusive producer-defined timestamp independent of vsync");
        p.accepted(p.nextTag(5050),112,1004);
        boolean doubleSubmit=false;
        try{p.accepted(p.nextTag(5051),112,1005);}catch(IllegalStateException expected){doubleSubmit=true;}
        check(doubleSubmit,"one in-flight frame maximum");
        p.newProducer(false);
        p.accepted(p.nextTag(5100),112,1005);p.textureUpdated();
        check(p.observe(5050)==p.WAIT&&p.observe(113)==p.WAIT,"old producer cannot attest to replacement renderer");
        check(p.observe(5100)==p.CURRENT,"first verified replacement frame");
        p.newProducer(true);p.beginWait(0);
        check(p.failure(d-1)==null&&"GPU_SUBMIT_TIMEOUT".equals(p.failure(d)),"bounded first submission");
        long after=d+200;
        p.accepted(p.nextTag(5200),0,after);
        check(p.failure(after)==null&&p.failure(after+d-1)==null,"shader setup not charged to HWUI latch");
        check("GPU_PRESENT_NO_UPDATE".equals(p.failure(after+d)),"absent update diagnostic");
        p.textureUpdated();check(p.observe(0)==p.WAIT&&"GPU_PRESENT_NO_STAMP".equals(p.failure(after+d)),"missing stamp diagnostic");
        p.observe(5200);p.accepted(p.nextTag(5300),5200,after+1);p.textureUpdated();
        check(p.observe(5200)==p.WAIT&&"GPU_PRESENT_STALE_STAMP".equals(p.failure(after+1+d)),"stale latch diagnostic");
        p.newProducer(true);
        check(!p.inFlight()&&p.observe(5300)==p.WAIT,"detached surface callbacks fail");
        System.out.println("PASS: exclusive GPU producer, deferred HWUI latch, driver clocks, revision/producer isolation, timeout diagnostics");
    }
}
