// Checks the complete JAR-signed Android App Bundle, including unsigned additions.
import java.io.OutputStream;
import java.security.CodeSigner;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

class VerifyBundleSigner {
  // A JAR's signature envelope is not itself signed; other META-INF entries are payload.
  private static final Pattern ENVELOPE = Pattern.compile("META-INF/(MANIFEST\\.MF|[A-Z0-9_-]+\\.(SF|RSA|EC|DSA))", Pattern.CASE_INSENSITIVE);
  public static void main(String[] args) throws Exception {
    if (args.length != 2 || !args[1].matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Expected file and signer SHA256");
    int count = 0;
    var names = new HashSet<String>();
    try (var jar = new JarFile(args[0], true)) {
      for (var it = jar.entries(); it.hasMoreElements();) {
        var entry = it.nextElement();
        if (!names.add(entry.getName())) throw new SecurityException("Duplicate bundle entry");
        if (entry.isDirectory() || ENVELOPE.matcher(entry.getName()).matches()) continue;
        try (var stream = jar.getInputStream(entry)) { stream.transferTo(OutputStream.nullOutputStream()); }
        CodeSigner[] signers = entry.getCodeSigners();
        if (signers == null || signers.length != 1) throw new SecurityException("Payload entry missing a unique signer");
        var cert = signers[0].getSignerCertPath().getCertificates().get(0);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
        if (!sha.equals(args[1])) throw new SecurityException("Signer is not the expected Arrow test signer");
        count++;
      }
    }
    if (count == 0) throw new SecurityException("Empty bundle");
    System.out.printf("Verified %d signed bundle entries, certificate SHA-256 %s%n", count, args[1]);
  }
}
