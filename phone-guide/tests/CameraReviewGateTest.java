package dev.arrow.phone;
public final class CameraReviewGateTest {
    public static void main(String[] args) {
        CameraReviewGate g = new CameraReviewGate(0);
        assert g.begin(1, 100, false) == -1; // No foreground consent.
        int code = g.begin(1, 100, true);
        assert code == CameraReviewGate.FIRST && !g.canReview(1, 100);
        assert g.begin(1, 100, true) == -1 && !g.receive(code+1, 1, 101, true);
        assert g.receive(code, 1, 101, true);
        assert !g.receive(code, 1, 102, true) && g.canReview(1, 102);
        assert !g.take(1, 103, false) && !g.canReview(1,104); // Cancel on background.
        int next = g.begin(2, 105, true);
        assert next > code && !g.receive(code, 2, 106, true);
        assert !g.receive(next, 1, 106, true); // Invalid after replaced import.
        next = g.begin(2, 108, true); assert !g.receive(next,2,107,true);
        next = g.begin(2, 109, true); assert !g.receive(next,2,109,false);
        next = g.begin(2, 110, true); assert !g.receive(next,2,110+CameraReviewGate.TIMEOUT_MS,true);
        next = g.begin(2, 112, true); assert g.receive(next,2,113,true);
        assert !g.take(3,113,true);
        next = g.begin(3, 120, true); assert g.receive(next,3,120,true);
        assert !g.take(3,120+CameraReviewGate.TIMEOUT_MS,true);
        next = g.begin(3, 121, true); assert g.receive(next,3,121,true);
        assert g.take(3,122,true) && !g.take(3,122,true); // Exactly once.
        next=g.begin(4,123,true);
        CameraReviewGate recreated=new CameraReviewGate(g.nextCode());
        assert !recreated.receive(next,4,124,true); // No consent after recreation.
        int newer=recreated.begin(4,125,true);
        assert newer!=next && !recreated.receive(next,4,126,true);
        recreated.clear(); assert !recreated.receive(newer,4,126,true);
        CameraReviewGate last=new CameraReviewGate(CameraReviewGate.LAST);
        assert last.begin(1,0,true)==CameraReviewGate.LAST;
        last.clear(); assert last.begin(1,1,true)==-1; // Don't recycle request IDs.
        assert CameraReviewGate.bounded(320,240,320*240*4);
        assert !CameraReviewGate.bounded(2048,2048,1);
        assert !CameraReviewGate.bounded(2049,1,1);
        assert !CameraReviewGate.bounded(Integer.MAX_VALUE,Integer.MAX_VALUE,1);
        assert !CameraReviewGate.bounded(1,0,1) && !CameraReviewGate.bounded(1,1,0);
        assert !CameraReviewGate.bounded(1,1,4_194_305);
        System.out.println("CameraReviewGate: explicit one-shot / stale / lifecycle / bounds checks passed.");
    }
}
