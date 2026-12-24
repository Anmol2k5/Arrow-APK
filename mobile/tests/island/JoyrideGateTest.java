package dev.arrow.apk;

public final class JoyrideGateTest {
    private static JoyrideGate fresh() { return new JoyrideGate(50,9,28,"once"); }
    public static void main(String[] args) {
        String pkg=JoyrideGate.PACKAGE, activity=JoyrideGate.ACTIVITY, signer=JoyrideGate.SIGNER;
        assert JoyrideGate.trusted(pkg,activity,signer,28,true);
        assert JoyrideGate.trusted(pkg,activity,signer,29,true);
        assert !JoyrideGate.trusted(pkg+".debug",activity,signer,28,true);
        assert !JoyrideGate.trusted(pkg,activity+"Other",signer,28,true);
        assert !JoyrideGate.trusted(pkg,activity,"other",28,true);
        assert !JoyrideGate.trusted(pkg,activity,signer,27,true);
        assert !JoyrideGate.trusted(pkg,activity,signer,28,false);
        JoyrideGate valid=fresh();
        assert valid.take(30049,9,28,"once",true);
        assert !valid.take(30049,9,28,"once",true);
        assert !fresh().take(30050,9,28,"once",true);
        assert !fresh().take(49,9,28,"once",true);
        assert !fresh().take(100,10,28,"once",true);
        assert !fresh().take(100,9,29,"once",true);
        assert !fresh().take(100,9,28,"other",true);
        JoyrideGate inactive=fresh();
        assert !inactive.take(100,9,28,"once",false);
        assert !inactive.take(101,9,28,"once",true);
        System.out.println("PASS Joyride signer, exact release app, review expiry, Stop and single-use access.");
    }
}
