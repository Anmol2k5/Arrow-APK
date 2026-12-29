package dev.arrow.apk;

public class ManualVoiceStepTest {
    public static void main(String[] args){
        for(String chain:new String[]{"Tap Reviews and go back","Search coffee and select the first result","Tap Search, then, type tea","Chrome kholo aur Maps kholo","Tap Home और फिर टाइप करो"})
            assert ManualVoiceStep.parse(chain).kind==ManualVoiceStep.Kind.INVALID : chain;
        assert ManualVoiceStep.parse("Search food and drink").kind==ManualVoiceStep.Kind.ROUTE;
        assert ManualVoiceStep.parse("Type Dr. A.").value.equals("Dr. A.");
        assert ManualVoiceStep.parse("Type Who is there?").value.equals("Who is there?");
        assert ManualVoiceStep.parse("Hey Arrow, please type Hello,  world!").value.equals("Hello,  world!");
        assert ManualVoiceStep.parse("लिखो नमस्ते।").value.equals("नमस्ते।");
        for(int n=0;n<100;n++){
            WakeConversation.RecentApp app=new WakeConversation.RecentApp();
            WakeCommand chrome=WakeCommand.resolve("Open Chrome",null,false);
            assert chrome.target==WakeCommand.Target.CHROME;
            app.dispatched(chrome,1000);
            WakeCommand search=app.takeSearch("Search Italian restaurants near me",2000);
            assert search!=null && search.target==chrome.target && search.query.equals("Italian restaurants near me");
            assert app.takeSearch("Search again",3000)==null;
            app.dispatched(chrome,1000);
            assert app.takeSearch("Search again",100000)==null;
            assert ManualVoiceStep.parse("click on Reviews").value.equals("Reviews");
            assert ManualVoiceStep.parse("open the 3rd result").value.equals("third result");
            assert ManualVoiceStep.parse("please tap the second video").value.equals("second video");
            assert ManualVoiceStep.parse("type New Delhi").value.equals("New Delhi");
            assert ManualVoiceStep.parse("नीचे स्क्रॉल करो").kind==ManualVoiceStep.Kind.SCROLL;
            assert ManualVoiceStep.parse("Go back").kind==ManualVoiceStep.Kind.BACK;
            assert ManualVoiceStep.parse("go home").kind==ManualVoiceStep.Kind.HOME;
            for(String raw:new String[]{null,"","tap Search then click Buy","Open Chrome and search tea","type x\nnext"})
                assert ManualVoiceStep.parse(raw).kind==ManualVoiceStep.Kind.INVALID;
        }
        System.out.println("100 manual voice sequences passed");
    }
}
