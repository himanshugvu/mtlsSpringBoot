# Testing + Certificates + JWT How-To

This project uses:
- HTTPS on the server (8443)
- Optional client certs (mTLS) or JWT (Bearer)
- Client app exposes `GET /call/{mode}` where `{mode}` is `jwt` or `mtls`

## Quick test (recommended)

1) Start server
```
mvn -q -f c:\Users\himan\Project\mtls\mtlsSpringBoot\server\pom.xml spring-boot:run
```

2) Start client
```
mvn -q -f c:\Users\himan\Project\mtls\mtlsSpringBoot\client\pom.xml spring-boot:run
```

3) Call client API
```
curl http://localhost:8080/call/jwt
curl http://localhost:8080/call/mtls
```

JWT call returns:
```
{
  "mode": "jwt",
  "url": "https://localhost:8443/hello",
  "token": "<jwt>",
  "response": "hello (secured)"
}
```

## Generate JWT keys (public/private)

The server verifies JWT using:
`server/src/main/resources/jwt/public.pem`

The client signs JWT using:
`client/src/main/resources/jwt/private.pem`

Option A: Use the included Java helper (no OpenSSL needed)
```
cd c:\Users\himan\Project\mtls\mtlsSpringBoot
javac JwtKeyGen.java
java JwtKeyGen c:\Users\himan\Project\mtls\mtlsSpringBoot\certs
```

Copy:
```
certs\jwt-public.pem  -> server\src\main\resources\jwt\public.pem
certs\jwt-private.pem -> client\src\main\resources\jwt\private.pem
```

Option B: OpenSSL (if available)
```
openssl genrsa -out jwt-private.pem 2048
openssl rsa -in jwt-private.pem -pubout -out jwt-public.pem
```

## Generate certs (CA, server, client) using keytool

All commands run in:
`c:\Users\himan\Project\mtls\mtlsSpringBoot\certs`

1) Create CA
```
keytool -genkeypair -alias demo-ca -keyalg RSA -keysize 4096 -dname "C=SG, O=Demo, OU=CA, CN=demo-ca" -ext bc=ca:true -validity 3650 -keystore ca-keystore.p12 -storetype PKCS12 -storepass changeit -keypass changeit
keytool -exportcert -alias demo-ca -keystore ca-keystore.p12 -storepass changeit -rfc -file ca.crt
```

2) Server cert (CN=localhost + SAN)
```
keytool -genkeypair -alias server -keyalg RSA -keysize 2048 -dname "C=SG, O=Demo, OU=Server, CN=localhost" -ext SAN=dns:localhost,ip:127.0.0.1 -keystore server-keystore.p12 -storetype PKCS12 -storepass changeit -keypass changeit
keytool -certreq -alias server -file server.csr -keystore server-keystore.p12 -storepass changeit
keytool -gencert -alias demo-ca -keystore ca-keystore.p12 -storepass changeit -infile server.csr -outfile server.crt -rfc -validity 825 -ext KU=digitalSignature,keyEncipherment -ext EKU=serverAuth -ext SAN=dns:localhost,ip:127.0.0.1
keytool -importcert -alias demo-ca -file ca.crt -keystore server-keystore.p12 -storepass changeit -noprompt
keytool -importcert -alias server -file server.crt -keystore server-keystore.p12 -storepass changeit
```

3) Client cert (CN=payments-service)
```
keytool -genkeypair -alias client -keyalg RSA -keysize 2048 -dname "C=SG, O=Demo, OU=Client, CN=payments-service" -keystore client-keystore.p12 -storetype PKCS12 -storepass changeit -keypass changeit
keytool -certreq -alias client -file client.csr -keystore client-keystore.p12 -storepass changeit
keytool -gencert -alias demo-ca -keystore ca-keystore.p12 -storepass changeit -infile client.csr -outfile client.crt -rfc -validity 825 -ext KU=digitalSignature,keyEncipherment -ext EKU=clientAuth
keytool -importcert -alias demo-ca -file ca.crt -keystore client-keystore.p12 -storepass changeit -noprompt
keytool -importcert -alias client -file client.crt -keystore client-keystore.p12 -storepass changeit
```

4) Truststores
```
keytool -importcert -alias demo-ca -file ca.crt -keystore server-truststore.p12 -storetype PKCS12 -storepass changeit -noprompt
keytool -importcert -alias demo-ca -file ca.crt -keystore client-truststore.p12 -storetype PKCS12 -storepass changeit -noprompt
```

5) Copy into resources
```
copy /Y certs\server-keystore.p12 server\src\main\resources\certs\server-keystore.p12
copy /Y certs\server-truststore.p12 server\src\main\resources\certs\server-truststore.p12
copy /Y certs\client-keystore.p12 client\src\main\resources\certs\client-keystore.p12
copy /Y certs\client-truststore.p12 client\src\main\resources\certs\client-truststore.p12
```

## Add a new client cert

If you use the same CA:
1) Generate a new client key/cert with a different CN (see next section).
2) Replace `client-keystore.p12` in `client/src/main/resources/certs/`.
3) Restart client.

If you use a different CA:
1) Import the new CA into `server-truststore.p12`.
2) Import the new CA into `client-truststore.p12` (so the client trusts the server cert if you also changed it).
3) Replace the truststore files in `server/src/main/resources/certs/` and `client/src/main/resources/certs/`.
4) Restart server + client.

## Add a new CN (client identity)

The server currently accepts any CN from a trusted client cert:
`SecurityConfig` uses `subjectPrincipalRegex("CN=(.*?)(?:,|$)")`.

To use a new CN:
1) Generate a new client cert with CN set to your value, for example:
```
keytool -genkeypair -alias client -keyalg RSA -keysize 2048 -dname "C=SG, O=Demo, OU=Client, CN=new-service" -keystore client-keystore.p12 -storetype PKCS12 -storepass changeit -keypass changeit
```
2) Sign it with the CA (same steps as above).
3) Replace the client keystore in `client/src/main/resources/certs/`.

If you want to restrict which CNs are allowed:
- Update `server/src/main/java/demo/server/SecurityConfig.java` to validate the CN in a custom `UserDetailsService` or by adding authorization checks.
