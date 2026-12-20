import dev.arrow.practice.calculator.Keypad;
import dev.arrow.calccheck.CalculatorReceipt;
public final class CalculatorCheckTest {
  private static final String A = "00000000-0000-0000-0000-000000000001",
    B = "00000000-0000-0000-0000-000000000002";
  static void press(Keypad k, String... keys) { for (String s:keys) k.press(s); }
  public static void main(String[] args){
    Keypad k=new Keypad();press(k,"1","2","5","×","8","=");assert "1000".equals(k.display());assert "125 × 8".equals(k.expression());
    press(k,"2","×","9","=");assert "18".equals(k.display());assert "2 × 9".equals(k.expression());
    press(k,"Clear","3","÷","0","=");assert "Error".equals(k.display());assert k.expression().isEmpty();
    CalculatorReceipt r=new CalculatorReceipt();r.start(A,10);assert r.pending(A,10);assert !r.pending(B,10);
    r.finish(B,20,true,"125 × 8","1000");assert r.pending(A,20);
    r.finish(A,120010,true,"125 × 8","1000");assert "expired".equals(r.read(A,120010));
    r.start(B,50);r.finish(A,60,true,"125 × 8","1000");assert r.pending(B,60);
    r.finish(B,61,true,"125 × 8","1001");assert "unverified".equals(r.read(B,61));
    r.start(A,100);r.finish(A,101,true,"1000","1000");assert "unverified".equals(r.read(A,101));
    r.start(A,110);r.cancel(A);r.finish(A,111,true,"125 × 8","1000");assert "cancelled".equals(r.read(A,111));
    r.start(A,200);r.finish(A,201,true,"125 × 8","1000");assert "verified".equals(r.read(A,201));
    r.finish(A,202,false,null,null);assert "verified".equals(r.read(A,202));
    assert "idle".equals(new CalculatorReceipt().read(A,202));
    System.out.println("Independent keypad and one-shot receipt tests passed.");
  }
}
