# Spring Boot 3.x (latest 3.x) + Java 21: Same URL supports **mTLS OR JWT** (Servlet/Tomcat)

This guide builds a minimal **server + client** setup where:

- The **same HTTPS URL** can be called by:
  - **mTLS** client (presents a client certificate), **OR**
  - **OAuth2 Bearer JWT** client (presents `Authorization: Bearer ...`)
- Server enforces:
  - `server.ssl.client-auth=want` (client cert optional so JWT-only clients can connect)
  - Trusts client certificates via a **truststore** (CA cert(s))
  - Validates JWT signatures using a **public key** in `classpath:` (no external UAA needed for the demo)

> As of Spring’s official release announcements, Spring Boot **3.5.x** is available. For example, Spring Boot **3.5.6** was announced in Sep 2025. citeturn2search2  
> This tutorial uses **3.5.6** as a stable “latest 3.x” baseline.

---

## What you will build

```
mtls-jwt-demo/
  server/    (Spring Boot 3.5.6, Java 21, HTTPS, mTLS optional, JWT resource server)
  client/    (Spring Boot 3.5.6, Java 21, calls server using either mTLS or JWT)
  certs/     (generated materials: CA, server, client, truststores, keys)
```

Endpoints (server):
- `GET https://localhost:8443/hello` → secured (requires **either** JWT **or** mTLS)
- `GET https://localhost:8443/public/ping` → public (no auth)

---

## One copy-paste “prompt” (for generating the project structure)

If you want to use an AI/code generator to bootstrap the repo, use this:

```
Create a Maven multi-module project named mtls-jwt-demo with modules server and client, both using Java 21 and Spring Boot 3.5.6. 
Server must be Spring Boot (Tomcat) with HTTPS enabled, server.ssl.client-auth=want, keystore+truststore, and Spring Security that accepts either X.509 client cert OR OAuth2 Resource Server JWT on the same /hello endpoint (only /public/** is permitAll). 
JWT validation should use spring.security.oauth2.resourceserver.jwt.public-key-location=classpath:jwt/public.pem. 
Client module should call /hello in two modes: (1) mTLS using client keystore+truststore; (2) JWT mode generating a signed RS256 token with scope postings.write and calling with Authorization: Bearer.
Provide code, pom.xml, application.yml files, and instructions to generate certs and run.
```

---

# Part A — Generate certificates, keystores, truststores

You’ll create:
- A demo CA
- A **server** cert for `localhost`
- A **client** cert with `CN=payments-service` (so you can test CN extraction)

All commands below use **openssl** and **keytool**.

> Requirements: `openssl`, JDK 21 (`keytool`)

## 1) Create folders

```bash
mkdir -p certs
cd certs
```

## 2) Create a demo CA (self-signed)

```bash
openssl genrsa -out ca.key 4096
openssl req -x509 -new -nodes -key ca.key -sha256 -days 3650   -subj "/C=SG/O=Demo/OU=CA/CN=demo-ca"   -out ca.crt
```

## 3) Create **server** key + CSR with SAN = localhost

Create `server.cnf`:

```ini
[req]
distinguished_name = dn
req_extensions = req_ext
prompt = no

[dn]
C=SG
O=Demo
OU=Server
CN=localhost

[req_ext]
subjectAltName = @alt_names

[alt_names]
DNS.1 = localhost
IP.1 = 127.0.0.1
```

Generate server key + CSR and sign with CA:

```bash
openssl genrsa -out server.key 2048
openssl req -new -key server.key -out server.csr -config server.cnf

openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial   -out server.crt -days 825 -sha256 -extensions req_ext -extfile server.cnf
```

## 4) Create **client** key + CSR (CN = payments-service)

```bash
openssl genrsa -out client.key 2048
openssl req -new -key client.key -out client.csr   -subj "/C=SG/O=Demo/OU=Client/CN=payments-service"

openssl x509 -req -in client.csr -CA ca.crt -CAkey ca.key -CAcreateserial   -out client.crt -days 825 -sha256
```

## 5) Build PKCS12 keystores

Server keystore (`server-keystore.p12`):

```bash
openssl pkcs12 -export   -in server.crt -inkey server.key   -name server   -certfile ca.crt   -out server-keystore.p12   -passout pass:changeit
```

Client keystore (`client-keystore.p12`):

```bash
openssl pkcs12 -export   -in client.crt -inkey client.key   -name client   -certfile ca.crt   -out client-keystore.p12   -passout pass:changeit
```

## 6) Create server truststore (trust the CA that signs client certs)

```bash
keytool -importcert -alias demo-ca   -file ca.crt   -keystore server-truststore.p12   -storetype PKCS12   -storepass changeit   -noprompt
```

## 7) Create client truststore (trust the CA that signs server certs)

```bash
keytool -importcert -alias demo-ca   -file ca.crt   -keystore client-truststore.p12   -storetype PKCS12   -storepass changeit   -noprompt
```

---

# Part B — JWT keys for demo (no external UAA required)

We’ll sign JWTs in the client with a private key, and validate on the server with a public key.

## 1) Generate RSA keypair

From `certs/`:

```bash
openssl genrsa -out jwt-private.pem 2048
openssl rsa -in jwt-private.pem -pubout -out jwt-public.pem
```

You will copy:
- `jwt-public.pem` → `server/src/main/resources/jwt/public.pem`
- `jwt-private.pem` → `client/src/main/resources/jwt/private.pem`

Spring Boot supports configuring a resource server to validate JWTs using a classpath public key via  
`spring.security.oauth2.resourceserver.jwt.public-key-location`. citeturn3search3turn3search7

---

# Part C — Server (Spring Boot 3.5.6, Tomcat): mTLS OR JWT on same endpoint

## 1) `server/pom.xml` (Maven)

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
  xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.5.6</version>
    <relativePath/>
  </parent>

  <groupId>demo</groupId>
  <artifactId>server</artifactId>
  <version>0.0.1-SNAPSHOT</version>
  <properties>
    <java.version>21</java.version>
  </properties>

  <dependencies>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-web</artifactId>
    </dependency>

    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-security</artifactId>
    </dependency>

    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-oauth2-resource-server</artifactId>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-maven-plugin</artifactId>
      </plugin>
    </plugins>
  </build>
</project>
```

## 2) `server/src/main/resources/application.yml`

Copy from `certs/` into `server/src/main/resources/certs/`:
- `server-keystore.p12`
- `server-truststore.p12`

```yaml
server:
  port: 8443
  ssl:
    enabled: true
    key-store: classpath:certs/server-keystore.p12
    key-store-password: changeit
    key-store-type: PKCS12
    key-alias: server

    trust-store: classpath:certs/server-truststore.p12
    trust-store-password: changeit
    trust-store-type: PKCS12

    # IMPORTANT: optional client cert, so JWT-only clients can connect
    client-auth: want

spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          public-key-location: classpath:jwt/public.pem
```

## 3) Controller: `server/src/main/java/demo/server/HelloController.java`

```java
package demo.server;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HelloController {

  @GetMapping("/public/ping")
  public String ping() {
    return "pong";
  }

  @GetMapping("/hello")
  public String hello() {
    return "hello (secured)";
  }
}
```

## 4) Security config: allow either JWT or X.509 for **any non-public** endpoint

`server/src/main/java/demo/server/SecurityConfig.java`

```java
package demo.server;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    return http
      .csrf(csrf -> csrf.disable())
      .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

      .authorizeHttpRequests(auth -> auth
        .requestMatchers("/public/**").permitAll()
        .anyRequest().authenticated()
      )

      // mTLS authentication (valid, trusted client cert => authenticated)
      .x509(x509 -> x509
        .subjectPrincipalRegex("CN=(.*?)(?:,|$)")
        .userDetailsService(mtlsUserDetailsService())
      )

      // JWT authentication (valid Bearer token => authenticated)
      .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))

      .build();
  }

  /**
   * Minimal: accept any CN that is present; do NOT reject here.
   * You said you'll do authorization later in your own filter.
   */
  @Bean
  UserDetailsService mtlsUserDetailsService() {
    return cn -> User.withUsername(cn)
      .password("")         // unused for x509
      .authorities("MTLS")  // marker only
      .build();
  }
}
```

---

# Part D — Client (Java 21): call server with mTLS OR JWT

We’ll implement two commands in the client:
- `mtls` mode: HTTPS + client cert
- `jwt` mode: Bearer token signed with `jwt-private.pem`

## 1) `client/pom.xml`

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
  xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.5.6</version>
    <relativePath/>
  </parent>

  <groupId>demo</groupId>
  <artifactId>client</artifactId>
  <version>0.0.1-SNAPSHOT</version>
  <properties>
    <java.version>21</java.version>
  </properties>

  <dependencies>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter</artifactId>
    </dependency>

    <!-- For HTTP client -->
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-web</artifactId>
    </dependency>

    <!-- JWT signing helpers (Nimbus) -->
    <dependency>
      <groupId>com.nimbusds</groupId>
      <artifactId>nimbus-jose-jwt</artifactId>
      <version>10.0</version>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-maven-plugin</artifactId>
      </plugin>
    </plugins>
  </build>
</project>
```

## 2) Client resources

Copy from `certs/` into `client/src/main/resources/certs/`:
- `client-keystore.p12`
- `client-truststore.p12`

Copy JWT key:
- `jwt-private.pem` → `client/src/main/resources/jwt/private.pem`

## 3) Client code: build two RestTemplates

`client/src/main/java/demo/client/ClientApp.java`

```java
package demo.client;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.RequestEntity;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.io.InputStream;
import java.net.URI;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.ssl.SSLContexts;

@SpringBootApplication
public class ClientApp implements ApplicationRunner {

  public static void main(String[] args) {
    SpringApplication.run(ClientApp.class, args);
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    String mode = args.getNonOptionArgs().isEmpty() ? "mtls" : args.getNonOptionArgs().get(0);
    String url = "https://localhost:8443/hello";

    if ("mtls".equalsIgnoreCase(mode)) {
      var rt = mtlsRestTemplate();
      System.out.println(rt.getForObject(url, String.class));
      return;
    }

    if ("jwt".equalsIgnoreCase(mode)) {
      var rt = new RestTemplate();
      String token = createJwt();

      RequestEntity<Void> req = RequestEntity.get(URI.create(url))
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .build();

      var res = rt.exchange(req, String.class);
      System.out.println(res.getBody());
      return;
    }

    throw new IllegalArgumentException("Unknown mode: " + mode + " (use mtls or jwt)");
  }

  private RestTemplate mtlsRestTemplate() throws Exception {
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

    CloseableHttpClient httpClient = HttpClients.custom()
      .setSSLContext(sslContext)
      .build();

    return new RestTemplate(new HttpComponentsClientHttpRequestFactory(httpClient));
  }

  private String createJwt() throws Exception {
    RSAPrivateKey privateKey = loadPrivateKeyFromPem("jwt/private.pem");

    // Build a token with a "scope" claim; server will map it to SCOPE_postings.write authorities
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
    String pem = new String(new ClassPathResource(classpathLocation).getInputStream().readAllBytes());
    pem = pem.replace("-----BEGIN PRIVATE KEY-----", "")
             .replace("-----END PRIVATE KEY-----", "")
             .replaceAll("\s+", "");
    byte[] der = Base64.getDecoder().decode(pem);
    PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(der);
    return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(spec);
  }
}
```

---

# Part E — Run and test

## 1) Start the server

From repo root:

```bash
cd server
mvn -q spring-boot:run
```

## 2) Test public endpoint (no auth)

```bash
curl -k https://localhost:8443/public/ping
# pong
```

## 3) Test secured endpoint with **mTLS** using curl

```bash
curl -vk https://localhost:8443/hello   --cert certs/client.crt --key certs/client.key   --cacert certs/ca.crt
```

Expected: `hello (secured)`

## 4) Test secured endpoint with **JWT** using the client app

```bash
cd client
mvn -q spring-boot:run -Dspring-boot.run.arguments=jwt
```

Expected: `hello (secured)`

## 5) Test secured endpoint with **mTLS** using the client app

```bash
cd client
mvn -q spring-boot:run -Dspring-boot.run.arguments=mtls
```

Expected: `hello (secured)`

## 6) Negative tests

### No cert + no JWT (should fail)

```bash
curl -vk https://localhost:8443/hello
```

Expected: `401 Unauthorized`.

---

# References

- Spring Boot 3.5.6 release announcement citeturn2search2  
- Spring Boot/Spring Security: validate JWTs using `spring.security.oauth2.resourceserver.jwt.public-key-location` citeturn3search3turn3search7
