package dev.arrow.apk;
final class VoiceFocusFenceTest {
    public static void main(String[] args){
        int[] lost={0},other={0};
        VoiceFocusFence first=new VoiceFocusFence(()->lost[0]++);
        first.changed(true);assert lost[0]==0;
        first.changed(false);assert lost[0]==1;
        first.changed(true);first.changed(false);assert lost[0]==1;
        VoiceFocusFence second=new VoiceFocusFence(()->other[0]++);
        // A stale native callback from the old view cannot affect the new owner.
        first.changed(false);assert other[0]==0;
        second.close();second.changed(false);assert other[0]==0;
        VoiceFocusFence third=new VoiceFocusFence(()->other[0]++);
        third.changed(false);third.close();third.changed(false);assert other[0]==1;
        System.out.println("PASS first foreground focus loss is terminal; late, resumed and closed owner callbacks ignored.");
    }
}
