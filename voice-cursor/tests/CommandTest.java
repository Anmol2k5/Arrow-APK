package dev.arrow.cursor;
public class CommandTest {
    public static void main(String[] args) {
        Command c = new Command();
        assert c.accept("Open Whats App.",1).equals("open whatsapp");
        assert c.accept("open camera",2).equals("open camera");
        assert c.accept("move up a little",3).equals("up a little");
        assert c.accept("scroll down",4).equals("scroll down");
        assert c.accept("click and send",5).isEmpty();
        assert c.accept("confirm",6).isEmpty();
        assert c.accept("click a pic",7).equals("review");
        assert c.accept("confirm",1000).equals("execute");
        assert c.accept("confirm",1001).isEmpty();
        assert c.accept("long press",2000).equals("review long");
        assert c.accept("confirm",10000).isEmpty();
        assert c.accept("tap",11000).equals("review");
        assert c.accept("left",12000).equals("left");
        assert c.accept("confirm",13000).isEmpty();
        assert c.accept("stop listening",13001).equals("stop");
        System.out.println("Voice command checks passed");
    }
}
