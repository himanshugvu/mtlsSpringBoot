package demo.client;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.SSLConnectionSocketFactory;
import org.apache.hc.core5.ssl.SSLContexts;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

@Service
public class ClientService {
  private static final String TARGET_URL = "https://localhost:8443/hello";

  public ClientCallResponse call(String mode) throws Exception {
    if ("mtls".equalsIgnoreCase(mode)) {
      RestClient rc = mtlsRestClient();
      String body = rc.get().uri(TARGET_URL).retrieve().body(String.class);
      return new ClientCallResponse("mtls", TARGET_URL, null, body);
    }

    if ("jwt".equalsIgnoreCase(mode)) {
      RestClient rc = jwtRestClient();
      String token = createJwt();
      String body = rc.get()
        .uri(TARGET_URL)
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .retrieve()
        .body(String.class);
      return new ClientCallResponse("jwt", TARGET_URL, token, body);
    }

    throw new ResponseStatusException(
      HttpStatus.BAD_REQUEST,
      "Unknown mode: " + mode + " (use mtls or jwt)"
    );
  }

  private RestClient mtlsRestClient() throws Exception {
    KeyStore keyStore = KeyStore.getInstance("PKCS12");
    try (InputStream is = new ClassPathResource("certs/client-keystore.p12").getInputStream()) {
      keyStore.load(is, "changeit".toCharArray());
    }

    KeyStore trustStore = KeyStore.getInstance("PKCS12");
    try (InputStream is = new ClassPathResource("certs/client-truststore.p12").getInputStream()) {
      trustStore.load(is, "changeit".toCharArray());
    }

    var sslContext = SSLContexts.custom()
      .loadKeyMaterial(keyStore, "changeit".toCharArray())
      .loadTrustMaterial(trustStore, null)
      .build();

    return restClientFor(sslContext);
  }

  private RestClient jwtRestClient() throws Exception {
    KeyStore trustStore = KeyStore.getInstance("PKCS12");
    try (InputStream is = new ClassPathResource("certs/client-truststore.p12").getInputStream()) {
      trustStore.load(is, "changeit".toCharArray());
    }

    var sslContext = SSLContexts.custom()
      .loadTrustMaterial(trustStore, null)
      .build();

    return restClientFor(sslContext);
  }

  private RestClient restClientFor(javax.net.ssl.SSLContext sslContext) {
    SSLConnectionSocketFactory sslSocketFactory = new SSLConnectionSocketFactory(sslContext);
    var connManager = PoolingHttpClientConnectionManagerBuilder.create()
      .setSSLSocketFactory(sslSocketFactory)
      .build();

    CloseableHttpClient httpClient = HttpClients.custom()
      .setConnectionManager(connManager)
      .build();

    HttpComponentsClientHttpRequestFactory requestFactory =
      new HttpComponentsClientHttpRequestFactory(httpClient);

    return RestClient.builder()
      .requestFactory(requestFactory)
      .build();
  }

  private String createJwt() throws Exception {
    RSAPrivateKey privateKey = loadPrivateKeyFromPem("jwt/private.pem");

    JWTClaimsSet claims = new JWTClaimsSet.Builder()
      .issuer("demo-issuer")
      .subject("payments-service")
      .claim("scope", "postings.write")
      .issueTime(Date.from(Instant.now()))
      .expirationTime(Date.from(Instant.now().plusSeconds(300)))
      .build();

    SignedJWT jwt = new SignedJWT(
      new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build(),
      claims
    );

    jwt.sign(new RSASSASigner(privateKey));
    return jwt.serialize();
  }

  private RSAPrivateKey loadPrivateKeyFromPem(String classpathLocation) throws Exception {
    byte[] bytes = new ClassPathResource(classpathLocation).getInputStream().readAllBytes();
    String pem = new String(bytes, StandardCharsets.US_ASCII);
    pem = pem.replace("-----BEGIN PRIVATE KEY-----", "")
             .replace("-----END PRIVATE KEY-----", "")
             .replaceAll("\\s+", "");
    byte[] der = Base64.getDecoder().decode(pem);
    PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(der);
    return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(spec);
  }
}
