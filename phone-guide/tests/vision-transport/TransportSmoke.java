import dev.arrow.phone.GuideVisionClient;
import java.nio.file.*;
import java.io.IOException;
class TransportSmoke {
 public static void main(String[] args) throws Exception {
   String base="https://localhost:"+args[0], token="local-test-token-not-a-credential_01";
   byte[] bytes=Files.readAllBytes(Path.of(args[1]));
   var r=new GuideVisionClient(base+"/v1/guide",token).analyze("Where?",bytes);
   if(!r.answer.equals("A") || r.highlight.right!=1f) throw new AssertionError();
   try { new GuideVisionClient(base+"/redirect",token).analyze("Where?",bytes); throw new AssertionError("Redirect followed"); }
   catch(IOException expected) { if(!expected.getMessage().equals("The vision relay could not complete the request.")) throw expected; }
   System.out.println("Local TLS transport passed: exact PNG, bearer auth, parsed region and no redirects");
 }
}
