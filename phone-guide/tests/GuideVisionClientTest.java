package dev.arrow.phone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Offline host tests using the Android org.json implementation or a compatible JVM JSON library. */
public final class GuideVisionClientTest {
    private static final String TOKEN = "local-test-token-not-a-credential_01";

    public static void main(String[] args) throws Exception {
        new GuideVisionClient("https://relay.example.test/v1/guide", TOKEN);
        rejectConfig("http://relay.example.test/v1/guide", TOKEN);
        rejectConfig("https://user:secret@relay.example.test/v1/guide", TOKEN);
        rejectConfig("https://relay.example.test/v1/guide?token=secret", TOKEN);
        rejectConfig("https://relay.example.test/v1/guide#secret", TOKEN);
        rejectConfig("https://relay.example.test/v1/guide", null);
        rejectConfig("https://relay.example.test/v1/guide", TOKEN + "\r\nAnother:evil");

        GuideVisionClient.Result result = parse("{\"answer\":\"Tap Battery Saver\",\"highlight\":{\"left\":0.1,\"top\":0.2,\"right\":0.8,\"bottom\":0.9}}");
        check(result.answer.equals("Tap Battery Saver") && result.highlight.left == 0.1f && result.highlight.bottom == 0.9f);
        check(parse("{\"answer\":\"Not visible\",\"highlight\":null}").highlight == null);
        check(parse("{\"answer\":\"No target\"}").highlight == null);
        rejectAnswer("{\"answer\":7}");
        rejectAnswer("{\"answer\":\"  \"}");
        rejectAnswer("{\"answer\":\"x\",\"highlight\":{\"left\":\"0.1\",\"top\":0,\"right\":1,\"bottom\":1}}");
        rejectAnswer("{\"answer\":\"x\",\"highlight\":{\"left\":0.5,\"top\":0,\"right\":0.1,\"bottom\":1}}");
        rejectAnswer("{\"answer\":\"x\",\"highlight\":{\"left\":-0.5,\"top\":0,\"right\":1,\"bottom\":1}}");
        rejectAnswer("{\"answer\":\"x\"} trailing");
        rejectAnswer("{\"answer\":\"" + "x".repeat(4001) + "\"}");
        try { GuideVisionClient.decodeResponse(new byte[]{(byte) 0xff}); throw new AssertionError("UTF-8 accepted"); }
        catch (IOException expected) { }

        GuideVisionClient client = new GuideVisionClient("https://unroutable.invalid/v1/guide", TOKEN);
        client.cancel();
        try {
            client.analyze("How?", new byte[]{(byte)137,80,78,71,13,10,26,10,0});
            throw new AssertionError("Cancelled request did not stop.");
        } catch (IOException expected) { check(expected.getMessage().equals("Analysis cancelled.")); }
        System.out.println("GuideVisionClient offline validation passed");
    }

    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    private static GuideVisionClient.Result parse(String value) throws IOException {
        return GuideVisionClient.decodeResponse(value.getBytes(StandardCharsets.UTF_8));
    }
    private static void rejectAnswer(String value) throws Exception {
        try { parse(value); throw new AssertionError("Invalid answer accepted"); }
        catch (IOException expected) { check(expected.getMessage().contains("invalid answer")); }
    }
    private static void rejectConfig(String url, String token) {
        try { new GuideVisionClient(url, token); throw new AssertionError("Invalid config accepted"); }
        catch (IllegalArgumentException expected) { }
    }
}
