import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

public class JwtKeyGen {
  public static void main(String[] args) throws Exception {
    Path outDir = args.length > 0 ? Path.of(args[0]) : Path.of(".");
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    KeyPair kp = kpg.generateKeyPair();

    writePem(outDir.resolve("jwt-private.pem"), "PRIVATE KEY", kp.getPrivate().getEncoded());
    writePem(outDir.resolve("jwt-public.pem"), "PUBLIC KEY", kp.getPublic().getEncoded());
  }

  private static void writePem(Path path, String type, byte[] der) throws IOException {
    String b64 = Base64.getEncoder().encodeToString(der);
    StringBuilder sb = new StringBuilder();
    sb.append("-----BEGIN ").append(type).append("-----\n");
    for (int i = 0; i < b64.length(); i += 64) {
      int end = Math.min(i + 64, b64.length());
      sb.append(b64, i, end).append("\n");
    }
    sb.append("-----END ").append(type).append("-----\n");
    Files.write(path, sb.toString().getBytes(StandardCharsets.US_ASCII));
  }
}
